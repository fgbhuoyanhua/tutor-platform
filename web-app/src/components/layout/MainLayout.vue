<template>
  <el-container class="layout">
    <el-aside width="220px" class="aside">
      <div class="logo">青蓝 · 家教平台</div>
      <el-menu :default-active="activePath" router background-color="#1f2d3d" text-color="#bfcbd9" active-text-color="#409eff">
        <el-menu-item index="/home">
          <el-icon><HomeFilled /></el-icon>
          <span>工作台</span>
        </el-menu-item>
        <el-menu-item v-if="userStore.isStudent" index="/tutors">
          <el-icon><Search /></el-icon>
          <span>找家教</span>
        </el-menu-item>
        <el-menu-item v-if="userStore.isStudent" index="/waitlist">
          <el-icon><AlarmClock /></el-icon>
          <span>我的候补</span>
        </el-menu-item>
        <el-menu-item v-if="userStore.isStudent" index="/favorites">
          <el-icon><Star /></el-icon>
          <span>我的收藏</span>
        </el-menu-item>
        <el-menu-item v-if="userStore.isStudent" index="/student/calendar">
          <el-icon><Calendar /></el-icon>
          <span>我的课程表</span>
        </el-menu-item>
        <el-menu-item v-if="userStore.isStudent" index="/student/evaluations">
          <el-icon><ChatLineSquare /></el-icon>
          <span>我的评价</span>
        </el-menu-item>
        <el-menu-item v-if="userStore.isStudent" index="/student/reports">
          <el-icon><Document /></el-icon>
          <span>学习报告</span>
        </el-menu-item>
        <el-menu-item v-if="userStore.isStudent" index="/student/complaints">
          <el-icon><Warning /></el-icon>
          <span>投诉举报</span>
        </el-menu-item>
        <el-menu-item v-if="userStore.isTutor" index="/my-tutor">
          <el-icon><User /></el-icon>
          <span>我的家教信息</span>
        </el-menu-item>
        <template v-if="userStore.isTutor">
          <el-menu-item index="/tutor/calendar">
            <el-icon><Calendar /></el-icon>
            <span>授课日历</span>
          </el-menu-item>
          <el-menu-item index="/tutor/availability">
            <el-icon><Clock /></el-icon>
            <span>授课时间</span>
          </el-menu-item>
          <el-menu-item index="/tutor/students">
            <el-icon><UserFilled /></el-icon>
            <span>我的学生</span>
          </el-menu-item>
          <el-menu-item index="/tutor/evaluations">
            <el-icon><Star /></el-icon>
            <span>我的评价</span>
          </el-menu-item>
          <el-menu-item index="/tutor/income">
            <el-icon><Money /></el-icon>
            <span>收入统计</span>
          </el-menu-item>
          <el-menu-item v-if="userStore.isTutor" index="/tutor/waitlist">
            <el-icon><AlarmClock /></el-icon>
            <span>候补队列</span>
          </el-menu-item>
          <el-menu-item v-if="userStore.isTutor" index="/tutor/bill">
            <el-icon><Tickets /></el-icon>
            <span>课时账单</span>
          </el-menu-item>
        </template>
        <el-menu-item v-if="!userStore.isAdmin" index="/orders">
          <el-icon><List /></el-icon>
          <span>我的订单</span>
        </el-menu-item>
        <el-menu-item index="/messages" class="menu-msg">
          <el-icon><ChatDotRound /></el-icon>
          <span>我的消息</span>
          <el-badge v-if="privateUnread > 0" :value="privateUnread" class="menu-badge" />
        </el-menu-item>
        <el-menu-item v-if="!userStore.isAdmin" index="/announcements">
          <el-icon><Bell /></el-icon>
          <span>系统公告</span>
        </el-menu-item>
        <template v-if="userStore.isAdmin">
          <el-menu-item index="/admin/orders">
            <el-icon><List /></el-icon>
            <span>订单管理</span>
          </el-menu-item>
          <el-menu-item index="/admin/stats">
            <el-icon><DataAnalysis /></el-icon>
            <span>数据统计</span>
          </el-menu-item>
          <el-menu-item index="/admin/tutor-audit">
            <el-icon><Checked /></el-icon>
            <span>家教审核</span>
          </el-menu-item>
          <el-menu-item index="/admin/tutor-availability">
            <el-icon><Clock /></el-icon>
            <span>老师排班</span>
          </el-menu-item>
          <el-menu-item index="/admin/subjects">
            <el-icon><Collection /></el-icon>
            <span>科目管理</span>
          </el-menu-item>
          <el-menu-item index="/admin/users">
            <el-icon><UserFilled /></el-icon>
            <span>用户管理</span>
          </el-menu-item>
          <el-menu-item index="/admin/complaints">
            <el-icon><Warning /></el-icon>
            <span>投诉处理</span>
          </el-menu-item>
          <el-menu-item index="/admin/pending-orders">
            <el-icon><AlarmClock /></el-icon>
            <span>待介入订单</span>
          </el-menu-item>
          <el-menu-item index="/admin/violations">
            <el-icon><CircleClose /></el-icon>
            <span>违规记录</span>
          </el-menu-item>
          <el-menu-item index="/admin/announcements">
            <el-icon><Document /></el-icon>
            <span>公告管理</span>
          </el-menu-item>
          <el-menu-item index="/admin/logs">
            <el-icon><Document /></el-icon>
            <span>操作日志</span>
          </el-menu-item>
        </template>
      </el-menu>
    </el-aside>

    <el-container>
      <el-header class="header">
        <span class="page-title">{{ route.meta.title }}</span>
        <div class="header-right">
          <el-popover v-model:visible="notifyVisible" placement="bottom-end" :width="360" trigger="click">
            <template #reference>
              <el-badge :value="unread" :hidden="unread === 0" class="bell">
                <el-button circle>
                  <el-icon><Bell /></el-icon>
                </el-button>
              </el-badge>
            </template>
            <div class="notify-pop">
              <div class="notify-head">
                <span>通知中心</span>
                <div>
                  <el-button link type="primary" @click="readAll">全部已读</el-button>
                </div>
              </div>
              <div class="notify-tabs">
                <span :class="{ active: notifyTab === 'msg' }" @click="notifyTab = 'msg'">
                  通知 <b v-if="msgUnread > 0">{{ msgUnread }}</b>
                </span>
                <span :class="{ active: notifyTab === 'ann' }" @click="notifyTab = 'ann'">
                  公告 <b v-if="annUnread > 0">{{ annUnread }}</b>
                </span>
              </div>
              <template v-if="notifyTab === 'msg'">
                <div v-if="notices.length === 0" class="notify-empty">暂无通知</div>
                <div v-for="n in notices" :key="n.id" class="notify-item" :class="{ unread: n.isRead === 0 }" @click="openNotice(n)">
                  <div class="notify-top">
                    <el-tag size="small" :type="notifyTagType(n.type)">{{ messageTypeLabel(n.type) }}</el-tag>
                    <span class="notify-time">{{ formatDateTime(n.createTime) }}</span>
                  </div>
                  <div class="notify-content">{{ n.content }}</div>
                </div>
              </template>
              <template v-else>
                <div v-if="bellAnnouncements.length === 0" class="notify-empty">暂无公告</div>
                <div v-for="a in bellAnnouncements" :key="a.id" class="notify-item" :class="{ unread: !a.isRead }" @click="openAnnouncement(a)">
                  <div class="notify-top">
                    <el-tag v-if="a.pinned === 1" size="small" type="danger">置顶</el-tag>
                    <span class="notify-time">{{ formatDateTime(a.createTime) }}</span>
                  </div>
                  <div class="notify-content">{{ a.title }}</div>
                </div>
                <div v-if="bellAnnouncements.length > 0" class="notify-more" @click="goMessages('ann')">查看全部历史公告 →</div>
              </template>
            </div>
          </el-popover>
          <el-dropdown @command="onCommand">
            <span class="user-info">
              <el-avatar :size="32" :src="avatarUrl(userStore.user?.avatar)" class="user-avatar">
                <el-icon><UserFilled /></el-icon>
              </el-avatar>
              {{ userStore.user?.realName || userStore.user?.username }}
              <el-tag size="small" :type="roleTagType" class="role-tag">{{ roleLabel }}</el-tag>
            </span>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="avatar">
                  <el-icon><Picture /></el-icon>
                  修改头像
                </el-dropdown-item>
                <el-dropdown-item command="profile">
                  <el-icon><User /></el-icon>
                  个人资料（姓名/地区）
                </el-dropdown-item>
                <el-dropdown-item command="password">
                  <el-icon><Lock /></el-icon>
                  修改密码
                </el-dropdown-item>
                <el-dropdown-item command="logout" divided>退出登录</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
          <input
            ref="avatarInput"
            type="file"
            accept="image/jpeg,image/png"
            style="display: none"
            @change="onAvatarPicked"
          />
        </div>
      </el-header>
      <el-main class="main">
        <router-view />
      </el-main>
      <el-footer v-if="route.path === '/home'" class="site-footer">
        <span>大学生家教服务预约平台 · © 2026 · 仅供学习与演示使用</span>
        <span class="footer-links">
          <el-button link type="primary" size="small" @click="policyVisible = true">隐私政策</el-button>
          <el-button link type="primary" size="small" @click="agreementVisible = true">用户协议</el-button>
        </span>
      </el-footer>
    </el-container>

    <el-dialog v-model="policyVisible" title="隐私政策" width="560px">
      <div class="policy-text">
        本平台仅用于毕业设计学习与演示，收集的账号、手机号、地区、预约订单、消息及认证材料仅用于家教预约流程的功能展示；
        手机号在管理端列表脱敏展示，认证证明材料仅老师本人与审核管理员可查看，系统不会将信息用于任何商业用途。
      </div>
      <template #footer><el-button type="primary" @click="policyVisible = false">我知道了</el-button></template>
    </el-dialog>
    <el-dialog v-model="agreementVisible" title="用户协议" width="560px">
      <div class="policy-text">
        使用本平台即表示同意：如实填写注册与认证信息、遵守预约时间与调课规则、不得发布违法违规或虚假信息；
        平台仅提供线上预约与信息撮合，线下授课期间请双方注意人身与财产安全，违规账号将被限制接单或封禁。
      </div>
      <template #footer><el-button type="primary" @click="agreementVisible = false">我知道了</el-button></template>
    </el-dialog>

    <!-- 个人资料弹窗 -->
    <el-dialog v-model="profileVisible" title="个人资料" width="420px">
      <el-form label-width="80px">
        <el-form-item label="真实姓名">
          <el-input v-model="profileForm.realName" maxlength="30" placeholder="请输入真实姓名" />
        </el-form-item>
        <el-form-item label="所在地区">
          <el-input v-model="profileForm.region" maxlength="64" placeholder="如：苏州（找家教时默认按地区筛选）" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="profileVisible = false">取消</el-button>
        <el-button type="primary" :loading="profileSaving" @click="saveProfile">保存</el-button>
      </template>
    </el-dialog>

    <!-- 新公告弹窗 -->
    <el-dialog v-model="annPopupVisible" title="📢 新公告" width="520px">
      <div v-if="unreadAnnouncements.length === 0" class="notify-empty">暂无未读公告</div>
      <div v-for="a in unreadAnnouncements" :key="a.id" class="pop-ann-item" @click="openAnnouncement(a)">
        <div class="pop-ann-title">
          <el-tag v-if="a.pinned === 1" size="small" type="danger">置顶</el-tag>
          {{ a.title }}
        </div>
        <div class="pop-ann-time">{{ formatDateTime(a.createTime) }}</div>
      </div>
      <template #footer>
        <el-button @click="dismissAnnPopup">关闭</el-button>
        <el-button type="primary" @click="markAllAnn">全部已读</el-button>
      </template>
    </el-dialog>

    <!-- 公告详情弹窗 -->
    <el-dialog v-model="annDetailVisible" :title="annDetail?.title || '公告详情'" width="600px">
      <div v-if="annDetail" class="ann-detail">
        <div class="ann-detail-meta">{{ formatDateTime(annDetail.createTime) }} · {{ annDetail.pinned === 1 ? '置顶' : '公告' }}</div>
        <div class="ann-detail-content">{{ annDetail.content }}</div>
      </div>
      <template #footer>
        <el-button type="primary" @click="annDetailVisible = false">关闭</el-button>
      </template>
    </el-dialog>
  </el-container>
</template>

<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import {
  HomeFilled,
  Search,
  User,
  List,
  DataAnalysis,
  Checked,
  UserFilled,
  Document,
  ChatDotRound,
  Bell,
  Calendar,
  Star,
  Money,
  Tickets,
  Warning,
  CircleClose,
  Lock,
  AlarmClock,
  Picture,
  ChatLineSquare,
  Collection,
  Clock,
} from '@element-plus/icons-vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import {
  ROLE_LABELS,
  listMessages,
  unreadCounts,
  markAllRead,
  markOneRead,
  messageTypeLabel,
  formatDateTime,
  uploadAvatar,
  avatarUrl,
  getProfile,
  updateProfile,
  pageAnnouncements,
  getAnnouncement,
  announcementUnreadCount,
  markAnnouncementRead,
  markAllAnnouncementsRead,
  type MessageEntity,
  type AnnouncementEntity,
} from '@tutor-platform/frontend-common';
import { useUserStore } from '@/stores/user';
import { realtimeClient, type RealtimeEvent, type RealtimeStatus } from '@/utils/realtime';

const route = useRoute();
const router = useRouter();
const userStore = useUserStore();

const activePath = computed(() => route.path);
const roleLabel = computed(() => ROLE_LABELS[userStore.role] ?? '访客');
const roleTagType = computed(() =>
  userStore.isAdmin ? 'danger' : userStore.isTutor ? 'warning' : 'primary'
);

const msgUnread = ref(0);
const privateUnread = ref(0);
const annUnread = ref(0);
const policyVisible = ref(false);
const agreementVisible = ref(false);
const unread = computed(() => msgUnread.value + annUnread.value);
const notices = ref<MessageEntity[]>([]);
const bellAnnouncements = ref<AnnouncementEntity[]>([]);
const notifyVisible = ref(false);
const notifyTab = ref<'msg' | 'ann'>('msg');
const avatarInput = ref<HTMLInputElement | null>(null);
const avatarUploading = ref(false);
const realtimeStatus = ref<RealtimeStatus>(realtimeClient.getStatus());
const UNREAD_POLL_MS = 30000;
const UNREAD_SAFETY_POLL_MS = 90000;
let timer: ReturnType<typeof setInterval> | null = null;
let realtimeRefreshTimer: ReturnType<typeof setTimeout> | null = null;
let offRealtimeEvent: (() => void) | null = null;
let offRealtimeStatus: (() => void) | null = null;

// 个人资料
const profileVisible = ref(false);
const profileSaving = ref(false);
const profileForm = ref({ realName: '', region: '' });

// 公告弹窗
const annPopupVisible = ref(false);
const allAnnouncements = ref<AnnouncementEntity[]>([]);
const unreadAnnouncements = computed(() => allAnnouncements.value.filter((a) => !a.isRead));
const annDetailVisible = ref(false);
const annDetail = ref<AnnouncementEntity | null>(null);

async function refreshUnread() {
  try {
    const [c, a] = await Promise.all([unreadCounts(), announcementUnreadCount()]);
    // 铃铛只统计系统通知（type 1/2/3）+ 公告；私信未读单独显示在“我的消息”菜单
    msgUnread.value = c.noticeUnread || 0;
    privateUnread.value = c.privateUnread || 0;
    annUnread.value = a || 0;
  } catch { /* 忽略轮询失败 */ }
}

async function openNotices() {
  try {
    notices.value = await listMessages();
    const ann = await pageAnnouncements({ page: 1, size: 8 });
    bellAnnouncements.value = ann.records;
  } catch { /* 忽略 */ }
  await refreshUnread();
}

async function readAll() {
  try {
    await markAllRead();
    await markAllAnnouncementsRead();
    notices.value.forEach((n) => (n.isRead = 1));
    bellAnnouncements.value.forEach((a) => (a.isRead = true));
    allAnnouncements.value.forEach((a) => (a.isRead = true));
    annUnread.value = 0;
    await refreshUnread();
    ElMessage.success('已全部标为已读');
  } catch (e) {
    ElMessage.error((e as Error).message);
  }
}

async function openNotice(n: MessageEntity) {
  if (n.isRead === 0) {
    try { await markOneRead(n.id); n.isRead = 1; await refreshUnread(); } catch { /* 忽略 */ }
  }
  const orderLine = n.relatedOrderNo ? `\n\n关联订单：${n.relatedOrderNo}` : '';
  await ElMessageBox.alert(n.content + orderLine, `${messageTypeLabel(n.type)}通知 · ${formatDateTime(n.createTime)}`, {
    confirmButtonText: '知道了',
  });
}

async function openAnnouncement(a: AnnouncementEntity) {
  try {
    const detail = await getAnnouncement(a.id);
    annDetail.value = detail;
    annDetailVisible.value = true;
    if (!detail.isRead) {
      await markAnnouncementRead(a.id);
      a.isRead = true;
      const local = allAnnouncements.value.find((x) => x.id === a.id);
      if (local) local.isRead = true;
      await refreshUnread();
    }
  } catch (e) {
    ElMessage.error((e as Error).message);
  }
}

async function markAllAnn() {
  try {
    await markAllAnnouncementsRead();
    allAnnouncements.value.forEach((a) => (a.isRead = true));
    bellAnnouncements.value.forEach((a) => (a.isRead = true));
    annUnread.value = 0;
    annPopupVisible.value = false;
    await refreshUnread();
  } catch (e) {
    ElMessage.error((e as Error).message);
  }
}

function dismissAnnPopup() {
  annPopupVisible.value = false;
  const maxId = Math.max(0, ...unreadAnnouncements.value.map((a) => a.id));
  if (userStore.user && maxId > 0) {
    sessionStorage.setItem(`ann_popup_dismissed_${userStore.user.userId}_${maxId}`, '1');
  }
}

function goMessages(tab: 'chat' | 'notice' | 'ann') {
  notifyVisible.value = false;
  router.push({ path: '/messages', query: { tab } });
}

async function initAnnouncementPopup() {
  try {
    const ann = await pageAnnouncements({ page: 1, size: 20 });
    allAnnouncements.value = ann.records;
    const unread = ann.records.filter((a) => !a.isRead);
    if (unread.length > 0 && userStore.user) {
      const maxId = Math.max(...unread.map((a) => a.id));
      const key = `ann_popup_dismissed_${userStore.user.userId}_${maxId}`;
      if (!sessionStorage.getItem(key)) {
        annPopupVisible.value = true;
      }
    }
  } catch { /* 忽略 */ }
}

watch(notifyVisible, (v) => {
  if (v) openNotices();
});

function notifyTagType(type: number): 'primary' | 'success' | 'warning' | 'info' {
  if (type === 1) return 'warning';
  if (type === 2) return 'primary';
  if (type === 3) return 'info';
  return 'success';
}

// 消息中心/公告列表里读完或全部已读后立即刷新铃铛与菜单角标
function onUnreadChanged() {
  refreshUnread();
}

/** WebSocket 已连接时降为 90 秒安全补偿轮询；断线/回退时恢复原 30 秒轮询 */
function setupUnreadTimer() {
  if (timer) {
    clearInterval(timer);
    timer = null;
  }
  timer = setInterval(refreshUnread, realtimeStatus.value === 'connected' ? UNREAD_SAFETY_POLL_MS : UNREAD_POLL_MS);
}

/** 事件到达后短时间合并刷新，避免连续多条消息重复请求未读接口 */
function scheduleRealtimeRefresh() {
  if (realtimeRefreshTimer) return;
  realtimeRefreshTimer = setTimeout(() => {
    realtimeRefreshTimer = null;
    if (notifyVisible.value) {
      void openNotices();
    } else {
      void refreshUnread();
    }
  }, 120);
}

function onRealtimeEvent(ev: RealtimeEvent) {
  if (ev.type === 'message' || ev.type === 'announcement') {
    scheduleRealtimeRefresh();
  }
}

function onRealtimeStatus(status: RealtimeStatus) {
  const wasConnected = realtimeStatus.value === 'connected';
  const isConnected = status === 'connected';
  realtimeStatus.value = status;
  // 只在「实时/回退」模式切换时重建轮询定时器，避免重连退避过程反复重置导致轮询迟迟不触发
  if (wasConnected !== isConnected || !timer) {
    setupUnreadTimer();
  }
  if (isConnected && !wasConnected) {
    // 连上/重连成功：立即补拉一次未读（以 REST 为准，不在前端自行加减计数）
    void refreshUnread();
    if (notifyVisible.value) void openNotices();
  }
}

onMounted(async () => {
  await refreshUnread();
  initAnnouncementPopup();
  window.addEventListener('unread-changed', onUnreadChanged);
  offRealtimeEvent = realtimeClient.onEvent(onRealtimeEvent);
  offRealtimeStatus = realtimeClient.onStatus(onRealtimeStatus);
  realtimeClient.start();
});
onUnmounted(() => {
  window.removeEventListener('unread-changed', onUnreadChanged);
  if (timer) {
    clearInterval(timer);
    timer = null;
  }
  if (realtimeRefreshTimer) {
    clearTimeout(realtimeRefreshTimer);
    realtimeRefreshTimer = null;
  }
  offRealtimeEvent?.();
  offRealtimeEvent = null;
  offRealtimeStatus?.();
  offRealtimeStatus = null;
  realtimeClient.stop();
});

watch(
  () => userStore.token,
  (token) => {
    if (!token) realtimeClient.stop();
  }
);

async function openProfile() {
  profileForm.value = {
    realName: userStore.user?.realName || '',
    region: userStore.user?.region || '',
  };
  profileVisible.value = true;
  try {
    const p = await getProfile();
    profileForm.value = { realName: p.realName || '', region: p.region || '' };
  } catch { /* 用本地缓存兜底 */ }
}

async function saveProfile() {
  profileSaving.value = true;
  try {
    await updateProfile({ realName: profileForm.value.realName.trim(), region: profileForm.value.region.trim() });
    userStore.updateLocal({ realName: profileForm.value.realName.trim(), region: profileForm.value.region.trim() });
    ElMessage.success('个人资料已更新');
    profileVisible.value = false;
  } catch (e) {
    ElMessage.error((e as Error).message);
  } finally {
    profileSaving.value = false;
  }
}

function onCommand(cmd: string) {
  if (cmd === 'logout') {
    realtimeClient.stop();
    userStore.logout();
    router.push('/login');
  } else if (cmd === 'password') {
    router.push('/me/password');
  } else if (cmd === 'avatar') {
    avatarInput.value?.click();
  } else if (cmd === 'profile') {
    openProfile();
  }
}

async function onAvatarPicked(e: Event) {
  if (avatarUploading.value) return;
  const input = e.target as HTMLInputElement;
  const file = input.files?.[0];
  if (!file) return;
  if (!['image/jpeg', 'image/png'].includes(file.type)) {
    ElMessage.error('仅支持 JPG、PNG 格式的头像');
    input.value = '';
    return;
  }
  if (file.size > 5 * 1024 * 1024) {
    ElMessage.error('头像不能超过 5MB');
    input.value = '';
    return;
  }
  avatarUploading.value = true;
  try {
    const url = await uploadAvatar(file);
    userStore.setAvatar(url);
    ElMessage.success('头像已更新');
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '头像上传失败');
  } finally {
    avatarUploading.value = false;
    input.value = '';
  }
}
</script>

<style scoped>
.layout {
  height: 100%;
}
.menu-msg {
  position: relative;
}
.menu-badge {
  position: absolute;
  right: 14px;
  top: 50%;
  transform: translateY(-50%);
}
.site-footer {
  height: auto;
  padding: 10px 24px 14px;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 12px;
  flex-wrap: wrap;
  color: #909399;
  font-size: 12px;
  background: transparent;
}
.footer-links { display: inline-flex; align-items: center; }
.policy-text { line-height: 1.8; color: #606266; font-size: 14px; }
.aside {
  background: linear-gradient(180deg, #1a1d2e 0%, #252a42 100%);
  box-shadow: 2px 0 12px rgba(0,0,0,0.1);
}
.logo {
  height: 64px;
  line-height: 64px;
  text-align: center;
  color: #fff;
  font-size: 17px;
  font-weight: 700;
  letter-spacing: 1px;
  background: rgba(255,255,255,0.05);
  border-bottom: 1px solid rgba(255,255,255,0.08);
}
.aside :deep(.el-menu) {
  border-right: none;
  background: transparent;
}
.aside :deep(.el-menu-item) {
  color: #a0aec0;
  transition: all 0.2s ease;
  border-radius: 8px;
  margin: 4px 12px;
  height: 44px;
  line-height: 44px;
}
.aside :deep(.el-menu-item:hover) {
  background: rgba(79,110,247,0.15);
  color: #fff;
}
.aside :deep(.el-menu-item.is-active) {
  background: linear-gradient(135deg, #4f6ef7, #6b8afd);
  color: #fff;
  font-weight: 600;
  box-shadow: 0 4px 12px rgba(79,110,247,0.35);
}
.header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  background: #fff;
  border-bottom: 1px solid #e5e7eb;
  padding: 0 24px;
  height: 60px;
  box-shadow: 0 1px 4px rgba(0,0,0,0.04);
}
.header-right {
  display: flex;
  align-items: center;
  gap: 16px;
}
.bell :deep(.el-badge__content) {
  z-index: 1;
}
.notify-pop {
  max-height: 400px;
  overflow-y: auto;
}
.notify-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 8px;
  font-weight: 600;
}
.notify-item {
  padding: 10px 8px;
  border-bottom: 1px solid #f0f0f0;
  cursor: pointer;
  border-radius: 6px;
}
.notify-item:hover { background: #f5f7fa; }
.notify-item.unread {
  background: #f7faff;
}
.notify-top {
  display: flex;
  justify-content: space-between;
  margin-bottom: 4px;
}
.notify-time {
  font-size: 11px;
  color: #909399;
}
.notify-content {
  font-size: 13px;
  color: #333;
  line-height: 1.5;
}
.notify-empty {
  color: #909399;
  font-size: 13px;
  text-align: center;
  padding: 16px 0;
}
.notify-tabs {
  display: flex;
  gap: 18px;
  border-bottom: 1px solid #ebeef5;
  margin-bottom: 6px;
}
.notify-tabs span {
  padding: 6px 2px;
  font-size: 13px;
  color: #606266;
  cursor: pointer;
  border-bottom: 2px solid transparent;
}
.notify-tabs span.active {
  color: #409eff;
  font-weight: 600;
  border-bottom-color: #409eff;
}
.notify-tabs b {
  display: inline-block;
  min-width: 16px;
  padding: 0 4px;
  border-radius: 8px;
  background: #f56c6c;
  color: #fff;
  font-size: 11px;
  text-align: center;
  margin-left: 3px;
}
.notify-more {
  text-align: center;
  color: #409eff;
  font-size: 12px;
  padding: 10px 0 4px;
  cursor: pointer;
}
.pop-ann-item {
  padding: 12px;
  border: 1px solid #ebeef5;
  border-radius: 8px;
  margin-bottom: 10px;
  cursor: pointer;
}
.pop-ann-item:hover { background: #f7faff; }
.pop-ann-title { font-weight: 600; color: #1f2937; margin-bottom: 4px; }
.pop-ann-time { font-size: 12px; color: #94a3b8; }
.ann-detail-meta { color: #94a3b8; font-size: 13px; margin-bottom: 12px; }
.ann-detail-content { white-space: pre-wrap; line-height: 1.8; color: #374151; font-size: 14px; }
.page-title {
  font-size: 17px;
  font-weight: 700;
  color: var(--text);
}
.user-info {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  cursor: pointer;
  color: #333;
  padding: 6px 12px;
  border-radius: 8px;
  transition: background 0.2s;
}
.user-info:hover {
  background: #f5f7fa;
}
.user-avatar {
  flex-shrink: 0;
  background: #e8eefc;
  color: #4f6ef7;
}
.role-tag {
  margin-left: 4px;
}
.main {
  background: var(--bg);
  padding: 24px;
}
</style>
