<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import {
  createActivity,
  getMyActivities,
  getMyAlbums,
  logout,
  publishActivity,
  submitActivityReview,
  updateActivity,
} from '../api/merchant'
import { useMerchantUserStore } from '../stores/merchant-user'
import { validatePublishSchedule } from '../utils/activity-publish'
import { inventoryDisplay } from '../utils/activity-inventory.js'

const router = useRouter()
const store = useMerchantUserStore()

const albums = ref([])
const activities = ref([])
const loading = ref(false)
const saving = ref(false)
const processingId = ref(null)
const editingId = ref(null)
const activityReviewDialogOpen = ref(false)
const activityReviewTarget = ref(null)
const activityReviewSubmitting = ref(false)
const activityReviewDialogError = ref('')
const errorMessage = ref('')
const successMessage = ref('')
const publishTarget = ref(null)
const publishSubmitting = ref(false)
const publishError = ref('')
const publishForm = reactive({ saleStartTime: '', saleEndTime: '' })

const form = reactive({
  albumId: '',
  name: '',
  price: '',
  totalStock: 1,
  purchaseLimit: 1,
})

const approvedAlbums = computed(() =>
  albums.value.filter((album) => album.status === 'APPROVED'),
)

const statusText = {
  DRAFT: '草稿',
  PENDING_REVIEW: '审核中',
  APPROVED: '待设置时间并发布',
  REJECTED: '已驳回',
  PUBLISHED: '已发布',
  FINISHED: '已结束',
  CANCELLED: '已取消',
}

function statusClass(status) {
  return {
    DRAFT: 'draft',
    PENDING_REVIEW: 'pending',
    APPROVED: 'approved',
    REJECTED: 'rejected',
    PUBLISHED: 'published',
    FINISHED: 'off-shelf',
    CANCELLED: 'off-shelf',
  }[status] || 'draft'
}

function resetForm() {
  editingId.value = null
  form.albumId = ''
  form.name = ''
  form.price = ''
  form.totalStock = 1
  form.purchaseLimit = 1
}

function canEdit(activity) {
  return activity.status === 'DRAFT' || activity.status === 'REJECTED'
}

function canSubmitReview(activity) {
  return activity.status === 'DRAFT' || activity.status === 'REJECTED'
}

function canPublish(activity) {
  return activity.status === 'APPROVED'
}

async function loadData() {
  loading.value = true
  errorMessage.value = ''

  try {
    const [albumResult, activityResult] = await Promise.all([
      getMyAlbums(albumChoicePage.value),
      getMyActivities(listPage.value),
    ])
    albums.value = albumResult.data
    activities.value = activityResult.data
  } catch (error) {
    errorMessage.value = error.message
  } finally {
    loading.value = false
  }
}

function buildRequestData() {
  return {
    albumId: Number(form.albumId),
    name: form.name.trim(),
    price: Number(form.price),
    totalStock: Number(form.totalStock),
    purchaseLimit: 1,
    paymentTimeoutMinutes: 15,
  }
}

function validateActivityForm() {
  if (!form.albumId || !form.name.trim() || !form.price) {
    errorMessage.value = '请完整填写活动信息'
    return false
  }
  if (!Number.isFinite(Number(form.price)) || Number(form.price) <= 0) {
    errorMessage.value = '请填写大于0的抢购价格'
    return false
  }
  if (!Number.isInteger(Number(form.totalStock)) || Number(form.totalStock) < 1) {
    errorMessage.value = '总库存必须为大于0的整数'
    return false
  }
  if (Number(form.purchaseLimit) > Number(form.totalStock)) {
    errorMessage.value = '每人限购数量不能大于总库存'
    return false
  }

  return true
}

async function handleSave() {
  errorMessage.value = ''
  successMessage.value = ''
  if (!validateActivityForm()) return

  saving.value = true
  try {
    const data = buildRequestData()
    if (editingId.value) {
      await updateActivity(editingId.value, data)
      successMessage.value = '活动草稿已修改'
    } else {
      await createActivity(data)
      successMessage.value = '活动草稿已创建'
    }
    resetForm()
    await loadData()
  } catch (error) {
    errorMessage.value = error.message
  } finally {
    saving.value = false
  }
}

function startEdit(activity) {
  editingId.value = activity.id
  form.albumId = String(activity.albumId)
  form.name = activity.name
  form.price = activity.price
  form.totalStock = activity.totalStock
  form.purchaseLimit = 1
  window.scrollTo({ top: 0, behavior: 'smooth' })
}

function requestSubmitReview(activity) {
  if (editingId.value === activity.id) {
    activityReviewDialogError.value = ''
    activityReviewTarget.value = activity
    activityReviewDialogOpen.value = true
    return
  }

  submitActivityForReview(activity, false)
}

function closeActivityReviewDialog() {
  activityReviewDialogOpen.value = false
  activityReviewTarget.value = null
  activityReviewDialogError.value = ''
}

async function submitActivityForReview(activity, saveChanges) {
  if (!activity) return

  activityReviewDialogError.value = ''
  errorMessage.value = ''
  successMessage.value = ''
  if (saveChanges && !validateActivityForm()) {
    activityReviewDialogError.value = errorMessage.value
    return
  }

  processingId.value = activity.id
  activityReviewSubmitting.value = true

  try {
    if (saveChanges) {
      await updateActivity(activity.id, buildRequestData())
    }
    await submitActivityReview(activity.id)
    successMessage.value = saveChanges
      ? `“${activity.name}”的修改已保存并提交审核`
      : `“${activity.name}”已按原版本提交审核`
    closeActivityReviewDialog()
    resetForm()
    await loadData()
  } catch (error) {
    errorMessage.value = error.message
    activityReviewDialogError.value = error.message
  } finally {
    processingId.value = null
    activityReviewSubmitting.value = false
  }
}

async function saveAndSubmitActivityReview() {
  await submitActivityForReview(activityReviewTarget.value, true)
}

async function submitOriginalActivityVersion() {
  await submitActivityForReview(activityReviewTarget.value, false)
}

function handlePublish(activity) {
  publishTarget.value = activity
  publishForm.saleStartTime = ''
  publishForm.saleEndTime = ''
  publishError.value = ''
}

function closePublishDialog() {
  if (!publishSubmitting.value) publishTarget.value = null
}

async function confirmPublish() {
  if (!publishTarget.value || publishSubmitting.value) return
  publishError.value = validatePublishSchedule(publishForm.saleStartTime, publishForm.saleEndTime)
  if (publishError.value) return
  const activity = publishTarget.value
  publishSubmitting.value = true
  processingId.value = activity.id
  errorMessage.value = ''
  successMessage.value = ''

  try {
    await publishActivity(activity.id, { ...publishForm })
    publishTarget.value = null
    successMessage.value = '活动已发布，Redis 库存已初始化'
    await loadData()
  } catch (error) {
    publishError.value = error.message
  } finally {
    processingId.value = null
    publishSubmitting.value = false
  }
}

async function handleLogout() {
  try {
    await logout()
  } finally {
    store.clearLogin()
    router.replace('/login')
  }
}

onMounted(loadData)
const listPage = ref(0)
const pageChanging = ref(false)
async function changeListPage(delta) {
  if (pageChanging.value) return
  pageChanging.value = true
  listPage.value = Math.max(0, listPage.value + delta)
  try { await loadData() } finally { pageChanging.value = false }
}
const albumChoicePage = ref(0)
async function changeAlbumChoicePage(delta) {
  if (loading.value) return
  albumChoicePage.value = Math.max(0, albumChoicePage.value + delta)
  await loadData()
}
</script>

<template>
  <header class="nav">
    <div class="nav-left"><i class="brand-square">L</i> LAST 商家中心</div>
    <div class="nav-right">
      <RouterLink class="nav-link" to="/dashboard">返回首页</RouterLink>
      <span>{{ store.user?.username }}</span>
      <button class="text-button" @click="handleLogout">退出登录</button>
    </div>
  </header>

  <main class="workspace">
    <div class="workspace-banner">
      <div class="workspace-title">
        <span class="workspace-kicker">RELEASE / 02</span>
        <h1>活动管理</h1>
      </div>
      <div class="workspace-banner-side">
        <span>活动总数</span>
        <strong>{{ activities.length }}</strong>
        <button class="secondary" :disabled="loading" @click="loadData">刷新列表</button>
      </div>
    </div>

    <p v-if="successMessage" class="notice">{{ successMessage }}</p>
    <p v-if="errorMessage" class="error">{{ errorMessage }}</p>

    <section class="management-card">
      <div class="section-head form-heading">
        <div><span class="form-step">02</span><h2>{{ editingId ? '修改活动草稿' : '创建活动草稿' }}</h2><p>审核通过后再设置开售和结束时间；发布后活动规则锁定。</p></div>
        <button v-if="editingId" class="secondary" @click="resetForm">取消修改</button>
      </div>

      <nav
        v-if="albumChoicePage > 0 || albums.length >= 50"
        class="management-pagination album-choice-pagination"
        aria-label="可选专辑分页"
      >
        <button class="secondary" type="button" :disabled="albumChoicePage === 0 || loading" @click="changeAlbumChoicePage(-1)">上一页专辑</button>
        <span aria-live="polite">可选专辑第 {{ albumChoicePage + 1 }} 页</span>
        <button class="secondary" type="button" :disabled="albums.length < 50 || loading" @click="changeAlbumChoicePage(1)">下一页专辑</button>
      </nav>

      <div v-if="approvedAlbums.length === 0" class="empty activity-empty">
        暂无审核通过的专辑。请先前往“专辑管理”完成专辑审核。
        <RouterLink to="/albums">前往专辑管理</RouterLink>
      </div>

      <form v-else class="form-grid activity-form" @submit.prevent="handleSave">
        <label class="field wide"><span>关联专辑</span><select v-model="form.albumId"><option value="">请选择审核通过的专辑</option><option v-for="album in approvedAlbums" :key="album.id" :value="String(album.id)">{{ album.name }} · {{ album.artistName }}</option></select></label>
        <label class="field wide"><span>活动名称</span><input v-model="form.name" maxlength="100" placeholder="例如：LAST 首张限量实体专辑抢购"></label>
        <label class="field"><span>抢购价格（元）</span><input v-model="form.price" min="0.01" step="0.01" type="number" placeholder="199.00"></label>
        <label class="field"><span>总库存</span><input v-model="form.totalStock" min="1" type="number"></label>
        <label class="field"><span>每人限购数量</span><input value="固定为 1 件" disabled aria-label="每人限购固定为1件"></label>
        <div class="field"><span>付款时限</span><div class="fixed-payment-timeout">固定为 15 分钟</div></div>
        <p class="wide schedule-hint">开售和结束时间将在审核通过后、确认发布时填写。</p>
        <div class="wide form-action"><button class="primary" :disabled="saving" type="submit">{{ saving ? '保存中…' : editingId ? '保存修改' : '保存为草稿' }}</button></div>
      </form>
    </section>

    <section class="management-card activity-list-card">
  
      <div v-if="loading" class="empty">正在加载活动列表…</div>
      <div v-else-if="activities.length === 0" class="empty">你还没有创建活动，请在上方创建第一场抢购活动。</div>

      <div v-else class="activity-list">
        <article v-for="activity in activities" :key="activity.id" class="activity-item">
          <div class="activity-index">{{ String(activity.id).padStart(2, '0') }}</div>
          <div class="activity-main">
            <div class="album-heading"><div><h3>{{ activity.name }}</h3><p>活动编号 #{{ activity.id }} · 专辑编号 #{{ activity.albumId }}</p></div><span class="badge" :class="statusClass(activity.status)">{{ statusText[activity.status] || activity.status }}</span></div>
            <div class="activity-details"><span>抢购价 <strong>¥{{ activity.price }}</strong></span><span :class="{ 'stock-unavailable': inventoryDisplay(activity).unavailable }">{{ inventoryDisplay(activity).label }} <strong>{{ inventoryDisplay(activity).text }}</strong></span><span>每人限购 {{ activity.purchaseLimit }} 件</span><span>付款时限 {{ activity.paymentTimeoutMinutes }} 分钟</span></div>
            <p v-if="['PUBLISHED', 'FINISHED'].includes(activity.status)" class="activity-time">开售：{{ activity.saleStartTime?.replace('T', ' ') }}<br>结束：{{ activity.saleEndTime?.replace('T', ' ') }}</p>
            <p v-else class="activity-time">时间安排：审核通过后，在发布时设置</p>
            <p v-if="activity.rejectReason" class="reject-reason">驳回原因：{{ activity.rejectReason }}</p>
          </div>
          <div class="activity-actions">
            <button v-if="canEdit(activity)" class="secondary" :disabled="processingId === activity.id" @click="startEdit(activity)">修改</button>
            <button v-if="canSubmitReview(activity)" class="primary" :disabled="processingId === activity.id" @click="requestSubmitReview(activity)">{{ processingId === activity.id ? '处理中…' : '提交审核' }}</button>
            <button v-if="canPublish(activity)" class="primary publish-button" :disabled="processingId === activity.id" @click="handlePublish(activity)">设置时间并发布</button>
          </div>
        </article>
      </div>
      <nav
        v-if="listPage > 0 || activities.length >= 50"
        class="management-pagination activity-list-pagination"
        aria-label="活动列表分页"
      >
        <button class="secondary" type="button" :disabled="listPage === 0 || pageChanging || loading" @click="changeListPage(-1)">上一页</button>
        <span aria-live="polite">第 {{ listPage + 1 }} 页 · 每页最多 50 条</span>
        <button class="secondary" type="button" :disabled="activities.length < 50 || pageChanging || loading" @click="changeListPage(1)">下一页</button>
      </nav>
    </section>
  </main>

  <div v-if="activityReviewDialogOpen" class="review-dialog-mask" @click.self="closeActivityReviewDialog">
    <section class="review-dialog" role="dialog" aria-modal="true" aria-label="提交活动审核确认">
      <h2>提交审核前确认</h2>
      <p>检测到“{{ activityReviewTarget?.name }}”有正在编辑的内容。</p>
      <p class="review-dialog-tip">你可以保存当前修改后提交，也可以丢弃修改并提交原来的版本。</p>
      <p v-if="activityReviewDialogError" class="review-dialog-error">{{ activityReviewDialogError }}</p>
      <div class="review-dialog-actions">
        <button class="secondary" type="button" :disabled="activityReviewSubmitting" @click="closeActivityReviewDialog">取消</button>
        <button class="secondary" type="button" :disabled="activityReviewSubmitting" @click="submitOriginalActivityVersion">不保存，提交原版本</button>
        <button class="primary" type="button" :disabled="activityReviewSubmitting" @click="saveAndSubmitActivityReview">{{ activityReviewSubmitting ? '提交中…' : '保存修改并提交审核' }}</button>
      </div>
    </section>
  </div>
  <div v-if="publishTarget" class="review-dialog-mask" @click.self="closePublishDialog">
    <section class="review-dialog publish-dialog" role="dialog" aria-modal="true" aria-labelledby="publish-title">
      <h2 id="publish-title">设置时间并发布</h2>
      <p>活动：{{ publishTarget.name }}</p>
      <p class="review-dialog-tip">发布后价格、库存、开售和结束时间将锁定。</p>
      <form @submit.prevent="confirmPublish">
        <label class="field"><span>开售时间</span><input v-model="publishForm.saleStartTime" type="datetime-local" required :disabled="publishSubmitting"></label>
        <label class="field"><span>结束时间</span><input v-model="publishForm.saleEndTime" type="datetime-local" required :disabled="publishSubmitting"></label>
        <p v-if="publishError" class="review-dialog-error" role="alert">{{ publishError }}</p>
        <div class="review-dialog-actions">
          <button class="secondary" type="button" :disabled="publishSubmitting" @click="closePublishDialog">取消</button>
          <button class="primary" type="submit" :disabled="publishSubmitting">{{ publishSubmitting ? '发布中…' : '确认发布' }}</button>
        </div>
      </form>
    </section>
  </div>
</template>

<style scoped>
.management-pagination { display: flex; flex-wrap: wrap; align-items: center; justify-content: flex-end; gap: 10px; color: #788491; font-size: 13px; }
.management-pagination span { line-height: 1.6; }
.management-pagination .secondary { min-height: 36px; padding: 0 12px; font-size: 13px; }
.management-pagination button:disabled { cursor: not-allowed; opacity: .45; }
.album-choice-pagination { margin-bottom: 18px; padding: 12px 14px; border: 1px solid #e1e6ed; border-radius: 10px; background: #f7f9fc; }
.activity-list-pagination { margin-top: 20px; padding-top: 18px; border-top: 1px solid #e1e6ed; }
@media (max-width: 600px) { .management-pagination { justify-content: center; } }

.stock-unavailable { color: #b96c22; }
.schedule-hint { padding: 14px 16px; border-radius: 10px; background: #f3f6fa; color: #687e98; font-size: 14px; line-height: 1.7; }
.publish-dialog { width: min(540px, calc(100vw - 32px)); max-height: calc(100dvh - 48px); overflow-y: auto; }
.publish-dialog .field { margin-top: 18px; }
.publish-dialog input { width: 100%; box-sizing: border-box; }
</style>
