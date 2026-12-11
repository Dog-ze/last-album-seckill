<script setup>
import { onMounted, onBeforeUnmount, ref } from 'vue'
const props = defineProps({ fetchPage: { type: Function, required: true } })
const items = ref([])
const page = ref(0)
const more = ref(false)
const error = ref('')
const busy = ref(false)
let timer
async function load(target = page.value) {
  if (busy.value) return
  busy.value = true
  try {
    const { data } = await props.fetchPage(target)
    items.value = data.items
    more.value = data.hasMore
    page.value = target
    error.value = ''
  } catch {
    error.value = '转交通知加载失败'
  } finally {
    busy.value = false
  }
}
onMounted(() => {
  load()
  timer = setInterval(() => { if (!document.hidden && page.value === 0) load() }, 30000)
})
onBeforeUnmount(() => clearInterval(timer))
</script>

<template>
  <section v-if="items.length || error" class="transfer-notices" aria-label="退款转交通知">
    <strong>退款转交通知</strong>
    <p v-for="notice in items" :key="notice.id">
      {{ notice.content }} <time>{{ notice.createdAt?.replace('T', ' ').slice(0, 19) }}</time>
    </p>
    <p v-if="error">{{ error }} <button :disabled="busy" @click="load()">重试</button></p>
    <button v-if="page" :disabled="busy" @click="load(page - 1)">上一页</button>
    <button v-if="more" :disabled="busy" @click="load(page + 1)">下一页</button>
  </section>
</template>

<style scoped>
.transfer-notices { margin: 12px 0; padding: 14px 18px; border-left: 3px solid #40516e; border-radius: 8px; background: #f8fafc; }
.transfer-notices p { margin: 8px 0 0; overflow-wrap: anywhere; }
.transfer-notices time { font-size: .85em; color: #526077; white-space: nowrap; }
</style>
