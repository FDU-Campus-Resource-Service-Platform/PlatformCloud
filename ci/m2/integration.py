"""在 DEV 发布锁内执行真实验收，并按本轮申请号查询支撑服务审计。"""
import json
import os
import re
import subprocess
import sys
import time
import urllib.request
from pathlib import Path
from uuid import UUID

HERE = Path(__file__).resolve().parent
ACCOUNTS = Path('/opt/platformcloud/m2-dev/test-accounts.json')
IMAGE = 'platformcloud/m2-dev-integration:verified'
GATEWAY = 'http://127.0.0.1/api/'
START = [('SUBMITTED', 'FIRST_REVIEW')]
FIRST = START + [('FIRST_APPROVE', 'FINAL_REVIEW')]
FINAL = FIRST + [('FINAL_APPROVE', 'AWAITING_SEAT_CONFIRMATION')]
EXPECTED = {
    'web': FINAL + [('CONFIRMED', 'CONFIRMED'), ('CANCELLING', 'CANCELLING'), ('CANCELLED', 'CANCELLED')],
    'reject-first': START + [('FIRST_REJECT', 'REJECTED')],
    'reject-final': FIRST + [('FINAL_REJECT', 'REJECTED')],
    'cancel-first': START + [('CANCELLED', 'CANCELLED')],
    'cancel-final': FIRST + [('CANCELLED', 'CANCELLED')],
    'expire-first': START + [('APPROVAL_EXPIRED', 'EXPIRED')],
    'expire-final': FIRST + [('APPROVAL_EXPIRED', 'EXPIRED')],
    'conflict': FINAL + [('SEAT_CONFLICT', 'SEAT_CONFLICT')],
}


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args):
        return None


def api(path, token=None, body=None):
    headers = {'Content-Type': 'application/json'}
    if token:
        headers['Authorization'] = 'Bearer ' + token
    req = urllib.request.Request(GATEWAY + path, headers=headers,
                                 data=json.dumps(body).encode() if body is not None else None)
    opener = urllib.request.build_opener(urllib.request.ProxyHandler({}), NoRedirect())
    with opener.open(req, timeout=6) as response:
        result = json.load(response)
    if result['code'] != 200:
        raise RuntimeError('audit-api')
    return result.get('data')


def verify_events(target, events, expected):
    actual = []
    for event in sorted(events, key=lambda entry: entry['id']):
        status = event['detail']['status']
        if (event['moduleCode'] != 'M2' or event['targetId'] != target or event['outcome'] != 'SUCCESS'
                or event['targetType'] != 'CLASSROOM_APPLICATION' or set(event['detail']) != {'status'}
                or event['requestId'] != target + ':' + status):
            raise ValueError('audit-fields')
        actual.append((event['actionCode'], status))
    if actual != expected:
        raise ValueError('audit-sequence')


def check_cases(report):
    if report.get('failure') or report['cleanup'] or set(report['cases']) != set(EXPECTED):
        raise ValueError('suite-incomplete')
    if sorted(report['checks']) != [f'IT-{i:02d}' for i in range(1, 11) if i != 8]:
        raise ValueError('checks-incomplete')
    ids = [case['id'] for case in report['cases'].values()]
    if len(set(ids)) != len(EXPECTED) or any(str(UUID(value)) != value for value in ids):
        raise ValueError('case-ids')
    if report['notifications'] != sum(map(len, EXPECTED.values())):
        raise ValueError('notice-count')


def audit(cases, accounts):
    # 只在宿主机查询。容器和发布归档均不接触审计凭据。
    if 'm2_dev_audit' in accounts:
        username, password = 'm2_dev_audit', accounts['m2_dev_audit']
    else:
        import release
        sys.path.insert(0, str(release.ROOT / 'scripts'))
        from deploy import load_env
        env = load_env(release.ROOT / 'environments/dev/business.env')
        username, password = env['IDENTITY_BOOTSTRAP_USERNAME'], env['IDENTITY_BOOTSTRAP_PASSWORD']
    token = api('identity/login', body={'username': username, 'password': password})['accessToken']
    try:
        for key, expected in EXPECTED.items():
            target = cases[key]['id']
            events = api('support/audit-events?moduleCode=M2&size=100&targetId=' + target, token)
            verify_events(target, events, expected)
    finally:
        api('identity/logout', token, {})
    return sum(map(len, EXPECTED.values()))


def execute(report):
    import release
    current = json.loads((release.RUNTIME / 'm2-current.json').read_text())
    if current['environment'] != 'dev' or current['services'] != release.running():
        raise ValueError('dev-version')
    if (HERE / 'deployed.json').exists() and current != json.loads((HERE / 'deployed.json').read_text()):
        raise ValueError('release-changed')
    report['build'] = current['build']
    report['commits'] = {k: v['commit'] for k, v in current['services'].items()}
    if ACCOUNTS.stat().st_mode & 0o077:
        raise PermissionError('credentials-mode')
    accounts = json.loads(ACCOUNTS.read_text())
    roles = {name: accounts[name] for name in ('m2_dev_apply', 'm2_dev_first', 'm2_dev_final')}
    result = subprocess.run([
        'docker', 'run', '--rm', '-i', '--network', 'host', '--user', '1000:1000', '--read-only',
        '--tmpfs', '/tmp', '-e', 'HOME=/tmp', '--cap-drop', 'ALL', '--security-opt', 'no-new-privileges',
        '-v', f'{HERE}/integration.cjs:/web/integration.cjs:ro', IMAGE, 'node', 'integration.cjs',
    ], input=json.dumps(roles), stdout=subprocess.PIPE, text=True)
    report.update(json.loads(result.stdout))
    result.check_returncode()
    check_cases(report)
    report['audits'] = audit(report['cases'], accounts)
    report['checks'] = sorted(report['checks'] + ['IT-08'])


def main():
    import fcntl
    import release
    os.umask(0o077)
    report = {'environment': 'dev', 'passed': False}
    started = time.monotonic()
    try:
        with (release.RUNTIME / 'deployment.lock').open('a') as lock:
            fcntl.flock(lock, fcntl.LOCK_EX)
            execute(report)
            report['passed'] = True
    except Exception as exc:
        report['error'] = type(exc).__name__
        if isinstance(exc, ValueError) and re.fullmatch('[a-z-]+', str(exc)):
            report['error'] = str(exc)
    finally:
        report['durationSeconds'] = round(time.monotonic() - started)
        release.save(HERE / 'integration.json', report)
        print(json.dumps({k: v for k, v in report.items() if k != 'cases'}))
    return 0 if report['passed'] else 1


if __name__ == '__main__':
    sys.exit(main())
