import test from 'node:test'
import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import { ref, computed } from 'vue'

const page = await readFile(new URL('../src/views/ApplicationStatusView.vue', import.meta.url), 'utf8')
const script = page.match(/<script setup>([\s\S]*?)<\/script>/)[1]
  .replace(/^import[\s\S]*?from ['"][^'"]+['"]\s*\r?\n/gm, '')

function setup() {
  let mounted, unmount, socketOptions, status = 'PENDING_REVIEW', stopped = 0, connected = ''
  let pendingStatus = null
  const dependencies = {
    ref, computed, onMounted: fn => { mounted = fn }, onBeforeUnmount: fn => { unmount = fn },
    useRouter: () => ({ replace: () => {} }),
    useMerchantUserStore: () => ({ token: 'applicant-token', clearLogin: () => {} }),
    getApplication: () => pendingStatus || Promise.resolve({ data: { status } }),
    getActivationNotice: async () => ({ data: { title: '审核通过' } }),
    activateMerchant: async () => {}, logout: async () => {},
    createNotificationSocket: options => {
      socketOptions = options
      return { connect: token => { connected = token }, stop: () => { stopped++ } }
    },
    window: { WebSocket: class {}, location: { protocol: 'http:', host: 'localhost' },
      setTimeout: () => 1, clearTimeout: () => {} },
  }
  const api = new Function(...Object.keys(dependencies), `${script}
    return { application, activationNotice, errorMessage, handleLogout, handleActivate }`)(...Object.values(dependencies))
  return { api, mount: () => mounted(), unmount: () => unmount?.(),
    notify: () => socketOptions?.onUpdate(), approve: () => { status = 'ACTIVE' },
    defer: promise => { pendingStatus = promise },
    state: () => ({ connected, stopped }) }
}
const flush = () => new Promise(resolve => setImmediate(resolve))

test('申请人进入页面建立通知连接，审批后自动展示启用通知', async () => {
  const x = setup(); await x.mount(); await flush()
  assert.equal(x.state().connected, 'applicant-token')
  assert.equal(x.api.application.value.status, 'PENDING_REVIEW')
  x.approve(); x.notify(); await flush()
  assert.equal(x.api.application.value.status, 'ACTIVE')
  assert.equal(x.api.activationNotice.value.title, '审核通过')
})

test('离开页面关闭连接，晚返回的审核查询不更新页面', async () => {
  const x = setup(); await x.mount(); await flush()
  let finish
  x.defer(new Promise(resolve => { finish = resolve }))
  x.notify(); x.unmount()
  finish({ data: { status: 'ACTIVE' } }); await flush()
  assert.equal(x.state().stopped, 1)
  assert.equal(x.api.application.value.status, 'PENDING_REVIEW')
  assert.equal(x.api.activationNotice.value, null)
})

test('旧审核查询晚返回不会覆盖已收到的新审核结果', async () => {
  const x = setup(); await x.mount(); await flush()
  let finish
  x.defer(new Promise(resolve => { finish = resolve }))
  x.notify(); x.defer(null); x.approve(); x.notify(); await flush()
  finish({ data: { status: 'PENDING_REVIEW' } }); await flush()
  assert.equal(x.api.application.value.status, 'ACTIVE')
  assert.equal(x.api.activationNotice.value.title, '审核通过')
})
