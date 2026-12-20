<template>
  <div>
    <el-card>
      <template #header>
        <div class="head">
          <span>我的候补队列</span>
          <el-button size="small" @click="load">刷新</el-button>
        </div>
        <div class="tip">
          学生只能对已被约满的时段加入候补；时段释放后系统按排队顺序通知学生，学生 30 分钟内下单即转为正式订单。
        </div>
      </template>

      <div class="filter-row">
        <el-radio-group v-model="statusFilter" size="small">
          <el-radio-button value="all">全部</el-radio-button>
          <el-radio-button value="active">排队中/已通知</el-radio-button>
          <el-radio-button value="done">已转化/已取消/已过期</el-radio-button>
        </el-radio-group>
      </div>

      <el-table :data="filtered" v-loading="loading" stripe>
        <el-table-column label="学生" width="110">
          <template #default="{ row }">{{ row.studentName || ('学生 #' + row.studentId) }}</template>
        </el-table-column>
        <el-table-column prop="subjectName" label="科目" width="100" />
        <el-table-column prop="appointDate" label="候补日期" width="120" />
        <el-table-column prop="timeSlot" label="时间段" width="140" />
        <el-table-column label="排队位置" width="110">
          <template #default="{ row }">
            <el-tag v-if="row.status === 0 || row.status === 1" size="small" type="warning" effect="plain">
              第 {{ row.queuePosition ?? '—' }} 位
            </el-tag>
            <span v-else class="muted">—</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag size="small" :type="statusTag(row.status)">{{ row.statusLabel }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="加入时间" width="155">
          <template #default="{ row }">{{ formatDateTime(row.createTime) }}</template>
        </el-table-column>
        <el-table-column label="通知 / 截止" min-width="200">
          <template #default="{ row }">
            <div v-if="row.notifiedAt">通知：{{ formatDateTime(row.notifiedAt) }}</div>
            <div v-if="row.expireTime" :class="{ warn: row.status === 1 }">截止：{{ formatDateTime(row.expireTime) }}</div>
            <span v-if="!row.notifiedAt && !row.expireTime" class="muted">—</span>
          </template>
        </el-table-column>
      </el-table>
      <el-empty v-if="!loading && filtered.length === 0" description="暂无候补记录" />
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import { ElMessage } from 'element-plus';
import { tutorWaitlist, formatDateTime, type WaitlistVO } from '@tutor-platform/frontend-common';

const loading = ref(false);
const list = ref<WaitlistVO[]>([]);
const statusFilter = ref<'all' | 'active' | 'done'>('all');

const filtered = computed(() => {
  if (statusFilter.value === 'active') return list.value.filter((r) => r.status === 0 || r.status === 1);
  if (statusFilter.value === 'done') return list.value.filter((r) => r.status >= 2);
  return list.value;
});

function statusTag(status: number): 'info' | 'warning' | 'success' | 'danger' {
  if (status === 0) return 'info';
  if (status === 1) return 'warning';
  if (status === 2) return 'success';
  return 'danger';
}

onMounted(load);

async function load() {
  loading.value = true;
  try {
    list.value = await tutorWaitlist();
  } catch (e) {
    ElMessage.error((e as Error).message);
  } finally {
    loading.value = false;
  }
}
</script>

<style scoped>
.head { display: flex; justify-content: space-between; align-items: center; font-weight: 600; }
.tip { margin-top: 8px; font-size: 12px; color: #909399; font-weight: 400; line-height: 1.6; }
.filter-row { margin-bottom: 12px; }
.muted { color: #c0c4cc; font-size: 12px; }
.warn { color: #e6a23c; font-weight: 600; }
</style>