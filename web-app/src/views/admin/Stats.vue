<template>
  <div v-loading="loading">
    <el-row :gutter="16">
      <el-col :span="6">
        <el-card class="stat-card" shadow="hover">
          <div class="stat-num">{{ stats.userCount ?? 0 }}</div>
          <div class="stat-label">平台总用户</div>
        </el-card>
      </el-col>
      <el-col :span="6">
        <el-card class="stat-card" shadow="hover">
          <div class="stat-num">{{ stats.studentCount ?? 0 }}</div>
          <div class="stat-label">学生用户</div>
        </el-card>
      </el-col>
      <el-col :span="6">
        <el-card class="stat-card" shadow="hover">
          <div class="stat-num">{{ stats.teacherCount ?? 0 }}</div>
          <div class="stat-label">老师用户（管理员 {{ stats.adminCount ?? 0 }}）</div>
        </el-card>
      </el-col>
      <el-col :span="6">
        <el-card class="stat-card" shadow="hover">
          <div class="stat-num">{{ stats.todayNewUsers ?? 0 }}</div>
          <div class="stat-label">今日新增用户</div>
        </el-card>
      </el-col>
    </el-row>

    <el-row :gutter="16" class="row-second">
      <el-col :span="6">
        <el-card class="stat-card clickable" shadow="hover" @click="$router.push('/admin/orders')">
          <div class="stat-num">{{ stats.orderCount ?? 0 }}</div>
          <div class="stat-label">平台总订单</div>
        </el-card>
      </el-col>
      <el-col :span="6">
        <el-card class="stat-card clickable" shadow="hover" @click="$router.push({ path: '/admin/orders', query: { status: '0' } })">
          <div class="stat-num">{{ stats.pendingOrderCount ?? 0 }}</div>
          <div class="stat-label">待确认订单（全部待老师接单）</div>
        </el-card>
      </el-col>
      <el-col :span="6">
        <el-card class="stat-card clickable" shadow="hover" @click="$router.push('/admin/tutor-audit')">
          <div class="stat-num">{{ stats.onlineTutorCount ?? 0 }}</div>
          <div class="stat-label">已上架家教（待审核 {{ stats.pendingTutorCount ?? 0 }}）</div>
        </el-card>
      </el-col>
      <el-col :span="6">
        <el-card class="stat-card" shadow="hover">
          <div class="stat-num">¥{{ Number(stats.totalIncome ?? 0).toFixed(2) }}</div>
          <div class="stat-label">累计成交额（已完成 {{ stats.finishedOrderCount ?? 0 }} 单）</div>
        </el-card>
      </el-col>
    </el-row>

    <el-row :gutter="16" class="row-second">
      <el-col :span="6">
        <el-card class="stat-card clickable" shadow="hover" @click="$router.push('/admin/complaints')">
          <div class="stat-num">{{ stats.pendingComplaints ?? 0 }}</div>
          <div class="stat-label">待处理投诉</div>
        </el-card>
      </el-col>
      <el-col :span="6">
        <el-card class="stat-card clickable" shadow="hover" @click="$router.push('/admin/violations')">
          <div class="stat-num">{{ stats.violationCount ?? 0 }}</div>
          <div class="stat-label">有效违规记录</div>
        </el-card>
      </el-col>
      <el-col :span="6">
        <el-card class="stat-card" shadow="hover">
          <div class="stat-num">{{ stats.cancelledOrderCount ?? 0 }}</div>
          <div class="stat-label">已取消订单</div>
        </el-card>
      </el-col>
      <el-col :span="6">
        <el-card class="stat-card clickable" shadow="hover" @click="$router.push('/admin/pending-orders')">
          <div class="stat-num">{{ stats.pendingInterventionCount ?? 0 }}</div>
          <div class="stat-label">待介入订单（超过 T3 时限）→</div>
        </el-card>
      </el-col>
    </el-row>

    <el-row :gutter="16" class="row-second">
      <el-col :span="10">
        <el-card class="chart-card">
          <template #header><span class="chart-title">订单状态分布（平台全部订单）</span></template>
          <div v-if="stats.statusDistribution && stats.statusDistribution.length" class="status-list">
            <div
              v-for="s in stats.statusDistribution"
              :key="s.status"
              class="status-row"
              @click="goOrders(s.status)"
            >
              <span class="status-name">{{ s.name }}</span>
              <el-progress
                :percentage="statusPercent(s.count)"
                :stroke-width="12"
                :show-text="false"
                class="status-bar"
              />
              <span class="status-count">{{ s.count }} 单（{{ statusPercent(s.count) }}%）</span>
            </div>
          </div>
          <el-empty v-else description="暂无订单数据" :image-size="60" />
        </el-card>
      </el-col>
      <el-col :span="14">
        <el-card class="chart-card">
          <template #header><span class="chart-title">近30天平台趋势（新增用户与订单）</span></template>
          <div ref="trendRef" class="chart"></div>
        </el-card>
      </el-col>
    </el-row>

    <el-row :gutter="16" class="row-second">
      <el-col :span="10">
        <el-card class="chart-card">
          <template #header><span class="chart-title">学科分布（平台全部订单）</span></template>
          <div v-if="subjectDistribution.length" ref="subjectRef" class="chart"></div>
          <el-empty v-else description="暂无学科订单数据" :image-size="60" />
        </el-card>
      </el-col>
      <el-col :span="14">
        <el-card class="chart-card">
          <template #header><span class="chart-title">老师完课排行 Top5（已完成订单）</span></template>
          <div v-if="topTutors.length" class="rank-list">
            <div v-for="(t, idx) in topTutors" :key="t.tutorId ?? 'unknown'" class="rank-row">
              <span :class="['rank-no', idx < 3 ? 'rank-no-top' : '']">{{ idx + 1 }}</span>
              <span class="rank-name">{{ t.tutorName || '老师' }}</span>
              <span class="rank-finished">{{ t.finishedCount }} 单完课</span>
              <span class="rank-income">累计 ¥{{ Number(t.totalIncome ?? 0).toFixed(2) }}</span>
            </div>
          </div>
          <el-empty v-else description="暂无完课数据" :image-size="60" />
        </el-card>
      </el-col>
    </el-row>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue';
import { useRouter } from 'vue-router';
import { ElMessage } from 'element-plus';
import * as echarts from 'echarts';
import { getStats, type StatsVO } from '@tutor-platform/frontend-common';

const router = useRouter();
const loading = ref(false);
const stats = ref<StatsVO>({ userCount: 0, tutorCount: 0, orderCount: 0, finishedOrderCount: 0 });
const trendRef = ref<HTMLElement>();
const subjectRef = ref<HTMLElement>();
let trendChart: echarts.ECharts | null = null;
let subjectChart: echarts.ECharts | null = null;

const subjectDistribution = computed(() => stats.value.subjectDistribution ?? []);
const topTutors = computed(() => stats.value.topTutorsByFinished ?? []);

function statusPercent(count: number): number {
  const total = stats.value.orderCount || 0;
  if (!total) return 0;
  return Math.round((count / total) * 100);
}

function goOrders(status: number) {
  router.push({ path: '/admin/orders', query: { status: String(status) } });
}

function initTrend() {
  if (!trendRef.value) return;
  trendChart = echarts.init(trendRef.value);
  const trend = stats.value.trend || [];
  trendChart.setOption({
    tooltip: { trigger: 'axis' },
    legend: { data: ['新增用户', '新增订单'], top: 0 },
    grid: { left: 45, right: 20, top: 40, bottom: 45 },
    xAxis: {
      type: 'category',
      data: trend.map((t) => t.date.slice(5)),
      axisLabel: { color: '#666', rotate: 40 },
    },
    yAxis: { type: 'value', minInterval: 1, splitLine: { lineStyle: { color: '#f0f0f0' } } },
    series: [
      {
        name: '新增用户', type: 'line', smooth: true, symbol: 'circle', symbolSize: 6,
        data: trend.map((t) => t.users), itemStyle: { color: '#3b82f6' },
      },
      {
        name: '新增订单', type: 'line', smooth: true, symbol: 'circle', symbolSize: 6,
        data: trend.map((t) => t.orders), itemStyle: { color: '#10b981' },
      },
    ],
  });
}

function initSubjectChart() {
  if (!subjectRef.value || subjectDistribution.value.length === 0) return;
  subjectChart = echarts.init(subjectRef.value);
  const palette = ['#3b82f6', '#10b981', '#06b6d4', '#60a5fa', '#34d399', '#38bdf8', '#93c5fd', '#6ee7b7'];
  const items = subjectDistribution.value;
  subjectChart.setOption({
    color: palette,
    tooltip: {
      trigger: 'item',
      formatter: (p: { name: string; value: number; dataIndex: number }) => {
        const it = items[p.dataIndex];
        return `${p.name}<br/>订单数：${p.value} 单<br/>完课数：${it?.finishedCount ?? 0} 单`;
      },
    },
    legend: { type: 'scroll', bottom: 0, textStyle: { color: '#666' } },
    series: [
      {
        name: '学科分布',
        type: 'pie',
        radius: ['42%', '68%'],
        center: ['50%', '45%'],
        avoidLabelOverlap: true,
        label: { formatter: '{b} {c}单', color: '#475569' },
        data: items.map((s) => ({ name: s.subjectName || '未知科目', value: s.orderCount })),
      },
    ],
  });
}

function handleResize() {
  trendChart?.resize();
  subjectChart?.resize();
}

onMounted(async () => {
  loading.value = true;
  try {
    stats.value = await getStats();
    await nextTick();
    initTrend();
    initSubjectChart();
    window.addEventListener('resize', handleResize);
  } catch (e) {
    ElMessage.error((e as Error).message);
  } finally {
    loading.value = false;
  }
});

onBeforeUnmount(() => {
  window.removeEventListener('resize', handleResize);
  trendChart?.dispose();
  subjectChart?.dispose();
  trendChart = null;
  subjectChart = null;
});
</script>

<style scoped>
.stat-card { text-align: center; padding: 10px 0; border-radius: 12px; border: none; }
.stat-card.clickable { cursor: pointer; transition: transform 0.2s; }
.stat-card.clickable:hover { transform: translateY(-2px); }
.stat-num { font-size: 30px; font-weight: 700; color: #409eff; }
.stat-label { color: #909399; margin-top: 6px; font-size: 13px; }
.row-second { margin-top: 16px; }
.chart-card { border-radius: 12px; border: none; }
.chart-title { font-weight: 600; color: #1f2d3d; }
.chart { height: 280px; }
.status-list { padding: 4px 0; }
.status-row {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px 6px;
  border-radius: 6px;
  cursor: pointer;
  font-size: 13px;
}
.status-row:hover { background: #f5f7fa; }
.status-name { width: 70px; color: #475569; flex-shrink: 0; }
.status-bar { flex: 1; }
.status-count { width: 120px; text-align: right; color: #606266; flex-shrink: 0; }
.rank-list { padding: 4px 0; }
.rank-row {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 10px 8px;
  border-radius: 6px;
  font-size: 13px;
}
.rank-row:hover { background: #f5f7fa; }
.rank-no {
  width: 24px;
  height: 24px;
  line-height: 24px;
  text-align: center;
  border-radius: 50%;
  background: #eef2f7;
  color: #64748b;
  font-weight: 600;
  flex-shrink: 0;
}
.rank-no-top { background: #dbeafe; color: #2563eb; }
.rank-name { flex: 1; color: #1f2d3d; font-weight: 500; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.rank-finished { width: 90px; color: #10b981; flex-shrink: 0; }
.rank-income { width: 130px; text-align: right; color: #606266; flex-shrink: 0; }
</style>