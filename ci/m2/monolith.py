"""用单个 Spring Boot JAR、独立 MySQL 和真实前端验收 M2。只启动本机临时实例。"""
import argparse
import hashlib
import json
import os
import secrets
import shutil
import socket
import subprocess
import sys
import tempfile
import time
import urllib.request
from contextlib import contextmanager
from pathlib import Path

from integration import NoRedirect, check_cases
from monolith_cases import Scenario, require

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
HOST = '127.0.0.1'
DB = 'm2_acceptance'
HTTP = urllib.request.build_opener(urllib.request.ProxyHandler({}), NoRedirect())


def port():
    with socket.socket() as sock:
        sock.bind((HOST, 0))
        return sock.getsockname()[1]


def environment():
    # 不继承开发机的 SPRING_*、外部数据源、代理、JVM 参数和发布凭据。
    keep = ('PATH', 'HOME', 'LANG', 'LC_ALL', 'TMPDIR', 'JAVA_HOME', 'PLAYWRIGHT_BROWSERS_PATH',
            'PLAYWRIGHT_CHROMIUM_EXECUTABLE', 'XDG_RUNTIME_DIR')
    return {key: os.environ[key] for key in keep if key in os.environ} | {'TZ': 'Asia/Shanghai'}


@contextmanager
def process(command, cwd, env, log, ready):
    with log.open('ab') as output:
        child = subprocess.Popen(command, cwd=cwd, env=env, stdin=subprocess.DEVNULL,
                                 stdout=output, stderr=subprocess.STDOUT)
        try:
            deadline = time.monotonic() + 60
            while child.poll() is None:
                if ready():
                    yield
                    return
                if time.monotonic() > deadline:
                    raise RuntimeError(log.stem + '-timeout')
                time.sleep(0.25)
            raise RuntimeError(log.stem + '-exited')
        finally:
            if child.poll() is None:
                child.terminate()
                try:
                    child.wait(timeout=20)
                except subprocess.TimeoutExpired:
                    child.kill()
                    child.wait()
                    raise


def ready_http(url, health=False):
    try:
        with HTTP.open(url, timeout=2) as response:
            return json.load(response).get('status') == 'UP' if health else response.status == 200
    except (OSError, ValueError):
        return False


def database_command(bin_dir, program):
    executable = bin_dir / program if bin_dir else shutil.which(program)
    if not executable or not os.access(executable, os.X_OK):
        raise RuntimeError(program + '-missing')
    return str(Path(executable).resolve())


@contextmanager
def database(work, bin_dir):
    # 每次新建数据目录和数据库用户，不接受已有连接串，不在外部实例执行建库、清库。
    server = database_command(bin_dir, 'mysqld')
    client = database_command(bin_dir, 'mysql')
    db_port = port()
    password = secrets.token_hex(24)
    init = work / 'init.sql'
    init.write_text(f"""ALTER USER 'root'@'localhost' IDENTIFIED BY '{secrets.token_hex(24)}';
CREATE DATABASE {DB} CHARACTER SET utf8mb4;
CREATE USER 'm2_local'@'{HOST}' IDENTIFIED BY '{password}';
GRANT ALL ON {DB}.* TO 'm2_local'@'{HOST}';
""", encoding='utf-8')
    options = work / 'client.cnf'
    options.write_text(f"""[client]
host={HOST}
port={db_port}
protocol=tcp
user=m2_local
password={password}
database={DB}
connect-timeout=2
""", encoding='utf-8')
    args = [server, '--no-defaults', f'--datadir={work}/data', '--skip-log-bin', '--mysqlx=OFF',
            '--innodb-buffer-pool-size=64M', f'--log-error={work}/mysql.log']
    if bin_dir:
        args.append(f'--basedir={bin_dir.resolve().parent}')
    subprocess.run(args + ['--initialize-insecure'], cwd=work, env=environment(), timeout=90,
                   check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

    def query(sql):
        return subprocess.check_output([client, f'--defaults-file={options}', '--batch', '--skip-column-names',
                                        '--execute', sql], cwd=work, env=environment(), timeout=10,
                                       text=True, stderr=subprocess.DEVNULL).strip()

    def ready():
        try:
            return query('SELECT 1') == '1'
        except subprocess.CalledProcessError:
            return False

    args += [f'--bind-address={HOST}', f'--port={db_port}', f'--socket={work}/mysql.sock',
             f'--pid-file={work}/mysql.pid', '--default-time-zone=+08:00', f'--init-file={init}']
    with process(args, work, environment(), work / 'mysql.log', ready):
        init.unlink()
        require(not query('SHOW TABLES'), 'nonempty-database')
        yield query, {
            'SPRING_DATASOURCE_URL': f'jdbc:mysql://{HOST}:{db_port}/{DB}?serverTimezone=Asia/Shanghai&characterEncoding=UTF-8',
            'SPRING_DATASOURCE_USERNAME': 'm2_local', 'SPRING_DATASOURCE_PASSWORD': password,
        }


def browser(view, scenario, report):
    args = {'target': scenario.target, 'accounts': {role: scenario.accounts[role]
                                                 for role in ('apply', 'first', 'final')}}
    env = environment() | {'NODE_PATH': str(view / 'node_modules')}
    run = subprocess.run(['node', str(HERE / 'integration.cjs'), '--monolith'], input=json.dumps(args),
                         cwd=view, env=env, text=True, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, timeout=300)
    evidence = json.loads(run.stdout)
    report['browser'] = evidence
    require(run.returncode == 0, 'browser-suite')
    check_cases(evidence)
    require(evidence['availability'] == [2, 0, 2] and evidence['adjacent'] == 2 and
            evidence['conflictCode'] == 7113 and set(evidence['visibleRooms']) == set(scenario.target['visibleRooms']),
            'browser-room-state')
    return evidence


def digest(file):
    with file.open('rb') as stream:
        result = hashlib.sha256()
        for block in iter(lambda: stream.read(1024 * 1024), b''):
            result.update(block)
        return result.hexdigest()


def execute(args, report, work):
    view, jar = args.view.resolve(), args.jar.resolve()
    vite = view / 'node_modules/vite/bin/vite.js'
    require(jar.is_file() and vite.is_file() and (view / 'dist/index.html').is_file(), 'build-required')
    report['jarSha256'] = digest(jar)
    report['viewFiles'] = {str(item.relative_to(view / 'dist')): digest(item)
                           for item in sorted((view / 'dist').rglob('*')) if item.is_file()}
    report['stage'] = 'mysql'
    with database(work, args.mysql_bin) as (query, db_env):
        report['mysql'] = query('SELECT VERSION()')
        app_port = port()
        origin = f'http://{HOST}:{app_port}'
        bootstrap = secrets.token_hex(24)
        admin = {'username': 'm2_local_admin', 'password': secrets.token_hex(20)}
        app_env = environment() | db_env | {
            'SERVER_ADDRESS': HOST, 'SERVER_PORT': str(app_port),
            'IDENTITY_BOOTSTRAP_USERNAME': admin['username'], 'IDENTITY_BOOTSTRAP_PASSWORD': admin['password'],
            'IDENTITY_BOOTSTRAP_TOKEN': bootstrap,
        }

        def application():
            return process(['java', '-jar', str(jar)], work, app_env, work / 'bootstrap.log',
                           lambda: ready_http(origin + '/actuator/health', True))

        report['stage'] = 'bootstrap'
        with application():
            history = 'SELECT version FROM flyway_schema_history WHERE success=1 ORDER BY installed_rank'
            report['migrations'] = query(history).splitlines()
            require(report['migrations'][:15] == [str(i) for i in range(1, 16)], 'migration-history')
            if args.with_maintenance:
                require(query("SHOW TABLES LIKE 'maintenance_tickets'") == 'maintenance_tickets', 'maintenance-not-installed')
            scenario = Scenario(origin)
            report['stage'] = 'seed'
            scenario.seed(admin, bootstrap)
            ui_port = port()
            ui = f'http://{HOST}:{ui_port}'
            scenario.target['origin'] = ui
            report['stage'] = 'browser'
            with process(['node', str(vite), 'preview', '--host', HOST, '--port', str(ui_port), '--strictPort'],
                         view, environment() | {'API_PROXY_TARGET': origin}, work / 'preview.log', lambda: ready_http(ui)):
                evidence = browser(view, scenario, report)
            report['stage'] = 'audit'
            scenario.audit_browser(evidence)
            report['stage'] = 'admission'
            report['admission'] = scenario.admission()
        report['stage'] = 'restart'
        with application():
            versions = query(history).splitlines()
            require(versions == report['migrations'], 'migration-repeated')
            report['restart'] = scenario.after_restart(evidence)
            if args.with_maintenance:
                report['stage'] = 'maintenance'
                report['maintenance'] = scenario.maintenance(query)
            report['stage'] = 'reconciliation'
            report['database'] = scenario.reconcile(query)
            scenario.logout()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--view', type=Path, default=ROOT.parent / 'PlatformView', help='已构建的前端仓库')
    parser.add_argument('--jar', type=Path, default=ROOT / 'platform-bootstrap/target/platform-bootstrap-1.0.0.jar')
    parser.add_argument('--mysql-bin', type=Path, help='MySQL 8 的 bin 目录，默认从 PATH 查找')
    parser.add_argument('--with-maintenance', action='store_true', help='仅在含 M3 工单的候选 JAR 上追加来源隔离检查')
    parser.add_argument('--report', type=Path, default=ROOT / '.local-tests/m2-monolith.json')
    args = parser.parse_args()
    os.umask(0o077)
    report = {'environment': 'local-monolith', 'passed': False, 'stage': 'inputs'}
    started = time.monotonic()
    try:
        with tempfile.TemporaryDirectory(prefix='m2-it-') as folder:
            execute(args, report, Path(folder).resolve())
        report.update(passed=True, stage='complete')
    except Exception as exc:
        # 子进程和接口返回值可能含测试凭据，只输出受控的失败标识。
        report['error'] = str(exc) if type(exc) is RuntimeError else type(exc).__name__
    finally:
        report['durationSeconds'] = round(time.monotonic() - started)
        args.report.parent.mkdir(parents=True, exist_ok=True)
        args.report.write_text(json.dumps(report, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
        print(json.dumps({key: report[key] for key in ('passed', 'stage', 'durationSeconds', 'error') if key in report}))
    return 0 if report['passed'] else 1


if __name__ == '__main__':
    sys.exit(main())
