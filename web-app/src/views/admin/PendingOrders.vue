<template>
  <div>
    <el-card class="tip-card">
      <div class="tip-row">
        <div>
          <div class="tip-title">待介入订单</div>
          <div class="tip-desc">
            老师超过 T3（默认 6 小时）仍未确认的订单。可再催一次、代取消（需填理由）或记一次违规警告，
            所有操作都会写入管理员日志。
          </div>
        </div>
        <el-button type="primary" :loading="loading" @click="load">刷新</el-button>
      </div>
    </el-card>

    <el-card>
      <el-table :data="list" v-loading="loading" stripe>
        <el-table-column prop="orderNo" label="订单号" width="205" />
        <el-table-column prop="tutorName" label="老师" width="80" />
        <el-table-column prop="studentName" label="学生" width="80" />
        <el-table-column prop="subjectName" label="科目" width="55" />
        <el-table-column label="预约时间" width="130">
          <template #default="{ row }">{{ row.appointDate }} {{ row.timeSlot }}</template>
        </el-table-column>
        <el-table-column label="已等待" width="75">
          <template #default="{ row }">
            <span class="waited">{{ waitingText(row.createTime) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="已提醒" width="75" align="center">
          <template #default="{ row }">
            <el-tag size="small" type="warning">{{ row.remindCount ?? 0 }} 次</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="最近提醒" width="125">
          <template #default="{ row }">
            {{ row.lastRemindTime ? formatDateTime(row.lastRemindTime) : '—' }}
          </template>
        </el-table-column>
        <el-table-column label="操作" width="205" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" :loading="actingId === row.id" @click="remind(row)">
              再催一次
            </el-button>
            <el-button link type="warning" size="small" @click="openCancel(row)">代取消</el-button>
            <el-button link type="danger" size="small" :loading="actingId === row.id" @click="violation(row)">
              记违规警告
            </el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-empty v-if="!loading && list.length === 0" description="暂无待介入订单" />
    </el-card>

    <el-dialog v-model="cancelVisible" title="代取消订单" width="460px">
      <el-form label-width="90px">
        <el-form-item label="订单号">
          {{ cancelTarget?.orderNo }}
        </el-form-item>
        <el-form-item label="取消理由" required>
          <el-input
            v-model="cancelReason"
            type="textarea"
            :rows="4"
            maxlength="200"
            show-word-limit
            placeholder="必填，会同步通知老师和学生"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="cancelVisible = false">返回</el-button>
        <el-button type="danger" :loading="submitting" @click="submitCancel">确认代取消</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import {
  cancelPendingOrder,
  formatDateTime,
  pendingInterventionOrders,
  recordPendingViolation,
  remindPendingOrder,
  type OrderVO,
} from '@tutor-platform/frontend-common';

const list = ref<OrderVO[]>([]);
const loading = ref(false);
const actingId = ref(0);
const cancelVisible = ref(false);
const submitting = ref(false);
const cancelReason = ref('');
const cancelTarget = ref<OrderVO | null>(null);

function waitingText(createTime: string): string {
  const start = new Date(createTime).getTime();
  if (Number.isNaN(start)) return '—';
  const minutes = Math.max(0, Math.floor((Date.now() - start) / 60000));
  if (minutes >= 1440) return `${Math.floor(minutes / 1440)} 天 ${Math.floor((minutes % 1440) / 60)} 小时`;
  if (minutes >= 60) return `${Math.floor(minutes / 60)} 小时 ${minutes % 60} 分`;
  return `${minutes} 分钟`;
}

async function load() {
  loading.value = true;
  try {
    list.value = await pendingInterventionOrders();
  } catch (e) {
    ElMessage.error((e as Error).message);
  } finally {
    loading.value = false;
  }
}

async function remind(row: OrderVO) {
  try {
    await ElMessageBox.confirm(
      `给老师「${row.tutorName}」再发一条站内提醒？`,
      '再催一次',
      { type: 'warning' }
    );
  } catch {
    return;
  }
  actingId.value = row.id;
  try {
    await remindPendingOrder(row.id);
    ElMessage.success('已发送提醒');
    await load();
  } catch (e) {
    ElMessage.error((e as Error).message);
  } finally {
    actingId.value = 0;
  }
}

function openCancel(row: OrderVO) {
  cancelTarget.value = row;
  cancelReason.value = '';
  cancelVisible.value = true;
}

async function submitCancel() {
  if (!cancelTarget.value) return;
  const reason = cancelReason.value.trim();
  if (!reason) {
    ElMessage.warning('请填写代取消理由');
    return;
  }
  submitting.value = true;
  try {
    await cancelPendingOrder(cancelTarget.value.id, reason);
    ElMessage.success('订单已代取消，时段已释放');
    cancelVisible.value = false;
    await load();
  } catch (e) {
    ElMessage.error((e as Error).message);
  } finally {
    submitting.value = false;
  }
}

async function violation(row: OrderVO) {
  try {
    await ElMessageBox.confirm(
      `给老师「${row.tutorName}」记一次违规警告（不扣信用分）？`,
      '记违规警告',
      { type: 'warning' }
    );
  } catch {
    return;
  }
  actingId.value = row.id;
  try {
    await recordPendingViolation(row.id);
    ElMessage.success('已记违规警告');
    await load();
  } catch (e) {
    ElMessage.error((e as Error).message);
  } finally {
    actingId.value = 0;
  }
}

onMounted(load);
</script>

<style scoped>
.tip-card {
  margin-bottom: 16px;
  border-radius: var(--radius);
}
.tip-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
}
.tip-title {
  font-size: 16px;
  font-weight: 600;
  color: var(--text);
}
.tip-desc {
  margin-top: 6px;
  font-size: 13px;
  color: var(--text-secondary);
  line-height: 1.6;
}
.waited {
  color: #e6a23c;
  font-weight: 600;
}
</style>
