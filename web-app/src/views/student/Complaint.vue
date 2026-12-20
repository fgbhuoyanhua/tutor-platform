<template>
  <div>
    <el-tabs v-model="tab" type="border-card">
      <!-- 我的投诉 -->
      <el-tab-pane :label="`我的投诉（${mine.length}）`" name="mine">
        <div class="complaint-overview">
          <div
            v-for="s in overviewCards"
            :key="s.value"
            :class="['overview-card', mineFilter === s.value ? 'overview-card-on' : '']"
            @click="mineFilter = s.value"
          >
            <div class="overview-num">{{ s.count }}</div>
            <div class="overview-label">{{ s.label }}</div>
          </div>
        </div>
        <p class="overview-tip">提交后由管理员核实处理；投诉成立后会按平台规则扣减老师信用分。可按状态快速筛选自己的投诉。</p>
        <el-table :data="filteredMine" v-loading="mineLoading" stripe>
          <el-table-column prop="tutorName" label="被投诉老师" width="110" />
          <el-table-column prop="typeLabel" label="类型" width="110" />
          <el-table-column prop="content" label="投诉说明" show-overflow-tooltip />
          <el-table-column label="关联订单" width="190">
            <template #default="{ row }">
              <span class="muted">{{ row.orderNo || '—' }}</span>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="100">
            <template #default="{ row }">
              <el-tag size="small" :type="statusTag(row.status)">{{ row.statusLabel }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="证据" width="90">
            <template #default="{ row }">
              <el-button v-if="row.evidenceUrl" link type="primary" size="small" @click="previewEvidence(row.evidenceUrl)">
                查看
              </el-button>
              <span v-else class="muted">—</span>
            </template>
          </el-table-column>
          <el-table-column label="处理说明" width="220" show-overflow-tooltip>
            <template #default="{ row }">{{ row.handleNote || '—' }}</template>
          </el-table-column>
          <el-table-column label="提交时间" width="160">
            <template #default="{ row }">{{ formatDateTime(row.createTime) }}</template>
          </el-table-column>
        </el-table>
        <el-empty v-if="!mineLoading && filteredMine.length === 0" :description="mine.length === 0 ? '你还没有提交过投诉' : '当前筛选条件下没有投诉记录'" />
      </el-tab-pane>

      <!-- 提交投诉 -->
      <el-tab-pane label="提交投诉" name="submit">
        <el-form :model="form" label-width="100px" style="max-width: 620px">
          <el-form-item label="被投诉老师" required>
            <el-select v-model="form.tutorId" placeholder="选择老师" style="width: 260px">
              <el-option
                v-for="t in tutors"
                :key="t.userId"
                :label="`${t.tutorName}（${t.subjectName}）`"
                :value="t.userId"
              />
            </el-select>
          </el-form-item>
          <el-form-item label="投诉类型" required>
            <el-radio-group v-model="form.type">
              <el-radio v-for="(label, key) in COMPLAINT_TYPE_LABELS" :key="key" :value="Number(key)">
                {{ label }}
              </el-radio>
            </el-radio-group>
          </el-form-item>
          <el-form-item label="关联订单">
            <el-select v-model="form.orderId" placeholder="可不选" clearable style="width: 320px">
              <el-option
                v-for="o in myOrders"
                :key="o.id"
                :label="`${o.orderNo} · ${o.tutorName} · ${o.appointDate} ${o.timeSlot}`"
                :value="o.id"
              />
            </el-select>
          </el-form-item>
          <el-form-item label="投诉说明" required>
            <el-input
              v-model="form.content"
              type="textarea"
              :rows="4"
              :maxlength="500"
              show-word-limit
              placeholder="请描述发生了什么，便于管理员核实"
            />
          </el-form-item>
          <el-form-item label="证据材料">
            <div class="evidence-row">
              <el-upload :show-file-list="false" :http-request="doUpload" accept=".jpg,.jpeg,.png,.pdf">
                <el-button :loading="uploading">上传截图/凭证（jpg/png/pdf，≤5MB）</el-button>
              </el-upload>
              <span v-if="form.evidenceUrl" class="uploaded">
                已上传
                <el-button link type="primary" size="small" @click="previewEvidence(form.evidenceUrl)">预览</el-button>
                <el-button link type="danger" size="small" @click="form.evidenceUrl = null">移除</el-button>
              </span>
            </div>
          </el-form-item>
          <el-form-item>
            <el-button type="primary" :loading="submitting" @click="submit">提交投诉</el-button>
            <span class="hint">同一老师同一订单同时只能有一条待处理投诉</span>
          </el-form-item>
        </el-form>
      </el-tab-pane>
    </el-tabs>

    <el-dialog v-model="previewVisible" title="证据材料预览" width="720px" @closed="closePreview">
      <div v-loading="previewLoading" class="preview-box">
        <div v-if="previewError" class="preview-error">{{ previewError }}</div>
        <template v-else-if="previewUrl">
          <el-image v-if="previewKind === 'image'" :src="previewUrl" fit="contain" class="preview-img" />
          <iframe v-else-if="previewKind === 'pdf'" :src="previewUrl" class="preview-pdf" title="证据预览" />
          <div v-else class="preview-other">该文件暂不支持页内预览，<a :href="previewUrl" download>点击下载查看</a></div>
        </template>
      </div>
      <template #footer><el-button type="primary" @click="previewVisible = false">关闭</el-button></template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue';
import { ElMessage } from 'element-plus';
import {
  COMPLAINT_TYPE_LABELS,
  formatDateTime,
  myComplaints,
  pageTutors,
  submitComplaint,
  pageOrders,
  uploadComplaintEvidence,
  getBlob,
  type ComplaintVO,
  type OrderVO,
  type TutorVO,
} from '@tutor-platform/frontend-common';

const tab = ref('mine');
const mine = ref<ComplaintVO[]>([]);
const mineLoading = ref(false);
const mineFilter = ref(9);

const filteredMine = computed(() =>
  mineFilter.value === 9 ? mine.value : mine.value.filter((c) => c.status === mineFilter.value)
);
const overviewCards = computed(() => [
  { value: 9, label: '全部', count: mine.value.length },
  { value: 0, label: '待处理', count: mine.value.filter((c) => c.status === 0).length },
  { value: 1, label: '已成立', count: mine.value.filter((c) => c.status === 1).length },
  { value: 2, label: '已驳回', count: mine.value.filter((c) => c.status === 2).length },
]);
const tutors = ref<TutorVO[]>([]);
const myOrders = ref<OrderVO[]>([]);
const submitting = ref(false);
const uploading = ref(false);

const form = reactive({
  tutorId: undefined as number | undefined,
  type: 1,
  orderId: undefined as number | undefined,
  content: '',
  evidenceUrl: null as string | null,
});

function statusTag(status: number): 'warning' | 'success' | 'info' {
  if (status === 1) return 'success';
  if (status === 2) return 'info';
  return 'warning';
}

onMounted(async () => {
  await Promise.all([loadMine(), loadOptions()]);
});

async function loadMine() {
  mineLoading.value = true;
  try {
    mine.value = await myComplaints();
  } catch (e) {
    ElMessage.error((e as Error).message);
  } finally {
    mineLoading.value = false;
  }
}

async function loadOptions() {
  try {
    const res = await pageTutors({ page: 1, size: 50 });
    tutors.value = res.records;
    const orders = await pageOrders({ page: 1, size: 50 });
    myOrders.value = orders.records;
  } catch {
    /* 下拉数据失败不阻断提交 */
  }
}

async function submit() {
  if (!form.tutorId) {
    ElMessage.warning('请选择被投诉老师');
    return;
  }
  if (!form.content.trim()) {
    ElMessage.warning('请填写投诉说明');
    return;
  }
  submitting.value = true;
  try {
    await submitComplaint({
      tutorId: form.tutorId,
      type: form.type,
      content: form.content.trim(),
      orderId: form.orderId ?? null,
      evidenceUrl: form.evidenceUrl,
    });
    ElMessage.success('投诉已提交，管理员会尽快处理');
    form.content = '';
    form.orderId = undefined;
    form.evidenceUrl = null;
    await loadMine();
    tab.value = 'mine';
  } catch (e) {
    ElMessage.error((e as Error).message);
  } finally {
    submitting.value = false;
  }
}

async function doUpload(options: { file: File }) {
  uploading.value = true;
  try {
    form.evidenceUrl = await uploadComplaintEvidence(options.file);
    ElMessage.success('证据上传成功');
  } catch (e) {
    ElMessage.error((e as Error).message);
  } finally {
    uploading.value = false;
  }
}

const previewVisible = ref(false);
const previewLoading = ref(false);
const previewUrl = ref('');
const previewKind = ref<'image' | 'pdf' | 'other'>('other');
const previewError = ref('');

function closePreview() {
  if (previewUrl.value) {
    URL.revokeObjectURL(previewUrl.value);
    previewUrl.value = '';
  }
  previewError.value = '';
}

/** 证据是私有资源，必须带 token 取二进制后在页内弹窗预览 */
async function previewEvidence(url: string) {
  previewVisible.value = true;
  previewLoading.value = true;
  previewError.value = '';
  closePreview();
  try {
    const blob = await getBlob(url);
    const type = blob.type || '';
    if (type.includes('pdf') || /\.pdf($|\?)/i.test(url)) {
      previewKind.value = 'pdf';
      previewUrl.value = URL.createObjectURL(new Blob([blob], { type: 'application/pdf' }));
    } else if (type.startsWith('image/')) {
      previewKind.value = 'image';
      previewUrl.value = URL.createObjectURL(blob);
    } else {
      previewKind.value = 'other';
      previewUrl.value = URL.createObjectURL(blob);
    }
  } catch (e) {
    previewError.value = (e as Error).message || '证据加载失败';
  } finally {
    previewLoading.value = false;
  }
}
</script>

<style scoped>
.muted {
  color: #909399;
  font-size: 12px;
}
.hint {
  margin-left: 12px;
  color: #909399;
  font-size: 12px;
}
.evidence-row {
  display: flex;
  align-items: center;
  gap: 10px;
}
.uploaded {
  color: #67c23a;
  font-size: 13px;
  display: inline-flex;
  align-items: center;
  gap: 4px;
}
.preview-box { min-height: 220px; display: flex; align-items: center; justify-content: center; }
.preview-img { max-height: 65vh; width: 100%; }
.preview-pdf { width: 100%; height: 65vh; border: none; }
.preview-error { color: #f56c6c; font-size: 14px; }
.preview-other { color: #606266; font-size: 14px; }
.complaint-overview {
  display: flex;
  gap: 12px;
  flex-wrap: wrap;
  margin-bottom: 8px;
}
.overview-card {
  flex: 1;
  min-width: 110px;
  max-width: 190px;
  padding: 12px 14px;
  border: 1px solid #e4e7ed;
  border-radius: 8px;
  background: #f8fafc;
  cursor: pointer;
  transition: all 0.15s;
}
.overview-card:hover { border-color: #c6d9ff; }
.overview-card-on {
  border-color: #409eff;
  background: #ecf5ff;
  box-shadow: 0 0 0 1px rgba(64, 158, 255, 0.25) inset;
}
.overview-num { font-size: 22px; font-weight: 700; color: #303133; line-height: 1.2; }
.overview-label { margin-top: 4px; font-size: 13px; color: #606266; }
.overview-tip { margin: 6px 0 14px; font-size: 12px; color: #909399; }
</style>
