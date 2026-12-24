"""发布已验证的 M2 与前端镜像，复用 DEV 部署锁和已有网关。"""
import fcntl
import ipaddress
import json
import os
import re
import subprocess
import sys
import time
import urllib.error
import urllib.request
from datetime import datetime, timezone
from pathlib import Path

ROOT = Path('/opt/platformcloud/Platform-Deploy')
RUNTIME = ROOT / '.runtime/dev'
HERE = Path(__file__).resolve().parent
SERVICES = {'classroom': 'platform-classroom-service', 'view': 'platform-view'}


def output(*args):
    return subprocess.check_output(args, text=True).strip()


def save(path, data):
    temporary = path.with_suffix('.tmp')
    temporary.write_text(json.dumps(data, indent=2) + '\n', encoding='utf-8')
    temporary.replace(path)


def validate(release, registry):
    if release.get('environment') != 'dev' or set(release.get('services', {})) != set(SERVICES):
        raise ValueError('仅支持 DEV 的 classroom 和 view 成对发布')
    for key, name in SERVICES.items():
        entry = release['services'][key]
        if not re.fullmatch('[a-f0-9]{40}', entry['commit']):
            raise ValueError(f'{key} 缺少完整提交号')
        prefix = re.escape(f'{registry}/{name}@sha256:')
        if not re.fullmatch(prefix + '[a-f0-9]{64}', entry['image']):
            raise ValueError(f'{key} 必须使用团队仓库的固定摘要')


def publish():
    registry = os.environ['PLATFORM_REGISTRY']
    build = os.environ['BUILD_NUMBER']
    release = {'environment': 'dev', 'build': build, 'services': {}}
    for key, name in SERVICES.items():
        revision = os.environ['CLOUD_SHA' if key == 'classroom' else 'VIEW_SHA']
        tag = f'{registry}/{name}:git-{revision}-m2-{build}'
        pushed = output('docker', 'push', tag)
        match = re.search(r'digest: (sha256:[0-9a-f]{64})', pushed)
        if not match:
            raise RuntimeError(f'镜像仓库未返回 {key} 的摘要')
        image = f'{registry}/{name}@{match[1]}'
        print(f'{key}: {revision} -> {image}')
        release['services'][key] = {'commit': revision, 'image': image}
    validate(release, registry)
    save(Path('release.json'), release)


def inspect(container):
    data = json.loads(output('docker', 'inspect', container))[0]
    config = data['Config']
    return {'image': config['Image'], 'commit': config['Labels']['org.opencontainers.image.revision']}


def running():
    return {key: inspect(f'platformcloud-dev-{name}-1') for key, name in SERVICES.items()}


def compose(release, *args, services=None):
    env = {**os.environ, **{key.upper() + '_IMAGE': entry['image']
                          for key, entry in release['services'].items()}}
    subprocess.run(['docker', 'compose', '-p', 'platformcloud-dev',
                    '--env-file', str(ROOT / 'environments/dev/.env'),
                    '-f', str(HERE / 'compose.yaml'), *args, *(services or SERVICES.values())], env=env, check=True)


def dev_env():
    sys.path.insert(0, str(ROOT / 'scripts'))
    from deploy import load_env
    return load_env(ROOT / 'environments/dev/.env')


def view_route(nodes=None):
    url = 'http://127.0.0.1:19180/apisix/admin/routes/dev-platform-view'
    headers = {'X-API-KEY': dev_env()['APISIX_ADMIN_KEY'], 'Content-Type': 'application/json'}
    req = urllib.request.Request(url, headers=headers) if nodes is None else urllib.request.Request(
        url + '/upstream/nodes', headers=headers, method='PATCH', data=json.dumps(nodes).encode())
    with urllib.request.urlopen(req, timeout=5) as response:
        return json.load(response)['value']


def sync_view(ip):
    route = view_route()
    if route['name'] != 'dev-platform-view' or set(route['uris']) != {
            '/', '/index.html', '/classroom.jpg', '/assets/*'} or len(route['upstream']['nodes']) != 1:
        raise RuntimeError('DEV 页面路由已变更，停止自动修改')
    nodes = {f'{ip}:80': 1}
    if route['upstream']['nodes'] != nodes:
        view_route(nodes)
        if view_route()['upstream']['nodes'] != nodes:
            raise RuntimeError('DEV 页面路由上游未生效')


def read_asset(base, path):
    with urllib.request.urlopen(base + path, timeout=4) as response:
        if response.status != 200 or response.url != base + path:
            raise ValueError('页面资源响应异常')
        return response.headers.get_content_type(), response.read()


def view_assets(ip):
    base = f'http://{ip}'
    index = read_asset(base, '/')
    html = index[1].decode()
    if index[0] != 'text/html':
        raise ValueError('前端容器未返回首页')
    assets = {'/': index}
    for ext, mime in [('js', 'javascript'), ('css', 'text/css'), ('jpg', 'image/jpeg')]:
        paths = ['/classroom.jpg'] if ext == 'jpg' else re.findall(
            rf'(?:src|href)="(/assets/[\w.-]+\.{ext})"', html)
        if not paths:
            raise ValueError(f'首页缺少 {ext} 资源')
        for path in paths:
            asset = read_asset(base, path)
            if mime not in asset[0] or not asset[1]:
                raise ValueError(f'前端容器资源异常 {path}')
            assets[path] = asset
    return assets


def check_gateway():
    container = json.loads(output('docker', 'inspect', 'platformcloud-dev-platform-view-1'))[0]
    ip = str(ipaddress.IPv4Address(container['NetworkSettings']['Networks']['platformcloud-dev_app']['IPAddress']))
    assets = view_assets(ip)
    sync_view(ip)
    base = 'http://127.0.0.1'
    # APISIX 各 worker 更新有时间差，任一请求失败都重新累计。
    consecutive = 0
    for _ in range(30):
        try:
            for path, asset in assets.items():
                if read_asset(base, path) != asset:
                    raise ValueError(f'网关资源与容器不一致 {path}')
            try:
                urllib.request.urlopen(base + '/api/classroom/applications/mine', timeout=4).close()
            except urllib.error.HTTPError as error:
                if error.code != 401 or json.load(error).get('code') != 1211:
                    raise
            else:
                raise ValueError('教室接口缺少鉴权')
        except (OSError, ValueError):
            consecutive = 0
            time.sleep(2)
        else:
            consecutive += 1
            if consecutive == 10:
                return
            time.sleep(0.2)
    raise RuntimeError('DEV 前端资源或教室鉴权探测未通过')


def activate(release):
    for name in SERVICES.values():
        compose(release, 'up', '-d', '--no-deps', '--wait', '--wait-timeout', '180', services=[name])
    if running() != release['services']:
        raise RuntimeError('运行镜像或代码提交与发布清单不一致')
    check_gateway()


def deploy(release, registry):
    validate(release, registry)
    with (RUNTIME / 'deployment.lock').open('w') as lock:
        fcntl.flock(lock, fcntl.LOCK_EX)
        current = RUNTIME / 'm2-current.json'
        previous = {'environment': 'dev', 'services': running()}
        validate(previous, registry)
        if current.exists():
            recorded = json.loads(current.read_text())
            if recorded['services'] == previous['services']:
                previous = recorded
        compose(release, 'pull')
        if previous['services'] != release['services']:
            save(HERE / 'before.json', previous)
            try:
                activate(release)
            except Exception:
                print('新版本验收失败，恢复发布前的两个镜像。', file=sys.stderr)
                activate(previous)
                raise
            save(RUNTIME / 'm2-previous.json', previous)
        else:
            activate(release)
        release['deployedAt'] = datetime.now(timezone.utc).isoformat()
        save(HERE / 'deployed.json', release)
        save(current, release)
        print('M2 DEV 镜像、健康检查和网关验证通过')


if __name__ == '__main__':
    if sys.argv[1:] == ['publish']:
        publish()
    elif sys.argv[1:] in (['deploy'], ['rollback']):
        registry = dev_env()['PLATFORM_REGISTRY']
        path = HERE / 'release.json' if sys.argv[1] == 'deploy' else RUNTIME / 'm2-previous.json'
        deploy(json.loads(path.read_text(encoding='utf-8')), registry)
    else:
        raise SystemExit('release.py publish | deploy | rollback')
