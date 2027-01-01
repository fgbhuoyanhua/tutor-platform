<template>
  <div class="availability-page">
    <el-alert
      type="warning"
      :closable="false"
      show-icon
      class="tip-alert"
      title="管理员排班干预：可查看并调整任意老师的周模板、日期例外与批量节假日。保存/停课/批量停课立即生效，会向受影响订单学生发送站内通知并取消该时段活动候补（不会自动取消订单），同时写入管理员操作日志。"
    />

    <el-card class="block-card">
      <template #header>
        <div class="card-head">
          <span class="card-title">选择老师</span>
          <span class="range-tip">共 {{ tutorOptionsList.length }} 位老师账号（含待审核/已下架）</span>
        </div>
      </template>
      <el-form inline @submit.prevent>
        <el-form-item label="老师">
          <el-select
            v-model="selectedTutorUserId"
            filterable
            clearable
            placeholder="选择老师查看排班"
            style="width: 320px"
            @change="onTutorChange"
          >
            <el-option
              v-for="t in tutorOptionsList"
              :key="t.tutorId"
              :label="tutorOptionLabel(t)"
              :value="t.tutorId"
            />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="loading" :disabled="!selectedTutorUserId" @click="load">
            刷新排班
          </el-button>
        </el-form-item>
        <el-form-item>
          <el-button :loading="cleaningAll" @click="cleanupAllExpired">清理全部过期例外</el-button>
        </el-form-item>
      </el-form>
      <div v-if="selectedTutorLabel" class="weights-hint">当前查看：{{ selectedTutorLabel }}（tutorUserId={{ selectedTutorUserId }}）</div>
    </el-card>

    <el-empty v-if="!selectedTutorUserId" description="请选择老师查看并干预排班" />

    <template v-else>
      <el-card v-loading="loading" class="block-card">
        <template #header>
          <div class="card-head">
            <div class="head-left">
              <span class="card-title">周可授课模板</span>
              <el-tag :type="templateConfigured ? 'success' : 'info'" size="small" effect="plain">
                {{ templateConfigured ? '已保存自定义排班' : '默认全部可约（尚未保存排班）' }}
              </el-tag>
            </div>
            <div class="head-actions">
              <el-button size="small" :disabled="loading || saving" @click="enableAll">全部开启</el-button>
              <el-button size="small" :disabled="loading || saving" @click="disableAll">全部关闭</el-button>
              <el-button size="small" :disabled="!isDirty || saving" @click="resetDraft">重置为已保存</el-button>
            </div>
          </div>
        </template>

        <div v-if="upcomingActiveOrders.length > 0" class="upcoming-line">
          未来 30 天未完成订单（保存前会提示）：
          <span v-for="(o, idx) in upcomingActiveOrders" :key="idx" class="upcoming-item">
            {{ o.date }} {{ o.timeSlot }} ×{{ o.count }}
          </span>
        </div>

        <div class="matrix-wrap">
          <table class="matrix">
            <thead>
              <tr>
                <th class="day-col">星期</th>
                <th v-for="slot in TIME_SLOTS" :key="slot" class="slot-col">{{ slot }}</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="day in WEEKDAYS" :key="day.value">
                <td class="day-col">{{ day.label }}</td>
                <td v-for="slot in TIME_SLOTS" :key="slot">
                  <button
                    type="button"
                    class="cell"
                    :class="{ on: isEnabled(day.value, slot), off: !isEnabled(day.value, slot) }"
                    :aria-pressed="isEnabled(day.value, slot)"
                    :disabled="saving || loading"
                    @click="toggleCell(day.value, slot)"
                  >
                    {{ isEnabled(day.value, slot) ? '可授课' : '不可授课' }}
                  </button>
                </td>
              </tr>
            </tbody>
          </table>
        </div>

        <div class="save-row">
          <el-button type="primary" :loading="saving" :disabled="!isDirty || loading" @click="saveTemplate">
            保存模板干预
          </el-button>
          <span v-if="isDirty" class="dirty-tip">有未保存修改</span>
          <span v-else class="saved-tip">当前显示与已保存排班一致</span>
        </div>
      </el-card>

      <el-card class="block-card">
        <template #header>
          <div class="card-head">
            <div class="head-left">
              <span class="card-title">批量节假日 / 连续停课</span>
              <span class="range-tip">区间内所选时段统一停课或加开</span>
            </div>
          </div>
        </template>
        <el-form inline class="exception-form" @submit.prevent>
          <el-form-item label="开始日期">
            <el-date-picker
              v-model="batchStartDate"
              type="date"
              value-format="YYYY-MM-DD"
              :clearable="false"
              :disabled-date="disabledDate"
              placeholder="开始日期"
              style="width: 150px"
            />
          </el-form-item>
          <el-form-item label="结束日期">
            <el-date-picker
              v-model="batchEndDate"
              type="date"
              value-format="YYYY-MM-DD"
              :clearable="false"
              :disabled-date="disabledDate"
              placeholder="结束日期"
              style="width: 150px"
            />
          </el-form-item>
          <el-form-item label="时段">
            <el-checkbox-group v-model="batchSlots">
              <el-checkbox v-for="slot in TIME_SLOTS" :key="slot" :value="slot">{{ slot }}</el-checkbox>
            </el-checkbox-group>
            <el-button link type="primary" size="small" @click="toggleBatchAllSlots">
              {{ batchSlots.length === TIME_SLOTS.length ? '全不选' : '全选四档' }}
            </el-button>
          </el-form-item>
          <el-form-item label="类型">
            <el-radio-group v-model="batchAvailable">
              <el-radio :value="false">停课</el-radio>
              <el-radio :value="true">临时加开</el-radio>
            </el-radio-group>
          </el-form-item>
          <el-form-item label="备注">
            <el-input v-model="batchNote" maxlength="100" show-word-limit placeholder="选填，如：国庆假期 / 平台统一停课" style="width: 240px" />
          </el-form-item>
          <el-form-item>
            <el-button type="primary" :loading="savingBatch" :disabled="loading" @click="submitBatch">
              批量干预
            </el-button>
          </el-form-item>
        </el-form>
        <div class="weights-hint">未勾选任何时段时默认四档全部；批量停课会按本次新变为不可授课的时段通知活跃订单学生并取消候补。</div>
      </el-card>

      <el-card class="block-card">
        <template #header>
          <div class="card-head">
            <span class="card-title">日期例外（未来 30 天）</span>
            <span class="range-tip">可选范围：{{ todayStr }} ~ {{ maxDateStr }}（Asia/Shanghai）</span>
          </div>
        </template>

        <el-form inline class="exception-form" @submit.prevent>
          <el-form-item label="日期">
            <el-date-picker
              v-model="exDate"
              type="date"
              value-format="YYYY-MM-DD"
              :clearable="false"
              :disabled-date="disabledDate"
              placeholder="选择日期"
              style="width: 150px"
            />
          </el-form-item>
          <el-form-item label="时段">
            <el-select v-model="exSlot" style="width: 140px">
              <el-option v-for="slot in TIME_SLOTS" :key="slot" :label="slot" :value="slot" />
            </el-select>
          </el-form-item>
          <el-form-item label="类型">
            <el-radio-group v-model="exAvailable">
              <el-radio :value="false">停课</el-radio>
              <el-radio :value="true">临时加开</el-radio>
            </el-radio-group>
          </el-form-item>
          <el-form-item label="备注">
            <el-input v-model="exNote" maxlength="100" show-word-limit placeholder="选填，如：出差 / 平台干预" style="width: 220px" />
          </el-form-item>
          <el-form-item>
            <el-button type="primary" :loading="savingException" :disabled="loading" @click="submitException">
              保存例外
            </el-button>
          </el-form-item>
        </el-form>
        <div v-if="existingExceptionForForm" class="overwrite-tip">
          该日期时段已有例外（{{ existingExceptionForForm.available ? '临时加开' : '停课' }}），提交将覆盖为新设置。
        </div>

        <el-table :data="exceptions" size="small" empty-text="暂无日期例外（全部按周模板判断）">
          <el-table-column prop="date" label="日期" width="120" />
          <el-table-column prop="timeSlot" label="时段" width="130" />
          <el-table-column label="类型" width="110">
            <template #default="{ row }">
              <el-tag :type="row.available ? 'success' : 'danger'" size="small">
                {{ row.available ? '临时加开' : '停课' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="备注" min-width="180">
            <template #default="{ row }">{{ row.note || '—' }}</template>
          </el-table-column>
          <el-table-column label="操作" width="100" fixed="right">
            <template #default="{ row }">
              <el-button
                type="danger"
                link
                :loading="deletingKey === row.date + '|' + row.timeSlot"
                @click="removeException(row)"
              >
                删除
              </el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-card>
    </template>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import {
  adminCleanupExpiredAvailabilityExceptions,
  adminDeleteTutorAvailabilityException,
  adminSaveTutorAvailability,
  adminSaveTutorAvailabilityException,
  adminSaveTutorAvailabilityExceptionBatch,
  getTutorAvailabilityForAdmin,
  tutorOptions as fetchTutorOptions,
  type TutorAvailabilityExceptionVO,
  type TutorAvailabilityRuleVO,
  type TutorAvailabilityVO,
  type TutorOptionVO,
  type TutorUpcomingActiveOrderVO,
} from '@tutor-platform/frontend-common';

const TIME_SLOTS = ['09:00-11:00', '13:00-15:00', '16:00-18:00', '19:00-21:00'];
const WEEKDAYS = [
  { value: 1, label: '周一' },
  { value: 2, label: '周二' },
  { value: 3, label: '周三' },
  { value: 4, label: '周四' },
  { value: 5, label: '周五' },
  { value: 6, label: '周六' },
  { value: 7, label: '周日' },
];

const tutorOptionsList = ref<TutorOptionVO[]>([]);
const selectedTutorUserId = ref<number | undefined>(undefined);
const loading = ref(false);
const saving = ref(false);
const savingException = ref(false);
const savingBatch = ref(false);
const cleaningAll = ref(false);
const deletingKey = ref('');
const templateConfigured = ref(false);
const savedRules = ref<TutorAvailabilityRuleVO[]>([]);
const draftRules = ref<TutorAvailabilityRuleVO[]>([]);
const exceptions = ref<TutorAvailabilityExceptionVO[]>([]);
const upcomingActiveOrders = ref<TutorUpcomingActiveOrderVO[]>([]);

const todayStr = ref('');
const maxDateStr = ref('');
const exDate = ref('');
const exSlot = ref(TIME_SLOTS[0]);
const exAvailable = ref(false);
const exNote = ref('');
const batchStartDate = ref('');
const batchEndDate = ref('');
const batchSlots = ref<string[]>([...TIME_SLOTS]);
const batchAvailable = ref(false);
const batchNote = ref('');

function tutorOptionLabel(t: TutorOptionVO): string {
  const status = t.tutorStatus === 1 ? '' : t.tutorStatus === 0 ? ' · 待审核' : ' · 已下架';
  return `${t.tutorName}（${t.subjectName || '未设置科目'}${status}）`;
}

const selectedTutorLabel = computed<string>(() => {
  const hit = tutorOptionsList.value.find((t) => t.tutorId === selectedTutorUserId.value);
  return hit ? tutorOptionLabel(hit) : '';
});

function fmtDate(d: Date): string {
  const y = d.getFullYear();
  const m = String(d.getMonth() + 1).padStart(2, '0');
  const day = String(d.getDate()).padStart(2, '0');
  return `${y}-${m}-${day}`;
}

function parseDateStr(s: string): Date {
  const [y, m, d] = s.split('-').map(Number);
  return new Date(y, (m || 1) - 1, d || 1);
}

function isoWeekday(dateStr: string): number {
  const d = parseDateStr(dateStr).getDay();
  return d === 0 ? 7 : d;
}

function cloneRules(list: TutorAvailabilityRuleVO[]): TutorAvailabilityRuleVO[] {
  return list.map((r) => ({ weekday: r.weekday, timeSlot: r.timeSlot, enabled: r.enabled }));
}

function applyVO(vo: TutorAvailabilityVO): void {
  templateConfigured.value = !!vo.templateConfigured;
  savedRules.value = cloneRules(vo.rules || []);
  draftRules.value = cloneRules(vo.rules || []);
  exceptions.value = vo.exceptions || [];
  upcomingActiveOrders.value = vo.upcomingActiveOrders || [];
}

function resetState(): void {
  templateConfigured.value = false;
  savedRules.value = [];
  draftRules.value = [];
  exceptions.value = [];
  upcomingActiveOrders.value = [];
}

async function loadTutorOptions(): Promise<void> {
  try {
    tutorOptionsList.value = await fetchTutorOptions();
  } catch (e) {
    ElMessage.error((e as Error).message || '加载老师列表失败');
  }
}

async function load(): Promise<void> {
  if (!selectedTutorUserId.value) return;
  loading.value = true;
  try {
    const vo = await getTutorAvailabilityForAdmin(selectedTutorUserId.value);
    applyVO(vo);
  } catch (e) {
    resetState();
    ElMessage.error((e as Error).message || '加载老师排班失败');
  } finally {
    loading.value = false;
  }
}

function onTutorChange(): void {
  resetState();
  if (selectedTutorUserId.value) {
    load();
  }
}

const draftMap = computed<Record<string, boolean>>(() => {
  const map: Record<string, boolean> = {};
  for (const r of draftRules.value) {
    map[`${r.weekday}|${r.timeSlot}`] = !!r.enabled;
  }
  return map;
});

function isEnabled(weekday: number, slot: string): boolean {
  return !!draftMap.value[`${weekday}|${slot}`];
}

const isDirty = computed<boolean>(() => {
  if (savedRules.value.length !== draftRules.value.length) return true;
  for (const r of draftRules.value) {
    const old = savedRules.value.find((x) => x.weekday === r.weekday && x.timeSlot === r.timeSlot);
    if (!old || old.enabled !== r.enabled) return true;
  }
  return false;
});

function toggleCell(weekday: number, slot: string): void {
  if (saving.value || loading.value) return;
  const target = draftRules.value.find((r) => r.weekday === weekday && r.timeSlot === slot);
  if (target) target.enabled = !target.enabled;
}

function setAll(enabled: boolean): void {
  draftRules.value = draftRules.value.map((r) => ({ ...r, enabled }));
}

function enableAll(): void {
  setAll(true);
}

async function disableAll(): Promise<void> {
  try {
    await ElMessageBox.confirm('确定将该老师全部 28 个时段设为不可授课吗？保存后立即生效；已有订单不会自动取消，涉及未完成订单会通知学生协商，该时段候补将自动取消并通知。', '全部关闭确认', {
      type: 'warning',
      confirmButtonText: '确定',
      cancelButtonText: '取消',
    });
  } catch {
    return;
  }
  setAll(false);
}

function resetDraft(): void {
  draftRules.value = cloneRules(savedRules.value);
}

function affectedOrdersForTemplateCell(weekday: number, slot: string): number {
  return upcomingActiveOrders.value
    .filter((o) => isoWeekday(o.date) === weekday && o.timeSlot === slot)
    .reduce((sum, o) => sum + (o.count || 0), 0);
}

function affectedOrdersForDate(date: string, slot: string): number {
  return upcomingActiveOrders.value
    .filter((o) => o.date === date && o.timeSlot === slot)
    .reduce((sum, o) => sum + (o.count || 0), 0);
}

function countAffectedByOffCells(): number {
  let total = 0;
  for (const r of draftRules.value) {
    if (!r.enabled) {
      const old = savedRules.value.find((x) => x.weekday === r.weekday && x.timeSlot === r.timeSlot);
      if (!old || old.enabled) {
        total += affectedOrdersForTemplateCell(r.weekday, r.timeSlot);
      }
    }
  }
  return total;
}

async function saveTemplate(): Promise<void> {
  if (!selectedTutorUserId.value || saving.value || loading.value || !isDirty.value) return;
  const affected = countAffectedByOffCells();
  if (affected > 0) {
    try {
      await ElMessageBox.confirm(
        `该调整涉及 ${affected} 笔未完成订单，不会自动取消或修改订单状态；保存后会向相关学生发送站内通知协商调课，并自动取消受影响时段的候补。是否继续保存？`,
        '已有未完成订单提示',
        { type: 'warning', confirmButtonText: '继续保存', cancelButtonText: '取消' }
      );
    } catch {
      return;
    }
  }
  saving.value = true;
  try {
    const vo = await adminSaveTutorAvailability(
      selectedTutorUserId.value,
      draftRules.value.map((r) => ({ weekday: r.weekday, timeSlot: r.timeSlot, enabled: r.enabled }))
    );
    applyVO(vo);
    ElMessage.success('老师排班模板已保存');
  } catch (e) {
    ElMessage.error((e as Error).message || '保存排班失败');
  } finally {
    saving.value = false;
  }
}

function disabledDate(time: Date): boolean {
  const s = fmtDate(time);
  return s < todayStr.value || s > maxDateStr.value;
}

const existingExceptionForForm = computed<TutorAvailabilityExceptionVO | undefined>(() =>
  exceptions.value.find((e) => e.date === exDate.value && e.timeSlot === exSlot.value)
);

async function submitException(): Promise<void> {
  if (!selectedTutorUserId.value || savingException.value) return;
  if (!exDate.value) {
    ElMessage.warning('请选择日期');
    return;
  }
  if (exDate.value < todayStr.value || exDate.value > maxDateStr.value) {
    ElMessage.warning(`日期必须在 ${todayStr.value} ~ ${maxDateStr.value} 之间`);
    return;
  }
  if (exNote.value.trim().length > 100) {
    ElMessage.warning('备注不能超过100字');
    return;
  }
  if (exAvailable.value === false) {
    const affected = affectedOrdersForDate(exDate.value, exSlot.value);
    if (affected > 0) {
      try {
        await ElMessageBox.confirm(
          `该日期时段涉及 ${affected} 笔未完成订单，不会自动取消或修改订单状态；保存后会向相关学生发送站内通知协商调课，并自动取消该时段的候补。是否继续设置停课？`,
          '已有未完成订单提示',
          { type: 'warning', confirmButtonText: '继续设置', cancelButtonText: '取消' }
        );
      } catch {
        return;
      }
    }
  }
  savingException.value = true;
  try {
    const vo = await adminSaveTutorAvailabilityException(selectedTutorUserId.value, {
      date: exDate.value,
      timeSlot: exSlot.value,
      available: exAvailable.value,
      note: exNote.value.trim() || undefined,
    });
    applyVO(vo);
    exNote.value = '';
    ElMessage.success(exAvailable.value ? '已设置临时加开' : '已设置停课');
  } catch (e) {
    ElMessage.error((e as Error).message || '保存日期例外失败');
  } finally {
    savingException.value = false;
  }
}

function toggleBatchAllSlots(): void {
  batchSlots.value = batchSlots.value.length === TIME_SLOTS.length ? [] : [...TIME_SLOTS];
}

function batchAffectedOrders(start: string, end: string, slots: string[]): number {
  const effectiveSlots = slots.length ? slots : TIME_SLOTS;
  return upcomingActiveOrders.value
    .filter((o) => o.date >= start && o.date <= end && effectiveSlots.includes(o.timeSlot))
    .reduce((sum, o) => sum + (o.count || 0), 0);
}

async function submitBatch(): Promise<void> {
  if (!selectedTutorUserId.value || savingBatch.value) return;
  if (!batchStartDate.value || !batchEndDate.value) {
    ElMessage.warning('请选择开始日期与结束日期');
    return;
  }
  if (batchStartDate.value < todayStr.value || batchStartDate.value > maxDateStr.value
    || batchEndDate.value < todayStr.value || batchEndDate.value > maxDateStr.value) {
    ElMessage.warning(`日期必须在 ${todayStr.value} ~ ${maxDateStr.value} 之间`);
    return;
  }
  if (batchStartDate.value > batchEndDate.value) {
    ElMessage.warning('开始日期不能晚于结束日期');
    return;
  }
  if (batchNote.value.trim().length > 100) {
    ElMessage.warning('备注不能超过100字');
    return;
  }
  if (batchAvailable.value === false) {
    const affected = batchAffectedOrders(batchStartDate.value, batchEndDate.value, batchSlots.value);
    if (affected > 0) {
      try {
        await ElMessageBox.confirm(
          `该批量停课涉及 ${affected} 笔未完成订单，不会自动取消或修改订单状态；保存后会向相关学生发送站内通知协商调课，并自动取消受影响时段的候补。是否继续批量设置？`,
          '已有未完成订单提示',
          { type: 'warning', confirmButtonText: '继续设置', cancelButtonText: '取消' }
        );
      } catch {
        return;
      }
    }
  }
  savingBatch.value = true;
  try {
    const vo = await adminSaveTutorAvailabilityExceptionBatch(selectedTutorUserId.value, {
      startDate: batchStartDate.value,
      endDate: batchEndDate.value,
      timeSlots: batchSlots.value.length ? [...batchSlots.value] : undefined,
      available: batchAvailable.value,
      note: batchNote.value.trim() || undefined,
    });
    applyVO(vo);
    batchNote.value = '';
    ElMessage.success(batchAvailable.value ? '已批量设置临时加开' : '已批量设置停课');
  } catch (e) {
    ElMessage.error((e as Error).message || '批量设置日期例外失败');
  } finally {
    savingBatch.value = false;
  }
}

async function removeException(row: TutorAvailabilityExceptionVO): Promise<void> {
  if (!selectedTutorUserId.value) return;
  const key = `${row.date}|${row.timeSlot}`;
  if (deletingKey.value === key) return;
  try {
    await ElMessageBox.confirm(
      `确定删除 ${row.date} ${row.timeSlot} 的${row.available ? '临时加开' : '停课'}例外吗？删除后恢复按周模板判断。`,
      '删除例外确认',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' }
    );
  } catch {
    return;
  }
  deletingKey.value = key;
  try {
    const vo = await adminDeleteTutorAvailabilityException(selectedTutorUserId.value, row.date, row.timeSlot);
    applyVO(vo);
    ElMessage.success('已删除例外，恢复按周模板');
  } catch (e) {
    ElMessage.error((e as Error).message || '删除例外失败');
  } finally {
    deletingKey.value = '';
  }
}

async function cleanupAllExpired(): Promise<void> {
  if (cleaningAll.value) return;
  try {
    await ElMessageBox.confirm(
      '确定清理全部老师今天之前的过期日期例外吗？仅删除历史过期记录，不影响今天及未来的排班与例外。',
      '清理全部过期例外确认',
      { type: 'warning', confirmButtonText: '清理', cancelButtonText: '取消' }
    );
  } catch {
    return;
  }
  cleaningAll.value = true;
  try {
    const deleted = await adminCleanupExpiredAvailabilityExceptions();
    ElMessage.success(`已清理 ${deleted ?? 0} 条过期例外`);
    if (selectedTutorUserId.value) await load();
  } catch (e) {
    ElMessage.error((e as Error).message || '清理过期例外失败');
  } finally {
    cleaningAll.value = false;
  }
}

onMounted(() => {
  const now = new Date();
  todayStr.value = fmtDate(now);
  const max = new Date(now.getFullYear(), now.getMonth(), now.getDate() + 30);
  maxDateStr.value = fmtDate(max);
  exDate.value = todayStr.value;
  batchStartDate.value = todayStr.value;
  batchEndDate.value = todayStr.value;
  loadTutorOptions();
});
</script>

<style scoped>
.availability-page {
  display: flex;
  flex-direction: column;
  gap: 16px;
}
.tip-alert {
  line-height: 1.6;
}
.block-card :deep(.el-card__header) {
  padding: 12px 16px;
}
.card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 8px;
}
.head-left {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
.card-title {
  font-size: 16px;
  font-weight: 600;
}
.head-actions {
  display: flex;
  gap: 8px;
  align-items: center;
  flex-wrap: wrap;
}
.range-tip {
  font-size: 12px;
  color: #909399;
}
.weights-hint {
  font-size: 12px;
  color: #909399;
  line-height: 1.6;
  margin-top: 4px;
}
.upcoming-line {
  margin-bottom: 12px;
  font-size: 13px;
  color: #606266;
  line-height: 1.8;
}
.upcoming-item {
  display: inline-block;
  margin-right: 10px;
  padding: 0 8px;
  border-radius: 4px;
  background: #f4f4f5;
  color: #606266;
}
.matrix-wrap {
  width: 100%;
  overflow-x: auto;
}
.matrix {
  width: 100%;
  min-width: 640px;
  border-collapse: collapse;
  table-layout: fixed;
}
.matrix th,
.matrix td {
  border: 1px solid #ebeef5;
  padding: 8px 6px;
  text-align: center;
  vertical-align: middle;
}
.matrix th {
  background: #f5f7fa;
  color: #606266;
  font-weight: 600;
  font-size: 13px;
}
.matrix .day-col {
  width: 80px;
  background: #fafafa;
  color: #303133;
  font-weight: 600;
}
.cell {
  width: 100%;
  min-height: 36px;
  border-radius: 6px;
  border: 1px solid transparent;
  cursor: pointer;
  font-size: 13px;
  transition: all 0.15s;
}
.cell.on {
  background: #ecf5ff;
  border-color: #b3d8ff;
  color: #409eff;
  font-weight: 600;
}
.cell.off {
  background: #f4f4f5;
  border-color: #e9e9eb;
  color: #909399;
}
.cell:disabled {
  cursor: not-allowed;
  opacity: 0.7;
}
.save-row {
  margin-top: 14px;
  display: flex;
  align-items: center;
  gap: 12px;
}
.dirty-tip {
  color: #e6a23c;
  font-size: 13px;
}
.saved-tip {
  color: #909399;
  font-size: 13px;
}
.exception-form {
  margin-bottom: 6px;
}
.overwrite-tip {
  margin-bottom: 10px;
  color: #e6a23c;
  font-size: 13px;
}
@media (max-width: 768px) {
  .head-actions {
    flex-wrap: wrap;
  }
}
</style>
