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
import { onMounted, ref } from 'vue';
import { useRouter } from 'vue-router';
import { ElMessage } from 'element-plus';
import {
  getMyStudents,
  getMyStudentSummary,
  pageOrders,
  getReport,
  orderStatusLabel,
  formatPrice,
  type MyStudentVO,
  type OrderVO,
} from '@tutor-platform/frontend-common';

const router = useRouter();
const loading = ref(false);
const list = ref<MyStudentVO[]>([]);

const drawerVisible = ref(false);
const current = ref<MyStudentVO | null>(null);
const summary = ref<MyStudentVO | null>(null);
const orders = ref<OrderVO[]>([]);
const ordersLoading = ref(false);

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
  ordersLoading.value = true;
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
</style>