<script setup>
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import {
  createAlbum,
  getMyAlbums,
  logout,
  offShelfAlbum,
  submitAlbumReview,
  updateAlbum,
  uploadAlbumCover,
} from '../api/merchant'
import { useMerchantUserStore } from '../stores/merchant-user'
import { shouldCollapseDescription } from '../../../shared/album-description'

const router = useRouter()
const store = useMerchantUserStore()
const albums = ref([])
const loading = ref(false)
const saving = ref(false)
const submittingId = ref(null)
const offShelvingId = ref(null)
const editingId = ref(null)
const coverInput = ref(null)
const coverPreviewUrl = ref('')
const coverUploading = ref(false)
const trackDrawerOpen = ref(false)
const drawerTracks = ref([])
const reviewDialogOpen = ref(false)
const reviewTargetAlbum = ref(null)
const reviewSubmitting = ref(false)
const reviewDialogError = ref('')
const errorMessage = ref('')
const successMessage = ref('')
const expandedDescriptionIds = ref(new Set())

const form = reactive({ name: '', artistName: '', description: '', coverUrl: '', tracks: [] })

const statusText = {
  DRAFT: '草稿',
  PENDING_REVIEW: '审核中',
  APPROVED: '审核通过',
  REJECTED: '已驳回',
  OFF_SHELF: '已下架',
}

function statusClass(status) {
  return {
    DRAFT: 'draft', PENDING_REVIEW: 'pending', APPROVED: 'approved',
    REJECTED: 'rejected', OFF_SHELF: 'off-shelf',
  }[status] || 'draft'
}

function canSubmitReview(album) {
  return album.status === 'DRAFT' || album.status === 'REJECTED'
}

function canEdit(album) {
  return album.status === 'DRAFT' || album.status === 'REJECTED'
}

function canOffShelf(album) {
  return album.status === 'APPROVED'
}

function isDescriptionExpanded(album) {
  return expandedDescriptionIds.value.has(album.id)
}

function toggleDescription(album) {
  const expandedIds = new Set(expandedDescriptionIds.value)
  if (expandedIds.has(album.id)) {
    expandedIds.delete(album.id)
  } else {
    expandedIds.add(album.id)
  }
  expandedDescriptionIds.value = expandedIds
}

function resetForm() {
  editingId.value = null
  form.name = ''
  form.artistName = ''
  form.description = ''
  form.coverUrl = ''
  form.tracks = []
  coverPreviewUrl.value = ''
  drawerTracks.value = []
  if (coverInput.value) coverInput.value.value = ''
}

async function loadAlbums() {
  loading.value = true
  errorMessage.value = ''
  try {
    albums.value = (await getMyAlbums(listPage.value)).data
  } catch (error) {
    errorMessage.value = error.message
  } finally {
    loading.value = false
  }
}

function startEdit(album) {
  editingId.value = album.id
  form.name = album.name
  form.artistName = album.artistName
  form.description = album.description
  form.coverUrl = album.coverUrl || ''
  form.tracks = (album.tracks || []).map((track) => ({ ...track }))
  coverPreviewUrl.value = album.coverUrl || ''
  window.scrollTo({ top: 0, behavior: 'smooth' })
}

function chooseCover() {
  coverInput.value?.click()
}

function clearCover() {
  form.coverUrl = ''
  coverPreviewUrl.value = ''
  if (coverInput.value) coverInput.value.value = ''
}

async function handleCoverSelected(event) {
  const file = event.target.files?.[0]
  if (!file) return
  if (!['image/jpeg', 'image/png'].includes(file.type)) {
    errorMessage.value = '仅支持 JPG、PNG 格式的图片'
    event.target.value = ''
    return
  }
  if (file.size > 5 * 1024 * 1024) {
    errorMessage.value = '封面图片不能超过 5MB'
    event.target.value = ''
    return
  }

  errorMessage.value = ''
  successMessage.value = ''
  coverUploading.value = true
  try {
    const result = await uploadAlbumCover(file)
    form.coverUrl = result.data.url
    coverPreviewUrl.value = result.data.url
    successMessage.value = '封面图片上传成功'
  } catch (error) {
    errorMessage.value = error.message
  } finally {
    coverUploading.value = false
    event.target.value = ''
  }
}

function openTrackDrawer() {
  drawerTracks.value = form.tracks.map((track) => ({ ...track }))
  trackDrawerOpen.value = true
}

function closeTrackDrawer() {
  trackDrawerOpen.value = false
  drawerTracks.value = []
}

function addTrack() {
  if (drawerTracks.value.length >= 50) {
    errorMessage.value = '一张专辑最多设置 50 首曲目'
    return
  }
  drawerTracks.value.push({ trackNo: drawerTracks.value.length + 1, title: '', duration: '' })
}

function renumberTracks() {
  drawerTracks.value.forEach((track, index) => { track.trackNo = index + 1 })
}

function removeTrack(index) {
  drawerTracks.value.splice(index, 1)
  renumberTracks()
}

function moveTrack(index, direction) {
  const targetIndex = index + direction
  if (targetIndex < 0 || targetIndex >= drawerTracks.value.length) return
  const currentTrack = drawerTracks.value[index]
  drawerTracks.value[index] = drawerTracks.value[targetIndex]
  drawerTracks.value[targetIndex] = currentTrack
  renumberTracks()
}

function validateTracks(tracks) {
  for (const track of tracks) {
    if (!track.title?.trim()) {
      errorMessage.value = `请填写第 ${track.trackNo} 首曲目的名称`
      return false
    }
    if (track.duration?.trim() && !/^\d{1,2}:[0-5]\d$/.test(track.duration.trim())) {
      errorMessage.value = `第 ${track.trackNo} 首曲目的时长格式应为 03:42`
      return false
    }
  }
  return true
}

function normalizeTracks(tracks) {
  return tracks.map((track, index) => ({
    trackNo: index + 1,
    title: track.title.trim(),
    duration: track.duration?.trim() || null,
  }))
}

function validateAlbumForm() {
  if (!form.name.trim() || !form.artistName.trim() || !form.description.trim()) {
    errorMessage.value = '请填写专辑名称、歌手或团体名称、专辑简介'
    return false
  }
  return validateTracks(form.tracks)
}

function buildAlbumData() {
  return {
    name: form.name.trim(),
    artistName: form.artistName.trim(),
    description: form.description.trim(),
    coverUrl: form.coverUrl.trim(),
    tracks: normalizeTracks(form.tracks),
  }
}

function saveTrackSettings() {
  errorMessage.value = ''
  if (!validateTracks(drawerTracks.value)) return
  form.tracks = normalizeTracks(drawerTracks.value)
  trackDrawerOpen.value = false
  successMessage.value = `已设置 ${form.tracks.length} 首曲目，请继续保存专辑草稿`
}

async function handleSave() {
  errorMessage.value = ''
  successMessage.value = ''
  if (!validateAlbumForm()) return

  saving.value = true
  const data = buildAlbumData()
  try {
    if (editingId.value) {
      await updateAlbum(editingId.value, data)
      successMessage.value = '专辑草稿已修改'
    } else {
      await createAlbum(data)
      successMessage.value = '专辑草稿已创建'
    }
    resetForm()
    await loadAlbums()
  } catch (error) {
    errorMessage.value = error.message
  } finally {
    saving.value = false
  }
}

function requestSubmitReview(album) {
  if (editingId.value === album.id) {
    reviewDialogError.value = ''
    reviewTargetAlbum.value = album
    reviewDialogOpen.value = true
    return
  }

  submitReview(album, false)
}

function closeReviewDialog() {
  reviewDialogOpen.value = false
  reviewTargetAlbum.value = null
  reviewDialogError.value = ''
}

async function submitReview(album, saveChanges) {
  if (!album) return

  reviewDialogError.value = ''
  if (saveChanges && !validateAlbumForm()) {
    reviewDialogError.value = errorMessage.value
    return
  }

  submittingId.value = album.id
  reviewSubmitting.value = true
  errorMessage.value = ''
  successMessage.value = ''
  try {
    if (saveChanges) {
      await updateAlbum(album.id, buildAlbumData())
    }

    await submitAlbumReview(album.id)
    successMessage.value = saveChanges
      ? `《${album.name}》的修改已保存并提交审核`
      : `《${album.name}》已按原版本提交审核`
    closeReviewDialog()
    resetForm()
    await loadAlbums()
  } catch (error) {
    errorMessage.value = error.message
    reviewDialogError.value = error.message
  } finally {
    submittingId.value = null
    reviewSubmitting.value = false
  }
}

async function saveAndSubmitReview() {
  await submitReview(reviewTargetAlbum.value, true)
}

async function submitOriginalVersion() {
  await submitReview(reviewTargetAlbum.value, false)
}

async function handleOffShelf(album) {
  const confirmed = window.confirm(
    `确认下架《${album.name}》吗？\n下架后，该专辑不能再用于创建新的抢购活动。`,
  )

  if (!confirmed) return

  offShelvingId.value = album.id
  errorMessage.value = ''
  successMessage.value = ''
  try {
    await offShelfAlbum(album.id)
    successMessage.value = `《${album.name}》已下架`
    await loadAlbums()
  } catch (error) {
    errorMessage.value = error.message
  } finally {
    offShelvingId.value = null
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

onMounted(loadAlbums)
const listPage = ref(0)
const pageChanging = ref(false)
async function changeListPage(delta) {
  if (pageChanging.value) return
  pageChanging.value = true
  listPage.value = Math.max(0, listPage.value + delta)
  try { await loadAlbums() } finally { pageChanging.value = false }
}
</script>

<template>
  <nav aria-label="列表分页" style="display:flex;gap:12px;align-items:center;padding:12px 24px;background:white">
    <button :disabled="listPage === 0 || pageChanging" @click="changeListPage(-1)">上一页</button>
    <span>第 {{ listPage + 1 }} 页 · 每页最多 50 条</span>
    <button :disabled="albums.length < 50 || pageChanging" @click="changeListPage(1)">下一页</button>
  </nav>
  <header class="nav">
    <div class="nav-left"><i class="brand-square">L</i> LAST 商家中心</div>
    <div class="nav-right"><RouterLink class="nav-link" to="/dashboard">返回首页</RouterLink><span>{{ store.user?.username }}</span><button class="text-button" @click="handleLogout">退出登录</button></div>
  </header>

  <main class="workspace">
    <div class="workspace-banner">
      <div class="workspace-title"><span class="workspace-kicker">CATALOG / 01</span><h1>专辑管理</h1><p>从草稿到审核，用一处管理每一张限量实体专辑。</p></div>
      <div class="workspace-banner-side"><span>当前专辑</span><strong>{{ albums.length }}</strong><button class="secondary" :disabled="loading" @click="loadAlbums">刷新列表</button></div>
    </div>

    <p v-if="successMessage" class="notice">{{ successMessage }}</p>
    <p v-if="errorMessage" class="error">{{ errorMessage }}</p>

    <section class="management-card">
      <div class="section-head form-heading">
        <div><span class="form-step">{{ editingId ? '02' : '01' }}</span><h2>{{ editingId ? '修改专辑草稿' : '创建专辑草稿' }}</h2><p>{{ editingId ? '修改完成后可继续保存，确认无误再提交审核。' : '填写基础信息后保存草稿，审核通过即可创建抢购活动。' }}</p></div>
        <div class="form-heading-actions"><span class="section-note">必填 3 项</span><button v-if="editingId" class="secondary" type="button" @click="resetForm">取消修改</button></div>
      </div>

      <form class="form-grid" @submit.prevent="handleSave">
        <label class="field"><span>专辑名称</span><input v-model="form.name" maxlength="100" placeholder="例如：LAST 首张限量实体专辑"></label>
        <label class="field"><span>歌手或团体名称</span><input v-model="form.artistName" maxlength="100" placeholder="例如：LAST"></label>
        <label class="field wide">
          <span>专辑封面（可不填）</span>
          <input ref="coverInput" class="cover-file-input" accept="image/jpeg,image/png" type="file" @change="handleCoverSelected">
          <div class="cover-upload-box">
            <div v-if="coverPreviewUrl" class="cover-preview" :style="{ backgroundImage: `url(${coverPreviewUrl})` }"></div>
            <div v-else class="cover-preview cover-preview-empty"><span>LAST<br>RELEASE</span></div>
            <div class="cover-upload-info"><strong>{{ coverPreviewUrl ? '已选择封面图片' : '暂未选择封面图片' }}</strong><p>支持 JPG、PNG 格式，单张图片不超过 5MB。</p><div class="cover-upload-actions"><button class="secondary" :disabled="coverUploading" type="button" @click="chooseCover">{{ coverUploading ? '上传中…' : '选择图片' }}</button><button v-if="coverPreviewUrl" class="text-button" type="button" @click="clearCover">移除图片</button></div></div>
          </div>
        </label>
        <div class="field wide">
          <div class="track-config-head"><div><span class="track-field-label">专辑曲目（可不填）</span><p>用于展示专辑歌单，提交审核后不可修改。</p></div><div class="track-config-actions"><span class="track-count">已设置 {{ form.tracks.length }} 首</span><button class="secondary" type="button" @click="openTrackDrawer">设置专辑曲目</button></div></div>
        </div>
        <label class="field wide"><span>专辑简介</span><textarea v-model="form.description" maxlength="1000" placeholder="填写专辑版本、包含内容、限量特色等信息"></textarea></label>
        <div class="wide form-action"><button class="primary" :disabled="saving" type="submit">{{ saving ? '保存中…' : editingId ? '保存修改' : '保存为草稿' }}</button></div>
      </form>
    </section>

    <section class="management-card album-list-card">
      <div class="section-head"><div><h2>我的专辑</h2><p>审核通过的专辑才能创建抢购活动。</p></div><span class="list-count">{{ albums.length }} 张</span></div>
      <div v-if="loading" class="empty">正在加载专辑列表…</div>
      <div v-else-if="albums.length === 0" class="empty">你还没有创建专辑，先在上方创建第一张专辑草稿。</div>
      <div v-else class="album-list">
        <article v-for="album in albums" :key="album.id" class="album-item">
          <div class="album-cover-placeholder" :class="{ 'has-cover': album.coverUrl }" :style="album.coverUrl ? { backgroundImage: `url(${album.coverUrl})` } : undefined"><span v-if="!album.coverUrl">LAST<br>RELEASE</span></div>
          <div class="album-main"><div class="album-heading"><div><h3>{{ album.name }}</h3><p>{{ album.artistName }}</p></div><span class="badge" :class="statusClass(album.status)">{{ statusText[album.status] || album.status }}</span></div><div class="album-description-block"><p class="album-description" :class="{ 'is-collapsed': shouldCollapseDescription(album.description) && !isDescriptionExpanded(album) }">{{ album.description }}</p><button v-if="shouldCollapseDescription(album.description)" class="description-toggle" type="button" @click="toggleDescription(album)">{{ isDescriptionExpanded(album) ? '收起' : '展开' }}</button></div><p class="album-track-summary">已设置 {{ album.tracks?.length || 0 }} 首曲目</p><p v-if="album.rejectReason" class="reject-reason">驳回原因：{{ album.rejectReason }}</p><small>创建时间：{{ album.createdAt?.replace('T', ' ') }}</small></div>
          <div v-if="canEdit(album) || canOffShelf(album)" class="album-actions">
            <template v-if="canEdit(album)">
              <button class="secondary" @click="startEdit(album)">修改</button>
              <button class="primary" :disabled="submittingId === album.id" @click="requestSubmitReview(album)">{{ submittingId === album.id ? '提交中…' : '提交审核' }}</button>
            </template>
            <button v-if="canOffShelf(album)" class="danger-button" :disabled="offShelvingId === album.id" @click="handleOffShelf(album)">{{ offShelvingId === album.id ? '下架中…' : '下架专辑' }}</button>
          </div>
        </article>
      </div>
    </section>
  </main>

  <div v-if="trackDrawerOpen" class="track-drawer-mask" @click.self="closeTrackDrawer">
    <aside class="track-drawer">
      <header class="track-drawer-header"><div><span class="workspace-kicker">TRACKLIST</span><h2>设置专辑曲目</h2><p>{{ form.name || '未命名专辑' }}</p></div><button class="drawer-close" type="button" @click="closeTrackDrawer">×</button></header>
      <div class="track-drawer-content">
        <p class="track-drawer-tip">曲目名称必填，时长可不填；可通过上下按钮调整曲目顺序。</p>
        <div v-if="drawerTracks.length === 0" class="track-empty">暂未添加曲目。</div>
        <article v-for="(track, index) in drawerTracks" :key="track.trackNo" class="track-editor-item"><span class="track-no">{{ String(track.trackNo).padStart(2, '0') }}</span><div class="track-editor-fields"><input v-model="track.title" maxlength="100" placeholder="输入曲目名称"><input v-model="track.duration" maxlength="5" placeholder="时长，例如 03:42"></div><div class="track-editor-actions"><button class="track-icon-button" :disabled="index === 0" type="button" title="上移" @click="moveTrack(index, -1)">↑</button><button class="track-icon-button" :disabled="index === drawerTracks.length - 1" type="button" title="下移" @click="moveTrack(index, 1)">↓</button><button class="track-delete-button" type="button" @click="removeTrack(index)">删除</button></div></article>
        <button class="add-track-button" type="button" @click="addTrack">+ 新增一首曲目</button>
      </div>
      <footer class="track-drawer-footer"><button class="secondary" type="button" @click="closeTrackDrawer">取消</button><button class="primary" type="button" @click="saveTrackSettings">保存曲目设置</button></footer>
    </aside>
  </div>

  <div v-if="reviewDialogOpen" class="review-dialog-mask" @click.self="closeReviewDialog">
    <section class="review-dialog" role="dialog" aria-modal="true" aria-label="提交审核确认">
      <h2>提交审核前确认</h2>
      <p>检测到《{{ reviewTargetAlbum?.name }}》有正在编辑的内容。</p>
      <p class="review-dialog-tip">你可以保存当前修改后提交，也可以丢弃修改并提交原来的版本。</p>
      <p v-if="reviewDialogError" class="review-dialog-error">{{ reviewDialogError }}</p>
      <div class="review-dialog-actions">
        <button class="secondary" :disabled="reviewSubmitting" @click="closeReviewDialog">取消</button>
        <button class="secondary" :disabled="reviewSubmitting" @click="submitOriginalVersion">不保存，提交原版本</button>
        <button class="primary" :disabled="reviewSubmitting" @click="saveAndSubmitReview">{{ reviewSubmitting ? '提交中…' : '保存修改并提交审核' }}</button>
      </div>
    </section>
  </div>
</template>
