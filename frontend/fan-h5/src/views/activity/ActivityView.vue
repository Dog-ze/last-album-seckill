<script setup>
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  getActivityStatus,
  getActivityDetail,
  getSeckillResult,
  seckill,
} from '../../api/activity'
import { getMyWaitlist, joinWaitlist } from '../../api/waitlist'
import { getActivityAction } from '../../utils/activity-action'
import { findLatestActivityWaitlist } from '../../utils/activity-waitlist'
import {
  buildSeckillFeedback,
  buildSeckillResultFeedback,
} from '../../utils/seckill'

const activity = ref(null)
const route = useRoute()
const router = useRouter()
const activityStatus = ref(null)
const loading = ref(true)
const errorMessage = ref('')
const now = ref(Date.now())
const submittingSeckill = ref(false)
const joiningWaitlist = ref(false)
const waitlistEntry = ref(null)
const waitlistLoading = ref(false)
const waitlistError = ref('')
const waitlistJoined = computed(() => waitlistEntry.value?.status === 'WAITING')
const seckillState = ref('IDLE')
const seckillMessage = ref('')
const seckillRequestId = ref('')
const seckillOrderId = ref(null)
const resultQueryPending = ref(false)
const canRetryResult = ref(false)

let clockTimer = null
let stockTimer = null
let resultPollTimer = null
let pageDisposed = false
let resultPollVersion = 0
let waitlistLoadVersion = 0
let resultQueryFailures = 0
const MAX_RESULT_QUERY_RETRIES = 3

const statusText = computed(() => ({
  NOT_STARTED: '即将开售',
  ON_SALE: '活动进行中',
  SOLD_OUT: '已售罄',
  STOCK_UNAVAILABLE: '库存暂不可用',
  ENDED: '活动已结束',
}[activityStatus.value?.saleStatus] || '加载中'))

const activityAction = computed(() => getActivityAction({
  saleStatus: activityStatus.value?.saleStatus,
  submittingSeckill: submittingSeckill.value,
  joiningWaitlist: joiningWaitlist.value,
  waitlistJoined: waitlistJoined.value,
  waitlistStatus: waitlistEntry.value?.status || null,
  waitlistLoading: waitlistLoading.value,
  waitlistError: waitlistError.value,
  seckillState: seckillState.value,
}))

const canSeckill = computed(() => activityAction.value.type === 'SECKILL')
const canJoinWaitlist = computed(() => activityAction.value.type === 'WAITLIST')
const canTakeAction = computed(() => activityAction.value.enabled)
const buttonText = computed(() => activityAction.value.text)

const waitlistMessage = computed(() => ({
  WAITING: '已加入候补，请在“我的候补”查看进度。',
  OFFERED: '你已获得购买资格，请前往“我的订单”查看付款截止时间。',
  FULFILLED: '候补订单已付款，可前往“我的订单”查看。',
}[waitlistEntry.value?.status] || ''))

const showOrdersLink = computed(() => Boolean(seckillRequestId.value) || Boolean(seckillOrderId.value)
  || ['OFFERED', 'FULFILLED'].includes(waitlistEntry.value?.status))

const countdownTitle = computed(() => {
  if (activityStatus.value?.saleStatus === 'NOT_STARTED') return '距离开售'
  if (activityStatus.value?.saleStatus === 'ON_SALE') return '距离结束'
  return '活动状态'
})

const countdownText = computed(() => {
  if (!activity.value || !activityStatus.value) return '--:--:--'
  if (activityStatus.value.saleStatus === 'SOLD_OUT') return '库存已售罄'
  if (activityStatus.value.saleStatus === 'ENDED') return '活动已结束'
  if (activityStatus.value.saleStatus === 'STOCK_UNAVAILABLE') return '库存暂不可用'

  const targetTime = activityStatus.value.saleStatus === 'NOT_STARTED'
    ? new Date(activity.value.saleStartTime).getTime()
    : new Date(activity.value.saleEndTime).getTime()
  const totalSeconds = Math.floor(Math.max(0, targetTime - now.value) / 1000)
  const days = Math.floor(totalSeconds / 86400)
  const hours = Math.floor((totalSeconds % 86400) / 3600)
  const minutes = Math.floor((totalSeconds % 3600) / 60)
  const seconds = totalSeconds % 60
  const pad = (value) => String(value).padStart(2, '0')

  return days > 0
    ? `${days} 天 ${pad(hours)}:${pad(minutes)}:${pad(seconds)}`
    : `${pad(hours)}:${pad(minutes)}:${pad(seconds)}`
})

const coverStyle = computed(() => (
  activity.value?.coverUrl
    ? { backgroundImage: `url(${activity.value.coverUrl})` }
    : {}
))

function formatMoney(price) {
  return Number(price).toFixed(2)
}

function formatDateTime(value) {
  return value ? value.replace('T', ' ') : '--'
}

async function loadStatus(isCurrent = () => !pageDisposed) {
  if (pageDisposed || !isCurrent() || !activity.value?.id) return
  const result = await getActivityStatus(activity.value.id)
  if (pageDisposed || !isCurrent()) return
  activityStatus.value = result.data
}

async function loadWaitlist() {
  if (pageDisposed || !activity.value?.id) return
  const version = ++waitlistLoadVersion
  const activityId = activity.value.id
  waitlistLoading.value = true
  waitlistError.value = ''
  const isCurrent = () => !pageDisposed && version === waitlistLoadVersion
    && String(activity.value?.id) === String(activityId)
  try {
    const response = await getMyWaitlist()
    if (!isCurrent()) return
    waitlistEntry.value = findLatestActivityWaitlist(response.data, activityId)
  } catch (error) {
    if (isCurrent()) waitlistError.value = error.message || '候补状态查询失败'
  } finally {
    if (isCurrent()) waitlistLoading.value = false
  }
}

async function loadActivity() {
  if (pageDisposed) return
  loading.value = true
  errorMessage.value = ''
  waitlistEntry.value = null
  waitlistError.value = ''
  waitlistLoading.value = true
  waitlistLoadVersion += 1
  try {
    const activityId = String(route.params.activityId || '')
    if (!/^[1-9]\d*$/.test(activityId)) throw new Error('活动编号无效')
    const result = await getActivityDetail(activityId)
    if (pageDisposed) return
    activity.value = result.data
  } catch (error) {
    if (pageDisposed) return
    activity.value = null
    errorMessage.value = error.message
  }

  try {
    if (activity.value && !pageDisposed) {
      await Promise.all([
        loadStatus().catch(error => {
          if (!pageDisposed) errorMessage.value = error.message
        }),
        loadWaitlist(),
      ])
    }
  } finally {
    if (!pageDisposed) {
      loading.value = false
      waitlistLoading.value = false
    }
  }
}

function stopResultPolling() {
  // 清除定时器之外，也让正在等待响应的旧查询失效。
  resultPollVersion += 1
  resultQueryPending.value = false
  if (resultPollTimer !== null) {
    window.clearTimeout(resultPollTimer)
    resultPollTimer = null
  }
}

function isCurrentResultPoll(version) {
  return !pageDisposed && version === resultPollVersion
}

async function pollSeckillResult(version = resultPollVersion) {
  if (!isCurrentResultPoll(version) || !seckillRequestId.value || resultQueryPending.value) return
  resultQueryPending.value = true
  try {
    const response = await getSeckillResult(seckillRequestId.value)
    if (!isCurrentResultPoll(version)) return
    resultQueryFailures = 0
    canRetryResult.value = false
    errorMessage.value = ''
    const feedback = buildSeckillResultFeedback(response.data)
    seckillState.value = feedback.state
    seckillMessage.value = feedback.message
    seckillOrderId.value = feedback.orderId
    if (feedback.state === 'PROCESSING') {
      resultPollTimer = window.setTimeout(() => {
        resultPollTimer = null
        return pollSeckillResult(version)
      }, 1000)
      return
    }
    // A stock refresh failure must not undo a known order result.
    try { await loadStatus(() => isCurrentResultPoll(version)) }
    catch (error) { if (isCurrentResultPoll(version)) errorMessage.value = error.message }
    if (isCurrentResultPoll(version)) stopResultPolling()
  } catch (error) {
    if (!isCurrentResultPoll(version)) return
    const status = error.status ?? error.response?.status ?? 0
    const transient = status === 0 || status === 408 || status === 429 || status >= 500
    resultQueryFailures += 1
    if (transient && resultQueryFailures <= MAX_RESULT_QUERY_RETRIES) {
      errorMessage.value = '查询暂时失败，正在重新查询订单结果，请勿重复抢购。'
      resultPollTimer = window.setTimeout(() => {
        resultPollTimer = null
        return pollSeckillResult(version)
      }, 1000 * 2 ** (resultQueryFailures - 1))
    } else {
      stopResultPolling()
      canRetryResult.value = status !== 401 && status !== 403
      errorMessage.value = status === 401 || status === 403
        ? '当前登录状态无法查询，请重新登录后查看我的订单。'
        : '暂时无法确认订单结果，请重新查询或查看我的订单，请勿重复抢购。'
    }
  } finally {
    if (isCurrentResultPoll(version)) resultQueryPending.value = false
  }
}

function startResultPolling() {
  if (pageDisposed || resultQueryPending.value || !seckillRequestId.value) return
  stopResultPolling()
  resultQueryFailures = 0
  canRetryResult.value = false
  errorMessage.value = ''
  return pollSeckillResult(resultPollVersion)
}

async function submitSeckill() {
  if (pageDisposed || !canSeckill.value || !activity.value?.id) return

  submittingSeckill.value = true
  errorMessage.value = ''
  seckillMessage.value = ''
  seckillRequestId.value = ''
  seckillOrderId.value = null
  canRetryResult.value = false
  stopResultPolling()

  try {
    const response = await seckill(activity.value.id)
    if (pageDisposed) return
    const feedback = buildSeckillFeedback(response.data)

    seckillState.value = feedback.state
    seckillMessage.value = feedback.message
    seckillRequestId.value = feedback.requestId
    seckillOrderId.value = feedback.orderId

    if (response.data.result === 'SUCCESS') {
      startResultPolling()
      return
    }

    await loadStatus()
  } catch (error) {
    if (pageDisposed) return
    seckillState.value = 'IDLE'
    seckillRequestId.value = ''
    seckillOrderId.value = null
    errorMessage.value = error.message
  } finally {
    if (!pageDisposed) submittingSeckill.value = false
  }
}

async function submitWaitlist() {
  if (pageDisposed || !canJoinWaitlist.value || !activity.value?.id) return

  joiningWaitlist.value = true
  errorMessage.value = ''
  seckillMessage.value = ''
  waitlistLoadVersion += 1

  try {
    const response = await joinWaitlist(activity.value.id)
    if (pageDisposed) return
    waitlistEntry.value = response.data
    await loadStatus()
  } catch (error) {
    if (pageDisposed) return
    errorMessage.value = error.message
    await loadWaitlist()
  } finally {
    if (!pageDisposed) joiningWaitlist.value = false
  }
}

async function handleActivityAction() {
  if (pageDisposed || !canTakeAction.value) return
  if (activityAction.value.type === 'WAITLIST_RETRY') {
    await loadWaitlist()
    return
  }
  if (activityAction.value.type === 'ORDERS') {
    await router.push('/orders')
    return
  }
  if (canJoinWaitlist.value) {
    await submitWaitlist()
    return
  }

  await submitSeckill()
}

onMounted(() => {
  loadActivity()
  clockTimer = window.setInterval(() => {
    now.value = Date.now()
  }, 1000)

  stockTimer = window.setInterval(() => {
    loadStatus().catch((error) => {
      if (!pageDisposed) errorMessage.value = error.message
    })
  }, 10000)
})

onBeforeUnmount(() => {
  pageDisposed = true
  waitlistLoadVersion += 1
  window.clearInterval(clockTimer)
  window.clearInterval(stockTimer)
  stopResultPolling()
})
</script>

<template>
  <main class="fan-page">
    <div class="shell">
      <header class="fan-nav">
        <RouterLink class="brand" to="/activity"><i class="record-mark" /> LAST</RouterLink>
        <RouterLink class="profile-link" to="/profile">返回我的</RouterLink>
      </header>

      <RouterLink class="back-to-list" to="/activity">返回活动列表</RouterLink>

      <p v-if="errorMessage" class="form-error">{{ errorMessage }}</p>
      <section v-if="loading" class="activity-loading">正在加载活动信息…</section>

      <template v-else-if="activity">
        <section class="fan-activity-hero">
          <div class="fan-activity-cover" :class="{ 'fan-activity-cover-empty': !activity.coverUrl }" :style="coverStyle">
            <span v-if="!activity.coverUrl">LAST<br>RELEASE</span>
          </div>
          <div class="fan-activity-hero-content">
            <span class="fan-status-badge">{{ statusText }}</span>
            <h1>{{ activity.albumName }}</h1>
            <p class="fan-activity-artist">{{ activity.artistName }}</p>
            <p class="fan-activity-name">{{ activity.activityName }}</p>
          </div>
        </section>

        <section class="fan-countdown-card">
          <span>{{ countdownTitle }}</span>
          <strong>{{ countdownText }}</strong>
          <p>开售：{{ formatDateTime(activity.saleStartTime) }}</p>
        </section>

        <section class="fan-price-card">
          <div><span>抢购价格</span><strong>¥{{ formatMoney(activity.price) }}</strong></div>
          <div><span>当前库存</span><strong>{{ activityStatus?.remainingStock ?? '--' }}<small> / {{ activity.totalStock }}</small></strong></div>
        </section>

        <p v-if="waitlistError" class="form-error" role="alert">
          候补状态查询失败：{{ waitlistError }}。请点击下方按钮重试。
        </p>

        <button
          class="primary-button activity-action-button"
          :disabled="!canTakeAction"
          @click="handleActivityAction"
        >
          {{ buttonText }}
        </button>

        <button
          v-if="canRetryResult"
          class="primary-button activity-entry-button"
          :disabled="resultQueryPending"
          @click="startResultPolling"
        >重新查询订单结果</button>

        <RouterLink
          v-if="showOrdersLink"
          class="primary-button activity-entry-button"
          to="/orders"
        >
          查看我的订单
        </RouterLink>

        <section v-if="waitlistMessage" class="fan-section">
          <h2>候补状态</h2>
          <p class="fan-description">{{ waitlistMessage }}</p>
          <RouterLink v-if="waitlistJoined" class="waitlist-center-link" to="/waitlist">
            查看我的候补
          </RouterLink>
        </section>

        <section v-if="seckillMessage" class="fan-section">
          <h2>抢购状态</h2>
          <p class="fan-description">{{ seckillMessage }}</p>
          <p v-if="seckillRequestId" class="fan-empty-text">
            抢购请求编号：{{ seckillRequestId }}
          </p>
          <p v-if="seckillOrderId" class="fan-empty-text">
            订单编号：{{ seckillOrderId }}
          </p>
        </section>

        <section class="fan-section">
          <h2>专辑介绍</h2>
          <p class="fan-description">{{ activity.description }}</p>
        </section>

        <section class="fan-section">
          <h2>专辑曲目</h2>
          <ol v-if="activity.tracks?.length" class="fan-track-list">
            <li v-for="track in activity.tracks" :key="track.trackNo">
              <span>{{ String(track.trackNo).padStart(2, '0') }}</span>
              <strong>{{ track.title }}</strong>
              <small>{{ track.duration || '--:--' }}</small>
            </li>
          </ol>
          <p v-else class="fan-empty-text">该专辑暂未设置曲目。</p>
        </section>

        <section class="fan-section fan-rule-section">
          <h2>活动规则</h2>
          <ul class="fan-rule-list">
            <li>每个账号限购 1 张。</li>
            <li>获得抢购资格后，需在 {{ activity.paymentTimeoutMinutes }} 分钟内完成付款。</li>
            <li>未付款订单超时后，资格将按活动规则释放。</li>
            <li>本平台不提供购物车、优惠券等商城功能。</li>
          </ul>
        </section>
      </template>
      <section v-else-if="errorMessage" class="activity-empty">
        <h1>暂时无法查看活动</h1>
        <p>请确认活动是否仍然可用，或稍后重试。</p>
        <button type="button" class="activity-empty-refresh" @click="loadActivity">重新加载</button>
      </section>
    </div>
  </main>
</template>

<style scoped>
.waitlist-center-link { display: inline-flex; margin-top: 12px; color: var(--fan-button); font-size: 14px; font-weight: 700; }

.back-to-list { display: inline-flex; min-height: 34px; align-items: center; justify-content: center; margin: 0 0 14px; padding: 0 14px 0 23px; clip-path: polygon(0 50%, 15px 0, 100% 0, 100% 100%, 15px 100%); color: #fff; background: var(--fan-button); font-size: 12px; font-weight: 700; line-height: 1; text-decoration: none; transition: background .15s ease; }
.back-to-list:hover { background: #2e3d58; }
.back-to-list:focus-visible { outline: 3px solid #ed7269; outline-offset: 3px; background: #2e3d58; }
.activity-empty {
  display: flex;
  min-height: 380px;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 42px 24px;
  border: 1px solid #dfe5ed;
  border-radius: 16px;
  background: #fff;
  text-align: center;
}
.activity-empty-record {
  display: grid;
  width: 112px;
  height: 112px;
  place-items: center;
  border: 8px solid #e7ebf1;
  border-radius: 50%;
  background: repeating-radial-gradient(circle, #40516e 0 4px, #536581 5px 6px);
  box-shadow: 0 8px 18px rgba(44, 53, 69, .12);
}
.activity-empty-record span {
  width: 32px;
  height: 32px;
  border: 10px solid #ed7269;
  border-radius: 50%;
  background: #fff;
}
.activity-empty h1 { margin: 25px 0 10px; color: #1a2a42; font-size: 22px; }
.activity-empty p { margin: 0; color: #71809a; font-size: 14px; line-height: 1.8; }
.activity-empty-refresh {
  margin-top: 26px;
  padding: 10px 28px;
  border: 0;
  border-radius: 9px;
  background: #40516e;
  color: #fff;
  font: inherit;
  font-weight: 600;
  cursor: pointer;
}
.activity-empty-refresh:focus-visible { outline: 3px solid #ed7269; outline-offset: 3px; }
</style>
