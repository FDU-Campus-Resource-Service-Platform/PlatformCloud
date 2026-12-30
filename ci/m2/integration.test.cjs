const { test } = require('node:test')
const assert = require('node:assert/strict')
const { slot, sameSeats, noticesReady, paths, run, localTarget } = require('./integration.cjs')

test('单体模式仅接受独立回环端口和本轮实际创建的正整数目录编号', () => {
  const input = { origin: 'http://127.0.0.1:18374', campusId: 5, buildingId: 6, floorId: 9,
    roomId: 24, visibleRooms: [15, 24] }
  assert.equal(localTarget(input).roomId, 24)
  for (const origin of ['https://example.org', 'http://127.0.0.1', 'http://127.0.0.1:1000',
    'http://127.0.0.1:65536', 'http://127.0.0.1:8080@host', input.origin + '/api']) {
    assert.throws(() => localTarget({ ...input, origin }))
  }
  for (const change of [{ roomId: '24' }, { visibleRooms: [17] }, { buildingId: 0 }, { floorId: -1 }]) {
    assert.throws(() => localTarget({ ...input, ...change }))
  }
})

test('上海时间跨日，保留秒级边界', () => {
  assert.deepEqual(slot(Date.parse('2026-12-31T15:59:58.999Z'), 10),
    { startsAt: '2026-12-31T23:59:58', endsAt: '2027-01-01T00:00:08' })
})

test('座位数量相同但座位不一致、丢座和空集误判均失败', () => {
  sameSeats([2, 1], [1, 2])
  assert.throws(() => sameSeats([1, 3], [1, 2]))
  assert.throws(() => sameSeats([], [1, 2]))
  assert.throws(() => sameSeats([1], []))
})

test('按本轮申请关联通知，漏发继续等待，重复、乱序、泄露信息和错收均失败', () => {
  const cases = {}
  const rows = []
  for (const [label, texts] of Object.entries(paths)) {
    cases[label] = { id: label }
    texts.forEach(text => rows.unshift({ recipientUserId: 42, channel: 'IN_APP', content: text + ' 申请编号 ' + label }))
  }
  assert.ok(noticesReady(rows, cases, 42))
  assert.equal(noticesReady(rows.slice(1), cases, 42), false)
  assert.throws(() => noticesReady([...rows, rows[0]], cases, 42))
  assert.throws(() => noticesReady(rows.slice().reverse(), cases, 42))
  assert.throws(() => noticesReady(rows, cases, 43))
  assert.throws(() => noticesReady([{ ...rows[0], content: run + rows[0].content }, ...rows.slice(1)], cases, 42))
})
