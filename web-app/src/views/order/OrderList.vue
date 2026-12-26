<template>
  <div>
    <el-card>
      <div class="filter-bar">
        <el-select v-model="query.status" placeholder="订单状态" clearable style="width: 140px" @change="search">
          <el-option v-for="(label, val) in ORDER_STATUS_LABELS" :key="val" :label="label" :value="Number(val)" />
        </el-select>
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
        <el-input
          v-model="query.keyword"
          placeholder="订单号/对方姓名/科目"
          clearable
          style="width: 220px"
          @keyup.enter="search"
          @clear="search"
        />
        <el-button type="primary" @click="search">查询</el-button>
        <el-button @click="resetFilter">重置</el-button>
      </div>
      <div v-if="query.status !== undefined || dateRange || query.keyword" class="active-filters">
        <span class="filter-label">当前筛选：</span>
        <el-tag v-if="query.status !== undefined" closable @close="clearStatusFilter">
          状态：{{ ORDER_STATUS_LABELS[query.status] || query.status }}
        </el-tag>
        <el-tag v-if="dateRange" closable @close="clearDateFilter">
          日期：{{ dateRange[0] }} ~ {{ dateRange[1] }}
        </el-tag>
        <el-tag v-if="query.keyword" closable @close="clearKeywordFilter">
          关键词：{{ query.keyword }}
        </el-tag>
        <el-button link type="primary" size="small" @click="resetFilter">清除筛选</el-button>
      </div>

      <el-table :data="list" v-loading="loading" stripe>
        <el-table-column label="订单号" width="240">
          <template #default="{ row }">
            <span class="order-no">{{ row.orderNo }}</span>
          </template>
        </el-table-column>
        <el-table-column label="对方" width="130">
          <template #default="{ row }">
            <span>{{ userStore.isStudent ? row.tutorName : row.studentName }}</span>
            <el-tag v-if="userStore.isTutor && row.rescheduleStatus === 0" size="small" type="warning" style="margin-left:4px">学生申请调课</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="subjectName" label="科目" width="90" />
        <el-table-column label="预约时间" width="165">
          <template #default="{ row }">{{ row.appointDate }} {{ row.timeSlot }}</template>
        </el-table-column>
        <el-table-column label="调课信息" width="240">
          <template #default="{ row }">
            <template v-if="row.rescheduleStatus !== null && row.rescheduleStatus !== undefined">
              <div class="rs-line">
                <el-tag size="small" :type="rsTagType(row.rescheduleStatus)">{{ row.rescheduleStatusLabel || rsLabel(row.rescheduleStatus) }}</el-tag>
              </div>
              <div class="rs-detail">
                {{ row.rescheduleOldDate }} {{ row.rescheduleOldSlot }}
                <span class="rs-arrow">→</span>
                {{ row.rescheduleNewDate }} {{ row.rescheduleNewSlot }}
              </div>
              <div v-if="row.rescheduleApplyTime" class="rs-time">申请时间：{{ formatDateTime(row.rescheduleApplyTime) }}</div>
              <div v-if="row.rescheduleHandleTime" class="rs-time">处理时间：{{ formatDateTime(row.rescheduleHandleTime) }}</div>
              <div v-if="row.rescheduleStatus === 2 && row.rescheduleRejectReason" class="rs-reject">
                拒绝原因：{{ row.rescheduleRejectReason }}
              </div>
            </template>
            <span v-else class="muted">无</span>
          </template>
        </el-table-column>
        <el-table-column label="金额" width="100">
          <template #default="{ row }">{{ formatPrice(row.totalPrice) }}</template>
        </el-table-column>
        <el-table-column label="状态" width="140">
          <template #default="{ row }">
            <el-tag :type="tagType(row.status)" size="small">
              {{ row.statusName || orderStatusLabel(row.status) }}
            </el-tag>
            <div v-if="row.rescheduleStatus === 0" class="rs-status-pending">调课待处理</div>
            <div v-if="row.status === 3 && finishSourceTagText(row.finishSource)" class="finish-source-text">
              {{ finishSourceTagText(row.finishSource) }}
            </div>
            <div v-if="row.status === 4 && row.cancelReasonLabel" class="cancel-reason">
              {{ row.cancelReasonLabel }}
            </div>
            <div v-if="row.status === 4 && row.cancelNote" class="cancel-note" :title="row.cancelNote">
              {{ row.cancelNote }}
            </div>
            <div v-if="row.status === 5 && row.rejectReason" class="cancel-note" :title="row.rejectReason">
              拒绝原因：{{ row.rejectReason }}
            </div>
          </template>
        </el-table-column>
        <el-table-column label="下单时间" width="150">
          <template #default="{ row }">{{ formatDateTime(row.createTime) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="320" fixed="right">
          <template #default="{ row }">
            <!-- 学生端 -->
            <template v-if="userStore.isStudent">
              <el-button v-if="row.status === 0" link type="warning" size="small" @click="doAction(row, 'cancel')">取消</el-button>
              <template v-if="row.status === 1">
                <el-button v-if="row.rescheduleStatus === 0" link type="info" size="small" disabled>调课待处理</el-button>
                <el-button v-else link type="primary" size="small" @click="openReschedule(row)">申请调课</el-button>
              </template>
              <el-button v-if="row.status === 2" link type="success" size="small" @click="doAction(row, 'finish')">确认完成</el-button>
              <template v-if="row.status === 3">
                <el-button link type="primary" size="small" @click="viewReport(row)">学习报告</el-button>
                <el-button v-if="!evaluatedIds.has(row.id)" link type="warning" size="small" @click="openEval(row)">评价老师</el-button>
              </template>
              <el-button
                v-if="(row.status === 3 || row.status === 4 || row.status === 5) && row.tutorInfoId"
                link
                type="primary"
                size="small"
                @click="rebook(row)"
              >
                再次预约
              </el-button>
            </template>
            <!-- 老师端 -->
            <template v-if="userStore.isTutor">
              <el-button v-if="row.status === 0" link type="success" size="small" @click="doAction(row, 'confirm')">接单</el-button>
              <el-button v-if="row.status === 0" link type="danger" size="small" @click="doAction(row, 'reject')">拒绝</el-button>
              <template v-if="row.status === 1">
                <el-button v-if="row.status === 1 && row.rescheduleStatus !== 0" link type="primary" size="small" @click="doAction(row, 'start')">开始授课</el-button>
                <template v-if="row.rescheduleStatus === 0">
                  <el-button link type="success" size="small" @click="doAction(row, 'rsAccept')">同意调课</el-button>
                  <el-button link type="warning" size="small" @click="doAction(row, 'rsReject')">拒绝调课</el-button>
                </template>
              </template>
              <el-button v-if="row.status === 3" link type="primary" size="small" @click="openReport(row)">查看/编辑报告</el-button>
            </template>
            <span v-if="!canOperate(row)" class="noop">—</span>
          </template>
        </el-table-column>
      </el-table>
      <el-empty v-if="!loading && list.length === 0" description="暂无订单" />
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

    <el-dialog v-model="rsVisible" title="申请调课" width="440px">
      <el-form label-width="80px">
        <el-form-item label="原时间">
          {{ currentOrder?.appointDate }} {{ currentOrder?.timeSlot }}
        </el-form-item>
        <el-form-item label="新日期" required>
          <el-date-picker v-model="rsForm.newDate" type="date" value-format="YYYY-MM-DD" :disabled-date="disableOutOfRange" style="width:100%" />
          <div class="date-hint">仅可预约今天起 {{ MAX_ADVANCE_DAYS }} 天内的课程</div>
        </el-form-item>
        <el-form-item label="新时段" required>
          <el-select v-model="rsForm.newSlot" placeholder="选择时间段" style="width:100%">
            <el-option v-for="s in TIME_SLOTS" :key="s" :label="s" :value="s" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="rsVisible = false">取消</el-button>
        <el-button type="primary" :loading="rsSubmitting" @click="submitReschedule">提交申请</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="reportVisible" :title="reportMode === 'write' ? '学习报告（可编辑）' : '学习报告'" width="520px">
      <div v-loading="reportLoading">
        <el-input v-if="reportMode === 'write'" v-model="reportContent" type="textarea" :rows="7" maxlength="2000" show-word-limit placeholder="本节课学习内容、课堂表现、作业情况等..." />
        <div v-else class="report-view">{{ reportContent || '老师尚未填写学习报告' }}</div>
      </div>
      <template #footer>
        <el-button @click="reportVisible = false">关闭</el-button>
        <el-button v-if="reportMode === 'write'" type="primary" :loading="reportSubmitting" @click="submitReport">提交</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="evalVisible" title="评价老师" width="440px">
      <div class="eval-tutor-info">
        <el-avatar :size="40">{{ evalOrder?.tutorName?.[0] || '老' }}</el-avatar>
        <div>
          <div style="font-weight:600">{{ evalOrder?.tutorName }}</div>
          <div style="color:#909399;font-size:12px">{{ evalOrder?.subjectName }} · {{ evalOrder?.appointDate }} {{ evalOrder?.timeSlot }}</div>
        </div>
      </div>
      <el-form label-width="60px" style="margin-top:16px">
        <el-form-item label="评分">
          <el-rate v-model="evalForm.score" :max="5" show-text :texts="['很差','较差','一般','满意','非常满意']" />
        </el-form-item>
        <el-form-item label="评价">
          <el-input v-model="evalForm.content" type="textarea" :rows="4" maxlength="500" show-word-limit placeholder="说说这次辅导体验（选填，500字内）" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="evalVisible = false">取消</el-button>
        <el-button type="primary" :loading="evalSubmitting" @click="submitEval">提交评价</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref, watch } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import { ElMessage, ElMessageBox } from 'element-plus';
import {
  pageOrders,
  confirmOrder,
  rejectOrder,
  cancelOrder,
  startOrder,
  finishOrder,
  rescheduleRequest,
  rescheduleAccept,
  rescheduleReject,
  TIME_SLOTS,
  MAX_ADVANCE_DAYS,
  ORDER_STATUS_LABELS,
  orderStatusLabel,
  formatPrice,
  formatDateTime,
  submitReport as apiSubmitReport,
  getReport,
  createEvaluation,
  getMyEvaluatedOrderIds,
  type OrderVO,
} from '@tutor-platform/frontend-common';
import { useUserStore } from '@/stores/user';

const route = useRoute();
const router = useRouter();
const userStore = useUserStore();
const loading = ref(false);
const list = ref<OrderVO[]>([]);
const total = ref(0);
const query = reactive<{ page: number; size: number; status?: number; startDate?: string; endDate?: string; keyword?: string }>({
  page: 1,
  size: 10,
});
const dateRange = ref<[string, string] | null>(null);

const rsVisible = ref(false);
const rsSubmitting = ref(false);
const currentOrder = ref<OrderVO | null>(null);
const rsForm = reactive({ newDate: '', newSlot: '' });

const reportVisible = ref(false);
const reportMode = ref<'write' | 'view'>('write');
const reportContent = ref('');
const reportOrderId = ref(0);
const reportLoading = ref(false);
const reportSubmitting = ref(false);

const evalVisible = ref(false);
const evalSubmitting = ref(false);
const evalOrder = ref<OrderVO | null>(null);
const evalForm = reactive({ score: 5, content: '' });
const evaluatedIds = ref<Set<number>>(new Set());

const ACTIONS: Record<string, { title: string; text: string; fn: (id: number) => Promise<void> }> = {
  confirm: { title: '接单', text: '确认接单后不可撤销，确定接单吗？', fn: confirmOrder },
  reject: { title: '拒绝', text: '确定拒绝该预约吗？', fn: rejectOrder },
  cancel: { title: '取消', text: '确定取消该预约吗？', fn: cancelOrder },
  start: { title: '开始授课', text: '确认开始授课？开始后学生可确认完成。', fn: startOrder },
  finish: { title: '确认完成', text: '确认已完成授课？', fn: finishOrder },
  rsAccept: { title: '同意调课', text: '同意后订单时间将改为学生申请的新时间，确认？', fn: rescheduleAccept },
  rsReject: { title: '拒绝调课', text: '拒绝后仍按原时间上课，确认拒绝？', fn: rescheduleReject },
};

function finishSourceTagText(source?: string | null): string {
  if (source === 'timeout') return '系统超时自动确认完成';
  if (source === 'admin') return '管理员代确认完成';
  return '';
}

function tagType(status: number): 'success' | 'warning' | 'info' | 'danger' | 'primary' {
  if (status === 3) return 'success';
  if (status === 0) return 'warning';
  if (status === 4 || status === 5) return 'info';
  return 'primary';
}

function rsLabel(status: number): string {
  if (status === 0) return '调课待处理';
  if (status === 1) return '已同意调课';
  if (status === 2) return '已拒绝调课';
  return '调课记录';
}

function rsTagType(status: number): 'success' | 'warning' | 'info' | 'danger' | 'primary' {
  if (status === 0) return 'warning';
  if (status === 1) return 'success';
  if (status === 2) return 'danger';
  return 'info';
}

function canOperate(row: OrderVO): boolean {
  if (userStore.isStudent) {
    if (row.status === 0 || row.status === 2) return true;
    if (row.status === 1) return true;
    if (row.status === 3) return true;
    if (row.status === 4 || row.status === 5) return !!row.tutorInfoId;
  }
  if (userStore.isTutor) return row.status === 0 || row.status === 1 || row.status === 3;
  return false;
}

/** 再次预约：带着老师跳找家教页，页面会按 tutorId 自动弹出下单窗口 */
function rebook(row: OrderVO) {
  if (!row.tutorInfoId) return;
  router.push({ path: '/tutors', query: { tutorId: String(row.tutorInfoId) } });
}

/** 仅允许今天起 30 天内（与后端 BookingRules 一致） */
function disableOutOfRange(date: Date): boolean {
  const today = new Date();
  today.setHours(0, 0, 0, 0);
  const max = new Date(today);
  max.setDate(max.getDate() + MAX_ADVANCE_DAYS);
  max.setHours(23, 59, 59, 999);
  return date.getTime() < today.getTime() || date.getTime() > max.getTime();
}

function openReschedule(row: OrderVO) {
  currentOrder.value = row;
  rsForm.newDate = '';
  rsForm.newSlot = '';
  rsVisible.value = true;
}

async function openReport(row: OrderVO) {
  reportMode.value = 'write';
  reportOrderId.value = row.id;
  reportContent.value = '';
  reportVisible.value = true;
  reportLoading.value = true;
  try {
    const r = await getReport(row.id);
    reportContent.value = r?.content || '';
  } catch (e) {
    ElMessage.warning((e as Error).message);
  } finally {
    reportLoading.value = false;
  }
}

async function viewReport(row: OrderVO) {
  reportMode.value = 'view';
  reportOrderId.value = row.id;
  reportContent.value = '';
  reportVisible.value = true;
  reportLoading.value = true;
  try {
    const r = await getReport(row.id);
    reportContent.value = r?.content || '';
  } catch (e) {
    reportContent.value = (e as Error).message || '暂无报告';
  } finally {
    reportLoading.value = false;
  }
}

async function submitReport() {
  if (!reportContent.value.trim()) {
    ElMessage.warning('请填写报告内容');
    return;
  }
  reportSubmitting.value = true;
  try {
    await apiSubmitReport(reportOrderId.value, reportContent.value);
    ElMessage.success('报告已保存');
    reportVisible.value = false;
  } catch (e) {
    ElMessage.error((e as Error).message);
  } finally {
    reportSubmitting.value = false;
  }
}

function openEval(row: OrderVO) {
  evalOrder.value = row;
  evalForm.score = 5;
  evalForm.content = '';
  evalVisible.value = true;
}

async function submitEval() {
  if (!evalOrder.value) return;
  evalSubmitting.value = true;
  try {
    await createEvaluation(evalOrder.value.id, evalForm.score, evalForm.content || undefined);
    ElMessage.success('评价提交成功');
    evaluatedIds.value.add(evalOrder.value.id);
    evalVisible.value = false;
    await load(query.page);
  } catch (e) {
    ElMessage.error((e as Error).message);
  } finally {
    evalSubmitting.value = false;
  }
}

async function submitReschedule() {
  if (!currentOrder.value || !rsForm.newDate || !rsForm.newSlot) {
    ElMessage.warning('请选择新日期和时段');
    return;
  }
  rsSubmitting.value = true;
  try {
    await rescheduleRequest(currentOrder.value.id, rsForm.newDate, rsForm.newSlot);
    ElMessage.success('调课申请已提交，等待老师处理');
    rsVisible.value = false;
    await load(query.page);
  } catch (e) {
    ElMessage.error((e as Error).message);
  } finally {
    rsSubmitting.value = false;
  }
}

function search() {
  load(1);
}

function clearStatusFilter() {
  query.status = undefined;
  load(1);
}

function clearDateFilter() {
  dateRange.value = null;
  load(1);
}

function clearKeywordFilter() {
  query.keyword = undefined;
  load(1);
}

function resetFilter() {
  query.status = undefined;
  query.startDate = undefined;
  query.endDate = undefined;
  query.keyword = undefined;
  dateRange.value = null;
  if (Object.keys(route.query).length > 0) {
    router.replace({ path: route.path, query: {} });
  }
  load(1);
}

async function loadEvaluatedIds() {
  if (!userStore.isStudent) return;
  try {
    const ids = await getMyEvaluatedOrderIds();
    evaluatedIds.value = new Set(ids || []);
  } catch { /* 忽略，评价按钮仍可点，由后端兜底 */ }
}

onMounted(() => {
  // 支持从收入页/管理页带筛选参数跳转
  const qs = route.query;
  if (qs.status !== undefined && qs.status !== '') query.status = Number(qs.status);
  if (qs.startDate) query.startDate = String(qs.startDate);
  if (qs.endDate) query.endDate = String(qs.endDate);
  if (query.startDate && query.endDate) dateRange.value = [query.startDate, query.endDate];
  // 支持从通知详情「查看订单」带订单号直达（只带关键词，不带其他筛选）
  if (qs.keyword) query.keyword = String(qs.keyword);
  load(1);
});

// 已在订单页时路由 query 变化（如再次从通知跳转/浏览器前进后退）同步关键词并重新查询
watch(
  () => route.query.keyword,
  (kw) => {
    const next = kw !== undefined && kw !== '' ? String(kw) : '';
    if ((query.keyword || '') === next) return;
    query.keyword = next === '' ? undefined : next;
    load(1);
  }
);

async function load(page: number) {
  loading.value = true;
  try {
    query.page = page;
    query.startDate = dateRange.value?.[0];
    query.endDate = dateRange.value?.[1];
    const res = await pageOrders({
      page: query.page,
      size: query.size,
      status: query.status,
      startDate: query.startDate,
      endDate: query.endDate,
      keyword: query.keyword?.trim() || undefined,
    });
    list.value = res.records;
    total.value = res.total;
    await loadEvaluatedIds();
  } catch (e) {
    ElMessage.error((e as Error).message);
  } finally {
    loading.value = false;
  }
}

/** 拒绝原因选填：最多 200 字（后端按 varchar(255) 截断，这里提前拦一下避免白填） */
function optionalReasonValidator(v: string): boolean | string {
  const text = (v || '').trim();
  if (text.length > 200) return '拒绝原因不超过 200 字';
  return true;
}

async function doAction(row: OrderVO, action: string) {
  const cfg = ACTIONS[action];
  if (!cfg) return;
  try {
    if (action === 'rsReject') {
      const res = await ElMessageBox.prompt('拒绝后仍按原时间上课，可填写拒绝原因（选填，学生可见）', '拒绝调课', {
        confirmButtonText: '确认拒绝',
        cancelButtonText: '取消',
        inputPlaceholder: '选填，如：该时段已有其他安排',
        inputValidator: optionalReasonValidator,
      });
      await rescheduleReject(row.id, (res.value || '').trim() || undefined);
      ElMessage.success('操作成功');
      await load(query.page);
      return;
    }
    if (action === 'reject') {
      const res = await ElMessageBox.prompt('确定拒绝该预约吗？可填写拒绝原因（选填，学生可见）', '拒绝预约', {
        confirmButtonText: '确认拒绝',
        cancelButtonText: '取消',
        inputPlaceholder: '选填，如：时间冲突无法授课',
        inputValidator: optionalReasonValidator,
      });
      await rejectOrder(row.id, (res.value || '').trim() || undefined);
      ElMessage.success('操作成功');
      await load(query.page);
      return;
    }
    await ElMessageBox.confirm(cfg.text, cfg.title, { type: 'warning' });
    await cfg.fn(row.id);
    ElMessage.success('操作成功');
    await load(query.page);
  } catch (e) {
    if (e === 'cancel' || e === 'close' || (e as Error)?.name === 'CanceledError') return;
    ElMessage.error((e as Error).message);
  }
}
</script>

<style scoped>
.filter-bar {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  margin-bottom: 14px;
}
.pager { margin-top: 12px; justify-content: flex-end; }
.active-filters { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; margin: -4px 0 12px; }
.filter-label { font-size: 13px; color: #909399; }
.rs-time { font-size: 12px; color: #909399; margin-top: 2px; }
.noop { color: #c0c4cc; }
.muted { color: #c0c4cc; }
.order-no {
  white-space: nowrap;
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 13px;
}
.rs-line { margin-bottom: 3px; }
.rs-detail { font-size: 12px; color: #475569; line-height: 1.5; }
.rs-arrow { color: #3b82f6; margin: 0 2px; }
.rs-reject { font-size: 12px; color: #f56c6c; margin-top: 2px; }
.rs-status-pending { margin-top: 4px; font-size: 12px; color: #e6a23c; font-weight: 600; }
.eval-tutor-info {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px;
  background: linear-gradient(135deg, #f8faff, #f0f4ff);
  border-radius: 10px;
}
.cancel-reason { margin-top: 4px; font-size: 12px; color: #f56c6c; }
.finish-source-text { margin-top: 4px; font-size: 12px; color: #4f6ef7; }
.cancel-note {
  margin-top: 2px;
  font-size: 11px;
  color: #909399;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  max-width: 150px;
}
.date-hint { font-size: 12px; color: #909399; line-height: 1.4; margin-top: 4px; }
.report-view { white-space: pre-wrap; line-height: 1.8; color: #374151; min-height: 80px; }
</style>