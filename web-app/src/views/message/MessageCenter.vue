<template>
  <div class="msg-page">
    <!-- 顶部标签切换 -->
    <div class="tab-bar">
      <div class="tab-item" :class="{ active: activeTab === 'chat' }" @click="activeTab = 'chat'">
        私信
        <el-badge v-if="privateUnread > 0" :value="privateUnread" class="tab-badge" />
      </div>
      <div class="tab-item" :class="{ active: activeTab === 'notice' }" @click="switchToNotice">
        通知
        <el-badge v-if="noticeUnread > 0" :value="noticeUnread" class="tab-badge" />
      </div>
      <div class="tab-item" :class="{ active: activeTab === 'ann' }" @click="switchToAnn">
        公告
        <el-badge v-if="annUnread > 0" :value="annUnread" class="tab-badge" />
      </div>
      <span class="realtime-state" :class="realtimeStatus" :title="realtimeStateText">
        <i class="realtime-dot"></i>{{ realtimeStateText }}
      </span>
    </div>

    <!-- 私信区域 -->
    <div v-show="activeTab === 'chat'" class="chat-layout">
      <div class="session-pane" :class="{ hidden: activeOtherId }">
        <div class="pane-title pane-title-row">
          <span>会话列表</span>
          <el-button link type="primary" size="small" @click="contactAdmin">联系管理员</el-button>
        </div>
        <div v-if="sessions.length === 0" class="empty">还没有对话，去“找家教”联系老师，或点击右上角“联系管理员”</div>
        <div
          v-for="s in sessions"
          :key="s.otherId"
          class="session-item"
          :class="{ active: s.otherId === activeOtherId }"
          @click="openSession(s)"
        >
          <el-avatar :size="32" :src="avatarUrl(s.otherAvatar)">{{ (s.otherName || '?')[0] }}</el-avatar>
          <div class="session-body">
            <div class="session-top">
              <span class="session-name">{{ s.otherName }}</span>
              <span class="session-time">{{ shortTime(s.lastTime) }}</span>
            </div>
            <div class="session-last">
              {{ s.lastContent || '' }}
              <el-badge v-if="s.unread > 0" :value="s.unread" class="unread" />
            </div>
          </div>
        </div>
      </div>

      <div class="chat-pane" v-loading="loadingMsgs">
        <template v-if="activeOtherId">
          <div class="chat-header">
            <span class="back" @click="backToList">← 会话列表</span>
            <span class="chat-title">与 {{ activeName }} 的对话</span>
            <el-button v-if="route.query.from === 'tutors'" link type="primary" size="small" @click="backToTutors">返回老师详情</el-button>
          </div>
          <div class="msg-stream" ref="streamRef">
            <div v-if="msgs.length === 0" class="empty">开始你们的第一次对话吧</div>
            <div v-for="m in msgs" :key="m.id" class="msg-row" :class="mine(m) ? 'me' : 'other'">
              <el-avatar
                v-if="!mine(m)"
                class="chat-avatar"
                :size="34"
                :src="avatarUrl(peerAvatar)"
                title="点击查看资料"
                @click="openPeerProfile(activeOtherId)"
              >
                {{ (activeName || '对').slice(0, 1) }}
              </el-avatar>
              <div class="bubble" @contextmenu.prevent="openMsgContextMenu($event, m)">
                <template v-if="m.recalled">
                  <div class="bubble-content recalled">消息已撤回</div>
                </template>
                <template v-else>
                  <div class="bubble-content">{{ m.content }}</div>
                  <div class="bubble-actions">
                    <span class="bubble-time">{{ formatDateTime(m.createTime) }}</span>
                  </div>
                </template>
                <div v-if="m.recalled" class="bubble-time">{{ formatDateTime(m.createTime) }}</div>
              </div>
              <el-avatar
                v-if="mine(m)"
                class="chat-avatar"
                :size="34"
                :src="avatarUrl(userStore.user?.avatar)"
                title="点击查看资料"
                @click="openPeerProfile(userStore.user?.userId)"
              >
                {{ (userStore.user?.realName || '我').slice(0, 1) }}
              </el-avatar>
            </div>
          </div>
          <div class="chat-input">
            <el-input
              ref="draftInput"
              v-model="draft"
              type="textarea"
              :rows="2"
              placeholder="输入消息，Enter 发送，Shift+Enter 换行"
              @keydown.enter.exact.prevent="send"
            />
            <el-button type="primary" :disabled="!draft.trim()" :loading="sending" @click="send">发送</el-button>
          </div>
        </template>
        <div v-else class="chat-empty">
          <el-empty description="选择左侧会话，或从老师主页/用户管理点击发消息" />
        </div>
      </div>
    </div>

    <!-- 通知区域（仅系统通知 type 1/2/3，不含私信） -->
    <div v-show="activeTab === 'notice'" class="notice-layout">
      <div class="notice-toolbar">
        <span class="notice-count">共 {{ notices.length }} 条通知，未读 {{ noticeUnread }} 条</span>
        <div>
          <el-button size="small" @click="markAllNoticeClick" :disabled="noticeUnread === 0">全部已读</el-button>
          <el-button size="small" type="danger" plain @click="deleteReadClick">删除已读</el-button>
        </div>
      </div>
      <div v-if="notices.length === 0" class="empty">暂无通知</div>
      <div
        v-for="n in notices"
        :key="n.id"
        class="notice-item"
        :class="{ unread: n.isRead === 0 }"
        @click="tapNotice(n)"
      >
        <div class="notice-dot" v-if="n.isRead === 0"></div>
        <div class="notice-body">
          <div class="notice-content">{{ n.content }}</div>
          <div class="notice-time">{{ formatDateTime(n.createTime) }} · 点击查看详情</div>
        </div>
        <el-tag v-if="n.isRead === 0" size="small" type="warning" class="notice-tag">未读</el-tag>
        <el-tag v-else size="small" type="info" class="notice-tag">已读</el-tag>
      </div>
    </div>

    <!-- 公告历史区域 -->
    <div v-show="activeTab === 'ann'" class="notice-layout">
      <div class="notice-toolbar">
        <span class="notice-count">共 {{ announcements.length }} 条公告，未读 {{ annUnread }} 条</span>
        <el-button size="small" @click="markAllAnnClick" :disabled="annUnread === 0">全部已读</el-button>
      </div>
      <div v-if="announcements.length === 0" class="empty">暂无公告</div>
      <div
        v-for="a in announcements"
        :key="a.id"
        class="notice-item"
        :class="{ unread: !a.isRead }"
        @click="tapAnnouncement(a)"
      >
        <div class="notice-dot" v-if="!a.isRead"></div>
        <div class="notice-body">
          <div class="notice-content">
            <el-tag v-if="a.pinned === 1" size="small" type="danger" style="margin-right: 6px">置顶</el-tag>
            {{ a.title }}
          </div>
          <div class="notice-time">{{ formatDateTime(a.createTime) }} · 点击查看完整内容</div>
        </div>
        <el-tag v-if="!a.isRead" size="small" type="warning" class="notice-tag">未读</el-tag>
        <el-tag v-else size="small" type="info" class="notice-tag">已读</el-tag>
      </div>
      <div v-if="annLoading" class="empty">加载中...</div>
      <div v-else-if="announcements.length > 0 && announcements.length < annTotal" class="load-more">
        <el-button size="small" @click="loadMoreAnnouncements">加载更多公告（已显示 {{ announcements.length }} / {{ annTotal }}）</el-button>
      </div>
    </div>

    <!-- 通知详情弹窗 -->
    <el-dialog v-model="noticeDetailVisible" :title="noticeDetailTitle" width="520px">
      <div v-if="noticeDetail">
        <div class="detail-meta">类型：{{ messageTypeLabel(noticeDetail.type) }}通知 · 时间：{{ formatDateTime(noticeDetail.createTime) }}</div>
        <div
          v-if="noticeDetail.relatedOrderNo"
          style="margin-bottom: 10px; display: flex; align-items: center; flex-wrap: wrap; gap: 8px"
        >
          <span>关联订单：</span>
          <el-tag size="small" type="info">{{ noticeDetail.relatedOrderNo }}</el-tag>
          <el-button link type="primary" size="small" @click="copyOrderNo(noticeDetail.relatedOrderNo)">复制订单号</el-button>
          <el-button
            v-if="userStore.role === 1 || userStore.role === 2"
            type="primary"
            size="small"
            @click="goOrderFromNotice"
          >查看订单</el-button>
        </div>
        <div class="detail-content">{{ noticeDetail.content }}</div>
      </div>
      <template #footer>
        <el-button type="primary" @click="noticeDetailVisible = false">知道了</el-button>
      </template>
    </el-dialog>

    <!-- 头像资料卡 -->
    <el-dialog v-model="peerDialogVisible" title="个人资料" width="420px">
      <div v-if="peerDetail" class="peer-card">
        <el-avatar :size="76" :src="avatarUrl(peerDetail.avatar)" class="peer-card-avatar">
          {{ (peerDetail.name || '?').slice(0, 1) }}
        </el-avatar>
        <div class="peer-card-name">{{ peerDetail.name }}</div>
        <el-tag
          size="small"
          :type="peerDetail.role === 3 ? 'danger' : peerDetail.role === 2 ? 'warning' : 'primary'"
        >{{ peerDetail.roleLabel }}</el-tag>
        <div class="peer-card-rows">
          <div v-if="peerDetail.region" class="peer-card-row">
            <span>地区</span><b>{{ peerDetail.region }}</b>
          </div>
          <template v-if="peerDetail.role === 2">
            <div v-if="peerDetail.subjectName" class="peer-card-row">
              <span>所教学科</span><b>{{ peerDetail.subjectName }}</b>
            </div>
            <div v-if="peerDetail.grade" class="peer-card-row">
              <span>授课年级</span><b>{{ peerDetail.grade }}</b>
            </div>
            <div v-if="peerDetail.price != null" class="peer-card-row">
              <span>课时费</span><b>¥{{ peerDetail.price }} / 小时</b>
            </div>
            <div v-if="peerDetail.city" class="peer-card-row">
              <span>所在城市</span><b>{{ peerDetail.city }}</b>
            </div>
            <div v-if="peerDetail.rating != null" class="peer-card-row">
              <span>综合评分</span><b>{{ peerDetail.rating }}</b>
            </div>
            <div v-if="peerDetail.school" class="peer-card-row">
              <span>就读院校</span><b>{{ peerDetail.school }}{{ peerDetail.major ? ' · ' + peerDetail.major : '' }}</b>
            </div>
            <div v-if="peerDetail.gradeLevel" class="peer-card-row">
              <span>年级</span><b>{{ peerDetail.gradeLevel }}</b>
            </div>
            <div v-if="peerDetail.introduce" class="peer-card-intro">
              <span>个人简介</span>
              <p>{{ peerDetail.introduce }}</p>
            </div>
          </template>
          <div v-if="!peerDetail.region && peerDetail.role !== 2" class="peer-card-empty">暂未填写更多资料</div>
        </div>
      </div>
      <template #footer>
        <div class="peer-card-actions">
          <el-button
            v-if="peerDetail && peerDetail.userId !== userStore.user?.userId"
            type="primary"
            @click="goChatFromProfile"
          >
            发消息
          </el-button>
          <el-button
            v-if="peerDetail && peerDetail.role === 2 && peerDetail.tutorId && userStore.role === 1"
            @click="openTutorHomeFromProfile"
          >
            查看老师主页
          </el-button>
          <el-button @click="peerDialogVisible = false">关闭</el-button>
        </div>
      </template>
    </el-dialog>

    <!-- 公告详情弹窗 -->
    <el-dialog v-model="annDetailVisible" :title="annDetail?.title || '公告详情'" width="620px">
      <div v-if="annDetail">
        <div class="detail-meta">
          {{ formatDateTime(annDetail.createTime) }} · {{ annDetail.pinned === 1 ? '置顶公告' : '系统公告' }}
        </div>
        <div class="detail-content">{{ annDetail.content }}</div>
      </div>
      <template #footer>
        <el-button type="primary" @click="annDetailVisible = false">关闭</el-button>
      </template>
    </el-dialog>

    <!-- 消息右键菜单 -->
    <div
      v-if="msgMenu.visible"
      class="msg-menu-mask"
      @click="closeMsgMenu"
      @contextmenu.prevent="closeMsgMenu"
    >
      <div
        class="msg-context-menu"
        :style="{ left: msgMenu.x + 'px', top: msgMenu.y + 'px' }"
        @click.stop
      >
        <button v-if="msgMenu.canRecall" class="msg-context-item" @click="contextRecall">撤回消息</button>
        <button class="msg-context-item danger" @click="contextDelete">删除消息</button>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import { ElMessage, ElMessageBox } from 'element-plus';
import {
  listConversations,
  listConversation,
  sendMessage,
  listMessages,
  unreadCounts,
  markAllRead,
  markOneRead,
  deleteReadMessages,
  recallMessage,
  deleteMessage,
  pageAnnouncements,
  getAnnouncement,
  markAnnouncementRead,
  markAllAnnouncementsRead,
  announcementUnreadCount,
  messageTypeLabel,
  formatDateTime,
  getAdminContact,
  getPeerProfile,
  avatarUrl,
  type ConversationVO,
  type MessageEntity,
  type AnnouncementEntity,
  type PeerProfileVO,
} from '@tutor-platform/frontend-common';
import { useUserStore } from '@/stores/user';
import { realtimeClient, type RealtimeEvent, type RealtimeStatus } from '@/utils/realtime';

const route = useRoute();
const router = useRouter();
const userStore = useUserStore();

const activeTab = ref<'chat' | 'notice' | 'ann'>('chat');

// 私信
const sessions = ref<ConversationVO[]>([]);
const activeOtherId = ref<number | null>(null);
const activeName = ref('');
const msgs = ref<MessageEntity[]>([]);
const peerAvatar = ref('');
const peerDetail = ref<PeerProfileVO | null>(null);
const peerDialogVisible = ref(false);
const draftInput = ref<{ focus: () => void } | null>(null);
const draft = ref('');
const msgMenu = ref<{
  visible: boolean;
  x: number;
  y: number;
  target: MessageEntity | null;
  canRecall: boolean;
}>({ visible: false, x: 0, y: 0, target: null, canRecall: false });
const sending = ref(false);
const loadingMsgs = ref(false);
const streamRef = ref<HTMLElement | null>(null);
const CHAT_POLL_MS = 5000;
const CHAT_SAFETY_POLL_MS = 60000;
let chatPollTimer: ReturnType<typeof setInterval> | null = null;
let lastMsgKey = '';
const realtimeStatus = ref<RealtimeStatus>(realtimeClient.getStatus());
let offRealtimeEvent: (() => void) | null = null;
let offRealtimeStatus: (() => void) | null = null;
let chatSyncTimer: ReturnType<typeof setTimeout> | null = null;
let noticeRefreshTimer: ReturnType<typeof setTimeout> | null = null;
let annRefreshTimer: ReturnType<typeof setTimeout> | null = null;
let pendingUnreadNotify = false;

// 通知与公告
const notices = ref<MessageEntity[]>([]);
const announcements = ref<AnnouncementEntity[]>([]);
const privateUnread = ref(0);
const noticeUnreadApi = ref(0);
const annUnread = ref(0);
const noticeDetailVisible = ref(false);
const noticeDetail = ref<MessageEntity | null>(null);
const noticeDetailTitle = ref('通知详情');
const annDetailVisible = ref(false);
const annDetail = ref<AnnouncementEntity | null>(null);

const noticeUnread = computed(() => noticeUnreadApi.value || notices.value.filter((n) => n.isRead === 0).length);
const annTotal = ref(0);
const annPage = ref(1);
const annLoading = ref(false);
const ANN_PAGE_SIZE = 20;

function mine(m: MessageEntity): boolean {
  return m.fromId === userStore.user?.userId;
}

function shortTime(t: string | null): string {
  if (!t) return '';
  return formatDateTime(t).substring(5, 16);
}

/** 兼容后端 ISO（2026-12-20T17:55:52）与空格格式，返回毫秒时间戳 */
function parseDateTimeMs(value: unknown): number {
  if (!value) return NaN;
  const s = String(value).trim().replace(' ', 'T');
  let ts = new Date(s).getTime();
  if (Number.isNaN(ts)) {
    ts = new Date(s.replace('T', ' ').replace(/-/g, '/')).getTime();
  }
  return ts;
}

/** 发送者可在 2 分钟内撤回私信 */
function canRecall(m: MessageEntity): boolean {
  if (m.type !== 4 || m.recalled) return false;
  if (!m.createTime) return false;
  const ts = parseDateTimeMs(m.createTime);
  if (Number.isNaN(ts)) return false;
  const diff = Date.now() - ts;
  // 兼容服务器与浏览器存在少量时钟偏差，未来时间 30 秒内也允许撤回
  return diff >= -30 * 1000 && diff <= 2 * 60 * 1000;
}

async function loadSessions() {
  sessions.value = await listConversations();
}

async function loadPeerAvatar(uid: number) {
  try {
    const p = await getPeerProfile(uid);
    if (activeOtherId.value === uid) {
      peerAvatar.value = p.avatar || '';
      if (p.name) activeName.value = p.name;
    }
  } catch { /* 头像加载失败时保留文字头像，不打断聊天 */ }
}

async function openPeerProfile(uid?: number | null) {
  if (!uid) return;
  try {
    const p = await getPeerProfile(uid);
    peerDetail.value = p;
    peerDialogVisible.value = true;
    if (uid === activeOtherId.value) peerAvatar.value = p.avatar || '';
  } catch (e) {
    ElMessage.error((e as Error).message);
  }
}

/** 资料卡点“发消息”：关闭资料卡并回到当前会话输入框，行为同微信“发消息” */
function goChatFromProfile() {
  peerDialogVisible.value = false;
  nextTick(() => draftInput.value?.focus());
}

/** 学生查看老师资料卡后进入项目已有老师主页（可预约/收藏/发消息） */
function openTutorHomeFromProfile() {
  const tid = peerDetail.value?.tutorId;
  peerDialogVisible.value = false;
  if (tid) router.push({ path: '/tutors', query: { openTutor: String(tid) } });
}

async function openSession(s: ConversationVO) {
  activeOtherId.value = s.otherId;
  activeName.value = s.otherName;
  peerAvatar.value = s.otherAvatar || '';
  await loadMsgs();
  loadPeerAvatar(s.otherId);
}

function msgsFingerprint(list: MessageEntity[]): string {
  return list.map((m) => `${m.id}:${m.recalled ? 1 : 0}:${m.content ?? ''}`).join('|');
}

async function loadMsgs() {
  if (!activeOtherId.value) return;
  loadingMsgs.value = true;
  try {
    const list = await listConversation(activeOtherId.value);
    msgs.value = list;
    lastMsgKey = msgsFingerprint(list);
    await nextTick();
    streamRef.value?.scrollTo({ top: streamRef.value.scrollHeight });
    await loadSessions();
    await refreshCounts();
    notifyUnreadChanged();
  } catch (e) {
    ElMessage.error((e as Error).message);
  } finally {
    loadingMsgs.value = false;
  }
}

let chatSyncing = false;
let chatSyncQueued = false;
let chatSyncWaiters: Array<() => void> = [];

/** 串行合并同步请求：同一时刻只跑一轮，期间到达的请求合并为再补拉一轮后统一 resolve */
function pollMessages(): Promise<void> {
  return new Promise<void>((resolve) => {
    chatSyncWaiters.push(resolve);
    if (chatSyncing) {
      chatSyncQueued = true;
      return;
    }
    void runChatSyncLoop();
  });
}

async function runChatSyncLoop(): Promise<void> {
  chatSyncing = true;
  try {
    do {
      chatSyncQueued = false;
      try {
        await syncChatAndCounts();
      } catch {
        /* 后台同步失败不打断用户，下个周期自动重试 */
      }
    } while (chatSyncQueued);
  } finally {
    chatSyncing = false;
    const waiters = chatSyncWaiters.splice(0);
    waiters.forEach((resolve) => resolve());
  }
}

/** 每 5 秒静默同步当前对话与会话列表（WS 已连接时降为 60 秒安全补偿轮询） */
async function syncChatAndCounts(): Promise<void> {
  // 仅当正在查看某个会话时才调用会自动标已读的 conversation 接口；
  // 非当前会话/非聊天 tab 只刷新会话列表与未读数，绝不误标已读
  if (activeOtherId.value && activeTab.value === 'chat') {
    const list = await listConversation(activeOtherId.value);
    const key = msgsFingerprint(list);
    if (key !== lastMsgKey) {
      lastMsgKey = key;
      msgs.value = list;
      await nextTick();
      streamRef.value?.scrollTo({ top: streamRef.value.scrollHeight });
    }
  }
  await loadSessions();
  await refreshCounts();
}

function startChatPoll() {
  stopChatPoll();
  const interval = realtimeStatus.value === 'connected' ? CHAT_SAFETY_POLL_MS : CHAT_POLL_MS;
  chatPollTimer = setInterval(() => {
    void pollMessages();
  }, interval);
}

function stopChatPoll() {
  if (chatPollTimer) {
    clearInterval(chatPollTimer);
    chatPollTimer = null;
  }
}

const realtimeStateText = computed(() => {
  if (realtimeStatus.value === 'connected') return '实时连接中';
  if (realtimeStatus.value === 'connecting') return '实时连接中…';
  if (realtimeStatus.value === 'reconnecting') return '实时已断开，自动重试中';
  return '实时未连接，使用轮询';
});

function scheduleChatSync() {
  if (chatSyncTimer) return;
  chatSyncTimer = setTimeout(() => {
    chatSyncTimer = null;
    void syncFromRealtimeChat();
  }, 60);
}

async function syncFromRealtimeChat() {
  await pollMessages();
  if (pendingUnreadNotify) {
    pendingUnreadNotify = false;
    notifyUnreadChanged();
  }
}

function scheduleNoticeRefresh() {
  if (noticeRefreshTimer) return;
  noticeRefreshTimer = setTimeout(() => {
    noticeRefreshTimer = null;
    void (async () => {
      await loadNotices();
      await refreshCounts();
    })();
  }, 80);
}

function scheduleAnnRefresh() {
  if (annRefreshTimer) return;
  annRefreshTimer = setTimeout(() => {
    annRefreshTimer = null;
    void loadAnnouncements();
  }, 80);
}

function handleRealtimeEvent(ev: RealtimeEvent) {
  if (ev.type === 'message') {
    if (ev.category === 'private') {
      // 当前正打开与发送者的会话：立即刷新并已读；否则只刷新列表/未读，不调用 conversation 接口
      if (activeTab.value === 'chat' && activeOtherId.value === ev.fromId) {
        pendingUnreadNotify = true;
      }
      scheduleChatSync();
    } else if (activeTab.value === 'notice') {
      scheduleNoticeRefresh();
    } else {
      void refreshCounts();
    }
    return;
  }
  if (ev.type === 'announcement') {
    if (activeTab.value === 'ann') {
      scheduleAnnRefresh();
    } else {
      void refreshCounts();
    }
    return;
  }
  if (ev.type === 'conversation' && ev.action === 'recall') {
    scheduleChatSync();
  }
}

function handleRealtimeStatus(status: RealtimeStatus) {
  const wasConnected = realtimeStatus.value === 'connected';
  const isConnected = status === 'connected';
  realtimeStatus.value = status;
  // 只在「实时/回退」模式切换时重建轮询定时器，避免重连退避过程反复重置 5 秒轮询
  if (wasConnected !== isConnected || !chatPollTimer) {
    startChatPoll();
  }
  if (isConnected && !wasConnected) {
    // 连上/重连成功：立即补拉当前会话、会话列表与未读；断线期间消息不丢
    void (async () => {
      await pollMessages();
      if (activeTab.value === 'notice') await loadNotices();
      if (activeTab.value === 'ann') await loadAnnouncements();
    })();
  }
}

async function send() {
  const content = draft.value.trim();
  if (!content || !activeOtherId.value) return;
  sending.value = true;
  try {
    await sendMessage(activeOtherId.value, content);
    draft.value = '';
    await loadMsgs();
  } catch (e) {
    ElMessage.error((e as Error).message);
  } finally {
    sending.value = false;
  }
}

async function recallClick(m: MessageEntity) {
  try {
    await ElMessageBox.confirm('确定撤回这条消息吗？撤回后对方将看到“消息已撤回”。', '撤回消息', { type: 'warning' });
    await recallMessage(m.id);
    ElMessage.success('已撤回');
    await loadMsgs();
  } catch (e) {
    if (e === 'cancel' || (e as Error)?.name === 'CanceledError') return;
    ElMessage.error((e as Error).message);
  }
}

async function deleteMsgClick(m: MessageEntity) {
  try {
    await ElMessageBox.confirm('确定删除这条消息吗？删除后仅自己不可见。', '删除消息', { type: 'warning' });
    await deleteMessage(m.id);
    ElMessage.success('已删除');
    await loadMsgs();
  } catch (e) {
    if (e === 'cancel' || (e as Error)?.name === 'CanceledError') return;
    ElMessage.error((e as Error).message);
  }
}

function openMsgContextMenu(e: MouseEvent, m: MessageEntity) {
  if (m.recalled) return;
  msgMenu.value = {
    visible: true,
    x: Math.min(e.clientX, Math.max(8, window.innerWidth - 140)),
    y: Math.min(e.clientY, Math.max(8, window.innerHeight - 108)),
    target: m,
    canRecall: mine(m) && canRecall(m),
  };
}

function closeMsgMenu() {
  msgMenu.value.visible = false;
  msgMenu.value.target = null;
}

async function contextRecall() {
  const target = msgMenu.value.target;
  closeMsgMenu();
  if (target) await recallClick(target);
}

async function contextDelete() {
  const target = msgMenu.value.target;
  closeMsgMenu();
  if (target) await deleteMsgClick(target);
}

function backToList() {
  activeOtherId.value = null;
  activeName.value = '';
  peerAvatar.value = '';
}

/** 通知/公告/私信读完或全部已读后，立即通知顶部布局刷新红点，避免等 30 秒轮询 */
function notifyUnreadChanged() {
  window.dispatchEvent(new Event('unread-changed'));
}

async function refreshCounts() {
  try {
    const [c, a] = await Promise.all([unreadCounts(), announcementUnreadCount()]);
    privateUnread.value = c.privateUnread || 0;
    noticeUnreadApi.value = c.noticeUnread || 0;
    // 公告未读以服务端总数为准，不能用当前已加载的某一页去算（超过一页会少算）
    annUnread.value = a || 0;
  } catch { /* 忽略 */ }
}

async function loadNotices() {
  try {
    notices.value = await listMessages();
  } catch (e) {
    notices.value = [];
  }
}

async function loadAnnouncements(append = false) {
  annLoading.value = true;
  try {
    const page = append ? annPage.value + 1 : 1;
    const res = await pageAnnouncements({ page, size: ANN_PAGE_SIZE });
    annPage.value = page;
    annTotal.value = res.total;
    announcements.value = append ? [...announcements.value, ...res.records] : res.records;
    await refreshCounts();
  } catch {
    if (!append) { announcements.value = []; annTotal.value = 0; }
  } finally {
    annLoading.value = false;
  }
}

function loadMoreAnnouncements() {
  loadAnnouncements(true);
}

async function contactAdmin() {
  try {
    const c = await getAdminContact();
    if (!c.adminId) {
      ElMessage.warning('暂未配置管理员联系方式');
      return;
    }
    activeTab.value = 'chat';
    activeOtherId.value = c.adminId;
    activeName.value = c.adminName || '管理员';
    peerAvatar.value = '';
    await loadMsgs();
    loadPeerAvatar(c.adminId);
  } catch (e) {
    ElMessage.error((e as Error).message);
  }
}

function backToTutors() {
  const tid = Number(route.query.tid);
  if (tid && !Number.isNaN(tid)) {
    router.push({ path: '/tutors', query: { openTutor: String(tid) } });
  } else {
    router.push('/tutors');
  }
}

async function switchToNotice() {
  activeTab.value = 'notice';
  await loadNotices();
  await refreshCounts();
}

async function switchToAnn() {
  activeTab.value = 'ann';
  await loadAnnouncements();
}

async function copyOrderNo(orderNo: string | null | undefined) {
  if (!orderNo) return;
  try {
    await navigator.clipboard.writeText(orderNo);
    ElMessage.success('订单号已复制');
  } catch {
    ElMessage.warning('复制失败，请手动选择订单号复制');
  }
}

/** 通知详情「查看订单」：关闭弹窗并带订单号跳到订单列表（仅学生/老师显示该按钮） */
function goOrderFromNotice() {
  const no = noticeDetail.value?.relatedOrderNo;
  if (!no) return;
  noticeDetailVisible.value = false;
  router.push({ path: '/orders', query: { keyword: String(no) } });
}

async function tapNotice(n: MessageEntity) {
  if (n.isRead === 0) {
    try {
      await markOneRead(n.id);
      n.isRead = 1;
      await refreshCounts();
      notifyUnreadChanged();
    } catch { /* 忽略 */ }
  }
  noticeDetail.value = n;
  noticeDetailTitle.value = `${messageTypeLabel(n.type)}通知 · ${formatDateTime(n.createTime)}`;
  noticeDetailVisible.value = true;
}

async function markAllNoticeClick() {
  try {
    await markAllRead();
    notices.value.forEach((n) => (n.isRead = 1));
    noticeUnreadApi.value = 0;
    await refreshCounts();
    notifyUnreadChanged();
    ElMessage.success('通知已全部标为已读');
  } catch (e) {
    ElMessage.error((e as Error).message);
  }
}

async function deleteReadClick() {
  try {
    await ElMessageBox.confirm('确定删除所有已读通知吗？', '删除已读', { type: 'warning' });
    await deleteReadMessages();
    ElMessage.success('已删除');
    await loadNotices();
    await refreshCounts();
  } catch (e) {
    if (e === 'cancel' || (e as Error)?.name === 'CanceledError') return;
    ElMessage.error((e as Error).message);
  }
}

async function tapAnnouncement(a: AnnouncementEntity) {
  try {
    const detail = await getAnnouncement(a.id);
    annDetail.value = detail;
    annDetailVisible.value = true;
    if (!detail.isRead) {
      await markAnnouncementRead(a.id);
      a.isRead = true;
      await refreshCounts();
      notifyUnreadChanged();
    }
  } catch (e) {
    ElMessage.error((e as Error).message);
  }
}

async function markAllAnnClick() {
  try {
    await markAllAnnouncementsRead();
    announcements.value.forEach((a) => (a.isRead = true));
    annUnread.value = 0;
    await refreshCounts();
    notifyUnreadChanged();
    ElMessage.success('公告已全部标为已读');
  } catch (e) {
    ElMessage.error((e as Error).message);
  }
}

watch(
  () => route.query.tab,
  (tab) => {
    if (tab === 'notice') switchToNotice();
    else if (tab === 'ann') switchToAnn();
    else if (tab === 'chat') activeTab.value = 'chat';
  }
);

onMounted(async () => {
  await Promise.all([loadSessions(), loadNotices(), loadAnnouncements(), refreshCounts()]);
  if (route.query.tab === 'notice') {
    activeTab.value = 'notice';
  } else if (route.query.tab === 'ann') {
    activeTab.value = 'ann';
  }
  // 支持 ?uid=2&name=王老师 或 ?chatWith=2 直达对话
  const uid = Number(route.query.uid || route.query.chatWith);
  if (uid && !Number.isNaN(uid)) {
    activeTab.value = 'chat';
    activeOtherId.value = uid;
    activeName.value = (route.query.name as string) || `用户${uid}`;
    peerAvatar.value = '';
    await loadMsgs();
    loadPeerAvatar(uid);
  }
  offRealtimeEvent = realtimeClient.onEvent(handleRealtimeEvent);
  offRealtimeStatus = realtimeClient.onStatus(handleRealtimeStatus);
});

onUnmounted(() => {
  stopChatPoll();
  if (chatSyncTimer) {
    clearTimeout(chatSyncTimer);
    chatSyncTimer = null;
  }
  if (noticeRefreshTimer) {
    clearTimeout(noticeRefreshTimer);
    noticeRefreshTimer = null;
  }
  if (annRefreshTimer) {
    clearTimeout(annRefreshTimer);
    annRefreshTimer = null;
  }
  offRealtimeEvent?.();
  offRealtimeEvent = null;
  offRealtimeStatus?.();
  offRealtimeStatus = null;
});
</script>

<style scoped>
.msg-page {
  display: flex;
  flex-direction: column;
  height: calc(100vh - 110px);
}
.tab-bar {
  display: flex;
  background: #fff;
  border-radius: 8px 8px 0 0;
  border-bottom: 1px solid #e4e7ed;
  position: relative;
}
.realtime-state {
  position: absolute;
  right: 14px;
  top: 50%;
  transform: translateY(-50%);
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 12px;
  color: #909399;
  white-space: nowrap;
  pointer-events: none;
}
.realtime-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #c0c4cc;
  display: inline-block;
}
.realtime-state.connected .realtime-dot { background: #67c23a; }
.realtime-state.connecting .realtime-dot,
.realtime-state.reconnecting .realtime-dot { background: #e6a23c; }
.tab-item {
  flex: 1;
  text-align: center;
  padding: 14px 0;
  font-size: 15px;
  color: #606266;
  cursor: pointer;
  position: relative;
  transition: all 0.2s;
}
.tab-item.active {
  color: var(--primary, #409eff);
  font-weight: 600;
  border-bottom: 2px solid var(--primary, #409eff);
}
.tab-badge { margin-left: 6px; }
.pane-title-row { display: flex; align-items: center; justify-content: space-between; }
.load-more { text-align: center; padding: 14px 0; }
.chat-layout {
  display: flex;
  flex: 1;
  background: #fff;
  border-radius: 0 0 8px 8px;
  overflow: hidden;
}
.session-pane {
  width: 188px;
  flex: 0 0 188px;
  border-right: 1px solid #e4e7ed;
  display: flex;
  flex-direction: column;
  overflow-y: auto;
}
.pane-title {
  padding: 14px 16px;
  font-weight: 600;
  border-bottom: 1px solid #f0f0f0;
}
.session-item {
  display: flex;
  gap: 8px;
  padding: 10px;
  cursor: pointer;
  align-items: center;
}
.session-item:hover, .session-item.active { background: #f0f7ff; }
.session-body { flex: 1; min-width: 0; }
.session-top { display: flex; justify-content: space-between; align-items: baseline; gap: 4px; }
.session-name {
  font-weight: 600;
  font-size: 13px;
  min-width: 0;
  flex: 1;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.session-time { flex-shrink: 0; font-size: 10px; color: #909399; }
.session-last {
  font-size: 11px;
  color: #909399;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  margin-top: 2px;
}
.unread { margin-left: 6px; }
.chat-pane {
  flex: 1;
  display: flex;
  flex-direction: column;
  min-width: 0;
}
.chat-header {
  padding: 12px 16px;
  border-bottom: 1px solid #f0f0f0;
  display: flex;
  gap: 12px;
  align-items: center;
}
.back { color: #409eff; cursor: pointer; }
.chat-title { font-weight: 600; }
.msg-stream {
  flex: 1;
  overflow-y: auto;
  padding: 16px;
  background: #f7f8fa;
}
.msg-row { display: flex; margin-bottom: 12px; align-items: flex-start; gap: 8px; }
.msg-row.me { justify-content: flex-end; }
.chat-avatar {
  flex-shrink: 0;
  cursor: pointer;
  background: #e8eefc;
  color: #4f6ef7;
  font-weight: 600;
  transition: opacity 0.15s;
}
.chat-avatar:hover { opacity: 0.82; }
.bubble {
  max-width: 65%;
  display: flex;
  flex-direction: column;
  align-items: flex-start;
}
.msg-row.me .bubble { align-items: flex-end; }
.bubble-content {
  display: inline-block;
  width: fit-content;
  max-width: 100%;
  box-sizing: border-box;
  padding: 8px 12px;
  border-radius: 10px;
  background: #fff;
  word-break: break-word;
  white-space: pre-wrap;
}
.me .bubble-content {
  background: linear-gradient(135deg, #3b82f6, #06b6d4);
  color: #fff;
}
.bubble-content.recalled {
  background: #f3f4f6 !important;
  color: #9ca3af !important;
  font-style: italic;
}
.bubble-actions {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-top: 2px;
}
.me .bubble-actions { justify-content: flex-end; }
.bubble-time { font-size: 11px; color: #909399; }
.me .bubble-time { text-align: right; }
.chat-input {
  padding: 10px 14px;
  border-top: 1px solid #f0f0f0;
  display: flex;
  gap: 10px;
  align-items: flex-end;
}
.chat-input .el-textarea { flex: 1; }
.empty, .chat-empty { color: #909399; font-size: 13px; padding: 24px; text-align: center; }

.notice-layout {
  flex: 1;
  background: #fff;
  border-radius: 0 0 8px 8px;
  overflow-y: auto;
  padding: 0 16px 16px;
}
.notice-toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 14px 0;
  border-bottom: 1px solid #f0f0f0;
  position: sticky;
  top: 0;
  background: #fff;
  z-index: 1;
}
.notice-count { font-size: 13px; color: #909399; }
.notice-item {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  padding: 14px 8px;
  border-bottom: 1px solid #f5f5f5;
  cursor: pointer;
  transition: background 0.2s;
  border-radius: 6px;
}
.notice-item:hover { background: #fafafa; }
.notice-item.unread .notice-content { font-weight: 600; color: #1a1b1c; }
.notice-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: #f56c6c;
  margin-top: 6px;
  flex-shrink: 0;
}
.notice-body { flex: 1; min-width: 0; }
.notice-content { font-size: 14px; color: #606266; line-height: 1.6; }
.notice-time { font-size: 12px; color: #c0c4cc; margin-top: 4px; }
.notice-tag { flex-shrink: 0; }
.detail-meta { color: #94a3b8; font-size: 13px; margin-bottom: 12px; }
.detail-content { white-space: pre-wrap; line-height: 1.8; color: #374151; font-size: 14px; }
.peer-card { display: flex; flex-direction: column; align-items: center; padding: 4px 0 8px; }
.peer-card-avatar { background: #e8eefc; color: #4f6ef7; font-size: 28px; font-weight: 600; }
.peer-card-name { margin-top: 10px; font-size: 18px; font-weight: 700; color: #1f2937; }
.peer-card-rows {
  width: 100%;
  margin-top: 16px;
  padding-top: 12px;
  border-top: 1px solid #f0f2f5;
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.peer-card-row { display: flex; justify-content: space-between; gap: 16px; font-size: 14px; line-height: 1.6; }
.peer-card-row span { color: #909399; flex-shrink: 0; }
.peer-card-row b { color: #374151; font-weight: 500; text-align: right; word-break: break-word; }
.peer-card-intro { display: flex; flex-direction: column; gap: 4px; font-size: 14px; }
.peer-card-intro span { color: #909399; }
.peer-card-intro p { margin: 0; color: #374151; line-height: 1.7; white-space: pre-wrap; word-break: break-word; }
.peer-card-empty { text-align: center; color: #909399; font-size: 13px; padding: 6px 0; }
.peer-card-actions { display: flex; justify-content: flex-end; flex-wrap: wrap; gap: 8px; }
.peer-card-actions .el-button + .el-button { margin-left: 0; }
.msg-menu-mask { position: fixed; inset: 0; z-index: 3000; }
.msg-context-menu {
  position: fixed;
  min-width: 128px;
  padding: 5px 0;
  background: #fff;
  border: 1px solid #e4e7ed;
  border-radius: 8px;
  box-shadow: 0 6px 20px rgba(0, 0, 0, 0.14);
  display: flex;
  flex-direction: column;
}
.msg-context-item {
  width: 100%;
  padding: 9px 16px;
  border: none;
  background: transparent;
  color: #303133;
  font-size: 13px;
  text-align: left;
  cursor: pointer;
}
.msg-context-item:hover { background: #f5f7fa; color: #4f6ef7; }
.msg-context-item.danger { color: #f56c6c; }
.msg-context-item.danger:hover { background: #fef0f0; color: #f56c6c; }

@media (max-width: 768px) {
  .session-pane { width: 100%; flex-basis: auto; }
  .session-pane.hidden { display: none; }
  .realtime-state { display: none; }
}
</style>