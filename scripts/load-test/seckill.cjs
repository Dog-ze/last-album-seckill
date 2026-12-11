const assert = require('node:assert/strict')
const { randomUUID } = require('node:crypto')
const { mkdir, writeFile } = require('node:fs/promises')
const { dirname, resolve } = require('node:path')
const { setTimeout: sleep } = require('node:timers/promises')

const reportDirectory = resolve(__dirname, '../../LAST/target/load-test')
const requestTimeoutMs = 20_000
const orderTimeoutMs = 30_000

function configuration(args, env) {
  assert(args.length <= 2, '用法：node scripts/load-test/seckill.cjs [人数] [库存]')
  const users = Number(args[0] ?? 100)
  const stock = Number(args[1] ?? 50)
  assert(Number.isInteger(users) && users >= 1 && users <= 500, '人数须为 1 至 500 的整数')
  assert(Number.isInteger(stock) && stock >= 1 && stock <= users, '库存须为 1 至人数的整数')

  const base = new URL(env.LAST_LOAD_BASE_URL || 'http://127.0.0.1:18080')
  assert(['http:', 'https:'].includes(base.protocol), '测试后端须使用 HTTP 或 HTTPS')
  assert(['127.0.0.1', 'localhost', '[::1]'].includes(base.hostname), '测试后端须在本机运行')
  assert(!base.username && !base.password && base.pathname === '/' && !base.search && !base.hash,
    'LAST_LOAD_BASE_URL 请填写后端地址，例如 http://127.0.0.1:18080')
  assert(env.LAST_LOAD_ADMIN_PASSWORD, '请设置测试管理员的 LAST_LOAD_ADMIN_PASSWORD')
  return { users, stock, base: base.origin, adminPassword: env.LAST_LOAD_ADMIN_PASSWORD }
}

async function request(base, method, path, { token, body } = {}) {
  const headers = { Accept: 'application/json' }
  if (token) headers.Authorization = `Bearer ${token}`
  if (body !== undefined) headers['Content-Type'] = 'application/json'
  const response = await fetch(`${base}/api${path}`, {
    method, headers, body: body === undefined ? undefined : JSON.stringify(body),
    redirect: 'error', signal: AbortSignal.timeout(requestTimeoutMs),
  })
  const payload = await response.json().catch(() => null)
  return { status: response.status, retryAfter: response.headers.get('retry-after'), payload }
}

function success(response, operation) {
  assert(response.status >= 200 && response.status < 300 && response.payload?.code === 200,
    `${operation}失败，HTTP ${response.status}：${response.payload?.message ?? '响应格式错误'}`)
  return response.payload.data
}

async function authRequest(base, path, body) {
  for (let attempt = 0; attempt < 3; attempt++) {
    const response = await request(base, 'POST', path, { body })
    if (response.status !== 429 || attempt === 2) return success(response, path)
    const seconds = Number(response.retryAfter) || 60
    console.log(`准备测试账号触发登录限流，等待 ${seconds} 秒后继续。抢购计时尚未开始。`)
    await sleep(seconds * 1000 + 250)
  }
}

async function login(base, username, password, role, sessions) {
  const session = await authRequest(base, '/auth/login', { username, password })
  assert(session?.token, `${username} 登录后未返回会话`)
  sessions.push(session.token)
  assert.equal(session.role, role, `${username} 的角色不符合测试要求`)
  return session
}

async function createActivity(base, admin, merchant, prefix, stock) {
  const post = async (path, token, body) => success(
    await request(base, 'POST', path, { token, body }), path,
  )
  const album = await post('/merchant/albums', merchant.token, {
    name: `${prefix} 专辑`, artistName: 'LAST 测试艺人', description: '秒杀压测数据',
    tracks: [{ trackNo: 1, title: '测试曲目', duration: '03:10' }],
  })
  await post(`/merchant/albums/${album.id}/submit-review`, merchant.token)
  await post(`/admin/albums/${album.id}/approve`, admin.token)

  const activity = await post('/merchant/activities', merchant.token, {
    albumId: album.id, name: `${prefix} 活动`, price: 1,
    totalStock: stock, purchaseLimit: 1, paymentTimeoutMinutes: 15,
  })
  await post(`/merchant/activities/${activity.id}/submit-review`, merchant.token)
  const reviewed = await post(`/admin/activities/${activity.id}/approve`, admin.token)

  // 按服务端返回的本地时间计算开售时间，避免写死时区。
  const reviewedTime = Date.parse(`${reviewed.reviewedAt}Z`)
  assert(Number.isFinite(reviewedTime), '审核响应未返回服务端审核时间')
  const saleStartTime = new Date(reviewedTime + 5_000).toISOString().slice(0, 19)
  const saleEndTime = new Date(reviewedTime + 60 * 60_000).toISOString().slice(0, 19)
  await post(`/merchant/activities/${activity.id}/publish`, merchant.token, { saleStartTime, saleEndTime })
  return activity.id
}

async function activityStatus(base, activityId, fan) {
  const path = `/activities/${activityId}/status`
  return success(await request(base, 'GET', path, { token: fan.token }), '查询活动库存')
}

async function waitForSale(base, activityId, stock, fan) {
  const deadline = performance.now() + 15_000
  while (performance.now() < deadline) {
    const current = await activityStatus(base, activityId, fan)
    if (current.saleStatus === 'ON_SALE') {
      assert.equal(current.remainingStock, stock, '开售时库存和测试设置不一致')
      return
    }
    assert.equal(current.saleStatus, 'NOT_STARTED', '测试活动状态异常')
    await sleep(200)
  }
  throw new Error('等待活动开售超时')
}

function summarize(values) {
  if (values.length === 0) return null
  const sorted = values.map(Math.round).sort((a, b) => a - b)
  const percentile = (fraction) => sorted[Math.ceil(sorted.length * fraction) - 1]
  return { p50Ms: percentile(0.5), p95Ms: percentile(0.95), p99Ms: percentile(0.99), maxMs: sorted.at(-1) }
}

async function submitPurchase(base, activityId, fan) {
  const startedAt = performance.now()
  let outcome
  let requestId
  try {
    const response = await request(base, 'POST', `/activities/${activityId}/seckill`, { token: fan.token })
    const result = response.payload?.data
    if (response.status === 200 && response.payload?.code === 200 && result?.result) {
      outcome = result.result
      requestId = result.requestId
    } else {
      outcome = `HTTP_${response.status}`
    }
  } catch (error) {
    outcome = error.name === 'TimeoutError' ? 'REQUEST_TIMEOUT' : 'NETWORK_ERROR'
  }
  return { fan, outcome, requestId, startedAt, latencyMs: performance.now() - startedAt }
}

async function waitForOrders(base, accepted) {
  const deadline = performance.now() + orderTimeoutMs
  const pending = new Map(accepted.map(row => [row.requestId, row]))
  const created = []
  while (pending.size > 0 && performance.now() < deadline) {
    await Promise.all([...pending.values()].map(async row => {
      const path = `/seckill/results/${row.requestId}`
      const result = success(await request(base, 'GET', path, { token: row.fan.token }), '查询异步建单')
      if (result.status === 'SUCCESS') {
        assert(Number.isSafeInteger(result.orderId) && result.orderId > 0, '建单成功响应缺少订单编号')
        created.push({ userId: row.fan.id, orderId: result.orderId, latencyMs: performance.now() - row.startedAt })
        pending.delete(row.requestId)
      } else {
        assert.equal(result.status, 'PROCESSING', `请求 ${row.requestId} 建单失败`)
      }
    }))
    if (pending.size > 0) await sleep(350)
  }
  assert.equal(pending.size, 0, `有 ${pending.size} 个请求在 ${orderTimeoutMs / 1000} 秒内未建单`)
  return created
}

async function activityOrders(base, activityId, admin, expectedCount) {
  const items = []
  for (let page = 0; items.length < expectedCount; page++) {
    const path = `/admin/orders?activityId=${activityId}&size=100&page=${page}`
    const result = success(await request(base, 'GET', path, { token: admin.token }), '管理端查询活动订单')
    assert.equal(result.total, expectedCount, '管理端订单总数和库存不一致')
    assert(result.items.length > 0, '管理端返回了空白订单页')
    items.push(...result.items)
  }
  return items
}

async function run(config, report, sessions) {
  const { base, users, stock } = config
  const prefix = report.runId
  const password = `Lt!${randomUUID()}`
  const admin = await login(base, 'admin', config.adminPassword, 'ADMIN', sessions)
  const merchantUsername = `${prefix}_merchant`
  const application = await authRequest(base, '/merchant-onboarding/apply', {
    username: merchantUsername, password, merchantName: `${prefix} 商家`,
    contactName: '测试联系人', contactPhone: '10000000000', description: '秒杀压测数据',
  })
  success(await request(base, 'POST', `/admin/merchant-applications/${application.id}/approve`, { token: admin.token }), '审核测试商家')
  const applicant = await login(base, merchantUsername, password, 'MERCHANT_APPLICANT', sessions)
  success(await request(base, 'POST', '/merchant-applications/activate', { token: applicant.token }), '激活测试商家')
  const merchant = await login(base, merchantUsername, password, 'MERCHANT', sessions)

  const fans = []
  for (let index = 1; index <= users; index++) {
    const username = `${prefix}_fan_${index}`
    await authRequest(base, '/auth/register', { username, password })
    fans.push(await login(base, username, password, 'FAN', sessions))
    if (index % 10 === 0 || index === users) console.log(`已准备 ${index}/${users} 个粉丝账号。`)
  }

  report.activityId = await createActivity(base, admin, merchant, prefix, stock)
  await waitForSale(base, report.activityId, stock, fans[0])
  console.log(`活动 ${report.activityId} 已开售，开始 ${users} 人抢 ${stock} 张。`)
  const begin = performance.now()
  const submitted = await Promise.all(fans.map(fan => submitPurchase(base, report.activityId, fan)))
  report.submit = { totalMs: Math.round(performance.now() - begin), ...summarize(submitted.map(row => row.latencyMs)), outcomes: {} }
  for (const row of submitted) {
    report.submit.outcomes[row.outcome] = (report.submit.outcomes[row.outcome] ?? 0) + 1
  }
  const accepted = submitted.filter(row => row.outcome === 'SUCCESS')
  assert.equal(accepted.length, stock, '受理数不等于测试库存')
  assert.equal(report.submit.outcomes.SOLD_OUT ?? 0, users - stock, '售罄响应数不符合预期')
  assert(accepted.every(row => row.requestId) && new Set(accepted.map(row => row.requestId)).size === stock,
    '请求编号缺失或重复')

  const created = await waitForOrders(base, accepted)
  report.orderObserved = summarize(created.map(row => row.latencyMs))
  const orders = await activityOrders(base, report.activityId, admin, stock)
  const status = await activityStatus(base, report.activityId, fans[0])
  report.checks = {
    orders: orders.length,
    duplicateUsers: orders.length - new Set(orders.map(order => order.userId)).size,
    remainingStock: status.remainingStock,
  }
  assert.equal(report.checks.duplicateUsers, 0, '存在同一粉丝重复下单')
  assert.equal(report.checks.remainingStock, 0, '售罄后的剩余库存不是 0')
  const expectedOrders = new Map(created.map(row => [row.orderId, row.userId]))
  assert.equal(expectedOrders.size, stock, '不同请求返回了重复的订单编号')
  assert(orders.every(order => expectedOrders.get(order.id) === order.userId && order.status === 'PENDING_PAYMENT'),
    '管理端待付款订单和抢购结果不一致')
}

async function main() {
  if (process.argv[2] === '--help') {
    console.log('用法：node scripts/load-test/seckill.cjs [人数，默认 100] [库存，默认 50]')
    console.log('环境变量：LAST_LOAD_ADMIN_PASSWORD、LAST_LOAD_BASE_URL（默认 http://127.0.0.1:18080）')
    return
  }

  const config = configuration(process.argv.slice(2), process.env)
  const report = {
    runId: `lt_${randomUUID().replaceAll('-', '').slice(0, 12)}`,
    users: config.users, stock: config.stock, startedAt: new Date().toISOString(), passed: false,
  }
  const reportPath = resolve(reportDirectory, `${report.runId}.json`)
  const sessions = []
  try {
    await run(config, report, sessions)
    report.passed = true
    console.log(`通过：${report.checks.orders} 笔订单，剩余库存 ${report.checks.remainingStock}，重复下单 ${report.checks.duplicateUsers}。`)
  } catch (error) {
    report.error = error.message
    console.error(`压测失败：${report.error}`)
    process.exitCode = 1
  } finally {
    await mkdir(dirname(reportPath), { recursive: true })
    await writeFile(reportPath, `${JSON.stringify(report, null, 2)}\n`)
    console.log(`报告：${reportPath}`)
    await Promise.allSettled(sessions.map(token => request(config.base, 'POST', '/auth/logout', { token })))
  }
}

main().catch(error => {
  console.error(error.message)
  process.exitCode = 1
})
