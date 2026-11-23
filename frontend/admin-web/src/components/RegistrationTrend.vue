<script setup>
import { computed } from 'vue'
const props = defineProps({ data: { type: Array, required: true } })
const maxValue = computed(() => Math.max(1, ...props.data.flatMap((day) => [day.users, day.merchants])))
const x = (index) => 40 + index * 110
const y = (value) => 180 - (value / maxValue.value) * 140
const points = (key) => props.data.map((day, index) => `${x(index)},${y(day[key])}`).join(' ')
</script>
<template>
  <div class="trend-legend"><span><i class="dot users"></i>新增粉丝用户</span><span><i class="dot merchants"></i>新增商家申请</span></div>
  <div class="chart-scroll">
    <svg class="trend-chart" viewBox="0 0 740 220" role="img" aria-label="最近七天新增粉丝用户和商家申请数量折线图">
      <line v-for="level in 5" :key="level" x1="40" x2="700" :y1="40 + (level - 1) * 35" :y2="40 + (level - 1) * 35" stroke="#e7ecf2" stroke-dasharray="4 5" />
      <polyline :points="points('users')" fill="none" stroke="#405a81" stroke-width="3" stroke-linecap="round" stroke-linejoin="round" />
      <polyline :points="points('merchants')" fill="none" stroke="#eb7468" stroke-width="3" stroke-linecap="round" stroke-linejoin="round" />
      <g v-for="(day, index) in data" :key="day.date">
        <circle :cx="x(index)" :cy="y(day.users)" r="5" fill="#405a81"><title>{{ day.date }} 新增粉丝用户：{{ day.users }}</title></circle>
        <circle :cx="x(index)" :cy="y(day.merchants)" r="5" fill="#eb7468"><title>{{ day.date }} 新增商家申请：{{ day.merchants }}</title></circle>
        <text :x="x(index)" y="207" text-anchor="middle" fill="#788ba3" font-size="12">{{ day.date.slice(5) }}</text>
      </g>
    </svg>
  </div>
  <div class="trend-values" aria-label="每日新增数量"><div v-for="day in data" :key="day.date"><span>{{ day.date.slice(5) }}</span><strong>用户 {{ day.users }} · 商家 {{ day.merchants }}</strong></div></div>
</template>
<style scoped>
.trend-legend { display:flex; flex-wrap:wrap; gap:20px; color:#667b95; font-size:14px; margin:22px 0 6px; }
.trend-legend span { display:flex; align-items:center; gap:8px; }
.dot { width:9px; height:9px; border-radius:50%; display:inline-block; }
.users { background:#405a81; } .merchants { background:#eb7468; }
.chart-scroll { overflow-x:auto; }
.trend-chart { display:block; width:100%; min-width:560px; max-height:300px; }
.trend-values { display:grid; grid-template-columns:repeat(auto-fit,minmax(130px,1fr)); gap:8px; margin-top:12px; }
.trend-values div { background:#f6f8fb; border-radius:8px; padding:10px; font-size:12px; color:#73849a; }
.trend-values span,.trend-values strong { display:block; } .trend-values strong { margin-top:5px; color:#405475; font-size:12px; }
</style>
