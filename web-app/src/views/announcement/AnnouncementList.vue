<template>
  <div>
    <el-card>
      <template #header>
        <div class="head">系统公告</div>
      </template>
      <div v-loading="loading">
        <el-empty v-if="!loading && list.length === 0" description="暂无公告" />
        <div v-for="a in list" :key="a.id" class="item" @click="openDetail(a)">
          <div class="item-top">
            <el-tag v-if="a.pinned === 1" size="small" type="danger" effect="dark">置顶</el-tag>
            <span class="title">{{ a.title }}</span>
            <span class="time">{{ formatDateTime(a.createTime) }}</span>
          </div>
          <div class="preview">{{ a.content }}</div>
        </div>
      </div>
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

    <el-dialog v-model="detailVisible" :title="detail?.title || '公告详情'" width="560px">
      <div v-if="detail">
        <div class="detail-time">{{ formatDateTime(detail.createTime) }}</div>
        <div class="detail-content">{{ detail.content }}</div>
      </div>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue';
import { ElMessage } from 'element-plus';
import {
  pageAnnouncements,
  getAnnouncement,
  formatDateTime,
  type AnnouncementEntity,
} from '@tutor-platform/frontend-common';

const loading = ref(false);
const list = ref<AnnouncementEntity[]>([]);
const total = ref(0);
const query = reactive({ page: 1, size: 10 });
const detailVisible = ref(false);
const detail = ref<AnnouncementEntity | null>(null);

onMounted(() => load(1));

async function load(page: number) {
  loading.value = true;
  try {
    query.page = page;
    const res = await pageAnnouncements({ page: query.page, size: query.size });
    list.value = res.records;
    total.value = res.total;
  } catch (e) {
    ElMessage.error((e as Error).message);
  } finally {
    loading.value = false;
  }
}

async function openDetail(a: AnnouncementEntity) {
  try {
    detail.value = await getAnnouncement(a.id);
    detailVisible.value = true;
  } catch (e) {
    ElMessage.error((e as Error).message);
  }
}
</script>

<style scoped>
.head {
  font-weight: 600;
}
.item {
  padding: 14px 4px;
  border-bottom: 1px solid #f0f0f0;
  cursor: pointer;
}
.item:hover .title {
  color: #409eff;
}
.item-top {
  display: flex;
  align-items: center;
  gap: 8px;
}
.title {
  flex: 1;
  font-size: 15px;
  font-weight: 600;
}
.time {
  font-size: 12px;
  color: #909399;
}
.preview {
  margin-top: 6px;
  font-size: 13px;
  color: #606266;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.pager {
  margin-top: 12px;
  justify-content: flex-end;
}
.detail-time {
  font-size: 12px;
  color: #909399;
  margin-bottom: 12px;
}
.detail-content {
  font-size: 14px;
  line-height: 1.8;
  white-space: pre-wrap;
  color: #303133;
}
</style>