<template>
  <div>
    <el-card>
      <div class="toolbar">
        <el-button type="success" plain :loading="exporting" @click="exportCsv">导出 CSV</el-button>
        <span class="toolbar-tip">导出全部用户（手机号已脱敏）</span>
      </div>
      <el-table :data="list" v-loading="loading" stripe>
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column prop="username" label="用户名" width="120" />
        <el-table-column prop="realName" label="姓名" width="100" />
        <el-table-column prop="phone" label="手机号" width="130" />
        <el-table-column label="角色" width="95">
          <template #default="{ row }">
            <el-tag size="small" :type="roleTag(row.role)">{{ roleLabel(row.role) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="账号状态" width="120">
          <template #default="{ row }">
            <el-tag v-if="row.banned" size="small" type="danger" effect="dark">永久封禁</el-tag>
            <el-tag v-else-if="row.status === 1" size="small" type="success">正常</el-tag>
            <el-tag v-else-if="row.freezeUntil" size="small" type="warning">冻结中</el-tag>
            <el-tag v-else size="small" type="danger">禁用/封禁</el-tag>
            <div v-if="row.freezeUntil && !row.banned" class="penalty-line">冻结至 {{ formatDateTime(row.freezeUntil) }}</div>
          </template>
        </el-table-column>
        <el-table-column label="信用 / 违规 / 限制" width="230">
          <template #default="{ row }">
            <template v-if="row.role === 2">
              <div class="tutor-meta-line">
                <el-tag size="small" :type="creditTag(row.creditScore)" effect="plain">
                  信用 {{ row.creditScore ?? 100 }} 分 · 有效违规 {{ row.violationCount ?? 0 }} 次
                </el-tag>
              </div>
              <div class="penalty-line">本月违规 {{ row.monthlyViolationCount ?? 0 }} 次</div>
              <div v-if="row.restrictUntil" class="penalty-line danger">限制接单至 {{ formatDateTime(row.restrictUntil) }}</div>
              <div v-if="row.penaltyOffline" class="penalty-line danger">处罚下架标记</div>
              <div v-if="row.banned" class="penalty-line danger">已永久封禁</div>
            </template>
            <span v-else class="penalty-line">—</span>
          </template>
        </el-table-column>
        <el-table-column label="注册时间" width="150">
          <template #default="{ row }">{{ formatDateTime(row.createTime) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="360" fixed="right">
          <template #default="{ row }">
            <div class="ops">
              <el-button
                v-if="row.id !== userStore.user?.userId"
                link
                type="primary"
                size="small"
                @click="goMessage(row)"
              >
                发消息
              </el-button>
              <el-button link type="primary" size="small" @click="resetPwd(row)">重置密码</el-button>
              <template v-if="row.role === 2">
                <el-button link type="warning" size="small" @click="openCredit(row)">调整信用分</el-button>
                <el-button
                  v-if="isRestricted(row)"
                  link
                  type="success"
                  size="small"
                  @click="clearRestriction(row)"
                >
                  解除接单限制
                </el-button>
                <el-button link type="info" size="small" @click="goViolations(row)">违规记录</el-button>
              </template>
              <template v-if="row.role !== ROLE_ADMIN">
                <el-button
                  v-if="row.status !== 1 || row.banned || row.freezeUntil"
                  link
                  type="success"
                  size="small"
                  @click="unfreeze(row)"
                >
                  解冻 / 解封
                </el-button>
                <el-button
                  v-else
                  link
                  type="danger"
                  size="small"
                  @click="toggle(row)"
                >
                  禁用
                </el-button>
              </template>
            </div>
          </template>
        </el-table-column>
      </el-table>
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

    <!-- 调整信用分弹窗 -->
    <el-dialog v-model="creditVisible" title="调整老师信用分" width="440px">
      <el-form label-width="90px">
        <el-form-item label="老师">
          <span>{{ creditTarget?.realName || creditTarget?.username }}（当前信用分 {{ creditTarget?.creditScore ?? 100 }}）</span>
        </el-form-item>
        <el-form-item label="调整分值" required>
          <el-input-number v-model="creditForm.delta" :min="-50" :max="50" :step="1" />
          <div class="tip">正数加分，负数扣分，范围 -50 ~ 50</div>
        </el-form-item>
        <el-form-item label="调整原因" required>
          <el-input v-model="creditForm.reason" type="textarea" :rows="3" maxlength="200" show-word-limit placeholder="必填，将写入操作日志并通知老师" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="creditVisible = false">取消</el-button>
        <el-button type="primary" :loading="creditSubmitting" @click="submitCredit">确认调整</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue';
import { useRouter } from 'vue-router';
import { ElMessage, ElMessageBox } from 'element-plus';
import {
  pageUsers,
  changeUserStatus,
  resetUserPassword,
  unfreezeUser,
  clearUserRestriction,
  adjustUserCredit,
  ROLE_ADMIN,
  ROLE_LABELS,
  formatDateTime,
  type UserEntity,
} from '@tutor-platform/frontend-common';
import { useUserStore } from '@/stores/user';
import { downloadCsv, csvCell } from '@/utils/csv';

const router = useRouter();
const userStore = useUserStore();
const loading = ref(false);
const list = ref<UserEntity[]>([]);
const total = ref(0);
const query = reactive({ page: 1, size: 10 });
const exporting = ref(false);

const creditVisible = ref(false);
const creditSubmitting = ref(false);
const creditTarget = ref<UserEntity | null>(null);
const creditForm = reactive({ delta: 0, reason: '' });

function roleLabel(role: number): string {
  return ROLE_LABELS[role] ?? '未知';
}
function roleTag(role: number): 'primary' | 'warning' | 'danger' {
  if (role === ROLE_ADMIN) return 'danger';
  if (role === 2) return 'warning';
  return 'primary';
}
function creditTag(score?: number | null): 'success' | 'primary' | 'warning' | 'danger' {
  const s = score ?? 100;
  if (s >= 90) return 'success';
  if (s >= 75) return 'primary';
  if (s >= 60) return 'warning';
  return 'danger';
}

function accountStatusText(row: UserEntity): string {
  if (row.banned) return '永久封禁';
  if (row.status === 1) return '正常';
  if (row.freezeUntil) return '冻结中';
  return '禁用/封禁';
}

/** 拉全量用户（每页 200，直到取完） */
async function fetchAllUsers(): Promise<UserEntity[]> {
  const size = 200;
  const all: UserEntity[] = [];
  let page = 1;
  for (;;) {
    const res = await pageUsers({ page, size });
    all.push(...res.records);
    if (all.length >= res.total || res.records.length === 0) break;
    page++;
  }
  return all;
}

async function exportCsv() {
  exporting.value = true;
  try {
    const rows = await fetchAllUsers();
    if (rows.length === 0) {
      ElMessage.warning('没有可导出的用户');
      return;
    }
    const lines = [['ID', '用户名', '姓名', '手机号', '角色', '账号状态', '信用分', '有效违规', '本月违规', '注册时间'].join(',')];
    for (const r of rows) {
      const isTutor = r.role === 2;
      lines.push(
        [
          csvCell(r.id),
          csvCell(r.username),
          csvCell(r.realName),
          csvCell(r.phone),
          csvCell(roleLabel(r.role)),
          csvCell(accountStatusText(r)),
          csvCell(isTutor ? r.creditScore ?? 100 : ''),
          csvCell(isTutor ? r.violationCount ?? 0 : ''),
          csvCell(isTutor ? r.monthlyViolationCount ?? 0 : ''),
          csvCell(formatDateTime(r.createTime)),
        ].join(',')
      );
    }
    downloadCsv(`用户列表-${new Date().toISOString().slice(0, 10)}.csv`, lines);
    ElMessage.success(`已导出 ${rows.length} 个用户`);
  } catch (e) {
    ElMessage.error((e as Error).message);
  } finally {
    exporting.value = false;
  }
}

onMounted(() => load(1));

async function load(page: number) {
  loading.value = true;
  try {
    query.page = page;
    const res = await pageUsers({ page: query.page, size: query.size });
    list.value = res.records;
    total.value = res.total;
  } catch (e) {
    ElMessage.error((e as Error).message);
  } finally {
    loading.value = false;
  }
}

function goMessage(row: UserEntity) {
  router.push({ path: '/messages', query: { chatWith: String(row.id), name: row.realName || row.username } });
}

function goViolations(row: UserEntity) {
  router.push({ path: '/admin/violations', query: { tutorId: String(row.id) } });
}

/** 敏感操作原因校验：必填且不超过 100 字（admin_log.detail 为 varchar(255)） */
function reasonValidator(v: string): boolean | string {
  const text = (v || '').trim();
  if (text.length === 0) return '请填写操作原因';
  if (text.length > 100) return '原因不超过 100 字';
  return true;
}

async function toggle(row: UserEntity) {
  const next = row.status === 1 ? 0 : 1;
  try {
    const res = await ElMessageBox.prompt(
      next === 0
        ? `确认禁用用户「${row.username}」？禁用后将立即强制下架其家教信息且旧登录失效。请填写禁用原因（必填，写入操作日志）：`
        : `确认启用用户「${row.username}」？请填写启用原因（必填，写入操作日志）：`,
      next === 0 ? '禁用用户' : '启用用户',
      {
        type: 'warning',
        confirmButtonText: next === 0 ? '确认禁用' : '确认启用',
        inputPlaceholder: '请填写原因（必填）',
        inputValidator: reasonValidator,
      }
    );
    await changeUserStatus(row.id, next, res.value.trim());
    ElMessage.success('操作成功');
    await load(query.page);
  } catch (e) {
    if (e === 'cancel' || e === 'close' || (e as Error)?.name === 'CanceledError') return;
    ElMessage.error((e as Error).message);
  }
}

async function unfreeze(row: UserEntity) {
  try {
    const res = await ElMessageBox.prompt(
      `确认对用户「${row.realName || row.username}」解除冻结/封禁并恢复正常状态？请填写解封原因（必填，写入操作日志）：`,
      '解冻 / 解封',
      {
        type: 'warning',
        confirmButtonText: '确认解封',
        inputPlaceholder: '请填写原因（必填）',
        inputValidator: reasonValidator,
      }
    );
    await unfreezeUser(row.id, res.value.trim());
    ElMessage.success('已解冻/解封');
    await load(query.page);
  } catch (e) {
    if (e === 'cancel' || e === 'close' || (e as Error)?.name === 'CanceledError') return;
    ElMessage.error((e as Error).message);
  }
}

/** 兼容后端 ISO（2026-12-25T00:00:00）与空格日期时间格式 */
function parseDateTimeMs(value: unknown): number {
  if (!value) return NaN;
  const s = String(value).trim().replace(' ', 'T');
  let ts = new Date(s).getTime();
  if (Number.isNaN(ts)) {
    ts = new Date(s.replace('T', ' ').replace(/-/g, '/')).getTime();
  }
  return ts;
}

/** 当前确实处于限制接单：限制期未到，或因处罚被强制下架；仅残留 penaltyOffline 标记但已正常上架的不显示按钮 */
function isRestricted(row: UserEntity): boolean {
  if (row.restrictUntil) {
    const ts = parseDateTimeMs(row.restrictUntil);
    if (!Number.isNaN(ts) && ts > Date.now()) return true;
  }
  return !!row.penaltyOffline && row.tutorStatus === 2;
}

async function clearRestriction(row: UserEntity) {
  try {
    const inactive = row.status !== 1 || !!row.freezeUntil || !!row.banned;
    const tip = inactive
      ? `「${row.realName || row.username}」当前处于禁用/冻结/封禁状态，本次只解除接单限制并清空处罚档位，保留处罚下架标记；待执行「解冻/解封」恢复账号后会自动恢复上架。请填写解除原因（必填，写入操作日志）：`
      : `确认解除「${row.realName || row.username}」的接单限制，并恢复因处罚被强制下架的家教信息（老师主动下架的不受影响）？请填写解除原因（必填，写入操作日志）：`;
    const res = await ElMessageBox.prompt(tip, '解除接单限制', {
        type: 'warning',
        confirmButtonText: '确认解除',
        inputPlaceholder: '请填写原因（必填）',
        inputValidator: reasonValidator,
      }
    );
    await clearUserRestriction(row.id, res.value.trim());
    ElMessage.success(inactive ? '已解除接单限制（账号仍被禁用/冻结，解封后恢复上架）' : '已解除接单限制');
    await load(query.page);
  } catch (e) {
    if (e === 'cancel' || e === 'close' || (e as Error)?.name === 'CanceledError') return;
    ElMessage.error((e as Error).message);
  }
}

function openCredit(row: UserEntity) {
  creditTarget.value = row;
  creditForm.delta = 0;
  creditForm.reason = '';
  creditVisible.value = true;
}

async function submitCredit() {
  if (!creditTarget.value) return;
  const delta = Number(creditForm.delta);
  if (!delta || Number.isNaN(delta)) {
    ElMessage.warning('调整分值不能为 0');
    return;
  }
  if (delta < -50 || delta > 50) {
    ElMessage.warning('调整分值范围为 -50 ~ 50');
    return;
  }
  if (!creditForm.reason.trim()) {
    ElMessage.warning('请填写调整原因');
    return;
  }
  creditSubmitting.value = true;
  try {
    await adjustUserCredit(creditTarget.value.id, delta, creditForm.reason.trim());
    ElMessage.success('信用分已调整');
    creditVisible.value = false;
    await load(query.page);
  } catch (e) {
    ElMessage.error((e as Error).message);
  } finally {
    creditSubmitting.value = false;
  }
}

async function resetPwd(row: UserEntity) {
  try {
    const res = await ElMessageBox.prompt(
      `确认重置用户「${row.username}」的密码？重置后旧密码立即失效。请填写重置原因（必填，写入操作日志）：`,
      '重置密码',
      {
        type: 'warning',
        confirmButtonText: '确认重置',
        inputPlaceholder: '请填写原因（必填）',
        inputValidator: reasonValidator,
      }
    );
    const tempPassword = await resetUserPassword(row.id, res.value.trim());
    await ElMessageBox.alert(
      `临时密码：${tempPassword}（请立即转告用户，此密码仅显示一次）`,
      '重置成功',
      { type: 'success', confirmButtonText: '我已记录' }
    );
  } catch (e) {
    if (e === 'cancel' || e === 'close' || (e as Error)?.name === 'CanceledError') return;
    ElMessage.error((e as Error).message);
  }
}
</script>

<style scoped>
.pager { margin-top: 12px; justify-content: flex-end; }
.penalty-line { font-size: 12px; color: #909399; margin-top: 2px; }
.penalty-line.danger { color: #f56c6c; font-weight: 600; }
.tutor-meta-line { margin-bottom: 2px; }
.ops { display: flex; flex-wrap: wrap; gap: 2px 10px; }
.ops .el-button { margin-left: 0; }
.tip { margin-left: 10px; color: #909399; font-size: 12px; }
.toolbar { display: flex; align-items: center; gap: 10px; margin-bottom: 12px; }
.toolbar-tip { color: #909399; font-size: 12px; }
</style>