<template>
  <div>
    <el-card>
      <div class="filter-bar">
        <el-select v-model="query.status" placeholder="订单状态" clearable style="width: 140px" @change="search">
          <el-option v-for="(label, val) in ORDER_STATUS_LABELS" :key="val" :label="label" :value="Number(val)" />
        </el-select>
        <el-input
          v-model="query.keyword"
          placeholder="订单号/学生或老师姓名/账号/手机/科目"
          clearable
          style="width: 300px"
          @keyup.enter="search"
          @clear="search"
        />
        <el-date-picker
          v-model="dateRange"
          type="daterange"
          value-format="YYYY-MM-DD"
          range-separator="至"
          start-placeholder="开始日期"
          end-placeholder="结束日期"
          style="width: 260px"
          @change="search"
        />
        <el-button type="primary" @click="search">查询</el-button>
        <el-button @click="reset">重置</el-button>
        <el-button type="success" plain :loading="exporting" @click="exportCsv">导出 CSV</el-button>
      </div>

      <el-table :data="list" v-loading="loading" stripe>
        <el-table-column label="订单号" width="240">
          <template #default="{ row }"><span class="order-no">{{ row.orderNo }}</span></template>
        </el-table-column>
        <el-table-column prop="studentName" label="学生" width="100" />
        <el-table-column prop="tutorName" label="老师" width="100" />
        <el-table-column prop="subjectName" label="科目" width="90" />
        <el-table-column label="授课时间" width="160">
          <template #default="{ row }">{{ row.appointDate }} {{ row.timeSlot }}</template>
        </el-table-column>
        <el-table-column label="金额" width="100">
          <template #default="{ row }">{{ formatPrice(row.totalPrice) }}</template>
        </el-table-column>
        <el-table-column label="状态" width="130">
          <template #default="{ row }">
            <el-tag :type="tagType(row.status)" size="small">{{ row.statusName || orderStatusLabel(row.status) }}</el-tag>
            <div v-if="row.rescheduleStatus === 0" class="rs-pending">调课待处理</div>
          </template>
        </el-table-column>
        <el-table-column label="调课信息" width="220">
          <template #default="{ row }">
            <template v-if="row.rescheduleId">
              <el-tag size="small" :type="rsTagType(row.rescheduleStatus)">{{ row.rescheduleStatusLabel || rsLabel(row.rescheduleStatus) }}</el-tag>
              <div class="rs-detail">
                {{ row.rescheduleOldDate }} {{ row.rescheduleOldSlot }} → {{ row.rescheduleNewDate }} {{ row.rescheduleNewSlot }}
              </div>
            </template>
            <span v-else class="muted">无</span>
          </template>
        </el-table-column>
        <el-table-column label="下单时间" width="150">
          <template #default="{ row }">{{ formatDateTime(row.createTime) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="100" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openDetail(row)">查看详情</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-empty v-if="!loading && list.length === 0" description="暂无符合条件的订单" />
      <el-pagination
        v-if="total > 0"
        class="pager"
        background
        layout="prev, pager, next, total"
        :total="total"
        :page-size="query.size"
        :current-page="query.page"
        @current-change="load"
      />
    </el-card>

    <el-dialog v-model="detailVisible" title="订单详情" width="680px">
      <div v-loading="detailLoading">
        <el-descriptions v-if="detail" :column="2" border>
          <el-descriptions-item label="订单号" :span="2"><span class="order-no">{{ detail.orderNo }}</span></el-descriptions-item>
          <el-descriptions-item label="学生">{{ detail.studentName }}（ID: {{ detail.studentId }}）</el-descriptions-item>
          <el-descriptions-item label="老师">{{ detail.tutorName }}（ID: {{ detail.tutorId }}）</el-descriptions-item>
          <el-descriptions-item label="科目">{{ detail.subjectName }}</el-descriptions-item>
          <el-descriptions-item label="金额">{{ formatPrice(detail.totalPrice) }}</el-descriptions-item>
          <el-descriptions-item label="授课时间">{{ detail.appointDate }} {{ detail.timeSlot }}</el-descriptions-item>
          <el-descriptions-item label="状态">
            <el-tag :type="tagType(detail.status)" size="small">{{ detail.statusName || orderStatusLabel(detail.status) }}</el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="下单时间" :span="2">{{ formatDateTime(detail.createTime) }}</el-descriptions-item>
          <template v-if="detail.cancelReasonLabel || detail.cancelNote">
            <el-descriptions-item label="取消来源">{{ detail.cancelReasonLabel || detail.cancelReason || '—' }}</el-descriptions-item>
            <el-descriptions-item label="取消说明">{{ detail.cancelNote || '—' }}</el-descriptions-item>
          </template>
          <template v-if="detail.rescheduleId">
            <el-descriptions-item label="调课状态">{{ detail.rescheduleStatusLabel || rsLabel(detail.rescheduleStatus) }}</el-descriptions-item>
            <el-descriptions-item label="申请时间">{{ formatDateTime(detail.rescheduleApplyTime || '') }}</el-descriptions-item>
            <el-descriptions-item label="原时间">{{ detail.rescheduleOldDate }} {{ detail.rescheduleOldSlot }}</el-descriptions-item>
            <el-descriptions-item label="新时间">{{ detail.rescheduleNewDate }} {{ detail.rescheduleNewSlot }}</el-descriptions-item>
            <el-descriptions-item v-if="detail.rescheduleHandleTime" label="处理时间">{{ formatDateTime(detail.rescheduleHandleTime) }}</el-descriptions-item>
            <el-descriptions-item v-if="detail.rescheduleRejectReason" label="拒绝原因">{{ detail.rescheduleRejectReason }}</el-descriptions-item>
          </template>
        </el-descriptions>

        <div class="report-block">
          <div class="report-title">学习报告</div>
          <div v-loading="reportLoading">
            <div v-if="reportContent" class="report-content">{{ reportContent }}</div>
            <div v-else-if="reportLoaded" class="report-empty">
              {{ detail?.status === 3 ? '老师尚未填写学习报告' : '订单尚未完成，暂无学习报告' }}
            </div>
          </div>
        </div>
      </div>
      <template #footer>
        <el-button @click="detailVisible = false">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue';
import { useRoute } from 'vue-router';
import { ElMessage } from 'element-plus';
import {
  adminOrders,
  adminOrderDetail,
  getReport,
  ORDER_STATUS_LABELS,
  orderStatusLabel,
  formatPrice,
  formatDateTime,
  type OrderVO,
} from '@tutor-platform/frontend-common';
import { downloadCsv, csvCell } from '@/utils/csv';

const route = useRoute();
const loading = ref(false);
const list = ref<OrderVO[]>([]);
const total = ref(0);
const query = reactive<{ page: number; size: number; status?: number; keyword?: string }>({ page: 1, size: 10 });
const dateRange = ref<[string, string] | null>(null);
const exporting = ref(false);

const detailVisible = ref(false);
const detailLoading = ref(false);
const detail = ref<OrderVO | null>(null);
const reportLoading = ref(false);
const reportLoaded = ref(false);
const reportContent = ref('');

function tagType(status: number): 'success' | 'warning' | 'info' | 'danger' | 'primary' {
  if (status === 3) return 'success';
  if (status === 0) return 'warning';
  if (status === 4 || status === 5) return 'info';
  return 'primary';
}

function rsLabel(status?: number | null): string {
  if (status === 0) return '调课待处理';
  if (status === 1) return '已同意调课';
  if (status === 2) return '已拒绝调课';
  return '调课记录';
}

function rsTagType(status?: number | null): 'success' | 'warning' | 'info' | 'danger' {
  if (status === 0) return 'warning';
  if (status === 1) return 'success';
  if (status === 2) return 'danger';
  return 'info';
}

function search() {
  load(1);
}

function reset() {
  query.status = undefined;
  query.keyword = '';
  dateRange.value = null;
  load(1);
}

async function load(page: number) {
  loading.value = true;
  try {
    query.page = page;
    const res = await adminOrders({
      page: query.page,
      size: query.size,
      status: query.status,
      keyword: query.keyword?.trim() || undefined,
      startDate: dateRange.value?.[0],
      endDate: dateRange.value?.[1],
    });
    list.value = res.records;
    total.value = res.total;
  } catch (e) {
    ElMessage.error((e as Error).message);
  } finally {
    loading.value = false;
  }
}

async function openDetail(row: OrderVO) {
  detailVisible.value = true;
  detail.value = null;
  reportContent.value = '';
  reportLoaded.value = false;
  detailLoading.value = true;
  try {
    detail.value = await adminOrderDetail(row.id);
  } catch (e) {
    ElMessage.error((e as Error).message);
  } finally {
    detailLoading.value = false;
  }
  reportLoading.value = true;
  try {
    const r = await getReport(row.id);
    reportContent.value = r?.content || '';
  } catch (e) {
    reportContent.value = (e as Error).message || '';
  } finally {
    reportLoaded.value = true;
    reportLoading.value = false;
  }
}

/** 按当前筛选条件拉全量订单（每页 200，直到取完） */
async function fetchAllOrders(): Promise<OrderVO[]> {
  const size = 200;
  const all: OrderVO[] = [];
  let page = 1;
  for (;;) {
    const res = await adminOrders({
      page,
      size,
      status: query.status,
      keyword: query.keyword?.trim() || undefined,
      startDate: dateRange.value?.[0],
      endDate: dateRange.value?.[1],
    });
    all.push(...res.records);
    if (all.length >= res.total || res.records.length === 0) break;
    page++;
  }
  return all;
}

async function exportCsv() {
  exporting.value = true;
  try {
    const rows = await fetchAllOrders();
    if (rows.length === 0) {
      ElMessage.warning('当前筛选条件下没有可导出的订单');
      return;
    }
    const lines = [['订单号', '学生', '老师', '科目', '授课日期', '时段', '金额(元)', '状态', '调课状态', '下单时间'].join(',')];
    for (const r of rows) {
      lines.push(
        [
          csvCell(r.orderNo),
          csvCell(r.studentName),
          csvCell(r.tutorName),
          csvCell(r.subjectName),
          csvCell(r.appointDate),
          csvCell(r.timeSlot),
          csvCell(r.totalPrice),
          csvCell(r.statusName || orderStatusLabel(r.status)),
          csvCell(r.rescheduleId ? r.rescheduleStatusLabel || rsLabel(r.rescheduleStatus) : ''),
          csvCell(formatDateTime(r.createTime)),
        ].join(',')
      );
    }
    downloadCsv(`订单列表-${new Date().toISOString().slice(0, 10)}.csv`, lines);
    ElMessage.success(`已导出 ${rows.length} 条订单`);
  } catch (e) {
    ElMessage.error((e as Error).message);
  } finally {
    exporting.value = false;
  }
}

onMounted(() => {
  const qs = route.query;
  if (qs.status !== undefined && qs.status !== '') query.status = Number(qs.status);
  if (qs.keyword) query.keyword = String(qs.keyword);
  if (qs.startDate && qs.endDate) dateRange.value = [String(qs.startDate), String(qs.endDate)];
  load(1);
});
</script>

<style scoped>
.filter-bar { display: flex; flex-wrap: wrap; gap: 10px; margin-bottom: 14px; }
.pager { margin-top: 12px; justify-content: flex-end; }
.order-no { white-space: nowrap; font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace; font-size: 13px; }
.muted { color: #c0c4cc; }
.rs-pending { margin-top: 4px; font-size: 12px; color: #e6a23c; font-weight: 600; }
.rs-detail { font-size: 12px; color: #475569; line-height: 1.5; margin-top: 3px; }
.report-block { margin-top: 18px; }
.report-title { font-weight: 600; margin-bottom: 8px; color: #1f2d3d; }
.report-content { white-space: pre-wrap; line-height: 1.8; color: #374151; background: #f8fafc; border-radius: 8px; padding: 12px; }
.report-empty { color: #909399; font-size: 13px; padding: 8px 0; }
</style>