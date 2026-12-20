<template>
  <div>
    <el-card class="filter-card">
      <el-form inline>
        <el-form-item label="老师">
          <el-select v-model="tutorId" placeholder="全部老师" clearable filterable style="width: 240px" @change="load">
            <el-option
              v-for="t in tutors"
              :key="t.tutorId"
              :label="`${t.tutorName}${t.subjectName ? '（' + t.subjectName + '）' : ''}${t.tutorStatus === 0 ? ' · 待审核' : t.tutorStatus === 2 ? ' · 已下架' : ''}`"
              :value="t.tutorId"
            />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="load">查询</el-button>
          <el-button @click="reset">重置</el-button>
        </el-form-item>
        <el-form-item>
          <span class="summary">
            共 {{ list.length }} 条 · 有效 {{ activeCount }} 条 · 累计有效扣分 {{ totalDeduct }} 分 · 涉及 {{ tutorCount }} 位老师
          </span>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card>
      <el-table :data="list" v-loading="loading" stripe>
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column prop="tutorName" label="老师" width="110" />
        <el-table-column label="类型" width="110">
          <template #default="{ row }">
            <el-tag size="small" :type="row.type === 1 ? 'danger' : 'warning'">{{ row.typeLabel }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="扣分" width="80">
          <template #default="{ row }">
            <span :class="row.status === 1 ? 'deduct' : 'muted'">-{{ row.deduct }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="reason" label="原因" show-overflow-tooltip />
        <el-table-column label="关联单据" width="120">
          <template #default="{ row }">
            <span class="muted">{{ refLabel(row) }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="operatorName" label="处理人" width="100" />
        <el-table-column label="状态" width="95">
          <template #default="{ row }">
            <el-tag size="small" :type="row.status === 1 ? 'danger' : 'info'">
              {{ row.status === 1 ? '有效' : '已撤销' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="记录时间" width="155">
          <template #default="{ row }">{{ formatDateTime(row.createTime) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="150" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openDetail(row)">查看详情</el-button>
            <el-button v-if="row.status === 1" link type="danger" size="small" @click="revoke(row)">撤销</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-empty v-if="!loading && list.length === 0" description="暂无违规记录" />
    </el-card>

    <el-dialog v-model="detailVisible" title="违规记录详情" width="520px">
      <el-descriptions v-if="current" :column="1" border>
        <el-descriptions-item label="记录 ID">{{ current.id }}</el-descriptions-item>
        <el-descriptions-item label="老师">{{ current.tutorName }}</el-descriptions-item>
        <el-descriptions-item label="违规类型">{{ current.typeLabel }}</el-descriptions-item>
        <el-descriptions-item label="状态">
          <el-tag size="small" :type="current.status === 1 ? 'danger' : 'info'">{{ current.status === 1 ? '有效' : '已撤销' }}</el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="扣减信用分">{{ current.status === 1 ? '-' + current.deduct : '已恢复（原 -' + current.deduct + '）' }}</el-descriptions-item>
        <el-descriptions-item label="原因">{{ current.reason || '—' }}</el-descriptions-item>
        <el-descriptions-item label="关联单据">{{ refLabel(current) }}</el-descriptions-item>
        <el-descriptions-item label="处理人">{{ current.operatorName }}</el-descriptions-item>
        <el-descriptions-item label="记录时间">{{ formatDateTime(current.createTime) }}</el-descriptions-item>
      </el-descriptions>
      <template #footer>
        <el-button @click="detailVisible = false">关闭</el-button>
        <el-button v-if="current?.status === 1" type="danger" @click="revoke(current)">撤销违规</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import { useRoute } from 'vue-router';
import { ElMessage, ElMessageBox } from 'element-plus';
import {
  adminViolations,
  tutorOptions,
  revokeViolation,
  formatDateTime,
  type TutorOptionVO,
  type TutorViolationVO,
} from '@tutor-platform/frontend-common';

const route = useRoute();
const list = ref<TutorViolationVO[]>([]);
const loading = ref(false);
const tutors = ref<TutorOptionVO[]>([]);
const tutorId = ref<number | undefined>(undefined);
const detailVisible = ref(false);
const current = ref<TutorViolationVO | null>(null);

const activeCount = computed(() => list.value.filter((v) => v.status === 1).length);
const totalDeduct = computed(() =>
  list.value.filter((v) => v.status === 1).reduce((s, v) => s + (v.deduct ?? 0), 0)
);
const tutorCount = computed(() => new Set(list.value.map((v) => v.tutorId)).size);

function refLabel(row: TutorViolationVO): string {
  if (!row.refType) return '—';
  return `${row.refType === 'complaint' ? '投诉' : '订单'} #${row.refId ?? '—'}`;
}

onMounted(async () => {
  const qid = Number(route.query.tutorId);
  if (qid && !Number.isNaN(qid)) tutorId.value = qid;
  try {
    tutors.value = await tutorOptions();
  } catch (e) {
    ElMessage.error((e as Error).message);
  }
  await load();
});

async function load() {
  loading.value = true;
  try {
    list.value = await adminViolations(tutorId.value, 200);
  } catch (e) {
    ElMessage.error((e as Error).message);
  } finally {
    loading.value = false;
  }
}

function reset() {
  tutorId.value = undefined;
  load();
}

function openDetail(row: TutorViolationVO) {
  current.value = row;
  detailVisible.value = true;
}

async function revoke(row: TutorViolationVO) {
  try {
    const { value } = await ElMessageBox.prompt(
      `撤销后将恢复该老师被扣的 ${row.deduct} 信用分并减少 1 次有效违规，请填写撤销原因：`,
      '撤销违规记录',
      {
        inputPlaceholder: '必填，如：投诉复核后改判，原处罚有误',
        inputValidator: (v: string) => (v && v.trim().length > 0) || '撤销原因不能为空',
        confirmButtonText: '确认撤销',
        type: 'warning',
      }
    );
    await revokeViolation(row.id, value.trim());
    ElMessage.success('违规记录已撤销');
    detailVisible.value = false;
    await load();
  } catch (e) {
    if (e === 'cancel' || (e as Error)?.name === 'CanceledError') return;
    ElMessage.error((e as Error).message);
  }
}
</script>

<style scoped>
.filter-card { margin-bottom: 16px; border-radius: var(--radius); }
.summary { color: var(--text-secondary); font-size: 13px; }
.deduct { color: #f56c6c; font-weight: 600; }
.muted { color: #909399; font-size: 12px; }
</style>