<template>
  <div>
    <el-card>
      <template #header>
        <div class="head">
          <span>我写给老师的评价</span>
          <el-button type="primary" size="small" @click="$router.push('/orders')">去我的订单</el-button>
        </div>
        <div class="tip">
          订单完成后可在「我的订单」里评价老师；老师回复后会展示在下方，同时也会收到一条站内通知。
        </div>
      </template>
      <el-table :data="list" v-loading="loading" stripe>
        <el-table-column label="老师" width="120">
          <template #default="{ row }">{{ row.tutorName || '—' }}</template>
        </el-table-column>
        <el-table-column label="评分" width="170">
          <template #default="{ row }">
            <el-rate :model-value="row.score" disabled />
          </template>
        </el-table-column>
        <el-table-column label="我的评价" min-width="220">
          <template #default="{ row }">
            <span v-if="row.content">{{ row.content }}</span>
            <span v-else class="muted">未填写评价内容</span>
          </template>
        </el-table-column>
        <el-table-column label="老师回复" min-width="220">
          <template #default="{ row }">
            <span v-if="row.reply" class="reply">{{ row.reply }}</span>
            <span v-else class="muted">老师暂未回复</span>
          </template>
        </el-table-column>
        <el-table-column label="评价时间" width="170">
          <template #default="{ row }">{{ formatDateTime(row.createTime) }}</template>
        </el-table-column>
      </el-table>
      <el-empty v-if="!loading && list.length === 0" description="还没有评价，完成课程后去订单里评价老师吧" />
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
import { listMyEvaluations, formatDateTime, type EvaluationVO } from '@tutor-platform/frontend-common';

const loading = ref(false);
const list = ref<EvaluationVO[]>([]);
const total = ref(0);
const query = reactive({ page: 1, size: 10 });

onMounted(() => load(1));

async function load(page: number) {
  loading.value = true;
  try {
    query.page = page;
    const res = await listMyEvaluations(query.page, query.size);
    list.value = res.records;
    total.value = res.total;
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
.tip {
  margin-top: 8px;
  font-size: 12px;
  color: #909399;
  font-weight: 400;
  line-height: 1.6;
}
.reply {
  color: #1f2d3d;
}
.muted {
  color: #c0c4cc;
  font-size: 12px;
}
.pager {
  margin-top: 12px;
  justify-content: flex-end;
}
</style>
