<script setup>
import { ref, onMounted } from 'vue'
import AdminLayout from '../components/AdminLayout.vue'
import request from '../api/request'
const rows = ref([])
const page = ref(0)
const busy = ref(false)
const error = ref('')
const message = ref('')
const reason = ref('')
async function load() {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try { rows.value = (await request.get('/admin/recovery', { params: { page: page.value } })).data.requests }
  catch (e) { error.value = e.message }
  finally { busy.value = false }
}
async function close(row) {
  if (busy.value || !reason.value.trim()) return
  busy.value = true
  error.value = ''; message.value = ''
  try {
    const result = await request.post(`/admin/recovery/activities/${encodeURIComponent(row.activityId)}/close`, { reason: reason.value.trim() })
    message.value = result.message
    rows.value = rows.value.filter(r => r.activityId !== row.activityId)
  } catch (e) { error.value = e.message }
  finally { busy.value = false }
}
async function turn(delta) { page.value = Math.max(0, page.value + delta); await load() }
onMounted(load)
</script>
<template>
  <AdminLayout>
    <main class="content recovery-page">
      <div class="page-title">
        <div><h1>异常请求核对</h1><p>核对待处理的购买请求，确认库存与资格一致后结案。</p></div>
        <button class="outline refresh-button" type="button" :disabled="busy" @click="load">{{ busy ? '处理中…' : '刷新列表' }}</button>
      </div>

      <p v-if="error" class="error recovery-error" role="alert">{{ error }}</p>
      <p v-if="message" class="notice" role="status">{{ message }}</p>

      <section class="card recovery-panel" aria-labelledby="review-note-title">
        <div class="section-title"><div><h2 id="review-note-title">核对说明</h2><p>请先开启活动维护并核对库存。库存、资格与有效订单一致后，将统一结案本活动的全部待核对请求（包括其他页的记录）。</p></div></div>
        <label class="field reason-field" for="recovery-reason"><span>处理原因</span>
          <textarea id="recovery-reason" v-model="reason" maxlength="200" rows="3" placeholder="填写已核对的情况与处理原因" :disabled="busy" aria-describedby="reason-help"></textarea>
        </label>
        <div id="reason-help" class="field-help"><span>结案前必须填写说明，核对不一致时会显示具体原因。</span><span>{{ reason.length }} / 200</span></div>
      </section>

      <section class="card recovery-panel" aria-labelledby="request-list-title" :aria-busy="busy">
        <div class="section-title"><div><h2 id="request-list-title">待核对请求</h2><p>每页最多显示 50 条待核对请求。</p></div><span class="count-badge">本页 {{ rows.length }} 条</span></div>
        <div v-if="busy && !rows.length" class="empty" role="status">正在加载请求…</div>
        <div v-else-if="!rows.length" class="empty">{{ error ? '请求列表暂时无法加载，请点击刷新重试。' : '本页没有待核对请求。' }}</div>
        <div v-else class="table-scroll">
          <table class="review-table recovery-table"><thead><tr><th>请求编号</th><th>活动</th><th>用户</th><th>异常原因</th><th>操作</th></tr></thead>
            <tbody><tr v-for="row in rows" :key="row.requestId">
              <td class="request-id">{{ row.requestId }}</td><td>#{{ row.activityId }}</td><td>#{{ row.userId }}</td>
              <td class="failure-reason">{{ row.recoveryError || '暂无异常说明' }}</td>
              <td><button class="primary close-request" type="button" :disabled="busy || !reason.trim() || row.status !== 'COMPENSATING'" @click="close(row)">本活动核对结案</button></td>
            </tr></tbody>
          </table>
        </div>
        <nav class="pagination" aria-label="异常请求分页"><span>第 {{ page + 1 }} 页</span><div class="actions">
          <button class="outline" type="button" :disabled="busy || page === 0" @click="turn(-1)">上一页</button>
          <button class="outline" type="button" :disabled="busy || rows.length < 50" @click="turn(1)">下一页</button>
        </div></nav>
      </section>
    </main>
  </AdminLayout>
</template>

<style scoped>
.page-title { gap: 20px; }
.page-title p { line-height: 1.7; }
.recovery-panel + .recovery-panel { margin-top: 22px; }
.section-title { display: flex; justify-content: space-between; align-items: flex-start; gap: 16px; margin-bottom: 18px; }
.section-title h2 { margin: 0; color: #26374d; font-size: 18px; }
.section-title p { margin: 8px 0 0; color: #77859a; font-size: 13px; line-height: 1.7; }
.refresh-button { flex-shrink: 0; min-height: 40px; padding: 0 15px; border-radius: 10px; background: #f7f9fc; color: #405674; font-size: 13px; font-weight: 700; }
.reason-field { margin-bottom: 8px; }
.reason-field textarea { display: block; width: 100%; min-height: 94px; padding: 12px; border: 1px solid #dce2ea; border-radius: 8px; background: #fff; color: #40516e; line-height: 1.6; resize: vertical; }
.reason-field textarea::placeholder { color: #98a4b3; }
.reason-field textarea:focus { outline: none; border-color: #e5665c; box-shadow: 0 0 0 3px rgba(229, 102, 92, .12); }
.field-help { display: flex; justify-content: space-between; gap: 16px; color: #8b97a7; font-size: 12px; line-height: 1.6; }
.field-help > :last-child { flex-shrink: 0; }
.count-badge { flex-shrink: 0; padding: 6px 10px; border-radius: 999px; background: #edf1f6; color: #65748a; font-size: 12px; }
.table-scroll { overflow-x: auto; }
.recovery-table { min-width: 780px; table-layout: fixed; }
.recovery-table th:first-child { width: 26%; }
.recovery-table th:nth-child(2), .recovery-table th:nth-child(3) { width: 9%; }
.recovery-table th:last-child { width: 164px; }
.recovery-table td { color: #52637a; line-height: 1.6; }
.request-id { font-family: ui-monospace, Consolas, monospace; font-size: 12px; overflow-wrap: anywhere; }
.failure-reason { white-space: pre-wrap; overflow-wrap: anywhere; }
.close-request { min-height: 36px; padding: 0 13px; border-radius: 8px; white-space: nowrap; font-size: 13px; }
.pagination { display: flex; justify-content: space-between; align-items: center; gap: 16px; margin-top: 20px; padding-top: 18px; border-top: 1px solid #e8edf3; color: #7e8b9c; font-size: 13px; }
.pagination button { min-height: 36px; padding: 0 14px; border-radius: 8px; color: #405674; background: #f7f9fc; font-weight: 600; }
.outline:hover:not(:disabled) { border-color: #aebed3; background: #edf2f8; }
button:disabled { opacity: .55; cursor: not-allowed; }
button:focus-visible { outline: 3px solid rgba(64, 86, 116, .3); outline-offset: 2px; }
.recovery-error { padding: 12px 14px; border-left: 4px solid #b13544; background: #fff1f2; line-height: 1.6; }
@media (max-width: 1100px) { .page-title { align-items: flex-start; } .field-help { flex-wrap: wrap; gap: 6px; } }
</style>
