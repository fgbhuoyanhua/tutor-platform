<template>
  <div class="dashboard">
    <!-- 顶部时间段筛选 -->
    <el-card shadow="never" class="filter-card">
      <div class="filter-row">
        <div class="range-btns">
          <el-radio-group v-model="rangeType" @change="onRangeChange">
            <el-radio-button value="1m">最近1个月</el-radio-button>
            <el-radio-button value="3m">最近3个月</el-radio-button>
            <el-radio-button value="6m">最近6个月</el-radio-button>
            <el-radio-button value="1y">最近1年</el-radio-button>
            <el-radio-button value="custom">自定义时间段</el-radio-button>
          </el-radio-group>
        </div>
        <div v-if="rangeType === 'custom'" class="custom-range">
          <el-date-picker
            v-model="customRange"
            type="daterange"
            value-format="YYYY-MM-DD"
            range-separator="至"
            start-placeholder="开始日期"
            end-placeholder="结束日期"
            style="width: 260px"
          />
          <el-button type="primary" @click="loadDashboard">查询</el-button>
        </div>
        <div class="filter-period">
          <span>统计区间：{{ dash.startDate || '-' }} 至 {{ dash.endDate || '-' }}</span>
          <el-button link type="primary" @click="goOrders({})">查看全部订单 →</el-button>
        </div>
      </div>
    </el-card>

    <!-- 统计卡片（可点击下钻） -->
    <el-row :gutter="16" class="stat-row">
      <el-col :span="6">
        <el-card shadow="hover" class="stat-card clickable" @click="goOrders({})">
          <div class="stat-icon income-icon">¥</div>
          <div class="stat-info">
            <div class="stat-label">累计收入 <span class="drill">查看订单 →</span></div>
            <div class="stat-num">¥{{ Number(dash.totalIncome).toFixed(2) }}</div>
          </div>
        </el-card>
      </el-col>
      <el-col :span="6">
        <el-card shadow="hover" class="stat-card clickable" @click="goOrders({})">
          <div class="stat-icon order-icon">📋</div>
          <div class="stat-info">
            <div class="stat-label">累计订单 <span class="drill">查看订单 →</span></div>
            <div class="stat-num">{{ dash.totalOrders }}</div>
          </div>
        </el-card>
      </el-col>
      <el-col :span="6">
        <el-card shadow="hover" class="stat-card clickable" @click="goOrders({ status: 3 })">
          <div class="stat-icon done-icon">✓</div>
          <div class="stat-info">
            <div class="stat-label">已完成 <span class="drill">查看订单 →</span></div>
            <div class="stat-num">{{ dash.completedOrders }}</div>
          </div>
        </el-card>
      </el-col>
      <el-col :span="6">
        <el-card shadow="hover" class="stat-card clickable" @click="goOrders({ status: 0 })">
          <div class="stat-icon pending-icon">⏳</div>
          <div class="stat-info">
            <div class="stat-label">待确认 <span class="drill">查看订单 →</span></div>
            <div class="stat-num">{{ dash.pendingOrders }}</div>
          </div>
        </el-card>
      </el-col>
    </el-row>

    <!-- 图表区 -->
    <el-row :gutter="16" class="chart-row">
      <el-col :span="14">
        <el-card shadow="never" class="chart-card">
          <template #header>
            <span class="chart-title">收入趋势（{{ dash.startDate || '' }} 至 {{ dash.endDate || '' }}）</span>
          </template>
          <div ref="trendRef" class="chart"></div>
        </el-card>
      </el-col>
      <el-col :span="10">
        <el-card shadow="never" class="chart-card">
          <template #header>
            <span class="chart-title">订单状态分布（点击查看对应订单）</span>
          </template>
          <div ref="pieRef" class="chart pie-chart"></div>
          <div class="status-list">
            <div
              v-for="(s, i) in dash.statusDistribution"
              :key="s.status"
              class="status-item"
              @click="goOrders({ status: s.status })"
            >
              <span class="status-dot" :style="{ background: COLORS[i % COLORS.length] }"></span>
              <span class="status-name">{{ s.statusName }}</span>
              <span class="status-count">{{ s.count }} 单</span>
              <span class="status-go">查看 →</span>
            </div>
          </div>
        </el-card>
      </el-col>
    </el-row>

    <el-row :gutter="16" class="chart-row">
      <el-col :span="24">
        <el-card shadow="never" class="chart-card">
          <template #header>
            <span class="chart-title">学科收入分布（仅已完成订单）</span>
          </template>
          <div ref="barRef" class="chart chart-wide"></div>
        </el-card>
      </el-col>
    </el-row>
  </div>
</template>

<script setup lang="ts">
import { onMounted, onBeforeUnmount, ref, nextTick } from 'vue';
import { useRouter } from 'vue-router';
import { ElMessage } from 'element-plus';
import * as echarts from 'echarts';
import { getTutorDashboard, type TutorDashboardVO, type DashboardQuery } from '@tutor-platform/frontend-common';

const router = useRouter();
const dash = ref<TutorDashboardVO>({
  totalIncome: 0,
  totalOrders: 0,
  completedOrders: 0,
  pendingOrders: 0,
  incomeTrend: [],
  subjectIncome: [],
  statusDistribution: [],
});

type RangeType = '1m' | '3m' | '6m' | '1y' | 'custom';
const rangeType = ref<RangeType>('6m');
const customRange = ref<[string, string] | null>(null);

const trendRef = ref<HTMLElement>();
const pieRef = ref<HTMLElement>();
const barRef = ref<HTMLElement>();
let trendChart: echarts.ECharts | null = null;
let pieChart: echarts.ECharts | null = null;
let barChart: echarts.ECharts | null = null;
let chartsInited = false;

const COLORS = ['#f59e0b', '#3b82f6', '#06b6d4', '#10b981', '#94a3b8', '#ef4444'];

function buildQuery(): DashboardQuery {
  if (rangeType.value === 'custom') {
    if (!customRange.value?.[0] || !customRange.value?.[1]) return {};
    return { startDate: customRange.value[0], endDate: customRange.value[1] };
  }
  // 后端 range 支持 1m/3m/1y；6m 不传 range 走默认近6个月
  if (rangeType.value === '6m') return { range: '' };
  return { range: rangeType.value };
}

async function loadDashboard() {
  if (rangeType.value === 'custom' && (!customRange.value || !customRange.value[0])) {
    ElMessage.warning('请选择自定义起止日期');
    return;
  }
  try {
    dash.value = await getTutorDashboard(buildQuery());
    await nextTick();
    if (!chartsInited) {
      initCharts();
      chartsInited = true;
    }
    updateCharts();
  } catch (e) {
    ElMessage.error((e as Error).message);
  }
}

function onRangeChange() {
  if (rangeType.value === 'custom') {
    if (!customRange.value) {
      const end = new Date();
      const start = new Date();
      start.setDate(start.getDate() - 30);
      customRange.value = [fmtDate(start), fmtDate(end)];
    }
    return;
  }
  loadDashboard();
}

function fmtDate(d: Date): string {
  const y = d.getFullYear();
  const m = String(d.getMonth() + 1).padStart(2, '0');
  const day = String(d.getDate()).padStart(2, '0');
  return `${y}-${m}-${day}`;
}

function isDailyTrend(): boolean {
  const s = dash.value.startDate;
  const e = dash.value.endDate;
  if (!s || !e) return false;
  const days = (new Date(e.replace(/-/g, '/')).getTime() - new Date(s.replace(/-/g, '/')).getTime()) / 86400000;
  return days <= 62;
}

function trendLabel(raw: string): string {
  if (isDailyTrend() && /^\d{4}-\d{2}-\d{2}$/.test(raw)) return raw.slice(5);
  if (/^\d{4}-\d{2}$/.test(raw)) return raw;
  return raw;
}

function initCharts() {
  if (trendRef.value) {
    trendChart = echarts.init(trendRef.value);
  }
  if (pieRef.value) {
    pieChart = echarts.init(pieRef.value);
    pieChart.on('click', (params: any) => {
      const idx = params?.dataIndex;
      const item = dash.value.statusDistribution[idx];
      if (item) goOrders({ status: item.status });
    });
  }
  if (barRef.value) {
    barChart = echarts.init(barRef.value);
  }
}

function updateCharts() {
  if (trendChart) {
    trendChart.setOption({
      tooltip: { trigger: 'axis' },
      grid: { left: 55, right: 20, top: 30, bottom: 45 },
      xAxis: {
        type: 'category',
        data: dash.value.incomeTrend.map((t) => trendLabel(t.month)),
        axisLine: { lineStyle: { color: '#ddd' } },
        axisLabel: { color: '#666', rotate: dash.value.incomeTrend.length > 12 ? 35 : 0 },
      },
      yAxis: {
        type: 'value',
        name: '收入(元)',
        axisLabel: { color: '#666' },
        splitLine: { lineStyle: { color: '#f0f0f0' } },
      },
      series: [
        {
          name: '收入',
          type: 'line',
          smooth: true,
          data: dash.value.incomeTrend.map((t) => Number(t.totalIncome)),
          itemStyle: { color: '#3b82f6' },
          areaStyle: {
            color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
              { offset: 0, color: 'rgba(59,130,246,0.3)' },
              { offset: 1, color: 'rgba(59,130,246,0.02)' },
            ]),
          },
          lineStyle: { width: 3 },
          symbol: 'circle',
          symbolSize: 8,
        },
      ],
    }, true);
  }

  if (pieChart) {
    pieChart.setOption({
      tooltip: { trigger: 'item', formatter: '{b}: {c} ({d}%)' },
      legend: { show: false },
      series: [
        {
          type: 'pie',
          radius: ['38%', '65%'],
          center: ['50%', '48%'],
          avoidLabelOverlap: true,
          itemStyle: { borderRadius: 6, borderColor: '#fff', borderWidth: 2 },
          label: { show: true, formatter: '{b}\n{c}单', fontSize: 11, color: '#606266' },
          data: dash.value.statusDistribution.map((s, i) => ({
            name: s.statusName,
            value: s.count,
            itemStyle: { color: COLORS[i % COLORS.length] },
          })),
        },
      ],
    }, true);
  }

  if (barChart) {
    barChart.setOption({
      tooltip: { trigger: 'axis', formatter: (p: any) => `${p[0].name}<br/>收入: ¥${p[0].value}<br/>订单: ${p[0].data.orderCount}` },
      grid: { left: 55, right: 20, top: 30, bottom: 30 },
      xAxis: {
        type: 'category',
        data: dash.value.subjectIncome.map((s) => s.subjectName),
        axisLabel: { color: '#666' },
      },
      yAxis: {
        type: 'value',
        name: '收入(元)',
        axisLabel: { color: '#666' },
        splitLine: { lineStyle: { color: '#f0f0f0' } },
      },
      series: [
        {
          type: 'bar',
          barWidth: '40%',
          data: dash.value.subjectIncome.map((s) => ({
            value: Number(s.income),
            orderCount: s.orderCount,
          })),
          itemStyle: {
            borderRadius: [6, 6, 0, 0],
            color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
              { offset: 0, color: '#06b6d4' },
              { offset: 1, color: '#3b82f6' },
            ]),
          },
        },
      ],
    }, true);
  }
}

function goOrders(opts: { status?: number }) {
  const query: Record<string, string> = {};
  if (opts.status !== undefined) query.status = String(opts.status);
  if (dash.value.startDate) query.startDate = dash.value.startDate;
  if (dash.value.endDate) query.endDate = dash.value.endDate;
  router.push({ path: '/orders', query });
}

function handleResize() {
  trendChart?.resize();
  pieChart?.resize();
  barChart?.resize();
}

onMounted(async () => {
  await loadDashboard();
  window.addEventListener('resize', handleResize);
});

onBeforeUnmount(() => {
  window.removeEventListener('resize', handleResize);
  trendChart?.dispose();
  pieChart?.dispose();
  barChart?.dispose();
});
</script>

<style scoped>
.dashboard { padding: 0; }
.filter-card {
  border-radius: 12px;
  border: none;
  margin-bottom: 16px;
}
.filter-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 14px;
}
.custom-range {
  display: flex;
  align-items: center;
  gap: 8px;
}
.filter-period {
  margin-left: auto;
  display: flex;
  align-items: center;
  gap: 10px;
  color: #909399;
  font-size: 13px;
}
.stat-row { margin-top: 0; }
.stat-card {
  border-radius: 12px;
  border: none;
  transition: transform 0.2s, box-shadow 0.2s;
}
.stat-card.clickable { cursor: pointer; }
.stat-card.clickable:hover {
  transform: translateY(-2px);
  box-shadow: 0 8px 20px rgba(15, 23, 42, 0.1);
}
.stat-card :deep(.el-card__body) {
  display: flex;
  align-items: center;
  gap: 16px;
  padding: 20px;
}
.stat-icon {
  width: 48px;
  height: 48px;
  border-radius: 12px;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 22px;
  font-weight: 700;
  color: #fff;
  flex-shrink: 0;
}
.income-icon { background: linear-gradient(135deg, #3b82f6, #06b6d4); }
.order-icon { background: linear-gradient(135deg, #8b5cf6, #6366f1); font-size: 20px; }
.done-icon { background: linear-gradient(135deg, #10b981, #059669); }
.pending-icon { background: linear-gradient(135deg, #f59e0b, #f97316); font-size: 20px; }
.stat-label { color: #909399; font-size: 13px; }
.drill { color: #3b82f6; font-size: 12px; margin-left: 6px; }
.stat-num { font-size: 26px; font-weight: 700; color: #1f2d3d; margin-top: 4px; }
.chart-row { margin-top: 16px; }
.chart-card { border-radius: 12px; border: none; }
.chart-title { font-weight: 600; font-size: 15px; color: #1f2d3d; }
.chart { height: 260px; }
.pie-chart { height: 200px; }
.chart-wide { height: 280px; }
.status-list {
  max-height: 150px;
  overflow-y: auto;
  border-top: 1px solid #f0f0f0;
  padding-top: 8px;
}
.status-item {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 6px 8px;
  border-radius: 6px;
  cursor: pointer;
  font-size: 13px;
  color: #475569;
}
.status-item:hover { background: #f5f7fa; }
.status-dot { width: 8px; height: 8px; border-radius: 50%; flex-shrink: 0; }
.status-name { flex: 1; }
.status-count { font-weight: 600; color: #1f2d3d; }
.status-go { color: #3b82f6; font-size: 12px; margin-left: 6px; }
</style>