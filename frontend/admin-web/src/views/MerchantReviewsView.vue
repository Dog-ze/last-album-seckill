<script setup>
import { onMounted, ref } from 'vue'
import AdminLayout from '../components/AdminLayout.vue'
import { approveMerchant, getPendingMerchants, rejectMerchant } from '../api/admin'

const merchants = ref([])
const errorMessage = ref('')
const successMessage = ref('')
const rejectId = ref(null)
const rejectReason = ref('')
const processingId = ref(null)

async function loadMerchants() {
  errorMessage.value = ''
  try { merchants.value = (await getPendingMerchants(listPage.value)).data } catch (error) { errorMessage.value = error.message }
}
onMounted(loadMerchants)

async function approve(merchant) {
  if (!window.confirm(`确认通过“${merchant.merchantName}”的入驻申请吗？`)) return
  processingId.value = merchant.id
  try { await approveMerchant(merchant.id); successMessage.value = '商家申请已通过'; await loadMerchants() } catch (error) { errorMessage.value = error.message } finally { processingId.value = null }
}
function startReject(merchant) { rejectId.value = merchant.id; rejectReason.value = ''; successMessage.value = '' }
function cancelReject() { rejectId.value = null; rejectReason.value = '' }
async function confirmReject() {
  if (!rejectReason.value.trim()) { errorMessage.value = '请填写驳回原因'; return }
  processingId.value = rejectId.value
  try { await rejectMerchant(rejectId.value, rejectReason.value.trim()); successMessage.value = '商家申请已驳回'; cancelReject(); await loadMerchants() } catch (error) { errorMessage.value = error.message } finally { processingId.value = null }
}
const listPage = ref(0)
const pageChanging = ref(false)
async function changeListPage(delta) {
  if (pageChanging.value) return
  pageChanging.value = true
  listPage.value = Math.max(0, listPage.value + delta)
  try { await loadMerchants() } finally { pageChanging.value = false }
}
</script>

<template>
  <nav aria-label="列表分页" style="display:flex;gap:12px;align-items:center;padding:12px 24px;background:white">
    <button :disabled="listPage === 0 || pageChanging" @click="changeListPage(-1)">上一页</button>
    <span>第 {{ listPage + 1 }} 页 · 每页最多 50 条</span>
    <button :disabled="merchants.length < 50 || pageChanging" @click="changeListPage(1)">下一页</button>
  </nav>
  <AdminLayout><main class="content"><div class="page-title"><div><h1>商家入驻审核</h1><p>当前只显示等待审核的商家申请。</p></div><button class="outline" @click="loadMerchants">刷新列表</button></div>
    <p v-if="successMessage" class="notice">{{ successMessage }}</p><p v-if="errorMessage" class="error">{{ errorMessage }}</p>
    <section class="card"><table v-if="merchants.length" class="review-table"><thead><tr><th>商家</th><th>联系人</th><th>商家简介</th><th>提交时间</th><th>操作</th></tr></thead><tbody>
      <tr v-for="merchant in merchants" :key="merchant.id"><td><strong>{{ merchant.merchantName }}</strong><small>申请编号 #{{ merchant.id }}</small></td><td>{{ merchant.contactName }}<small>{{ merchant.contactPhone }}</small></td><td>{{ merchant.description }}</td><td>{{ merchant.createdAt?.replace('T', ' ') }}</td><td><div class="actions"><button class="primary" :disabled="processingId === merchant.id" @click="approve(merchant)">通过</button><button class="outline" :disabled="processingId === merchant.id" @click="startReject(merchant)">驳回</button></div>
        <div v-if="rejectId === merchant.id" class="reject-box" style="margin-top: 12px"><strong>填写驳回原因</strong><textarea v-model="rejectReason" placeholder="请明确说明需要修改的内容" /><div class="reject-actions"><button class="outline" @click="cancelReject">取消</button><button class="primary warning" :disabled="processingId === merchant.id" @click="confirmReject">确认驳回</button></div></div>
      </td></tr>
    </tbody></table><div v-else class="empty">当前没有待审核商家。</div></section>
  </main></AdminLayout>
</template>
