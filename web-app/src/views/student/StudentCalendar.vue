<template>
  <el-card v-loading="loading">
    <template #header>
      <div class="cal-header">
        <span>我的课程表（{{ weekStart }} ~ {{ weekEnd }}）</span>
        <div class="cal-tools">
          <el-date-picker
            v-model="monthValue"
            type="month"
            value-format="YYYY-MM"
            size="small"
            :clearable="false"
            placeholder="选择月份"
            style="width: 130px"
            @change="onMonthChange"
          />
          <el-date-picker
            v-model="dateJump"
            type="date"
            value-format="YYYY-MM-DD"
            size="small"
            :clearable="false"
            placeholder="跳转到日期"
            style="width: 140px"
            @change="onDateJump"
          />
          <el-button size="small" @click="shiftWeek(-1)">上一周</el-button>
          <el-button size="small" @click="shiftWeek(0)">本周</el-button>
          <el-button size="small" @click="shiftWeek(1)">下一周</el-button>
          <el-button type="primary" size="small" :loading="exporting" @click="exportIcs">
            导出 .ics
          </el-button>
        </div>
      </div>
    </template>
    <div class="range-tip">当前加载范围：{{ loadedRangeLabel }}（选择月份时含整月及跨月周），按周切换会自动刷新该周订单</div>
    <div class="calendar">
      <div v-for="(day, idx) in days" :key="idx" class="day-col">
        <div class="day-head" :class="{ today: isToday(day.date) }">
          <div class="week">{{ day.week }}</div>
          <div class="date">{{ day.date.slice(5) }}</div>
        </div>
        <div class="slots">
          <div v-if="day.lessons.length === 0" class="empty-slot">—</div>
          <div
            v-for="l in day.lessons"
            :key="l.id"
            class="lesson"
            :class="statusClass(l.status)"
          >
            <div class="l-time">{{ l.timeSlot }}</div>
            <div class="l-name">{{ l.tutorName }} · {{ l.subjectName }}</div>
            <div class="l-status">{{ statusLabel(l.status) }}</div>
          </div>
        </div>
      </div>
    </div>
  </el-card>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import { ElMessage } from 'element-plus';
import { exportCalendarIcs, pageOrders, type OrderVO } from '@tutor-platform/frontend-common';

const loading = ref(false);
const exporting = ref(false);
const allOrders = ref<OrderVO[]>([]);
const cursor = ref(startOfWeek(new Date()));
const monthValue = ref(fmt(new Date()).slice(0, 7));
const dateJump = ref(fmt(new Date()));
const loadedRangeLabel = ref('');

const WEEK_NAMES = ['周日', '周一', '周二', '周三', '周四', '周五', '周六'];

function startOfWeek(d: Date): Date {
  const r = new Date(d);
  const day = r.getDay() || 7;
  r.setDate(r.getDate() - day + 1);
  r.setHours(0, 0, 0, 0);
  return r;
}

function fmt(d: Date): string {
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
}

function parseDate(s: string): Date {
  const [y, m, d] = s.split('-').map(Number);
  return new Date(y, (m || 1) - 1, d || 1);
}

const days = computed(() => {
  const result: { date: string; week: string; lessons: OrderVO[] }[] = [];
  for (let i = 0; i < 7; i++) {
    const d = new Date(cursor.value);
    d.setDate(d.getDate() + i);
    const key = fmt(d);
    const lessons = allOrders.value.filter(
      (o) => o.appointDate === key && (o.status === 1 || o.status === 2 || o.status === 3)
    );
    lessons.sort((a, b) => (a.timeSlot < b.timeSlot ? -1 : 1));
    result.push({ date: key, week: WEEK_NAMES[d.getDay()], lessons });
  }
  return result;
});

const weekStart = computed(() => fmt(cursor.value));
const weekEnd = computed(() => {
  const d = new Date(cursor.value);
  d.setDate(d.getDate() + 6);
  return fmt(d);
});

function isToday(dateStr: string): boolean {
  return dateStr === fmt(new Date());
}

function statusClass(s: number): string {
  if (s === 2) return 'teaching';
  if (s === 3) return 'finished';
  return 'booked';
}

function statusLabel(s: number): string {
  if (s === 1) return '已预约';
  if (s === 2) return '授课中';
  if (s === 3) return '已完成';
  return '';
}

/** 按日期范围分页拉全所有订单，避免只缓存前 200 条或只显示首次加载数据 */
async function loadRange(start: string, end: string): Promise<OrderVO[]> {
  loading.value = true;
  try {
    const all: OrderVO[] = [];
    const size = 100;
    let page = 1;
    while (page <= 20) {
      const res = await pageOrders({ page, size, startDate: start, endDate: end });
      all.push(...res.records);
      if (res.records.length < size || all.length >= res.total) break;
      page++;
    }
    allOrders.value = all;
    loadedRangeLabel.value = `${start} ~ ${end}`;
    return all;
  } catch (e) {
    ElMessage.error((e as Error).message);
    return [];
  } finally {
    loading.value = false;
  }
}

function loadWeek() {
  loadRange(weekStart.value, weekEnd.value);
}

function shiftWeek(dir: number) {
  if (dir === 0) {
    cursor.value = startOfWeek(new Date());
  } else {
    const d = new Date(cursor.value);
    d.setDate(d.getDate() + dir * 7);
    cursor.value = d;
  }
  dateJump.value = fmt(cursor.value);
  monthValue.value = fmt(cursor.value).slice(0, 7);
  loadWeek();
}

async function onMonthChange() {
  if (!monthValue.value) return;
  const ym = monthValue.value;
  const first = parseDate(`${ym}-01`);
  const last = new Date(first.getFullYear(), first.getMonth() + 1, 0);
  // 周视图显示的一周可能跨月（如 9/28~10/4），请求范围必须覆盖整月并补齐两端跨月周，避免边界日期课程丢失
  const rangeStart = startOfWeek(first);
  const rangeEnd = startOfWeek(last);
  rangeEnd.setDate(rangeEnd.getDate() + 6);
  const orders = await loadRange(fmt(rangeStart), fmt(rangeEnd));
  // 当前月默认回到今天所在周；历史/未来月份优先定位到当月有课的第一周，避免选完月份停在空白首周
  let target = first;
  if (ym === fmt(new Date()).slice(0, 7)) {
    target = new Date();
  } else {
    const monthOrders = orders
      .filter((o) => (o.appointDate || '').startsWith(ym)
        && (o.status === 1 || o.status === 2 || o.status === 3))
      .sort((a, b) => (a.appointDate || '').localeCompare(b.appointDate || ''));
    if (monthOrders.length > 0) target = parseDate(monthOrders[0].appointDate);
  }
  cursor.value = startOfWeek(target);
  dateJump.value = fmt(target);
}

function onDateJump() {
  if (!dateJump.value) return;
  const d = parseDate(dateJump.value);
  cursor.value = startOfWeek(d);
  monthValue.value = fmt(d).slice(0, 7);
  loadWeek();
}

/** 导出当前月份选择框对应的整月课程表（.ics，标准 iCalendar，可导入手机/电脑日历） */
async function exportIcs() {
  if (exporting.value) return;
  const ym = monthValue.value || fmt(new Date()).slice(0, 7);
  exporting.value = true;
  try {
    const { blob, filename } = await exportCalendarIcs(ym);
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = filename || `courses-${ym}.ics`;
    document.body.appendChild(a);
    a.click();
    document.body.removeChild(a);
    setTimeout(() => URL.revokeObjectURL(url), 1000);
    ElMessage.success(`已导出 ${ym} 课程表：${a.download}`);
  } catch (e) {
    ElMessage.error((e as Error).message || '导出失败');
  } finally {
    exporting.value = false;
  }
}

onMounted(loadWeek);
</script>

<style scoped>
.cal-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
.cal-tools {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.range-tip {
  font-size: 12px;
  color: #909399;
  margin-bottom: 10px;
}
.calendar {
  display: flex;
  gap: 8px;
}
.day-col {
  flex: 1;
  min-width: 0;
}
.day-head {
  text-align: center;
  padding: 8px 0;
  background: #f5f7fa;
  border-radius: 6px;
  margin-bottom: 8px;
}
.day-head.today {
  background: linear-gradient(135deg, rgba(59,130,246,0.12), rgba(6,182,212,0.12));
}
.week {
  font-size: 12px;
  color: #909399;
}
.date {
  font-size: 14px;
  font-weight: 600;
  color: #303133;
}
.slots {
  min-height: 180px;
}
.empty-slot {
  text-align: center;
  color: #c0c4cc;
  padding: 20px 0;
}
.lesson {
  padding: 8px;
  border-radius: 8px;
  margin-bottom: 6px;
  font-size: 12px;
  color: #fff;
}
.lesson.booked { background: linear-gradient(135deg, #3b82f6, #60a5fa); }
.lesson.teaching { background: linear-gradient(135deg, #f59e0b, #fbbf24); }
.lesson.finished { background: linear-gradient(135deg, #10b981, #34d399); }
.l-time { font-weight: 600; }
.l-name { margin-top: 2px; opacity: 0.95; }
.l-status { margin-top: 4px; font-size: 11px; opacity: 0.85; }
@media (max-width: 900px) {
  .calendar { overflow-x: auto; }
  .day-col { min-width: 110px; }
}
</style>