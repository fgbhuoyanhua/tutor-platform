<template>
  <div>
    <el-card v-if="recentTutors.length > 0" class="recent-card" shadow="never">
      <div class="recent-head">
        <span class="recent-title">最近浏览的老师</span>
        <el-button link type="info" size="small" @click="clearRecentClick">清空</el-button>
      </div>
      <div class="recent-row">
        <div v-for="r in recentTutors" :key="r.id" class="recent-chip" @click="openRecentTutor(r)">
          <span class="recent-name">{{ r.tutorName }}</span>
          <span class="recent-sub">{{ r.subjectName || '未知科目' }}</span>
          <span class="recent-price">{{ formatPrice(r.price) }}/小时</span>
        </div>
      </div>
    </el-card>
    <el-card class="filter-card">
      <el-form inline>
        <el-form-item label="科目">
          <el-select v-model="query.subjectId" placeholder="全部科目" clearable style="width: 140px" @change="load(1)">
            <el-option v-for="s in subjects" :key="s.id" :label="s.name" :value="s.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="城市">
          <el-autocomplete
            v-model="query.city"
            :fetch-suggestions="fetchCitySuggestions"
            placeholder="输入城市，如：苏州"
            clearable
            style="width: 170px"
            @keyup.enter="load(1)"
            @clear="load(1)"
            @select="onCitySelect"
          />
        </el-form-item>
        <el-form-item label="关键词">
          <el-input v-model="query.keyword" placeholder="老师姓名/科目/简介/城市" clearable style="width: 220px" @keyup.enter="submitSearch" @clear="load(1)" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="submitSearch">查询</el-button>
        </el-form-item>
        <el-form-item>
          <el-checkbox v-model="onlyFav" @change="onFavFilterChange">只看我的收藏</el-checkbox>
        </el-form-item>
        <el-form-item>
          <el-button type="success" @click="openRecommend">智能推荐</el-button>
        </el-form-item>
        <el-form-item>
          <el-button type="warning" plain @click="openRanking">热门家教榜</el-button>
        </el-form-item>
      </el-form>
      <div v-if="searchHistory.length > 0" class="history-row">
        <span class="history-label">最近搜索：</span>
        <el-tag
          v-for="(kw, i) in searchHistory"
          :key="i"
          class="history-chip"
          effect="plain"
          @click="applyHistory(kw)"
        >{{ kw }}</el-tag>
        <el-button link type="info" size="small" @click="clearHistoryClick">清空历史</el-button>
      </div>
    </el-card>

    <el-row :gutter="16" v-loading="loading">
      <el-col v-for="t in list" :key="t.id" :xs="24" :sm="12" :md="8" :span="8" class="tutor-col">
        <el-card shadow="hover" class="tutor-card">
          <el-icon class="fav-icon" :class="{ fav: favIds.has(t.id) }" @click.stop="toggleFav(t)">
            <StarFilled />
          </el-icon>
          <div class="tutor-head">
            <el-avatar :size="48" :src="avatarUrl(t.avatar) || undefined">
              {{ (t.tutorName || '?')[0] }}
            </el-avatar>
            <div class="tutor-meta">
              <div class="tutor-name link" @click="openDetail(t)">{{ t.tutorName }}</div>
              <div class="tutor-subject">
                <el-tag size="small" type="success">{{ t.subjectName }}</el-tag>
                <el-tag v-if="t.certStatus === 2" size="small" type="warning" effect="plain">已认证</el-tag>
                <el-tag v-if="t.creditLevel" size="small" :type="creditTagType(t.creditLevel)" effect="dark">
                  {{ t.creditLevel }} {{ t.creditLevelLabel }}
                </el-tag>
                <el-tag v-if="t.city" size="small" effect="plain">{{ t.city }}</el-tag>
                <el-tag v-if="t.restricted" size="small" type="danger" effect="dark">限制接单中</el-tag>
                <span class="grade">擅长{{ t.grade }}</span>
              </div>
              <div v-if="t.certStatus === 2 && t.school" class="school">
                {{ t.school }}<span v-if="t.major"> · {{ t.major }}</span>
              </div>
            </div>
          </div>
          <p class="introduce">{{ t.introduce || '暂无简介' }}</p>
          <div class="tutor-foot">
            <span class="price">{{ formatPrice(t.price) }}<em>/小时</em></span>
            <span class="rating">★ {{ t.rating }}</span>
          </div>
          <div class="card-actions">
            <el-button link type="warning" size="small" @click="openWaitlist(t)">
              时段已满？加入候补
            </el-button>
            <el-button v-if="!isBookable(t)" type="info" size="small" disabled>
              {{ t.restricted ? '限制接单中' : '暂不可预约' }}
            </el-button>
            <el-button v-else type="primary" size="small" @click="openOrder(t)">
              预约 TA
            </el-button>
          </div>
        </el-card>
      </el-col>
    </el-row>
    <el-empty v-if="!loading && list.length === 0" description="暂无符合条件的家教" />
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

    <el-dialog v-model="recommendVisible" title="智能推荐老师（加权排序）" width="620px" class="scroll-dialog">
      <div class="weights">
        排序公式：
        <el-tag size="small">认证 {{ pct(weights?.cert) }}</el-tag>
        <el-tag size="small" type="success">评分 {{ pct(weights?.rating) }}</el-tag>
        <el-tag size="small" type="warning">完课 {{ pct(weights?.finish) }}</el-tag>
        <el-tag size="small" type="info">信用 {{ pct(weights?.credit) }}</el-tag>
        <span class="weights-hint">权重在 application.yml 可调，改完重启即生效</span>
      </div>
      <div v-if="recommendLoading" v-loading="true" style="height:200px"></div>
      <div v-else-if="recommendList.length === 0" class="ev-empty">暂无推荐老师</div>
      <div v-else>
        <div v-for="(t, i) in recommendList" :key="t.id" class="rec-item" @click="openDetail(t)">
          <span class="rec-rank">{{ i + 1 }}</span>
          <el-avatar :size="40" :src="avatarUrl(t.avatar) || undefined">{{ (t.tutorName||'?')[0] }}</el-avatar>
          <div style="flex:1;margin-left:12px">
            <div style="font-weight:600">
              {{ t.tutorName }} <el-tag size="small" type="success">{{ t.subjectName }}</el-tag>
            </div>
            <div class="rec-reason">推荐理由：{{ t.recommendReason }}</div>
          </div>
          <div class="rec-score">
            <div class="rec-score-num">{{ t.recommendScore }}</div>
            <div class="rec-score-label">推荐分</div>
          </div>
        </div>
      </div>
    </el-dialog>

    <el-dialog v-model="orderVisible" title="预约家教" width="460px">
      <el-form label-width="80px">
        <el-form-item label="家教">
          <span>{{ currentTutor?.tutorName }}（{{ currentTutor?.subjectName }}，{{ formatPrice(currentTutor?.price ?? 0) }}/小时）</span>
        </el-form-item>
        <el-form-item label="预约日期" required>
          <el-date-picker
            v-model="orderForm.appointDate"
            type="date"
            value-format="YYYY-MM-DD"
            placeholder="选择日期"
            :disabled-date="disableOutOfRange"
            style="width: 100%"
          />
          <div class="weights-hint">仅可预约今天起 {{ MAX_ADVANCE_DAYS }} 天内的课程；不可授课时段会置灰</div>
        </el-form-item>
        <el-form-item label="时间段" required>
          <el-select
            v-model="orderForm.timeSlot"
            :placeholder="slotSelectPlaceholder"
            :loading="slotLoading"
            :disabled="slotLoading || slotLoadError"
            style="width: 100%"
          >
            <el-option
              v-for="s in TIME_SLOTS"
              :key="s"
              :label="s"
              :value="s"
              :disabled="isSlotDisabled(s)"
            >
              <span>{{ s }}</span>
              <span v-if="isSlotDisabled(s) && !slotLoading && !slotLoadError" class="slot-disabled-tip">老师不可授课</span>
            </el-option>
          </el-select>
          <div v-if="slotLoading" class="weights-hint">正在加载老师可授课时间…</div>
          <div v-else-if="slotLoadError" class="slot-error">
            可授课时间加载失败，请重试
            <el-button link type="primary" size="small" @click="retryLoadSlots">重试</el-button>
          </div>
          <div v-else-if="orderForm.appointDate && noAvailableSlotOnDay" class="slot-error">该日期老师暂无可授课时段，请选择其他日期</div>
          <div v-else-if="orderForm.appointDate" class="weights-hint">仅可选择老师可授课的时间段，不可授课时段已置灰</div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="orderVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" :disabled="slotLoading || slotLoadError" @click="submitOrder">提交预约</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="rankingVisible" title="热门家教榜" width="640px" class="scroll-dialog">
      <el-radio-group v-model="rankingSort" size="small" style="margin-bottom:12px" @change="loadRanking">
        <el-radio-button label="score">综合评分</el-radio-button>
        <el-radio-button label="orders">完成订单数</el-radio-button>
        <el-radio-button label="favorites">收藏数</el-radio-button>
      </el-radio-group>
      <div v-loading="rankingLoading">
        <div v-if="!rankingLoading && rankingList.length === 0" class="ev-empty">暂无上榜老师</div>
        <div v-for="(r, i) in rankingList" :key="r.tutorId" class="rec-item" @click="openRankTutor(r.tutorId)">
          <span class="rec-rank">{{ i + 1 }}</span>
          <div style="flex:1;margin-left:8px">
            <div style="font-weight:600">
              {{ r.name }}
              <el-tag size="small" type="success">{{ r.subjectName }}</el-tag>
              <el-tag v-if="r.school && r.certStatus === 2" size="small" type="warning" effect="plain">{{ r.school }}</el-tag>
            </div>
            <div class="rec-reason">
              评分 ★{{ r.rating }} · 完成 {{ r.completedOrders }} 单 · 收藏 {{ r.favoriteCount }} · 信用 {{ r.creditScore }}
            </div>
          </div>
          <span class="price" style="font-size:16px">{{ formatPrice(r.price) }}<em>/小时</em></span>
        </div>
      </div>
    </el-dialog>

    <el-dialog v-model="waitVisible" title="加入时段候补" width="520px">
      <div v-loading="waitSlotsLoading">
        <div class="wait-tutor-line">{{ waitTutor?.tutorName }}（{{ waitTutor?.subjectName }}）</div>
        <template v-if="waitSlots.length > 0">
          <p class="wait-tip">以下为未来 {{ MAX_ADVANCE_DAYS }} 天内已被约满且老师可授课的可候补时段，点击选择后提交，系统会自动排队：</p>
          <div
            v-for="s in waitSlots"
            :key="s.appointDate + s.timeSlot"
            class="wait-slot"
            :class="{ selected: waitForm.appointDate === s.appointDate && waitForm.timeSlot === s.timeSlot }"
            @click="selectWaitSlot(s)"
          >
            <div class="wait-slot-time">{{ s.appointDate }} {{ s.timeSlot }}</div>
            <div class="wait-slot-meta">
              当前排队 {{ s.queueLength }} 人，加入后你的位置：第 {{ s.queueLength + 1 }} 位
            </div>
          </div>
          <div class="weights-hint">时段释放后会按排队顺序通知你，请在 30 分钟内下单。</div>
        </template>
        <div v-else-if="!waitSlotsLoading" class="wait-empty">
          <p>该老师未来 {{ MAX_ADVANCE_DAYS }} 天暂无可候补的约满时段（或你已预约/已候补过其中时段）。</p>
          <el-button type="primary" size="small" @click="goOrderFromWait">直接去预约</el-button>
        </div>
      </div>
      <template #footer>
        <el-button @click="waitVisible = false">取消</el-button>
        <el-button v-if="waitSlots.length > 0" type="warning" :disabled="!waitForm.appointDate" :loading="waitSubmitting" @click="submitWaitlist">加入候补</el-button>
      </template>
    </el-dialog>

    <el-drawer v-model="detailVisible" :title="`${detailTutor?.tutorName ?? ''} · 老师详情`" size="420px">
      <div v-if="detailTutor" class="detail-wrap">
        <div class="detail-head">
          <el-avatar :size="56" :src="avatarUrl(detailTutor.avatar) || undefined">
            {{ (detailTutor.tutorName || '?')[0] }}
          </el-avatar>
          <div>
            <div class="detail-name">{{ detailTutor.tutorName }}</div>
            <el-tag size="small" type="success">{{ detailTutor.subjectName }}</el-tag>
            <el-tag v-if="detailTutor.certStatus === 2" size="small" type="warning" effect="plain">已认证</el-tag>
            <el-tag v-if="detailTutor.city" size="small" effect="plain">{{ detailTutor.city }}</el-tag>
            <el-tag v-if="detailTutor.restricted" size="small" type="danger" effect="dark">限制接单中</el-tag>
            <span class="grade">{{ detailTutor.grade }}</span>
            <div v-if="detailTutor.certStatus === 2 && detailTutor.school" class="school detail-school">
              {{ detailTutor.school }}<span v-if="detailTutor.major"> · {{ detailTutor.major }}</span>
            </div>
          </div>
        </div>
        <div class="detail-stats">
          <div class="stat"><b>{{ formatPrice(detailTutor.price) }}<em>/小时</em></b><span>课时单价</span></div>
          <div class="stat"><b>★ {{ detailTutor.rating }}</b><span>综合评分</span></div>
          <div class="stat"><b>{{ detailTutor.evaluateCount ?? 0 }}</b><span>条评价</span></div>
          <div class="stat"><b>{{ detailTutor.finishedOrderCount ?? 0 }}</b><span>次授课</span></div>
        </div>
        <div class="credit-bar">
          <span class="credit-label">信用分</span>
          <el-progress
            :percentage="detailTutor.creditScore ?? 100"
            :stroke-width="10"
            :format="() => `${detailTutor?.creditScore ?? 100}`"
            :color="creditColor(detailTutor.creditScore ?? 100)"
          />
          <el-tag size="small" :type="creditTagType(detailTutor.creditLevel || 'A')">
            {{ detailTutor.creditLevel }} {{ detailTutor.creditLevelLabel }}
          </el-tag>
        </div>
        <h4 class="detail-sec">个人简介</h4>
        <p class="detail-intro">{{ detailTutor.introduce || '暂无简介' }}</p>
        <h4 class="detail-sec">学生评价（{{ evaluationTotal }} 条）</h4>
        <div v-if="evaluations.length > 0" class="rating-dist">
          <div v-for="r in ratingDist" :key="r.star" class="dist-row">
            <span class="dist-star">{{ r.star }} 星</span>
            <el-progress :percentage="r.percent" :stroke-width="8" :show-text="false" class="dist-bar" />
            <span class="dist-count">{{ r.count }} 条</span>
          </div>
          <div class="dist-foot">好评率 {{ goodRate }}%（基于最近 {{ evaluations.length }} 条评价）</div>
        </div>
        <div v-loading="evLoading">
          <div v-if="evaluations.length === 0 && !evLoading" class="ev-empty">还没有学生评价，预约后即可成为 TA 的第一位学生</div>
          <div v-for="ev in evaluations" :key="ev.id" class="ev-item">
            <div class="ev-top">
              <span class="ev-user">{{ ev.studentName }}</span>
              <el-rate :model-value="ev.score" disabled readonly size="12" />
            </div>
            <p class="ev-content">{{ ev.content }}</p>
            <div v-if="ev.reply" class="ev-reply"><b>老师回复：</b>{{ ev.reply }}</div>
            <span class="ev-time">{{ formatDateTime(ev.createTime) }}</span>
          </div>
        </div>
        <div class="detail-actions">
          <el-button @click="goChat">发消息</el-button>
          <el-button type="warning" plain @click="fromDetailWait">时段已满？候补</el-button>
          <el-button type="primary" :disabled="!isBookable(detailTutor)" @click="fromDetailOrder">
            {{ isBookable(detailTutor) ? '预约 TA' : (detailTutor.restricted ? '违规限制接单中' : '信用受限，暂不可预约') }}
          </el-button>
        </div>
      </div>
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import { ElMessage } from 'element-plus';
import { StarFilled } from '@element-plus/icons-vue';
import {
  pageTutors,
  listSubjects,
  createOrder,
  listTutorEvaluations,
  addFavorite,
  removeFavorite,
  listFavorites,
  recommendRanked,
  getRecommendWeights,
  getTutor,
  rankingTutors,
  tutorCitySuggestions,
  joinWaitlist,
  availableWaitlistSlots,
  getTutorAvailableSlots,
  TIME_SLOTS,
  MAX_ADVANCE_DAYS,
  formatPrice,
  formatDateTime,
  avatarUrl,
  type TutorVO,
  type TutorRankingVO,
  type EvaluationVO,
  type SubjectEntity,
  type RecommendWeights,
  type WaitlistSlotVO,
  type TutorSlotAvailabilityVO,
} from '@tutor-platform/frontend-common';
import { useUserStore } from '@/stores/user';
import {
  addRecentTutor,
  addSearchHistory,
  clearRecentTutors,
  clearSearchHistory,
  loadRecentTutors,
  loadSearchHistory,
  removeRecentTutor,
  type RecentTutor,
} from '@/utils/tutorHistory';

const userStore = useUserStore();
const router = useRouter();
const route = useRoute();
const loading = ref(false);
const list = ref<TutorVO[]>([]);
const total = ref(0);
const subjects = ref<SubjectEntity[]>([]);
const query = reactive({
  page: 1,
  size: 9,
  subjectId: undefined as number | undefined,
  keyword: '',
  city: (userStore.isStudent && userStore.user?.region) ? userStore.user.region : '',
});

/** 本地偏好归属：学生/老师按 userId 隔离，未登录与管理员不记录 */
const historyUid = computed(() => {
  if (!userStore.isLoggedIn || !userStore.user?.userId) return 0;
  if (userStore.isAdmin) return 0;
  return userStore.user.userId;
});
/** 最近浏览仅学生记录与展示 */
const studentUid = computed(() => (userStore.isStudent && userStore.user?.userId ? userStore.user.userId : 0));
const searchHistory = ref<string[]>([]);
const recentTutors = ref<RecentTutor[]>([]);

const rankingVisible = ref(false);
const rankingLoading = ref(false);
const rankingSort = ref<'score' | 'orders' | 'favorites'>('score');
const rankingList = ref<TutorRankingVO[]>([]);
const waitVisible = ref(false);
const waitSubmitting = ref(false);
const waitTutor = ref<TutorVO | null>(null);
const waitForm = reactive({ tutorId: 0, appointDate: '', timeSlot: '' });
const waitSlots = ref<WaitlistSlotVO[]>([]);
const waitSlotsLoading = ref(false);

const onlyFav = ref(false);
const favIds = ref<Set<number>>(new Set());

const recommendVisible = ref(false);
const recommendLoading = ref(false);
const recommendList = ref<TutorVO[]>([]);
const weights = ref<RecommendWeights | null>(null);

function pct(w?: number): string {
  return `${Math.round((w ?? 0) * 100)}%`;
}

/** 信用等级 → el-tag 颜色：A 金 / B 绿 / C 蓝 / D 灰 */
function creditTagType(level: string): 'warning' | 'success' | 'primary' | 'info' {
  if (level === 'A') return 'warning';
  if (level === 'B') return 'success';
  if (level === 'C') return 'primary';
  return 'info';
}

/** 信用分进度条颜色：与等级阈值一致 */
function creditColor(score: number): string {
  if (score >= 90) return '#e6a23c';
  if (score >= 75) return '#67c23a';
  if (score >= 60) return '#409eff';
  return '#909399';
}

/** 信用分低于 60（D 级受限）不可预约，与后端 CreditRules.isBookable、下单接口校验一致 */
function isBookable(t: TutorVO | null): boolean {
  if (!t) return false;
  if (t.restricted) return false;
  return (t.creditScore ?? 100) >= 60;
}

function openRanking() {
  rankingVisible.value = true;
  loadRanking();
}

async function loadRanking() {
  rankingLoading.value = true;
  try {
    rankingList.value = await rankingTutors(10, rankingSort.value);
  } catch (e) {
    ElMessage.error((e as Error).message);
    rankingList.value = [];
  } finally {
    rankingLoading.value = false;
  }
}

async function openRankTutor(tutorId: number) {
  try {
    const t = await getTutor(tutorId);
    rankingVisible.value = false;
    openDetail(t);
  } catch (e) {
    ElMessage.error((e as Error).message);
  }
}

async function openWaitlist(t: TutorVO) {
  if (!userStore.isLoggedIn) {
    ElMessage.warning('请先登录');
    return;
  }
  waitTutor.value = t;
  waitForm.tutorId = t.id;
  waitForm.appointDate = '';
  waitForm.timeSlot = '';
  waitSlots.value = [];
  waitVisible.value = true;
  waitSlotsLoading.value = true;
  try {
    waitSlots.value = await availableWaitlistSlots(t.id);
  } catch (e) {
    ElMessage.error((e as Error).message);
  } finally {
    waitSlotsLoading.value = false;
  }
}

function selectWaitSlot(s: WaitlistSlotVO) {
  waitForm.appointDate = s.appointDate;
  waitForm.timeSlot = s.timeSlot;
}

function fromDetailWait() {
  if (!detailTutor.value) return;
  detailVisible.value = false;
  openWaitlist(detailTutor.value);
}

function goOrderFromWait() {
  waitVisible.value = false;
  if (waitTutor.value) openOrder(waitTutor.value);
}

async function submitWaitlist() {
  if (!waitForm.appointDate || !waitForm.timeSlot) {
    ElMessage.warning('请先选择可候补的时段');
    return;
  }
  waitSubmitting.value = true;
  try {
    await joinWaitlist({ ...waitForm });
    ElMessage.success('已加入候补队列，可在“我的候补”查看排队进度');
    waitVisible.value = false;
    await openWaitlistIfStill(waitTutor.value);
  } catch (e) {
    ElMessage.error((e as Error).message);
  } finally {
    waitSubmitting.value = false;
  }
}

async function openWaitlistIfStill(t: TutorVO | null) {
  // 刷新候补时段列表，避免显示刚已候补的时段
  if (!t) return;
  try {
    waitSlots.value = await availableWaitlistSlots(t.id);
  } catch { /* 忽略 */ }
}

const orderVisible = ref(false);
const submitting = ref(false);
const orderForm = reactive({ tutorId: 0, subjectId: 0, appointDate: '', timeSlot: '' });
const currentTutor = ref<TutorVO | null>(null);

/** 二期：预约弹窗按老师用户ID（TutorVO.userId，不是 tutor 表主键 id）加载今天..+30 可授课时段 */
const slotLoading = ref(false);
const slotLoadError = ref(false);
const slotMap = ref<Record<string, boolean>>({});
let slotRequestSeq = 0;

function formatLocalDate(d: Date): string {
  const y = d.getFullYear();
  const m = String(d.getMonth() + 1).padStart(2, '0');
  const day = String(d.getDate()).padStart(2, '0');
  return `${y}-${m}-${day}`;
}

function todayDateStr(): string {
  const d = new Date();
  d.setHours(0, 0, 0, 0);
  return formatLocalDate(d);
}

function maxDateStr(): string {
  const d = new Date();
  d.setHours(0, 0, 0, 0);
  d.setDate(d.getDate() + MAX_ADVANCE_DAYS);
  return formatLocalDate(d);
}

function isSlotDisabled(slot: string): boolean {
  if (slotLoading.value || slotLoadError.value) return true;
  if (!orderForm.appointDate) return false;
  return slotMap.value[`${orderForm.appointDate}|${slot}`] === false;
}

const noAvailableSlotOnDay = computed(() => {
  if (!orderForm.appointDate || slotLoading.value || slotLoadError.value) return false;
  return TIME_SLOTS.every((s) => slotMap.value[`${orderForm.appointDate}|${s}`] === false);
});

const slotSelectPlaceholder = computed(() => {
  if (slotLoading.value) return '正在加载可授课时间…';
  if (slotLoadError.value) return '可授课时间加载失败';
  if (!orderForm.appointDate) return '选择时间段';
  if (noAvailableSlotOnDay.value) return '该日期无可授课时段';
  return '选择时间段';
});

function clearInvalidSelectedSlot(notify = true) {
  if (!orderForm.appointDate || !orderForm.timeSlot) return;
  if (slotLoading.value) return;
  if (slotLoadError.value) {
    orderForm.timeSlot = '';
    return;
  }
  if (slotMap.value[`${orderForm.appointDate}|${orderForm.timeSlot}`] === false) {
    const date = orderForm.appointDate;
    const slot = orderForm.timeSlot;
    orderForm.timeSlot = '';
    if (notify) ElMessage.warning(`老师 ${date} ${slot} 不可授课，请选择其他时间`);
  }
}

async function loadTutorSlots(t: TutorVO) {
  const seq = ++slotRequestSeq;
  slotLoading.value = true;
  slotLoadError.value = false;
  slotMap.value = {};
  try {
    const list = await getTutorAvailableSlots(t.userId, todayDateStr(), maxDateStr());
    if (seq !== slotRequestSeq) return;
    const map: Record<string, boolean> = {};
    (list || []).forEach((item: TutorSlotAvailabilityVO) => {
      if (item && item.date && item.timeSlot) {
        map[`${item.date}|${item.timeSlot}`] = item.available === true;
      }
    });
    slotMap.value = map;
  } catch {
    if (seq !== slotRequestSeq) return;
    slotLoadError.value = true;
  } finally {
    if (seq === slotRequestSeq) {
      slotLoading.value = false;
      clearInvalidSelectedSlot();
    }
  }
}

function retryLoadSlots() {
  if (currentTutor.value) loadTutorSlots(currentTutor.value);
}

watch(() => orderForm.appointDate, () => {
  clearInvalidSelectedSlot();
});

const detailVisible = ref(false);
const detailTutor = ref<TutorVO | null>(null);
const evaluations = ref<EvaluationVO[]>([]);
const evaluationTotal = ref(0);
const evLoading = ref(false);

/** 评分分布：按已加载的评价计算 5~1 星各自占比 */
const ratingDist = computed(() => {
  const counts = [0, 0, 0, 0, 0];
  for (const e of evaluations.value) {
    const idx = Math.min(4, Math.max(0, Math.round(e.score || 0) - 1));
    counts[idx]++;
  }
  const total = evaluations.value.length;
  return [5, 4, 3, 2, 1].map((star) => ({
    star,
    count: counts[star - 1],
    percent: total ? Math.round((counts[star - 1] / total) * 100) : 0,
  }));
});
/** 好评率：4 星及以上占比 */
const goodRate = computed(() => {
  const total = evaluations.value.length;
  if (!total) return 0;
  const good = evaluations.value.filter((e) => (e.score || 0) >= 4).length;
  return Math.round((good / total) * 100);
});

function openDetail(t: TutorVO) {
  detailTutor.value = t;
  detailVisible.value = true;
  evaluationTotal.value = t.evaluateCount ?? 0;
  loadEvaluations(t.userId);
  // 学生成功打开老师详情时记录“最近浏览”（重复浏览去重并移到最前）
  if (studentUid.value) {
    recentTutors.value = addRecentTutor(studentUid.value, t);
  }
}

function refreshLocalPrefs() {
  const hid = historyUid.value;
  searchHistory.value = hid ? loadSearchHistory(hid) : [];
  const sid = studentUid.value;
  recentTutors.value = sid ? loadRecentTutors(sid) : [];
}

/** 显式提交搜索（回车/点查询/点历史 chip）时才记录搜索历史 */
function submitSearch() {
  const kw = query.keyword.trim();
  query.keyword = kw;
  const uid = historyUid.value;
  if (uid && kw) {
    searchHistory.value = addSearchHistory(uid, kw);
  }
  load(1);
}

function applyHistory(kw: string) {
  query.keyword = kw;
  submitSearch();
}

function clearHistoryClick() {
  const uid = historyUid.value;
  if (uid) clearSearchHistory(uid);
  searchHistory.value = [];
}

function clearRecentClick() {
  const uid = studentUid.value;
  if (uid) clearRecentTutors(uid);
  recentTutors.value = [];
}

/** 从最近浏览进入：重新拉最新数据再打开详情；老师已下架/不存在则移除并提示 */
async function openRecentTutor(r: RecentTutor) {
  try {
    const t = await getTutor(r.id);
    openDetail(t);
  } catch {
    const uid = studentUid.value;
    if (uid) recentTutors.value = removeRecentTutor(uid, r.id);
    ElMessage.warning('老师暂不可查看');
  }
}

async function loadEvaluations(tutorUserId: number) {
  evLoading.value = true;
  try {
    const res = await listTutorEvaluations(tutorUserId, 1, 20);
    evaluations.value = res.records;
    evaluationTotal.value = res.total;
  } catch {
    evaluations.value = [];
  } finally {
    evLoading.value = false;
  }
}

function fromDetailOrder() {
  if (!detailTutor.value) return;
  detailVisible.value = false;
  openOrder(detailTutor.value);
}

function goChat() {
  if (!detailTutor.value) return;
  detailVisible.value = false;
  router.push({ path: '/messages', query: { uid: detailTutor.value.userId, name: detailTutor.value.tutorName, from: 'tutors', tid: String(detailTutor.value.id) } });
}

/** 仅允许今天起 30 天内（与后端 BookingRules 一致） */
function disableOutOfRange(date: Date): boolean {
  const today = new Date();
  today.setHours(0, 0, 0, 0);
  const max = new Date(today);
  max.setDate(max.getDate() + MAX_ADVANCE_DAYS);
  max.setHours(23, 59, 59, 999);
  return date.getTime() < today.getTime() || date.getTime() > max.getTime();
}

onMounted(async () => {
  refreshLocalPrefs();
  try {
    subjects.value = await listSubjects();
  } catch {
    /* 科目接口失败不阻断列表 */
  }
  await Promise.all([load(1), loadFavIds()]);
  // 候补“去下单”带 tutorId/date/slot 定位到对应老师与时段
  const qTutorId = Number(route.query.tutorId);
  if (qTutorId && !Number.isNaN(qTutorId)) {
    try {
      const t = await getTutor(qTutorId);
      openOrder(t);
      if (route.query.date) orderForm.appointDate = String(route.query.date);
      if (route.query.slot) orderForm.timeSlot = String(route.query.slot);
    } catch { /* 老师可能已下架，忽略定位 */ }
  }
  // 从私信“返回老师详情”时重新打开对应老师详情抽屉
  const openTutorId = Number(route.query.openTutor);
  if (openTutorId && !Number.isNaN(openTutorId)) {
    try {
      const t = await getTutor(openTutorId);
      openDetail(t);
    } catch { /* 老师可能已下架，忽略定位 */ }
  }
});

/** 城市输入联想：从已上架家教的城市里模糊匹配，最多 10 个 */
async function fetchCitySuggestions(qs: string, cb: (items: { value: string }[]) => void) {
  try {
    const cities = await tutorCitySuggestions((qs || '').trim());
    cb((cities || []).map((c) => ({ value: c })));
  } catch {
    cb([]);
  }
}

function onCitySelect(item: { value: string }) {
  query.city = item.value;
  load(1);
}

async function load(page: number) {
  loading.value = true;
  try {
    if (onlyFav.value) {
      list.value = await listFavorites();
      total.value = list.value.length;
      return;
    }
    query.page = page;
    const res = await pageTutors({
      page: query.page,
      size: query.size,
      subjectId: query.subjectId,
      keyword: query.keyword || undefined,
      city: query.city.trim() || undefined,
    });
    list.value = res.records;
    total.value = res.total;
  } catch (e) {
    ElMessage.error((e as Error).message);
  } finally {
    loading.value = false;
  }
}

async function loadFavIds() {
  if (!userStore.isLoggedIn) return;
  try {
    const favs = await listFavorites();
    favIds.value = new Set(favs.map((t) => t.id));
  } catch { /* 未登录不影响 */ }
}

function onFavFilterChange() {
  total.value = 0;
  load(1);
}

async function openRecommend() {
  recommendVisible.value = true;
  recommendLoading.value = true;
  try {
    // 显式加权排序：认证/评分/完课/信用，返回每条带 recommendScore + 推荐理由
    const [list, w] = await Promise.all([
      recommendRanked(query.subjectId, 5),
      weights.value ? Promise.resolve(weights.value) : getRecommendWeights(),
    ]);
    recommendList.value = list;
    weights.value = w;
  } catch (e) {
    ElMessage.error((e as Error).message);
  } finally {
    recommendLoading.value = false;
  }
}

async function toggleFav(t: TutorVO) {
  if (!userStore.isLoggedIn) {
    ElMessage.warning('请先登录');
    return;
  }
  try {
    if (favIds.value.has(t.id)) {
      await removeFavorite(t.id);
      favIds.value.delete(t.id);
      ElMessage.success('已取消收藏');
      if (onlyFav.value) {
        list.value = list.value.filter((x) => x.id !== t.id);
        total.value = list.value.length;
      }
    } else {
      await addFavorite(t.id);
      favIds.value.add(t.id);
      ElMessage.success('已收藏');
    }
  } catch (e) {
    ElMessage.error((e as Error).message);
  }
}

function openOrder(t: TutorVO) {
  if (!userStore.isLoggedIn) {
    ElMessage.warning('请先登录');
    return;
  }
  if (!isBookable(t)) {
    if (t.restricted) {
      ElMessage.warning('该老师因违规被限制接单中，暂不可预约');
      return;
    }
    ElMessage.warning(`该老师信用分 ${t.creditScore ?? 0} 分，低于 60 分暂不可预约`);
    return;
  }
  currentTutor.value = t;
  orderForm.tutorId = t.id;
  orderForm.subjectId = t.subjectId;
  orderForm.appointDate = '';
  orderForm.timeSlot = '';
  orderVisible.value = true;
  loadTutorSlots(t);
}

async function submitOrder() {
  if (!orderForm.appointDate || !orderForm.timeSlot) {
    ElMessage.warning('请选择日期与时间段');
    return;
  }
  if (slotLoading.value) {
    ElMessage.warning('正在加载老师可授课时间，请稍候');
    return;
  }
  if (slotLoadError.value) {
    ElMessage.error('可授课时间加载失败，请点击重试后再提交');
    return;
  }
  if (slotMap.value[`${orderForm.appointDate}|${orderForm.timeSlot}`] === false) {
    orderForm.timeSlot = '';
    ElMessage.warning('老师在该时段不可授课，请选择其他时间');
    return;
  }
  submitting.value = true;
  try {
    await createOrder({ ...orderForm });
    ElMessage.success('预约提交成功，等待老师接单');
    orderVisible.value = false;
  } catch (e) {
    ElMessage.error((e as Error).message);
  } finally {
    submitting.value = false;
  }
}
</script>

<style scoped>
.filter-card {
  margin-bottom: 20px;
  border-radius: var(--radius);
}
.recent-card {
  margin-bottom: 16px;
  border-radius: var(--radius);
}
.recent-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 10px;
}
.recent-title {
  font-size: 14px;
  font-weight: 600;
  color: #303133;
}
.recent-row {
  display: flex;
  flex-wrap: nowrap;
  gap: 10px;
  overflow-x: auto;
  padding-bottom: 4px;
}
.recent-chip {
  flex: 0 0 auto;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 6px 12px;
  border-radius: 16px;
  background: #f5f7fa;
  border: 1px solid #e4e7ed;
  cursor: pointer;
  transition: all 0.2s;
}
.recent-chip:hover {
  border-color: #4f6ef7;
  background: #eef2ff;
}
.recent-name {
  font-size: 13px;
  font-weight: 600;
  color: #303133;
}
.recent-sub {
  font-size: 12px;
  color: #4f6ef7;
}
.recent-price {
  font-size: 12px;
  color: #f56c6c;
}
.history-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 8px;
  padding-top: 8px;
  border-top: 1px dashed #ebeef5;
}
.history-label {
  font-size: 12px;
  color: #909399;
}
.history-chip {
  cursor: pointer;
}
.tutor-col {
  margin-bottom: 20px;
}
.tutor-card {
  position: relative;
  border-radius: var(--radius);
  transition: all 0.3s ease;
  border: 1px solid transparent;
  display: flex;
  flex-direction: column;
}
.tutor-card :deep(.el-card__body) {
  display: flex;
  flex-direction: column;
  flex: 1;
}
.card-actions {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  flex-wrap: wrap;
  margin-top: 10px;
  padding-top: 8px;
  border-top: 1px dashed #ebeef5;
}
.detail-wrap {
  max-height: calc(100vh - 110px);
  overflow-y: auto;
  padding-right: 4px;
}
.tutor-card:hover {
  transform: translateY(-4px);
  box-shadow: var(--shadow-lg);
  border-color: var(--primary);
}
.fav-icon {
  position: absolute;
  top: 14px;
  right: 14px;
  font-size: 22px;
  color: #d1d5db;
  cursor: pointer;
  z-index: 1;
  transition: all 0.2s;
}
.fav-icon:hover {
  transform: scale(1.15);
}
.fav-icon.fav {
  color: #f56c6c;
}
.tutor-head {
  display: flex;
  align-items: flex-start;
  gap: 12px;
}
.tutor-head :deep(.el-avatar) {
  flex-shrink: 0;
}
.tutor-meta { min-width: 0; flex: 1; }
.tutor-name {
  font-size: 17px;
  font-weight: 700;
}
.tutor-name.link {
  cursor: pointer;
}
.tutor-name.link:hover {
  color: var(--primary);
}
.detail-head {
  display: flex;
  align-items: center;
  gap: 14px;
  margin-bottom: 18px;
}
.detail-name {
  font-size: 19px;
  font-weight: 700;
  margin-bottom: 4px;
}
.detail-stats {
  display: flex;
  gap: 10px;
  margin-bottom: 18px;
}
.detail-stats .stat {
  flex: 1;
  background: linear-gradient(135deg, #f8faff, #f0f4ff);
  border-radius: 10px;
  padding: 12px 6px;
  text-align: center;
}
.stat b {
  display: block;
  font-size: 16px;
  color: var(--text);
}
.stat b em {
  font-style: normal;
  font-size: 11px;
  color: var(--text-muted);
  font-weight: 400;
}
.stat span {
  font-size: 12px;
  color: var(--text-secondary);
}
.detail-sec {
  margin: 18px 0 8px;
  font-size: 15px;
  font-weight: 600;
}
.detail-intro {
  color: var(--text-secondary);
  font-size: 13px;
  line-height: 1.7;
  white-space: pre-wrap;
  max-height: 180px;
  overflow-y: auto;
  padding-right: 4px;
}
.rating-dist {
  margin: 6px 0 12px;
  padding: 12px 14px;
  background: #f8fafc;
  border-radius: 10px;
}
.dist-row {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 6px;
}
.dist-star {
  width: 34px;
  font-size: 12px;
  color: var(--text-secondary);
  flex-shrink: 0;
}
.dist-bar {
  flex: 1;
}
.dist-count {
  width: 42px;
  text-align: right;
  font-size: 12px;
  color: var(--text-muted);
  flex-shrink: 0;
}
.dist-foot {
  margin-top: 4px;
  font-size: 12px;
  color: var(--text-secondary);
}
.ev-item {
  border-bottom: 1px solid #f0f0f0;
  padding: 12px 0;
}
.ev-top {
  display: flex;
  justify-content: space-between;
  align-items: center;
}
.ev-user {
  font-size: 13px;
  font-weight: 600;
}
.ev-content {
  margin: 6px 0;
  color: var(--text-secondary);
  font-size: 13px;
  line-height: 1.6;
}
.ev-reply {
  margin: 6px 0;
  padding: 8px 12px;
  background: linear-gradient(135deg, #f0fdf4, #ecfdf5);
  border-left: 3px solid var(--success);
  border-radius: 0 8px 8px 0;
  font-size: 12px;
  color: #166534;
}
.ev-time {
  font-size: 12px;
  color: var(--text-muted);
}
.ev-empty {
  color: var(--text-muted);
  font-size: 13px;
  padding: 12px 0;
}
.detail-actions {
  display: flex;
  gap: 10px;
  margin-top: 20px;
}
.detail-actions .el-button {
  flex: 1;
}
.school {
  margin-top: 2px;
  font-size: 12px;
  color: #b8860b;
}
.grade {
  color: var(--text-muted);
  font-size: 12px;
}
.tutor-subject {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 4px;
}
.introduce {
  color: var(--text-secondary);
  font-size: 13px;
  line-height: 20px;
  margin: 8px 0;
  overflow: hidden;
  display: -webkit-box;
  -webkit-line-clamp: 3;
  -webkit-box-orient: vertical;
}
.tutor-foot {
  margin-top: auto;
  display: flex;
  justify-content: space-between;
  align-items: baseline;
}
.price {
  color: var(--danger);
  font-size: 22px;
  font-weight: 800;
}
.price em {
  font-style: normal;
  font-size: 12px;
  font-weight: 400;
  color: var(--text-muted);
}
.rating {
  color: var(--warning);
  font-weight: 600;
}
.order-btn { border-radius: 20px; }
.wait-btn { font-size: 12px; }
:global(.scroll-dialog .el-dialog__body) {
  max-height: 60vh;
  overflow-y: auto;
}
:global(.scroll-dialog .el-dialog) {
  max-width: calc(100vw - 32px);
}
@media (max-width: 800px) {
  .tutor-col { width: 100% !important; max-width: 100%; flex: 0 0 100%; }
}
.pager {
  margin-top: 8px;
  justify-content: flex-end;
}
.rec-item {
  display: flex;
  align-items: center;
  padding: 14px;
  border-bottom: 1px solid #f0f0f0;
  cursor: pointer;
  transition: background 0.2s;
}
.rec-item:hover {
  background: #f8faff;
}
.weights {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  margin-bottom: 12px;
  font-size: 13px;
  color: var(--text-secondary);
}
.weights-hint {
  color: var(--text-muted);
  font-size: 12px;
}
.rec-rank {
  width: 22px;
  font-weight: 800;
  color: var(--primary);
  font-size: 15px;
}
.rec-reason {
  color: #909399;
  font-size: 12px;
  margin-top: 2px;
}
.rec-score {
  text-align: center;
  width: 60px;
}
.rec-score-num {
  font-size: 20px;
  font-weight: 800;
  color: var(--warning);
}
.rec-score-label {
  font-size: 11px;
  color: var(--text-muted);
}
.detail-school {
  margin-top: 4px;
}
.credit-bar {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 16px;
}
.credit-label {
  font-size: 13px;
  color: var(--text-secondary);
  white-space: nowrap;
}
.credit-bar :deep(.el-progress) {
  flex: 1;
}
.wait-tutor-line { font-weight: 600; margin-bottom: 10px; }
.wait-tip { font-size: 13px; color: #606266; margin: 0 0 10px; line-height: 1.6; }
.wait-slot {
  border: 1px solid #e4e7ed;
  border-radius: 8px;
  padding: 10px 12px;
  margin-bottom: 8px;
  cursor: pointer;
  transition: all 0.2s;
}
.wait-slot:hover { border-color: #e6a23c; background: #fdf6ec; }
.wait-slot.selected { border-color: #e6a23c; background: #fdf6ec; box-shadow: 0 0 0 1px #e6a23c inset; }
.wait-slot-time { font-weight: 600; color: #303133; }
.wait-slot-meta { font-size: 12px; color: #909399; margin-top: 3px; }
.wait-empty { text-align: center; padding: 16px 0; color: #606266; font-size: 13px; line-height: 1.7; }
.slot-disabled-tip { margin-left: 8px; font-size: 12px; color: #c0c4cc; }
.slot-error { margin-top: 4px; font-size: 12px; color: #f56c6c; line-height: 1.6; }
</style>
