<template>
  <div>
    <el-card v-loading="loading">
      <template #header>
        <div class="card-head">
          <span>我的学生（{{ list.length }} 人）</span>
          <span class="tip">点击学生卡片查看订单明细与学习报告</span>
        </div>
      </template>
      <el-empty v-if="!loading && list.length === 0" description="还没有上过课的学生" />
      <el-row :gutter="16">
        <el-col v-for="s in list" :key="s.studentId" :xs="24" :sm="12" :md="8">
          <el-card shadow="hover" class="student-card clickable" @click="openDetail(s)">
            <div class="head">
              <el-avatar :size="40">{{ s.studentName?.[0] || '学' }}</el-avatar>
              <div class="info">
                <div class="name">{{ s.studentName }}</div>
                <div class="last">最近上课：{{ s.lastDate || '—' }}</div>
              </div>
            </div>
            <div class="stats">
              <div class="stat">
                <div class="num">{{ s.orderCount }}</div>
                <div class="label">总预约</div>
              </div>
              <div class="stat">
                <div class="num">{{ s.finishedCount }}</div>
                <div class="label">已完成</div>
              </div>
              <div class="stat">
                <div class="num">{{ waitingOf(s) }}</div>
                <div class="label">待上</div>
              </div>
            </div>
          </el-card>
        </el-col>
      </el-row>
    </el-card>

    <el-drawer v-model="drawerVisible" :title="`学生详情 · ${current?.studentName || ''}`" size="680px">
      <div v-if="current" class="drawer-body">
        <div class="detail-head">
          <el-avatar :size="52">{{ current.studentName?.[0] || '学' }}</el-avatar>
          <div class="detail-main">
            <div class="detail-name">{{ current.studentName }}</div>
            <div class="detail-meta">最近完成上课：{{ summary?.lastDate || '—' }}</div>
          </div>
          <el-button type="primary" plain size="small" @click="chatWithStudent">发消息</el-button>
        </div>

        <div class="summary-grid">
          <div class="sum-box">
            <b>{{ summary?.orderCount ?? 0 }}</b>
            <span>总预约（有效订单）</span>
          </div>
          <div class="sum-box">
            <b>{{ summary?.finishedCount ?? 0 }}</b>
            <span>已完成</span>
          </div>
          <div class="sum-box">
            <b>{{ waitingOf(summary) }}</b>
            <span>待上（已预约/授课中）</span>
          </div>
        </div>

        <div class="sec-title">学习档案 / 成长汇总</div>
        <div v-loading="archiveLoading" class="archive-box">
          <el-alert v-if="archiveError" :title="archiveError" type="error" :closable="false" show-icon class="archive-alert">
            <template #default>
              <el-button size="small" type="primary" plain @click="retryArchive">重新加载</el-button>
            </template>
          </el-alert>
          <template v-else-if="archive">
            <div class="archive-grid">
              <div class="arch-box">
                <b>{{ archive.finishedHours }}</b>
                <span>完成课时（小时）</span>
              </div>
              <div class="arch-box">
                <b>{{ formatPrice(archive.totalAmount) }}</b>
                <span>累计完成金额（订单快照）</span>
              </div>
              <div class="arch-box">
                <b v-if="archive.evaluationCount > 0 && archive.averageScore !== null">{{ Number(archive.averageScore).toFixed(2) }} 分</b>
                <b v-else class="muted">暂无评价</b>
                <span>评价均分（{{ archive.evaluationCount }} 条）</span>
              </div>
            </div>

            <div class="arch-sub">学科学时（仅已完成订单）</div>
            <el-empty v-if="archive.subjectHours.length === 0" description="暂无已完成课程" :image-size="50" />
            <div v-else class="subject-list">
              <div v-for="s in archive.subjectHours" :key="`${s.subjectId ?? s.subjectName}`" class="subject-row">
                <div class="subject-head">
                  <span class="subject-name">{{ s.subjectName }}</span>
                  <span class="subject-meta">{{ s.finishedCount }} 次 · {{ s.hours }} 课时 · {{ formatPrice(s.amount) }}</span>
                </div>
                <div class="bar-track">
                  <div class="bar-fill" :style="{ width: subjectBarWidth(s.hours) }"></div>
                </div>
              </div>
            </div>

            <div class="arch-sub">近 6 个月学习趋势（完成订单数 / 课时）</div>
            <div class="trend-chart">
              <div v-for="m in archive.monthlyTrend" :key="m.month" class="trend-col">
                <div class="trend-num">{{ m.finishedCount }} 次</div>
                <div class="trend-bar-wrap">
                  <div class="trend-bar" :class="{ zero: m.finishedCount === 0 }" :style="{ height: trendBarHeight(m.finishedCount) }"></div>
                </div>
                <div class="trend-month">{{ m.month.slice(5) }}月</div>
                <div class="trend-hours">{{ m.hours }} 课时</div>
              </div>
            </div>

            <div class="arch-sub">学习报告（{{ archive.reportCount }} 份）</div>
            <el-empty v-if="archive.reports.length === 0" description="暂无学习报告" :image-size="50" />
            <div v-else class="report-list">
              <div v-for="r in archive.reports" :key="r.id" class="archive-report-item">
                <div class="ari-main">
                  <div class="ari-title">{{ r.subjectName }} · {{ r.appointDate }} {{ r.timeSlot }}</div>
                  <div class="ari-sub">订单号：{{ r.orderNo || '—' }}</div>
                </div>
                <el-button link type="primary" size="small" @click="openArchiveReport(r)">查看</el-button>
              </div>
            </div>

            <div class="arch-sub">评价记录（{{ archive.evaluationCount }} 条）</div>
            <el-empty v-if="archive.evaluations.length === 0" description="暂无评价" :image-size="50" />
            <div v-else class="eval-list">
              <div v-for="e in archive.evaluations" :key="e.id" class="archive-eval-item">
                <div class="aei-head">
                  <el-rate :model-value="e.score" disabled size="small" />
                  <span class="aei-score">{{ e.score }} 分</span>
                  <span class="aei-time">{{ formatDateTime(e.createTime || '') }}</span>
                </div>
                <div class="aei-sub">{{ e.subjectName }} · 订单号：{{ e.orderNo || '—' }}</div>
                <div class="aei-content">{{ e.content || '（无文字评价）' }}</div>
                <div v-if="e.reply" class="aei-reply">老师回复：{{ e.reply }}</div>
              </div>
            </div>
          </template>
          <el-empty v-else-if="!archiveLoading" description="暂无学习档案" :image-size="50" />
        </div>

        <div class="sec-title">与该学生的订单（{{ orders.length }} 笔）</div>
        <el-table :data="orders" v-loading="ordersLoading" stripe size="small" max-height="420">
          <el-table-column label="日期 / 时段" min-width="125">
            <template #default="{ row }">
              <div>{{ row.appointDate }}</div>
              <div class="sub">{{ row.timeSlot }}</div>
            </template>
          </el-table-column>
          <el-table-column prop="subjectName" label="科目" width="78" />
          <el-table-column label="状态" width="88">
            <template #default="{ row }">
              <el-tag size="small" :type="statusTag(row.status)">{{ row.statusLabel || orderStatusLabel(row.status) }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="金额" width="86">
            <template #default="{ row }">{{ formatPrice(row.totalPrice) }}</template>
          </el-table-column>
          <el-table-column prop="orderNo" label="订单号" min-width="150" show-overflow-tooltip />
          <el-table-column label="操作" width="96" fixed="right">
            <template #default="{ row }">
              <el-button v-if="row.status === 3" link type="primary" size="small" @click="openReport(row)">看报告</el-button>
              <span v-else class="sub">—</span>
            </template>
          </el-table-column>
        </el-table>
        <el-empty v-if="!ordersLoading && orders.length === 0" description="暂无订单" :image-size="60" />
      </div>
    </el-drawer>

    <el-dialog v-model="reportVisible" :title="reportTitle" width="560px">
      <div v-loading="reportLoading" class="report-box">
        <el-empty v-if="!reportLoading && !reportContent" description="该订单还没有学习报告" :image-size="60" />
        <div v-else class="report-content">{{ reportContent }}</div>
      </div>
      <template #footer><el-button type="primary" @click="reportVisible = false">关闭</el-button></template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import { useRouter } from 'vue-router';
import { ElMessage } from 'element-plus';
import {
  getMyStudents,
  getMyStudentSummary,
  getStudentArchive,
  pageOrders,
  getReport,
  orderStatusLabel,
  formatPrice,
  formatDateTime,
  type MyStudentVO,
  type OrderVO,
  type StudentArchiveVO,
  type StudentArchiveReportVO,
} from '@tutor-platform/frontend-common';

const router = useRouter();
const loading = ref(false);
const list = ref<MyStudentVO[]>([]);

const drawerVisible = ref(false);
const current = ref<MyStudentVO | null>(null);
const summary = ref<MyStudentVO | null>(null);
const orders = ref<OrderVO[]>([]);
const ordersLoading = ref(false);

const archive = ref<StudentArchiveVO | null>(null);
const archiveLoading = ref(false);
const archiveError = ref('');
const maxSubjectHours = computed(() =>
  Math.max(1, ...((archive.value?.subjectHours || []).map((s) => s.hours || 0)))
);
const maxMonthlyCount = computed(() =>
  Math.max(1, ...((archive.value?.monthlyTrend || []).map((m) => m.finishedCount || 0)))
);

const reportVisible = ref(false);
const reportLoading = ref(false);
const reportContent = ref('');
const reportTitle = ref('学习报告');

function waitingOf(s: MyStudentVO | null): number {
  if (!s) return 0;
  if (typeof s.waitingCount === 'number') return s.waitingCount;
  return Math.max(0, (s.orderCount || 0) - (s.finishedCount || 0));
}

function statusTag(status: number): 'info' | 'primary' | 'warning' | 'success' | 'danger' {
  if (status === 1) return 'primary';
  if (status === 2) return 'warning';
  if (status === 3) return 'success';
  if (status === 5) return 'danger';
  return 'info';
}

async function load() {
  loading.value = true;
  try {
    list.value = await getMyStudents();
  } catch (e) {
    ElMessage.error((e as Error).message);
  } finally {
    loading.value = false;
  }
}

onMounted(load);

async function loadAllStudentOrders(studentId: number): Promise<OrderVO[]> {
  const all: OrderVO[] = [];
  const size = 100;
  for (let page = 1; page <= 20; page++) {
    const res = await pageOrders({ page, size, studentId });
    all.push(...(res.records || []));
    if ((res.records || []).length < size || all.length >= (res.total || 0)) break;
  }
  return all;
}

async function openDetail(s: MyStudentVO) {
  current.value = s;
  summary.value = s;
  drawerVisible.value = true;
  orders.value = [];
  archive.value = null;
  archiveError.value = '';
  ordersLoading.value = true;
  const archiveTask = loadArchive(s.studentId);
  try {
    const [sum, allOrders] = await Promise.all([
      getMyStudentSummary(s.studentId).catch(() => s),
      loadAllStudentOrders(s.studentId),
    ]);
    if (sum) summary.value = sum;
    orders.value = allOrders;
  } catch (e) {
    ElMessage.error((e as Error).message);
  } finally {
    ordersLoading.value = false;
  }
  await archiveTask;
}

async function loadArchive(studentId: number) {
  archiveLoading.value = true;
  archiveError.value = '';
  try {
    const res = await getStudentArchive(studentId);
    if (current.value && current.value.studentId === studentId) {
      archive.value = res;
    }
  } catch (e) {
    const msg = (e as Error).message || '学习档案加载失败';
    if (current.value && current.value.studentId === studentId) {
      archive.value = null;
      archiveError.value = msg;
    }
    ElMessage.error(msg);
  } finally {
    archiveLoading.value = false;
  }
}

function retryArchive() {
  if (current.value) loadArchive(current.value.studentId);
}

function subjectBarWidth(hours: number): string {
  const pct = Math.round(((hours || 0) / maxSubjectHours.value) * 100);
  return `${Math.max(4, Math.min(100, pct))}%`;
}

function trendBarHeight(count: number): string {
  const h = Math.round(((count || 0) / maxMonthlyCount.value) * 64);
  return `${Math.max(2, h)}px`;
}

function openArchiveReport(r: StudentArchiveReportVO) {
  reportTitle.value = `学习报告 · ${r.appointDate} ${r.timeSlot}`;
  reportContent.value = r.content || '';
  reportVisible.value = true;
  reportLoading.value = false;
}

function chatWithStudent() {
  if (!current.value) return;
  router.push({
    path: '/messages',
    query: { uid: current.value.studentId, name: current.value.studentName, from: 'students' },
  });
}

async function openReport(row: OrderVO) {
  reportTitle.value = `学习报告 · ${row.appointDate} ${row.timeSlot}`;
  reportContent.value = '';
  reportVisible.value = true;
  reportLoading.value = true;
  try {
    const r = await getReport(row.id);
    reportContent.value = r?.content || '';
  } catch (e) {
    ElMessage.error((e as Error).message);
  } finally {
    reportLoading.value = false;
  }
}
</script>

<style scoped>
.card-head { display: flex; justify-content: space-between; align-items: center; gap: 10px; flex-wrap: wrap; }
.tip { font-size: 12px; color: #909399; font-weight: 400; }
.student-card { margin-bottom: 16px; }
.student-card.clickable { cursor: pointer; transition: all .2s; }
.student-card.clickable:hover { border-color: #409eff; transform: translateY(-2px); }
.head { display: flex; align-items: center; gap: 12px; }
.info { min-width: 0; }
.name { font-weight: 600; font-size: 15px; }
.last { color: #909399; font-size: 12px; margin-top: 2px; }
.stats { display: flex; margin-top: 14px; border-top: 1px solid #ebeef5; padding-top: 12px; }
.stat { flex: 1; text-align: center; }
.num { font-size: 20px; font-weight: 700; color: #409eff; }
.label { color: #909399; font-size: 12px; margin-top: 2px; }
.drawer-body { padding-right: 4px; }
.detail-head { display: flex; align-items: center; gap: 12px; margin-bottom: 16px; }
.detail-main { flex: 1; min-width: 0; }
.detail-name { font-size: 17px; font-weight: 700; }
.detail-meta { font-size: 12px; color: #909399; margin-top: 4px; }
.summary-grid { display: flex; gap: 10px; margin-bottom: 18px; }
.sum-box { flex: 1; background: #f5f7fa; border-radius: 10px; padding: 12px 6px; text-align: center; }
.sum-box b { display: block; font-size: 20px; color: #303133; }
.sum-box span { font-size: 12px; color: #909399; }
.sec-title { font-weight: 600; margin: 12px 0 10px; font-size: 14px; }
.sub { font-size: 12px; color: #909399; }
.report-box { min-height: 120px; }
.report-content { white-space: pre-wrap; line-height: 1.8; color: #374151; font-size: 14px; }
.archive-box { min-height: 80px; }
.archive-alert { margin-bottom: 10px; }
.archive-grid { display: flex; gap: 10px; margin-bottom: 12px; }
.arch-box { flex: 1; background: #f0f7ff; border-radius: 10px; padding: 12px 6px; text-align: center; }
.arch-box b { display: block; font-size: 18px; color: #409eff; }
.arch-box b.muted { color: #909399; font-size: 14px; line-height: 25px; }
.arch-box span { font-size: 12px; color: #909399; }
.arch-sub { font-weight: 600; font-size: 13px; color: #606266; margin: 14px 0 8px; }
.subject-row { margin-bottom: 8px; }
.subject-head { display: flex; justify-content: space-between; font-size: 12px; margin-bottom: 4px; }
.subject-name { color: #303133; font-weight: 600; }
.subject-meta { color: #909399; }
.bar-track { height: 8px; background: #f0f2f5; border-radius: 4px; overflow: hidden; }
.bar-fill { height: 8px; background: linear-gradient(90deg, #409eff, #79bbff); border-radius: 4px; }
.trend-chart { display: flex; align-items: flex-end; gap: 8px; padding: 8px 4px 0; border-bottom: 1px solid #ebeef5; }
.trend-col { flex: 1; text-align: center; }
.trend-num { font-size: 11px; color: #606266; }
.trend-bar-wrap { height: 68px; display: flex; align-items: flex-end; justify-content: center; }
.trend-bar { width: 22px; border-radius: 4px 4px 0 0; background: linear-gradient(180deg, #409eff, #a0cfff); }
.trend-bar.zero { background: #e4e7ed; }
.trend-month { font-size: 11px; color: #909399; margin-top: 4px; }
.trend-hours { font-size: 11px; color: #c0c4cc; margin-bottom: 6px; }
.report-list, .eval-list { display: flex; flex-direction: column; gap: 8px; }
.archive-report-item { display: flex; align-items: center; justify-content: space-between; gap: 8px; padding: 8px 10px; background: #f8fafc; border-radius: 8px; }
.ari-title { font-size: 13px; color: #303133; }
.ari-sub { font-size: 12px; color: #909399; margin-top: 2px; }
.archive-eval-item { padding: 8px 10px; background: #f8fafc; border-radius: 8px; }
.aei-head { display: flex; align-items: center; gap: 8px; }
.aei-score { font-size: 12px; color: #e6a23c; font-weight: 600; }
.aei-time { margin-left: auto; font-size: 12px; color: #909399; }
.aei-sub { font-size: 12px; color: #909399; margin-top: 2px; }
.aei-content { font-size: 13px; color: #374151; margin-top: 4px; white-space: pre-wrap; }
.aei-reply { font-size: 12px; color: #409eff; margin-top: 4px; }
</style>