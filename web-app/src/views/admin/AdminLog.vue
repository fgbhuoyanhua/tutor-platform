<template>
  <div>
    <el-card>
      <template #header>
        <div class="card-header">
          <span>管理员操作日志</span>
          <el-button size="small" @click="load(1)">刷新</el-button>
        </div>
      </template>

      <div class="filter-bar">
        <el-input v-model="query.operator" placeholder="操作人（姓名/账号）" clearable style="width: 180px" @keyup.enter="search" @clear="search" />
        <el-input v-model="query.action" placeholder="操作类型（如：审核/状态/撤销）" clearable style="width: 220px" @keyup.enter="search" @clear="search" />
        <el-input v-model="query.keyword" placeholder="关键词（详情内容）" clearable style="width: 200px" @keyup.enter="search" @clear="search" />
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
      </div>

      <el-table :data="list" v-loading="loading" stripe>
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column prop="adminName" label="操作人" width="120" />
        <el-table-column label="操作类型" width="150">
          <template #default="{ row }">
            <el-tag size="small" :type="actionTag(row.action)">{{ row.action }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作对象" width="130">
          <template #default="{ row }">
            <span v-if="row.targetType">{{ targetLabel(row.targetType) }} #{{ row.targetId }}</span>
            <span v-else>—</span>
          </template>
        </el-table-column>
        <el-table-column prop="detail" label="详情" min-width="220" show-overflow-tooltip />
        <el-table-column label="操作时间" width="165">
          <template #default="{ row }">{{ formatDateTime(row.createTime) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="90" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openDetail(row)">查看详情</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-empty v-if="!loading && list.length === 0" description="暂无符合条件的操作日志" />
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

    <el-dialog v-model="detailVisible" title="操作日志详情" width="600px">
      <el-descriptions v-if="current" :column="1" border>
        <el-descriptions-item label="日志 ID">{{ current.id }}</el-descriptions-item>
        <el-descriptions-item label="操作人">{{ current.adminName }}</el-descriptions-item>
        <el-descriptions-item label="操作类型">{{ current.action }}</el-descriptions-item>
        <el-descriptions-item label="操作对象">
          {{ current.targetType ? `${targetLabel(current.targetType)} #${current.targetId}` : '—' }}
        </el-descriptions-item>
        <el-descriptions-item label="操作时间">{{ formatDateTime(current.createTime) }}</el-descriptions-item>
        <el-descriptions-item label="完整详情">
          <div class="detail-box">{{ current.detail || '—' }}</div>
          <el-button v-if="current.detail" size="small" style="margin-top: 8px" @click="copyDetail">复制详情</el-button>
        </el-descriptions-item>
      </el-descriptions>
      <template #footer>
        <el-button type="primary" @click="detailVisible = false">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue';
import { ElMessage } from 'element-plus';
import {
  pageAdminLogs,
  formatDateTime,
  type AdminLogEntity,
} from '@tutor-platform/frontend-common';

const loading = ref(false);
const list = ref<AdminLogEntity[]>([]);
const total = ref(0);
const query = reactive<{ page: number; size: number; operator?: string; action?: string; keyword?: string }>({
  page: 1,
  size: 10,
});
const dateRange = ref<[string, string] | null>(null);
const detailVisible = ref(false);
const current = ref<AdminLogEntity | null>(null);

function actionTag(action: string): 'primary' | 'warning' | 'danger' | 'success' | 'info' {
  if (!action) return 'info';
  if (action.includes('审核')) return 'warning';
  if (action.includes('撤销')) return 'info';
  if (action.includes('状态') || action.includes('封禁') || action.includes('解冻') || action.includes('解封')) return 'danger';
  if (action.includes('信用') || action.includes('限制')) return 'success';
  return 'primary';
}

function targetLabel(type: string): string {
  if (type === 'tutor') return '家教';
  if (type === 'user') return '用户';
  if (type === 'order' || type === 'appointment') return '订单';
  if (type === 'complaint') return '投诉';
  if (type === 'violation') return '违规记录';
  if (type === 'announcement') return '公告';
  return type;
}

onMounted(() => load(1));

function search() {
  load(1);
}

function reset() {
  query.operator = '';
  query.action = '';
  query.keyword = '';
  dateRange.value = null;
  load(1);
}

async function load(page: number) {
  loading.value = true;
  try {
    query.page = page;
    const res = await pageAdminLogs({
      page: query.page,
      size: query.size,
      operator: query.operator?.trim() || undefined,
      action: query.action?.trim() || undefined,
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

function openDetail(row: AdminLogEntity) {
  current.value = row;
  detailVisible.value = true;
}

async function copyDetail() {
  if (!current.value?.detail) return;
  try {
    await navigator.clipboard.writeText(current.value.detail);
    ElMessage.success('详情已复制');
  } catch {
    ElMessage.info('复制失败，请手动选择文本复制');
  }
}
</script>

<style scoped>
.card-header { display: flex; justify-content: space-between; align-items: center; }
.filter-bar { display: flex; flex-wrap: wrap; gap: 10px; margin-bottom: 14px; }
.pager { margin-top: 16px; justify-content: flex-end; }
.detail-box { white-space: pre-wrap; line-height: 1.8; word-break: break-all; }
</style>