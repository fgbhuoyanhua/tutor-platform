<template>
  <div>
    <el-card class="filter-card">
      <el-form inline>
        <el-form-item label="科目">
          <el-select v-model="query.subjectId" placeholder="全部科目" clearable style="width: 140px" @change="load(1)">
            <el-option v-for="s in subjects" :key="s.id" :label="s.name" :value="s.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="城市">
          <el-input v-model="query.city" placeholder="如：苏州" clearable style="width: 130px" @keyup.enter="load(1)" @clear="load(1)" />
        </el-form-item>
        <el-form-item label="关键词">
          <el-input v-model="query.keyword" placeholder="老师姓名/介绍" clearable style="width: 200px" @keyup.enter="load(1)" @clear="load(1)" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="load(1)">查询</el-button>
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
    </el-card>

    <el-row :gutter="16" v-loading="loading">
      <el-col v-for="t in list" :key="t.id" :span="8" class="tutor-col">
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
          <el-button v-if="!isBookable(t)" type="info" size="small" class="order-btn" disabled>
            {{ t.restricted ? '限制接单中' : '暂不可预约' }}
          </el-button>
          <el-button v-else type="primary" size="small" class="order-btn" @click="openOrder(t)">
            预约 TA
          </el-button>
          <el-button link type="warning" size="small" class="wait-btn" @click="openWaitlist(t)">
            时段已满？加入候补
          </el-button>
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

    <el-dialog v-model="recommendVisible" title="智能推荐老师（加权排序）" width="620px">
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
            :disabled-date="disablePast"
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item label="时间段" required>
          <el-select v-model="orderForm.timeSlot" placeholder="选择时间段" style="width: 100%">
            <el-option v-for="s in TIME_SLOTS" :key="s" :label="s" :value="s" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="orderVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitOrder">提交预约</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="rankingVisible" title="热门家教榜" width="640px">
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

    <el-dialog v-model="waitVisible" title="加入时段候补" width="460px">
      <el-form label-width="90px">
        <el-form-item label="家教">
          <span>{{ waitTutor?.tutorName }}（{{ waitTutor?.subjectName }}）</span>
        </el-form-item>
        <el-form-item label="候补日期" required>
          <el-date-picker v-model="waitForm.appointDate" type="date" value-format="YYYY-MM-DD"
            placeholder="选择日期" :disabled-date="disablePast" style="width:100%" />
        </el-form-item>
        <el-form-item label="候补时段" required>
          <el-select v-model="waitForm.timeSlot" placeholder="选择时间段" style="width:100%">
            <el-option v-for="s in TIME_SLOTS" :key="s" :label="s" :value="s" />
          </el-select>
        </el-form-item>
        <div class="weights-hint">仅当该时段已被预约时才能候补；时段释放后会按排队顺序通知你，请在 30 分钟内下单。</div>
      </el-form>
      <template #footer>
        <el-button @click="waitVisible = false">取消</el-button>
        <el-button type="warning" :loading="waitSubmitting" @click="submitWaitlist">加入候补</el-button>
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
          <el-button type="primary" :disabled="!isBookable(detailTutor)" @click="fromDetailOrder">
            {{ isBookable(detailTutor) ? '预约 TA' : (detailTutor.restricted ? '违规限制接单中' : '信用受限，暂不可预约') }}
          </el-button>
        </div>
      </div>
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue';
import { useRouter } from 'vue-router';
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
  joinWaitlist,
  TIME_SLOTS,
  formatPrice,
  formatDateTime,
  avatarUrl,
  type TutorVO,
  type TutorRankingVO,
  type EvaluationVO,
  type SubjectEntity,
  type RecommendWeights,
} from '@tutor-platform/frontend-common';
import { useUserStore } from '@/stores/user';

const userStore = useUserStore();
const router = useRouter();
const loading = ref(false);
const list = ref<TutorVO[]>([]);
const total = ref(0);
const subjects = ref<SubjectEntity[]>([]);
const query = reactive({ page: 1, size: 9, subjectId: undefined as number | undefined, keyword: '', city: '' });

const rankingVisible = ref(false);
const rankingLoading = ref(false);
const rankingSort = ref<'score' | 'orders' | 'favorites'>('score');
const rankingList = ref<TutorRankingVO[]>([]);
const waitVisible = ref(false);
const waitSubmitting = ref(false);
const waitTutor = ref<TutorVO | null>(null);
const waitForm = reactive({ tutorId: 0, appointDate: '', timeSlot: '' });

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

function openWaitlist(t: TutorVO) {
  if (!userStore.isLoggedIn) {
    ElMessage.warning('请先登录');
    return;
  }
  waitTutor.value = t;
  waitForm.tutorId = t.id;
  waitForm.appointDate = '';
  waitForm.timeSlot = '';
  waitVisible.value = true;
}

async function submitWaitlist() {
  if (!waitForm.appointDate || !waitForm.timeSlot) {
    ElMessage.warning('请选择日期与时间段');
    return;
  }
  waitSubmitting.value = true;
  try {
    await joinWaitlist({ ...waitForm });
    ElMessage.success('已加入候补队列，可在“我的候补”查看进度');
    waitVisible.value = false;
  } catch (e) {
    ElMessage.error((e as Error).message);
  } finally {
    waitSubmitting.value = false;
  }
}

const orderVisible = ref(false);
const submitting = ref(false);
const orderForm = reactive({ tutorId: 0, subjectId: 0, appointDate: '', timeSlot: '' });
const currentTutor = ref<TutorVO | null>(null);

const detailVisible = ref(false);
const detailTutor = ref<TutorVO | null>(null);
const evaluations = ref<EvaluationVO[]>([]);
const evaluationTotal = ref(0);
const evLoading = ref(false);

function openDetail(t: TutorVO) {
  detailTutor.value = t;
  detailVisible.value = true;
  evaluationTotal.value = t.evaluateCount ?? 0;
  loadEvaluations(t.userId);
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
  router.push({ path: '/messages', query: { uid: detailTutor.value.userId, name: detailTutor.value.tutorName } });
}

function disablePast(date: Date): boolean {
  const today = new Date();
  today.setHours(0, 0, 0, 0);
  return date.getTime() < today.getTime();
}

onMounted(async () => {
  try {
    subjects.value = await listSubjects();
  } catch {
    /* 科目接口失败不阻断列表 */
  }
  await Promise.all([load(1), loadFavIds()]);
});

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
}

async function submitOrder() {
  if (!orderForm.appointDate || !orderForm.timeSlot) {
    ElMessage.warning('请选择日期与时间段');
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
.tutor-col {
  margin-bottom: 20px;
}
.tutor-card {
  height: 245px;
  position: relative;
  border-radius: var(--radius);
  transition: all 0.3s ease;
  border: 1px solid transparent;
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
  align-items: center;
  gap: 12px;
}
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
.tutor-subject {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 4px;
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
.introduce {
  color: var(--text-secondary);
  font-size: 13px;
  height: 40px;
  line-height: 20px;
  overflow: hidden;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
}
.tutor-foot {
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
.order-btn {
  position: absolute;
  right: 16px;
  bottom: 14px;
  border-radius: 20px;
}
.wait-btn {
  position: absolute;
  left: 16px;
  bottom: 15px;
  font-size: 12px;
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
</style>
