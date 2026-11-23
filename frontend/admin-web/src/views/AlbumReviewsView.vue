<script setup>
import { onMounted, ref } from 'vue'
import AdminLayout from '../components/AdminLayout.vue'
import { approveAlbum, getPendingAlbums, rejectAlbum } from '../api/admin'
import { shouldCollapseDescription } from '../../../shared/album-description'

const albums = ref([])
const errorMessage = ref('')
const successMessage = ref('')
const rejectId = ref(null)
const rejectReason = ref('')
const processingId = ref(null)
const trackDrawerOpen = ref(false)
const selectedAlbum = ref(null)
const expandedDescriptionIds = ref(new Set())

async function loadAlbums() {
  errorMessage.value = ''
  try {
    albums.value = (await getPendingAlbums(listPage.value)).data
  } catch (error) {
    errorMessage.value = error.message
  }
}

function openTrackDrawer(album) {
  selectedAlbum.value = album
  trackDrawerOpen.value = true
}

function closeTrackDrawer() {
  trackDrawerOpen.value = false
  selectedAlbum.value = null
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

async function approve(album) {
  if (!window.confirm(`确认通过《${album.name}》的专辑审核吗？`)) return
  processingId.value = album.id
  errorMessage.value = ''
  successMessage.value = ''
  try {
    await approveAlbum(album.id)
    successMessage.value = `《${album.name}》已审核通过`
    await loadAlbums()
  } catch (error) {
    errorMessage.value = error.message
  } finally {
    processingId.value = null
  }
}

function startReject(album) {
  rejectId.value = album.id
  rejectReason.value = ''
  successMessage.value = ''
}

function cancelReject() {
  rejectId.value = null
  rejectReason.value = ''
}

async function confirmReject() {
  if (!rejectReason.value.trim()) {
    errorMessage.value = '请填写驳回原因'
    return
  }
  processingId.value = rejectId.value
  errorMessage.value = ''
  try {
    await rejectAlbum(rejectId.value, rejectReason.value.trim())
    successMessage.value = '专辑审核已驳回'
    cancelReject()
    await loadAlbums()
  } catch (error) {
    errorMessage.value = error.message
  } finally {
    processingId.value = null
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
  <AdminLayout>
    <main class="content">
      <div class="page-title">
        <div><h1>专辑审核</h1><p>审核商家提交的实体专辑；通过后的专辑才能用于创建抢购活动。</p></div>
        <button class="outline" @click="loadAlbums">刷新列表</button>
      </div>

      <p v-if="successMessage" class="notice">{{ successMessage }}</p>
      <p v-if="errorMessage" class="error">{{ errorMessage }}</p>

      <section class="card">
        <table v-if="albums.length" class="review-table">
          <thead><tr><th>专辑</th><th>歌手或团体</th><th>专辑简介</th><th>封面</th><th>曲目</th><th>提交时间</th><th>操作</th></tr></thead>
          <tbody>
            <tr v-for="album in albums" :key="album.id">
              <td><strong>{{ album.name }}</strong><small>专辑编号 #{{ album.id }}</small></td>
              <td>{{ album.artistName }}</td>
              <td class="album-description-cell"><p class="review-album-description" :class="{ 'is-collapsed': shouldCollapseDescription(album.description) && !isDescriptionExpanded(album) }">{{ album.description }}</p><button v-if="shouldCollapseDescription(album.description)" class="description-toggle" type="button" @click="toggleDescription(album)">{{ isDescriptionExpanded(album) ? '收起' : '展开' }}</button></td>
              <td><a v-if="album.coverUrl" :href="album.coverUrl" target="_blank" rel="noreferrer">查看封面</a><span v-else>未填写</span></td>
              <td><button class="track-review-link" type="button" @click="openTrackDrawer(album)">共 {{ album.tracks?.length || 0 }} 首<br>查看曲目</button></td>
              <td>{{ album.createdAt?.replace('T', ' ') }}</td>
              <td>
                <div class="actions album-review-actions"><button class="review-action approve-button" :disabled="processingId === album.id" @click="approve(album)">通过</button><button class="review-action reject-button" :disabled="processingId === album.id" @click="startReject(album)">驳回</button></div>
                <div v-if="rejectId === album.id" class="reject-box" style="margin-top: 12px">
                  <strong>填写驳回原因</strong>
                  <textarea v-model="rejectReason" maxlength="500" placeholder="例如：请补充专辑版本和包含内容说明"></textarea>
                  <div class="reject-actions"><button class="outline" @click="cancelReject">取消</button><button class="primary warning" :disabled="processingId === album.id" @click="confirmReject">确认驳回</button></div>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
        <div v-else class="empty">当前没有待审核专辑。</div>
      </section>
    </main>

    <div v-if="trackDrawerOpen" class="admin-track-drawer-mask" @click.self="closeTrackDrawer">
      <aside class="admin-track-drawer">
        <header class="admin-track-drawer-header"><div><span>TRACKLIST REVIEW</span><h2>专辑曲目</h2><p>{{ selectedAlbum?.name }}</p></div><button class="admin-drawer-close" @click="closeTrackDrawer">×</button></header>
        <div class="admin-track-drawer-content">
          <p v-if="!selectedAlbum?.tracks?.length" class="admin-track-empty">该专辑未设置曲目。</p>
          <ol v-else class="admin-track-list"><li v-for="track in selectedAlbum.tracks" :key="track.trackNo"><span class="admin-track-no">{{ String(track.trackNo).padStart(2, '0') }}</span><strong>{{ track.title }}</strong><span>{{ track.duration || '—' }}</span></li></ol>
        </div>
        <footer class="admin-track-drawer-footer"><button class="primary" @click="closeTrackDrawer">关闭</button></footer>
      </aside>
    </div>
  </AdminLayout>
</template>
