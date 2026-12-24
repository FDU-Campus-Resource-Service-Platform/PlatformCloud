"""发布已验证的 M2 与前端镜像，复用 DEV 部署锁和已有网关。"""
import fcntl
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


def compose(release, *args):
    env = {**os.environ, **{key.upper() + '_IMAGE': entry['image']
                          for key, entry in release['services'].items()}}
    subprocess.run(['docker', 'compose', '-p', 'platformcloud-dev',
                    '--env-file', str(ROOT / 'environments/dev/.env'),
                    '-f', str(HERE / 'compose.yaml'), *args, *SERVICES.values()], env=env, check=True)


def check_gateway():
    # 等待服务重新注册到 Nacos 和 APISIX，认证失败也必须来自正确的业务入口。
    base = 'http://127.0.0.1'
    for _ in range(30):
        try:
            with urllib.request.urlopen(base + '/', timeout=4) as response:
                html = response.read().decode()
            script = re.search(r'src="(/assets/[^"]+\.js)"', html)
            if script:
                with urllib.request.urlopen(base + script[1], timeout=4) as response:
                    if response.status == 200 and 'javascript' in response.headers.get_content_type():
                        try:
                            urllib.request.urlopen(base + '/api/classroom/applications/mine', timeout=4).close()
                        except urllib.error.HTTPError as error:
                            if error.code == 401 and json.load(error).get('code') == 1211:
                                return
        except (OSError, ValueError):
            pass
        time.sleep(2)
    raise RuntimeError('DEV 前端资源或教室鉴权探测未通过')


def activate(release):
    compose(release, 'up', '-d', '--no-deps', '--wait', '--wait-timeout', '180')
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
        sys.path.insert(0, str(ROOT / 'scripts'))
        from deploy import load_env
        registry = load_env(ROOT / 'environments/dev/.env')['PLATFORM_REGISTRY']
        path = HERE / 'release.json' if sys.argv[1] == 'deploy' else RUNTIME / 'm2-previous.json'
        deploy(json.loads(path.read_text(encoding='utf-8')), registry)
    else:
        raise SystemExit('release.py publish | deploy | rollback')
