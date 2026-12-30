// 旧 DEV 默认走本机网关。--monolith 只允许独立回环服务，账号从 stdin 传入。
const { randomUUID } = require('node:crypto')
const { readFileSync } = require('node:fs')
const { setTimeout: sleep } = require('node:timers/promises')

let origin = 'http://127.0.0.1'
const apps = '/classroom/applications'
const run = randomUUID()
const report = { run, checks: [], cases: {}, cleanup: [] }
const sessions = {}
const roles = ['apply', 'first', 'final']
const pending = new Set()
let roomId = 2
let floorId = 1
let buildingId = 1
let campusId = 1
let visibleRooms
let stage = 'setup'
let seatEnd = 0

class CheckError extends Error {}
function check(value, label) {
  if (!value) throw new CheckError(label)
}

function localTarget(target) {
  const match = /^http:\/\/127\.0\.0\.1:([1-9]\d{3,4})$/.exec(target.origin)
  check(match && Number(match[1]) >= 1024 && Number(match[1]) <= 65535, 'local-origin')
  const ids = [target.campusId, target.buildingId, target.floorId, target.roomId]
  check(Array.isArray(target.visibleRooms) && target.visibleRooms.includes(target.roomId) &&
    ids.concat(target.visibleRooms).every(id => Number.isSafeInteger(id) && id > 0), 'local-rooms')
  return target
}

function stamp(ms) {
  return new Date(ms + 8 * 3600000).toISOString().slice(0, 19)
}

function slot(ms, seconds) {
  return { startsAt: stamp(ms), endsAt: stamp(ms + seconds * 1000) }
}

function sameSeats(actual, expected) {
  const normalized = ids => [...ids].sort((a, b) => a - b).join(',')
  check(actual.length === expected.length && normalized(actual) === normalized(expected), 'seat-set')
}

async function api(role, path, body, expected = 200) {
  const headers = { 'Content-Type': 'application/json' }
  if (role) headers.Authorization = 'Bearer ' + sessions[role].accessToken
  const response = await fetch(origin + '/api' + path, {
    method: body ? 'POST' : 'GET', headers, redirect: 'error',
    body: body ? JSON.stringify(body) : undefined, signal: AbortSignal.timeout(6000),
  })
  const data = await response.json()
  check(response.status === (expected === 1231 ? 403 : 200) && data.code === expected,
    'response-http-' + response.status + '-code-' + Number(data.code))
  return data.data
}

async function until(label, fn, seconds = 35) {
  const end = Date.now() + seconds * 1000
  do {
    const result = await fn()
    if (result) return result
    await sleep(1000)
  } while (Date.now() < end)
  throw new CheckError(label + '-timeout')
}

async function lookup(role, queue, match) {
  for (let page = 1; page <= 50; page++) {
    const rows = await api(role, apps + '/' + queue + '?size=100&page=' + page)
    const row = rows.find(match)
    if (row || rows.length < 100) return row
  }
  throw new CheckError('pagination-limit')
}

function mine(id) {
  return lookup('apply', 'mine', row => row.id === id)
}

async function waitStatus(id, status, seconds) {
  await until(status, async () => (await mine(id))?.status === status, seconds)
}

async function seats(window) {
  const query = new URLSearchParams({ campusId, roomId, ...window, size: 100 })
  const data = await api('apply', '/seat/search?' + query)
  check(data.nextAfterId == null && data.seats.every(s => s.roomId === roomId), 'seat-scope')
  return data.seats.map(s => s.id)
}

function track(label, window, booking) {
  check(/^[a-f0-9-]{36}$/.test(booking.id) && booking.purpose === run + '-' + label &&
    booking.applicantId === sessions.apply.user.id, 'ownership')
  report.cases[label] = { id: booking.id, ...window }
  check(booking.roomId === roomId && booking.startsAt === window.startsAt &&
    booking.endsAt === window.endsAt && booking.status === 'FIRST_REVIEW', 'submission')
  return booking.id
}

async function submit(label, window) {
  pending.add(label)
  const booking = await api('apply', apps, { floorId, roomId, ...window, purpose: run + '-' + label })
  return track(label, window, booking)
}

async function review(id, role, decision, expected) {
  const path = apps + '/' + id + '/' + role + '-review'
  const result = await api(role, path, { decision, comment: run })
  check(result === expected, 'review-state')
}

async function cancel(id, expected) {
  check(await api('apply', apps + '/' + id + '/cancel', {}) === expected, 'cancel-state')
}

async function permissions() {
  const users = roles.map(role => sessions[role].user.id)
  check(new Set(users).size === 3 && users.every(Number.isSafeInteger), 'separate-identities')
  for (const role of roles) {
    for (const [idx, queue] of ['mine', 'first-review', 'final-review'].entries()) {
      await api(role, apps + '/' + queue + '?size=1', undefined, roles[idx] === role ? 200 : 1231)
    }
    await api(role, '/support/audit-events?moduleCode=M2&size=1', undefined, 1231)
  }
}

async function login(browser, accounts) {
  const pages = {}
  for (const role of roles) {
    const page = await browser.newPage({ locale: 'zh-CN', timezoneId: 'Asia/Shanghai' })
    page.setDefaultTimeout(9000)
    await page.route('**/*', route => new URL(route.request().url()).origin === origin
      ? route.continue() : route.abort())
    await page.goto(origin)
    const { username, password } = accounts[role]
    await page.getByLabel('账号', { exact: true }).fill(username)
    await page.getByLabel('密码', { exact: true }).fill(password)
    const [response] = await Promise.all([
      page.waitForResponse(res => res.url() === origin + '/api/identity/login'),
      page.getByRole('button', { name: '登录', exact: true }).click(),
    ])
    const result = await response.json()
    check(result.code === 200 && result.data.user.username === username, 'login')
    sessions[role] = result.data
    await page.getByRole('navigation').waitFor()
    pages[role] = page
  }
  return pages
}

async function browserFlow(pages, baseline) {
  const page = pages.apply
  const button = (root, name) => root.getByRole('button', { name, exact: true })
  const date = stamp(Date.now() + 86400000).slice(0, 10)
  // 明天短时段，每次改变起点，避免持续占用固定时段。
  const start = Date.parse(date + 'T09:00:00+08:00') + Math.floor(Math.random() * 450) * 60000
  const window = slot(start, 120)
  const adjacent = slot(start + 120000, 120)
  sameSeats(await seats(window), baseline)
  sameSeats(await seats(adjacent), baseline)
  for (const [i, value] of [campusId, buildingId, floorId, roomId].entries()) {
    await page.getByRole('combobox').nth(i).selectOption(String(value))
  }
  if (visibleRooms) {
    const ids = await page.getByRole('combobox').nth(3).locator('option:not([disabled])')
      .evaluateAll(options => options.map(option => Number(option.value)))
    check(ids.length === visibleRooms.length && visibleRooms.every(id => ids.includes(id)), 'room-eligibility')
    report.visibleRooms = ids
  }
  await page.locator('textarea').fill(run + '-web')
  await page.getByLabel('开始时间').fill(window.startsAt.slice(11, 16))
  await page.getByLabel('结束时间').fill(window.endsAt.slice(11, 16))
  pending.add('web')
  const [response] = await Promise.all([
    page.waitForResponse(res => res.url() === origin + '/api' + apps && res.request().method() === 'POST'),
    button(page, '提交申请').click(),
  ])
  const id = track('web', window, (await response.json()).data)
  async function record(target, status) {
    await button(target, '刷新').click()
    for (let i = 0; i < 100; i++) {
      await target.locator('.list[aria-busy="false"]').waitFor()
      const row = target.locator('.record').filter({ hasText: id })
      if (await row.count()) {
        await row.getByText(status, { exact: true }).waitFor()
        return row
      }
      await button(target, '下一页').click()
    }
    throw new CheckError('ui-record')
  }
  for (const role of ['first', 'final']) {
    const reviewer = pages[role]
    const row = await record(reviewer, role === 'first' ? '待初审' : '待终审')
    await button(row, '处理审批').click()
    await reviewer.getByLabel('审批意见').fill(run)
    await button(reviewer, '确认通过').click()
    await reviewer.getByText(role === 'first' ? '审批已提交，待终审' : '审批已提交，待座位确认', { exact: true }).waitFor()
  }
  await waitStatus(id, 'CONFIRMED')
  const row = await record(page, '预约成功')
  sameSeats(await seats(window), [])
  sameSeats(await seats(adjacent), baseline)
  await api('apply', '/seat/reservations', { campusId, seatId: baseline[0], ...window }, 7113)
  await button(row, '撤销申请').click()
  await button(page, '确认撤销').click()
  await waitStatus(id, 'CANCELLED')
  await row.getByText('已撤销', { exact: true }).waitFor({ timeout: 15000 })
  sameSeats(await seats(window), baseline)
  report.availability = [baseline.length, 0, baseline.length]
  report.adjacent = baseline.length
  report.conflictCode = 7113
  report.checks.push('IT-01', 'IT-02', 'IT-03', 'IT-10')
}

async function pendingFlows(baseline) {
  const window = slot(Date.now() + 3600000, 60)
  sameSeats(await seats(window), baseline)
  for (const role of ['first', 'final']) {
    const id = await submit('reject-' + role, window)
    if (role === 'first') {
      const body = { decision: 'APPROVE', comment: run }
      await api('apply', apps + '/' + id + '/first-review', body, 1231)
      await api('first', apps + '/' + id + '/cancel', {}, 1231)
      await api('final', apps + '/' + id + '/final-review', body, 8113)
      await waitStatus(id, 'FIRST_REVIEW')
      report.checks.push('IT-07')
    } else await review(id, 'first', 'APPROVE', 'FINAL_REVIEW')
    await review(id, role, 'REJECT', 'REJECTED')
    await waitStatus(id, 'REJECTED')
    await api('apply', apps + '/' + id + '/cancel', {}, 8115)
    const cancelled = await submit('cancel-' + role, window)
    if (role === 'final') await review(cancelled, 'first', 'APPROVE', 'FINAL_REVIEW')
    await cancel(cancelled, 'CANCELLED')
    await cancel(cancelled, 'CANCELLED')
    await waitStatus(cancelled, 'CANCELLED')
    for (const key of [id, cancelled]) {
      check(!await lookup(role, role + '-review', row => row.id === key), 'queue-stale')
    }
  }
  sameSeats(await seats(window), baseline)
  report.checks.push('IT-04', 'IT-06')
}

async function timedFlows(baseline) {
  const now = Date.now()
  const expiry = slot(now + 20000, 180)
  sameSeats(await seats(expiry), baseline)
  const first = await submit('expire-first', expiry)
  const final = await submit('expire-final', expiry)
  await review(final, 'first', 'APPROVE', 'FINAL_REVIEW')
  await waitStatus(first, 'FIRST_REVIEW')
  await waitStatus(final, 'FINAL_REVIEW')
  // M1 暂无取消接口。只在近未来申请 10 秒，独立于两笔超时用例。
  const start = now + 30000
  const short = slot(start, 10)
  sameSeats(await seats(short), baseline)
  seatEnd = start + 10000
  const seat = await api('apply', '/seat/reservations', { campusId, seatId: baseline[0], ...short })
  check(seat.seatId === baseline[0] && seat.startsAt === short.startsAt && seat.endsAt === short.endsAt, 'personal')
  const conflict = await submit('conflict', short)
  await review(conflict, 'first', 'APPROVE', 'FINAL_REVIEW')
  await review(conflict, 'final', 'APPROVE', 'AWAITING_SEAT_CONFIRMATION')
  await waitStatus(conflict, 'SEAT_CONFLICT', 18)
  sameSeats(await seats(short), baseline.slice(1))
  const history = await api('apply', '/seat/reservations/mine?size=100')
  check(history.some(row => row.id === seat.id && row.seatId === seat.seatId), 'lost-reservation')
  report.checks.push('IT-09')
  for (const [id, role] of [[first, 'first'], [final, 'final']]) {
    await waitStatus(id, 'EXPIRED', 100)
    check(!await lookup(role, role + '-review', row => row.id === id), 'expired-queue')
    await api(role, apps + '/' + id + '/' + role + '-review', { decision: 'APPROVE', comment: run }, 8113)
  }
  await sleep(Math.max(0, seatEnd - Date.now()))
  sameSeats(await seats(slot(Date.now() + 10000, 30)), baseline)
  report.checks.push('IT-05')
}

const paths = {
  web: ['提交', '初审已通过', '终审已通过', '预约已确认', '已收到撤销', '座位已释放'],
  'reject-first': ['提交', '初审已驳回'],
  'reject-final': ['提交', '初审已通过', '终审已驳回'],
  'cancel-first': ['提交', '申请已撤销'],
  'cancel-final': ['提交', '初审已通过', '申请已撤销'],
  'expire-first': ['提交', '审批超时'],
  'expire-final': ['提交', '初审已通过', '审批超时'],
  conflict: ['提交', '初审已通过', '终审已通过', '冲突'],
}

function noticesReady(rows, cases, owner) {
  for (const [label, expected] of Object.entries(paths)) {
    const id = cases[label].id
    const matched = rows.filter(row => row.content.endsWith('申请编号 ' + id)).reverse()
    check(matched.length <= expected.length, 'duplicate-notice')
    for (const [i, row] of matched.entries()) {
      check(row.recipientUserId === owner && row.content.includes(expected[i]) &&
        row.channel === 'IN_APP' && !row.content.includes(run), 'notice-mismatch-' + label)
    }
    if (matched.length !== expected.length) return false
  }
  return true
}

async function cleanup() {
  for (const label of pending) {
    try {
      const purpose = run + '-' + label
      const row = await lookup('apply', 'mine', item => item.purpose === purpose)
      if (!row) {
        check(!report.cases[label], 'missing-booking')
        continue
      }
      check(row.applicantId === sessions.apply.user.id && row.roomId === roomId, 'cleanup-owner')
      if (['FIRST_REVIEW', 'FINAL_REVIEW', 'CONFIRMED', 'AWAITING_SEAT_CONFIRMATION'].includes(row.status)) {
        if (row.startsAt <= stamp(Date.now())) await waitStatus(row.id, 'EXPIRED', 80)
        else await api('apply', apps + '/' + row.id + '/cancel', {})
      }
      await until('cleanup', async () => ['EXPIRED', 'REJECTED', 'SEAT_CONFLICT', 'CANCELLED']
        .includes((await mine(row.id))?.status), 35)
    } catch {
      report.cleanup.push(label)
    }
  }
  if (seatEnd) await sleep(Math.max(0, seatEnd - Date.now()))
  for (const role of Object.keys(sessions)) {
    try { await api(role, '/identity/logout', {}) }
    catch { report.cleanup.push('logout-' + role) }
  }
}

async function main() {
  let browser
  try {
    const input = JSON.parse(readFileSync(0, 'utf8'))
    let accounts
    if (process.argv[2] === '--monolith') {
      ({ origin, campusId, buildingId, floorId, roomId, visibleRooms } = localTarget(input.target))
      accounts = input.accounts
    } else {
      check(process.argv.length === 2, 'unknown-mode')
      accounts = Object.fromEntries(roles.map(role => {
        const username = 'm2_dev_' + role
        return [role, { username, password: input[username] }]
      }))
    }
    check(roles.every(role => accounts[role]?.username && accounts[role]?.password), 'test-accounts')
    stage = 'login'
    browser = await require('@playwright/test').chromium.launch({ executablePath: process.env.PLAYWRIGHT_CHROMIUM_EXECUTABLE })
    const pages = await login(browser, accounts)
    stage = 'permissions'
    await permissions()
    const catalog = await api('apply', '/resources/rooms/' + roomId + '/seats')
    const baseline = catalog.filter(s => s.status === 'ACTIVE').map(s => s.id)
    check(baseline.length >= 2 && baseline.length <= 100, 'test-room')
    stage = 'browser'
    await browserFlow(pages, baseline)
    await browser.close()
    browser = null
    stage = 'decisions'
    await pendingFlows(baseline)
    stage = 'expiry-conflict'
    await timedFlows(baseline)
    stage = 'notifications'
    const owner = sessions.apply.user.id
    await until('notifications', async () => noticesReady(
      await api('apply', '/support/users/' + owner + '/notifications?size=100'), report.cases, owner), 50)
    report.notifications = Object.values(paths).reduce((sum, path) => sum + path.length, 0)
  } catch (error) {
    report.failure = [stage, error instanceof CheckError ? error.message : error.name,
      error.stack?.match(/integration\.cjs:\d+/)?.[0]]
  } finally {
    await cleanup()
    if (browser) await browser.close()
    console.log(JSON.stringify(report))
    if (report.failure || report.cleanup.length) process.exitCode = 1
  }
}
if (require.main === module) main()
module.exports = { stamp, slot, sameSeats, noticesReady, paths, run, localTarget }
