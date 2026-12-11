<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { getActivityList } from '../../api/activity'
import { createActivityList } from '../../utils/activity-list'

const keyword = ref('')
const state = reactive({ items: [], loading: false, loadingMore: false, error: '', page: 0, totalPages: 0, total: 0, keyword: '' })
const list = createActivityList(state, getActivityList)
const hasMore = computed(() => state.page + 1 < state.totalPages)
const labels = {
  NOT_STARTED: '即将开售',
  ON_SALE: '进行中',
  SOLD_OUT: '已售罄',
  STOCK_UNAVAILABLE: '库存暂不可用',
  ENDED: '活动已结束',
}
function search() { list.search(keyword.value) }
function clearSearch() { keyword.value = ''; search() }
function formatDate(value) { return value ? String(value).replace('T', ' ').slice(0, 16) : '--' }
function formatPrice(value) { return value == null || !Number.isFinite(Number(value)) ? '--' : Number(value).toFixed(2) }
onMounted(search)
</script>

<template>
  <main class="fan-page">
    <div class="shell">
      <header class="fan-nav">
        <RouterLink class="brand" to="/activity"><i class="record-mark" /> LAST</RouterLink>
        <RouterLink class="profile-link" to="/profile">返回我的</RouterLink>
      </header>
      <section class="list-heading">
        <div><h1>活动列表</h1><p>发现即将开售和正在进行的专辑活动</p></div>
        <span v-if="!state.loading && !state.error" class="count">{{ state.total }} 场</span>
      </section>
      <form class="search" role="search" @submit.prevent="search">
        <label class="search-field"><span class="visually-hidden">搜索活动、专辑或歌手</span><input v-model="keyword" type="search" maxlength="100" placeholder="搜索活动、专辑或歌手"></label>
        <button type="submit">搜索</button>
      </form>
      <p v-if="state.error" class="list-error" role="alert">{{ state.error }} <button type="button" @click="state.items.length ? list.loadMore() : search()">重试</button></p>
      <div v-if="state.loading" class="activity-loading">正在加载活动…</div>
      <section v-else-if="!state.items.length && !state.error" class="empty" aria-live="polite">
        <div class="record" aria-hidden="true"><span /></div>
        <template v-if="state.keyword"><h2>没有找到相关活动</h2><p>换一个活动名称、专辑名称或歌手名称试试</p><button type="button" @click="clearSearch">查看全部活动</button></template>
        <template v-else><h2>暂无活动</h2><p>当前没有进行中或即将开始的活动<br>敬请期待下一场发售</p><button type="button" @click="search">刷新活动</button></template>
      </section>
      <template v-else-if="state.items.length">
        <div class="list">
          <RouterLink v-for="item in state.items" :key="item.activityId" class="card" :to="`/activity/${item.activityId}`">
            <div class="cover"><img v-if="item.coverUrl" :src="item.coverUrl" :alt="`${item.albumName}封面`"><div v-else class="cover-placeholder"><span>LAST</span></div><span class="status" :class="item.saleStatus">{{ labels[item.saleStatus] || '状态未知' }}</span></div>
            <div class="card-content">
              <div class="card-top"><h2>{{ item.albumName }}</h2></div>
              <p>{{ item.artistName }}</p><p>{{ item.activityName }}</p>
              <div class="card-bottom"><strong>¥{{ formatPrice(item.price) }}</strong><span>{{ item.saleStatus === 'NOT_STARTED' ? '开售' : '结束' }}：{{ formatDate(item.saleStatus === 'NOT_STARTED' ? item.saleStartTime : item.saleEndTime) }}</span></div>
            </div>
          </RouterLink>
        </div>
        <button v-if="hasMore" type="button" class="more" :disabled="state.loadingMore" @click="list.loadMore">{{ state.loadingMore ? '加载中…' : '加载更多' }}</button>
        <p v-else class="list-end">已显示全部活动</p>
      </template>
    </div>
  </main>
</template>

<style scoped>
.list-heading { display:flex; align-items:flex-end; justify-content:space-between; gap:12px; margin:4px 2px 20px; }
.list-heading h1 { margin:0 0 7px; color:#1a2a42; font-size:27px; }
.list-heading p { margin:0; color:#71809a; font-size:13px; line-height:1.5; }
.count { flex-shrink:0; padding:6px 10px; border-radius:20px; color:#40516e; background:#e7ebf1; font-size:12px; font-weight:700; }
.search { display:flex; gap:8px; margin-bottom:18px; }
.search-field { flex:1; min-width:0; }
.search input { width:100%; height:46px; padding:0 14px; border:1px solid #d9dde4; border-radius:10px; background:#fff; }
.search input:focus { outline:3px solid rgba(64,81,110,.2); border-color:#40516e; }
.search button, .empty button { border:0; border-radius:10px; padding:0 18px; color:#fff; background:#40516e; font-weight:700; }
.list { display:grid; grid-template-columns:repeat(2, minmax(0, 1fr)); gap:12px; align-items:stretch; }
.card { display:flex; min-width:0; flex-direction:column; overflow:hidden; border:1px solid #dfe5ed; border-radius:14px; color:inherit; background:#fff; text-decoration:none; box-shadow:0 6px 18px rgba(44,53,69,.04); }
.card:focus-visible, button:focus-visible { outline:3px solid #ed7269; outline-offset:3px; }
.cover { position:relative; width:100%; aspect-ratio:1; overflow:hidden; background:#e7ebf1; }
.cover img { display:block; width:100%; height:100%; object-fit:cover; }
.cover-placeholder { display:grid; width:100%; height:100%; place-items:center; background:repeating-radial-gradient(circle,#40516e 0 6px,#536581 7px 8px); }
.cover-placeholder span { display:grid; width:34px; height:34px; place-items:center; border-radius:50%; color:#fff; background:#ed7269; font-size:9px; font-weight:800; }
.card-content { display:flex; flex:1; min-width:0; flex-direction:column; padding:11px 11px 12px; }
.card-top { display:flex; align-items:flex-start; justify-content:space-between; gap:8px; }
.card-top h2 { display:-webkit-box; min-width:0; margin:0; overflow:hidden; color:#1a2a42; font-size:15px; line-height:1.4; -webkit-line-clamp:2; -webkit-box-orient:vertical; overflow-wrap:anywhere; }
.status { position:absolute; top:8px; left:8px; padding:4px 8px; border-radius:12px; color:#727e90; background:#eef0f3; font-size:10px; font-weight:700; }
.status.NOT_STARTED { color:#40516e; background:#e9edf4; }.status.ON_SALE { color:#247d55; background:#e2f4e9; }
.card-content p { margin:5px 0 0; overflow:hidden; color:#71809a; font-size:12px; text-overflow:ellipsis; white-space:nowrap; }
.card-bottom { display:flex; flex-direction:column; align-items:flex-start; gap:5px; margin-top:auto; padding-top:12px; }
.card-bottom strong { color:#e45f57; font-size:15px; }.card-bottom span { color:#8290a4; font-size:11px; }
.list-error { color:#c84c47; font-size:13px; }.list-error button { border:0; color:#40516e; background:transparent; text-decoration:underline; }
.more { width:100%; min-height:44px; margin-top:16px; border:1px solid #d9dde4; border-radius:10px; color:#40516e; background:#fff; font-weight:700; }
.more:disabled { opacity:.6; cursor:not-allowed; }.list-end { margin:18px 0 0; color:#98a2b1; text-align:center; font-size:12px; }
.empty { display:flex; min-height:380px; flex-direction:column; align-items:center; justify-content:center; padding:42px 24px; border:1px solid #dfe5ed; border-radius:16px; background:#fff; text-align:center; }
.record { display:grid; width:112px; height:112px; place-items:center; border:8px solid #e7ebf1; border-radius:50%; background:repeating-radial-gradient(circle,#40516e 0 4px,#536581 5px 6px); box-shadow:0 8px 18px rgba(44,53,69,.12); }
.record span { width:32px; height:32px; border:10px solid #ed7269; border-radius:50%; background:#fff; }
.empty h2 { margin:25px 0 10px; color:#1a2a42; font-size:22px; }.empty p { margin:0; color:#71809a; font-size:14px; line-height:1.8; }.empty button { margin-top:26px; padding:10px 24px; }
.visually-hidden { position:absolute; width:1px; height:1px; overflow:hidden; clip:rect(0,0,0,0); white-space:nowrap; }
@media(max-width:360px) { .list { gap:9px; }.card-content { padding:9px; }.card-top h2 { font-size:14px; } }
</style>
