<template>
  <div>
    <el-card v-loading="loading">
      <template #header>
        <div class="head">
          <span>我的学习报告</span>
          <span class="total">共 {{ total }} 份报告</span>
        </div>
        <div class="tip">
          老师会在课程完成后填写学习报告；这里按最近更新时间汇总展示全部报告，点击「展开全文」可查看完整内容。
        </div>
      </template>

      <div v-if="list.length > 0" class="report-list">
        <div v-for="r in list" :key="r.id" class="report-card">
          <div class="report-head">
            <div class="report-main">
              <span class="tutor">{{ r.tutorName || '老师' }}</span>
              <el-tag size="small" type="primary">{{ r.subjectName || '未知科目' }}</el-tag>
            </div>
            <span class="time">更新于 {{ formatDateTime(r.updateTime || r.createTime || '') || '—' }}</span>
          </div>
          <div class="report-meta">
            <span>授课时间：{{ r.appointDate || '—' }} {{ r.timeSlot || '' }}</span>
            <span>订单号：{{ r.orderNo || '—' }}</span>
          </div>
          <div class="report-content">
            <template v-if="isLong(r) && !expanded[r.id]">{{ r.content.slice(0, COLLAPSE_LIMIT) }}…</template>
            <template v-else>{{ r.content || '（报告内容为空）' }}</template>
          </div>
          <el-button v-if="isLong(r)" link type="primary" size="small" @click="toggle(r.id)">
            {{ expanded[r.id] ? '收起' : '展开全文' }}
          </el-button>
        </div>
      </div>
      <el-empty
        v-else-if="!loading"
        description="还没有学习报告，完成课程后老师会在这里留下学习反馈"
      />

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
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue';
import { ElMessage } from 'element-plus';
import {
  formatDateTime,
  listMyStudyReports,
  type StudyReportSummaryVO,
} from '@tutor-platform/frontend-common';

const COLLAPSE_LIMIT = 120;

const loading = ref(false);
const list = ref<StudyReportSummaryVO[]>([]);
const total = ref(0);
const query = reactive({ page: 1, size: 10 });
const expanded = reactive<Record<number, boolean>>({});

function isLong(r: StudyReportSummaryVO): boolean {
  return (r.content || '').length > COLLAPSE_LIMIT;
}

function toggle(id: number) {
  expanded[id] = !expanded[id];
}

onMounted(() => load(1));

async function load(page: number) {
  loading.value = true;
  try {
    query.page = page;
    const res = await listMyStudyReports(query.page, query.size);
    list.value = res.records || [];
    total.value = res.total || 0;
    for (const key of Object.keys(expanded)) {
      delete expanded[Number(key)];
    }
  } catch (e) {
    ElMessage.error((e as Error).message);
  } finally {
    loading.value = false;
  }
}
</script>

<style scoped>
.head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  font-weight: 600;
}
.total {
  font-size: 13px;
  color: #409eff;
  font-weight: 500;
}
.tip {
  margin-top: 8px;
  font-size: 12px;
  color: #909399;
  font-weight: 400;
  line-height: 1.6;
}
.report-list {
  display: flex;
  flex-direction: column;
  gap: 14px;
}
.report-card {
  border: 1px solid #ebeef5;
  border-radius: 10px;
  padding: 14px 16px;
  background: #fafcff;
}
.report-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
.report-main {
  display: flex;
  align-items: center;
  gap: 8px;
}
.tutor {
  font-size: 15px;
  font-weight: 600;
  color: #1f2d3d;
}
.time {
  font-size: 12px;
  color: #909399;
}
.report-meta {
  margin-top: 8px;
  display: flex;
  gap: 18px;
  flex-wrap: wrap;
  font-size: 12px;
  color: #606266;
}
.report-content {
  margin-top: 10px;
  font-size: 13px;
  line-height: 1.8;
  color: #303133;
  white-space: pre-wrap;
  word-break: break-word;
}
.pager {
  margin-top: 14px;
  justify-content: flex-end;
}
</style>
