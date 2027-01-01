<template>
  <div>
    <el-card>
      <template #header>
        <div class="head">
          <span>系统公告 <span class="unread-count">未读 {{ unreadCount }} 条</span></span>
          <el-button size="small" :disabled="unreadCount === 0" @click="markAllReadClick">全部已读</el-button>
        </div>
      </template>
      <div v-loading="loading">
        <el-empty v-if="!loading && list.length === 0" description="暂无公告" />
        <div v-for="a in list" :key="a.id" class="item" :class="{ unread: !a.isRead }" @click="openDetail(a)">
          <div class="item-top">
            <el-tag v-if="a.pinned === 1" size="small" type="danger" effect="dark">置顶</el-tag>
            <el-tag v-if="!a.isRead" size="small" type="warning">未读</el-tag>
            <el-tag v-else size="small" type="info" effect="plain">已读</el-tag>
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
        <div class="detail-time">{{ formatDateTime(detail.createTime) }} · 已读</div>
        <div class="detail-content">{{ detail.content }}</div>
      </div>
      <template #footer>
        <el-button type="primary" @click="detailVisible = false">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { onMounted, onUnmounted, reactive, ref } from 'vue';
import { ElMessage } from 'element-plus';
import {
  pageAnnouncements,
  getAnnouncement,
  announcementUnreadCount,
  markAnnouncementRead,
  markAllAnnouncementsRead,
  formatDateTime,
  type AnnouncementEntity,
} from '@tutor-platform/frontend-common';
import { realtimeClient, type RealtimeEvent } from '@/utils/realtime';

const loading = ref(false);
const list = ref<AnnouncementEntity[]>([]);
const total = ref(0);
const unreadCount = ref(0);
const query = reactive({ page: 1, size: 10 });
const detailVisible = ref(false);
const detail = ref<AnnouncementEntity | null>(null);
let offRealtimeEvent: (() => void) | null = null;
let realtimeRefreshTimer: ReturnType<typeof setTimeout> | null = null;

function onRealtimeEvent(ev: RealtimeEvent) {
  if (ev.type !== 'announcement') return;
  // 公告发布/更新事件：短时间合并刷新列表与未读，避免连续发布时重复请求
  if (realtimeRefreshTimer) return;
  realtimeRefreshTimer = setTimeout(() => {
    realtimeRefreshTimer = null;
    void load(1);
    void refreshUnread();
  }, 120);
}

onMounted(async () => {
  await load(1);
  await refreshUnread();
  offRealtimeEvent = realtimeClient.onEvent(onRealtimeEvent);
});

onUnmounted(() => {
  offRealtimeEvent?.();
  offRealtimeEvent = null;
  if (realtimeRefreshTimer) {
    clearTimeout(realtimeRefreshTimer);
    realtimeRefreshTimer = null;
  }
});

async function refreshUnread() {
  try {
    unreadCount.value = await announcementUnreadCount();
  } catch { /* 忽略 */ }
}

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
    if (!detail.value.isRead) {
      await markAnnouncementRead(a.id);
      a.isRead = true;
      detail.value.isRead = true;
      await refreshUnread();
      window.dispatchEvent(new Event('unread-changed'));
    }
  } catch (e) {
    ElMessage.error((e as Error).message);
  }
}

async function markAllReadClick() {
  try {
    await markAllAnnouncementsRead();
    list.value.forEach((a) => (a.isRead = true));
    unreadCount.value = 0;
    window.dispatchEvent(new Event('unread-changed'));
    ElMessage.success('全部公告已标为已读');
  } catch (e) {
    ElMessage.error((e as Error).message);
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
.unread-count {
  font-size: 12px;
  font-weight: 400;
  color: #e6a23c;
  margin-left: 8px;
}
.item {
  padding: 14px 8px;
  border-bottom: 1px solid #f0f0f0;
  cursor: pointer;
  border-radius: 6px;
}
.item.unread { background: #fdf6ec; }
.item.unread .title { font-weight: 700; color: #1f2937; }
.item:hover { background: #f7faff; }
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