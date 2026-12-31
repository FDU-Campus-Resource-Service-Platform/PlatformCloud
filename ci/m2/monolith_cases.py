"""M2 单体真实环境的专用数据、准入场景和重启核对。"""
import json
import secrets
import time
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timedelta, timezone
from urllib.parse import urlencode

from integration import EXPECTED, NoRedirect, verify_events

APPLICATIONS = 'classroom/applications'
PERMISSIONS = {
    'apply': ['classroom:apply', 'support:notification:read'],
    'first': ['classroom:review:first'],
    'final': ['classroom:review:final'],
    'audit': ['support:audit:read'],
}
ZONE = timezone(timedelta(hours=8))


def require(condition, label):
    if not condition:
        raise RuntimeError(label)


def check_receipts(rows, confirmed, conflicted):
    expected = {(target, 'CONFIRMED', '1') for target in confirmed}
    expected.update((target, 'CONFLICT', '0') for target in conflicted)
    actual = [tuple(row.split('\t')) for row in rows.splitlines()]
    require(len(actual) == len(expected) and set(actual) == expected, 'receipt-ownership')
    return len(actual)


def until(read, label, seconds=40):
    deadline = time.monotonic() + seconds
    while time.monotonic() < deadline:
        result = read()
        if result:
            return result
        time.sleep(0.5)
    raise RuntimeError(label + '-timeout')


class Scenario:
    def __init__(self, origin):
        self.origin = origin
        self.accounts = {}
        self.tokens = {}
        self.target = {}
        self.cases = {}
        self.confirmations = set()

    def api(self, role, path, body=None, method=None, expected=200, bootstrap=None):
        headers = {'Content-Type': 'application/json'}
        if role:
            headers['Authorization'] = 'Bearer ' + self.tokens[role]
        if bootstrap:
            headers['X-Bootstrap-Token'] = bootstrap
        request = urllib.request.Request(self.origin + '/api/' + path, headers=headers, method=method,
                                         data=json.dumps(body).encode() if body is not None else None)
        opener = urllib.request.build_opener(urllib.request.ProxyHandler({}), NoRedirect())
        with opener.open(request, timeout=10) as response:
            result = json.load(response)
        require(result.get('code') == expected, f"{path.split('/')[0]}-code-{result.get('code')}")
        return result.get('data')

    def login(self, role):
        reply = self.api(None, 'identity/login', self.accounts[role])
        self.tokens[role] = reply['accessToken']
        return reply['user']['id']

    def logout(self):
        for role in self.tokens:
            self.api(role, 'identity/logout', {})

    def create_roles(self, roles):
        registry = {row['code']: row['id'] for row in self.api('admin', 'identity/permissions')}
        users = {}
        for role, permissions in roles.items():
            username = 'm2_it_' + role
            self.accounts[role] = {'username': username, 'password': secrets.token_hex(20)}
            user = self.api('admin', 'identity/users', dict(self.accounts[role], displayName=username))['id']
            group = self.api('admin', 'identity/roles', {'code': 'role_' + role, 'name': username})['id']
            for permission in permissions:
                self.api('admin', f'identity/roles/{group}/permissions/{registry[permission]}', method='POST')
            self.api('admin', f'identity/users/{user}/roles/{group}', method='POST')
            require(self.login(role) == user, 'account-identity')
            users[role] = user
        return users

    def seed(self, admin, bootstrap):
        self.api(None, 'identity/bootstrap', method='POST', bootstrap=bootstrap)
        self.accounts['admin'] = admin
        self.login('admin')
        self.owner = self.create_roles(PERMISSIONS)['apply']

        def create(path, **fields):
            return self.api('admin', path, fields)['id']

        school = create('identity/organizations', code='S', name='学院')
        dept = create('identity/organizations', code='CS', name='计算机系', parentId=school)
        self.membership = f'identity/users/{self.owner}/organizations/{dept}'
        self.api('admin', self.membership, method='POST')
        campus = create('resources/campuses', code='A', name='测试校区')
        building = create(f'resources/campuses/{campus}/buildings', code='B', name='测试楼')
        floor = create(f'resources/buildings/{building}/floors', code='F', name='一楼', sortOrder=1)
        self.seats = {}
        for code, org in [('private', school), ('member', dept), ('open', None)]:
            room = create(f'resources/floors/{floor}/rooms', code=code, name=code,
                          roomType='CLASSROOM', organizationId=org)
            self.seats[code] = [create(f'resources/rooms/{room}/seats', code=str(n), name=f'{n}号', seatType='NORMAL')
                                for n in (1, 2)]
            if code == 'private':
                self.private = room
            elif code == 'member':
                self.member = room
            else:
                self.public = room
        self.target = {'campusId': campus, 'buildingId': building, 'floorId': floor,
                       'roomId': self.public, 'visibleRooms': [self.member, self.public]}

    def audit_browser(self, evidence):
        self.browser_ids = {label: case['id'] for label, case in evidence['cases'].items()}
        checks = 0
        for label, expected in EXPECTED.items():
            target = evidence['cases'][label]['id']
            self.verify_audit(target, expected)
            checks += len(expected)
        evidence['audits'] = checks
        evidence['checks'] = sorted(evidence['checks'] + ['IT-08'])

    def verify_audit(self, target, expected):
        rows = self.api('audit', 'support/audit-events?moduleCode=M2&size=100&targetId=' + target)
        verify_events(target, rows, expected)

    def seats_for(self, room):
        params = urlencode({'campusId': self.target['campusId'], 'roomId': room, **self.window})
        result = self.api('apply', 'seat/search?' + params)
        return sorted(seat['id'] for seat in result['seats'])

    def mine(self):
        return {row['id']: row['status'] for row in self.api('apply', APPLICATIONS + '/mine?size=100')}

    def submit(self, label, room):
        request = {'floorId': self.target['floorId'], 'roomId': room, 'purpose': label, **self.window}
        result = self.api('apply', APPLICATIONS, request)
        require(result['applicantId'] == self.owner and result['status'] == 'FIRST_REVIEW', 'wrong-owner')
        self.cases[label] = result['id']
        self.review(result['id'], 'first')
        return result['id']

    def review(self, target, role='final'):
        state = self.api(role, f'{APPLICATIONS}/{target}/{role}-review', {'decision': 'APPROVE', 'comment': '核准'})
        require(state == ('FINAL_REVIEW' if role == 'first' else 'AWAITING_SEAT_CONFIRMATION'), 'review-step')

    def cancel(self, target):
        require(self.api('apply', f'{APPLICATIONS}/{target}/cancel', {}) == 'CANCELLING', 'cancel-accepted')
        until(lambda: self.mine()[target] == 'CANCELLED', 'release')

    def admission(self):
        start = (datetime.now(ZONE) + timedelta(days=2)).replace(tzinfo=None, microsecond=0)
        self.window = {'startsAt': start.isoformat(), 'endsAt': (start + timedelta(hours=1)).isoformat()}
        require(not self.seats_for(self.private), 'private-search')
        self.api('apply', 'seat/reservations', {'campusId': self.target['campusId'],
                 'seatId': self.seats['private'][0], **self.window}, expected=7112)
        self.api('apply', APPLICATIONS, {'floorId': self.target['floorId'], 'roomId': self.private,
                 'purpose': '越范围提交', **self.window}, expected=8112)

        disabled = self.submit('closed', self.public)
        change = f'resources/rooms/{self.public}/status'
        self.api('admin', change, {'status': 'INACTIVE'}, 'PATCH')
        self.review(disabled)
        until(lambda: self.mine()[disabled] == 'SEAT_CONFLICT', 'closed-room')
        self.api('admin', change, {'status': 'ACTIVE'}, 'PATCH')
        require(self.seats_for(self.public) == self.seats['open'], 'closed-room-residue')

        removed = self.submit('lost-membership', self.member)
        self.api('admin', self.membership, method='DELETE')
        self.review(removed)
        until(lambda: self.mine()[removed] == 'SEAT_CONFLICT', 'lost-membership')
        self.api('admin', self.membership, method='POST')
        require(self.seats_for(self.member) == self.seats['member'], 'membership-residue')

        pair = [self.submit(label, self.public) for label in ('parallel-a', 'parallel-b')]
        with ThreadPoolExecutor(max_workers=2) as pool:
            list(pool.map(self.review, pair))
        until(lambda: all(state != 'AWAITING_SEAT_CONFIRMATION' for state in self.mine().values()), 'parallel')
        rows = self.mine()
        require(sorted(rows[key] for key in pair) == ['CONFIRMED', 'SEAT_CONFLICT'], 'conflicting-claims')
        require(not self.seats_for(self.public), 'parallel-occupancy')
        self.winner = next(key for key in pair if rows[key] == 'CONFIRMED')
        self.cancel(self.winner)
        require(self.seats_for(self.public) == self.seats['open'], 'parallel-residue')

        self.confirmed = self.submit('member', self.member)
        self.review(self.confirmed)
        until(lambda: self.mine()[self.confirmed] == 'CONFIRMED', 'eligible-member')
        require(not self.seats_for(self.member), 'member-occupancy')
        self.confirmations.update((self.winner, self.confirmed))
        return {'ids': self.cases.copy(), 'scopeDenied': [7112, 8112], 'closed': 'SEAT_CONFLICT',
                'removed': 'SEAT_CONFLICT', 'parallel': [rows[key] for key in pair], 'member': 'CONFIRMED'}

    def after_restart(self, evidence):
        records = self.mine()
        expected = {case['id']: EXPECTED[label][-1][1] for label, case in evidence['cases'].items()}
        for key in self.cases.values():
            expected[key] = ('CONFIRMED' if key == self.confirmed else
                             'CANCELLED' if key == self.winner else 'SEAT_CONFLICT')
        require(records == expected, 'restart-state')
        require(not self.seats_for(self.member), 'restart-lost-occupancy')
        # 已确认后失去归属，撤销仍须成功。恢复身份后核对座位，避免把无权限误判成已释放。
        self.api('admin', self.membership, method='DELETE')
        self.cancel(self.confirmed)
        self.api('admin', self.membership, method='POST')
        require(self.seats_for(self.member) == self.seats['member'], 'restart-release')
        return {'preservedApplications': len(records), 'memberSeatCount': [0, len(self.seats['member'])],
                'cancelledAfterRemoval': True}

    def maintenance(self, query):
        """仅在显式选择 M3 合测时执行，所有工单操作都走真实 HTTP 入口。"""
        roles = self.create_roles({'reporter': ['maintenance:report', 'maintenance:accept'],
                                   'dispatch': ['maintenance:dispatch'], 'tech': ['maintenance:operate']})
        tickets = 'maintenance/tickets'
        trace = []

        def check_seats(expected):
            actual = self.seats_for(self.public)
            require(actual == expected, 'maintenance-seat-set')
            trace.append(len(actual))

        def start_ticket():
            ticket = self.api('reporter', tickets, {'roomId': self.public, 'title': '照明故障',
                              'description': '验收期间的测试工单', 'urgency': 'NORMAL'})
            path = tickets + '/' + str(ticket['id'])
            self.api('dispatch', path + '/assignment', {'technicianUserId': roles['tech']})
            require(self.api('tech', path + '/start', {})['status'] == 'IN_PROGRESS', 'ticket-start')
            return path

        def close_ticket(path):
            self.api('tech', path + '/completion', {})
            require(self.api('reporter', path + '/acceptance', {'accepted': True})['status'] == 'CLOSED', 'ticket-end')

        def sources():
            rows = query("SELECT source_id FROM seat_room_availability_blocks "
                         "WHERE source_type='M3_MAINTENANCE' AND blocked=1 ORDER BY id")
            return [int(value) for value in rows.splitlines()]

        def occupy(label):
            target = self.submit(label, self.public)
            self.review(target)
            until(lambda: self.mine()[target] == 'CONFIRMED', 'before-maintenance')
            self.confirmations.add(target)
            return target

        check_seats(self.seats['open'])
        first = occupy('release-classroom-first')
        one, two = start_ticket(), start_ticket()
        self.cancel(first)
        check_seats([])
        require(sources() == [int(path.rsplit('/', 1)[1]) for path in (one, two)], 'lost-repair-source')
        close_ticket(one)
        check_seats([])
        require(sources() == [int(two.rsplit('/', 1)[1])], 'wrong-repair-released')
        blocked = self.submit('during-repair', self.public)
        self.review(blocked)
        until(lambda: self.mine()[blocked] == 'SEAT_CONFLICT', 'during-maintenance')
        close_ticket(two)
        check_seats(self.seats['open'])
        second = occupy('release-maintenance-first')
        three = start_ticket()
        close_ticket(three)
        check_seats([])
        require(not sources(), 'repair-source-residue')
        self.cancel(second)
        check_seats(self.seats['open'])
        return {'tickets': [int(path.rsplit('/', 1)[1]) for path in (one, two, three)],
                'cases': [first, blocked, second], 'availableSeats': trace}

    def reconcile(self, query):
        approved = len(self.confirmations)
        refused = len(self.cases) - approved
        total = sum(map(len, EXPECTED.values())) + refused * len(EXPECTED['conflict']) + approved * len(EXPECTED['web'])
        inbox = f'support/users/{self.owner}/notifications?size=100'
        # 同一账号还会收到个人座位提醒和违约通知，只统计整室申请。
        def classroom_notices():
            return [row for row in self.api('apply', inbox) if row['title'] == '整教室预约进度']

        until(lambda: len(classroom_notices()) >= total, 'event-delivery', 60)
        notices = classroom_notices()
        require(len(notices) == total, 'notification-count')
        for key in self.cases.values():
            success = key in self.confirmations
            expected = EXPECTED['web' if success else 'conflict']
            self.verify_audit(key, expected)
            messages = [row['content'] for row in notices if row['content'].endswith('申请编号 ' + key)]
            require(len(messages) == len(expected) and ('座位已释放' if success else '教室不可用或时段冲突')
                    in messages[0], 'application-notice')

        # 隔离库只包含本轮数据，核对实际落库数量及全部残留。
        matches = query("""
            SELECT o.application_id, o.outcome, r.application_id IS NOT NULL
            FROM seat_classroom_occupancies o
            JOIN classroom_bookings b ON b.id=o.application_id AND b.room_id=o.room_id
                AND b.starts_at=o.starts_at AND b.ends_at=o.ends_at
            LEFT JOIN seat_classroom_releases r ON r.application_id=o.application_id AND r.room_id=o.room_id
                AND r.starts_at=o.starts_at AND r.ends_at=o.ends_at
        """)
        matched = check_receipts(matches, self.confirmations | {self.browser_ids['web']},
                                 (set(self.cases.values()) - self.confirmations) | {self.browser_ids['conflict']})
        values = query("""
            SELECT (SELECT COUNT(*) FROM classroom_bookings),
                   (SELECT COUNT(*) FROM classroom_events WHERE delivered_at IS NULL),
                   (SELECT COUNT(*) FROM support_audit_events WHERE module_code='M2'),
                   (SELECT COUNT(*) FROM support_publications WHERE module_code='M2' AND delivered=1),
                   (SELECT COUNT(*) FROM seat_classroom_occupancies WHERE outcome='CONFIRMED'),
                   (SELECT COUNT(*) FROM seat_classroom_occupancies WHERE outcome='CONFLICT'),
                   (SELECT COUNT(*) FROM seat_classroom_releases),
                   (SELECT COUNT(*) FROM seat_classroom_occupancies o WHERE outcome='CONFIRMED'
                    AND NOT EXISTS (SELECT 1 FROM seat_classroom_releases r WHERE r.application_id=o.application_id)),
                   (SELECT COUNT(*) FROM seat_reservations WHERE ends_at > NOW())
        """)
        columns = ['applications', 'pendingEvents', 'audits', 'publications', 'confirmed', 'conflicts',
                   'releases', 'activeOccupancies', 'activePersonal']
        counts = dict(zip(columns, map(int, values.split())))
        expected = [len(EXPECTED) + len(self.cases), 0, total, total, approved + 1, refused + 1, approved + 1, 0, 0]
        require(list(counts.values()) == expected, 'database-counts')
        return counts | {'notifications': len(notices), 'verifiedReceipts': matched}
