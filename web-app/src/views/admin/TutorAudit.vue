<template>
  <el-tabs v-model="tab" type="border-card">
    <el-tab-pane :label="`家教信息审核（${list.length}）`" name="tutor">
      <el-table :data="list" v-loading="loading" stripe>
        <el-table-column label="老师" width="130">
          <template #default="{ row }">
            <div class="tutor-cell">
              <el-avatar :size="30" :src="avatarUrl(row.avatar) || undefined">{{ (row.tutorName || '?')[0] }}</el-avatar>
              <span>{{ row.tutorName || '未实名' }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column prop="username" label="账号" width="110" />
        <el-table-column prop="phone" label="手机号（脱敏）" width="130" />
        <el-table-column prop="subjectName" label="科目" width="90" />
        <el-table-column prop="city" label="城市" width="90">
          <template #default="{ row }">{{ row.city || '—' }}</template>
        </el-table-column>
        <el-table-column prop="grade" label="辅导学段" width="100" />
        <el-table-column label="时薪" width="100">
          <template #default="{ row }">{{ formatPrice(row.price) }}</template>
        </el-table-column>
        <el-table-column prop="introduce" label="简介" show-overflow-tooltip />
        <el-table-column label="提交时间" width="145">
          <template #default="{ row }">{{ formatDateTime(row.createTime || '') }}</template>
        </el-table-column>
        <el-table-column label="操作" width="200" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openTutorDetail(row)">查看详情</el-button>
            <el-button link type="success" size="small" @click="audit(row, true)">通过</el-button>
            <el-button link type="danger" size="small" @click="audit(row, false)">驳回</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-empty v-if="!loading && list.length === 0" description="暂无待审核的家教信息" />
    </el-tab-pane>

    <el-tab-pane :label="`资格认证（${certList.length}）`" name="cert">
      <el-table :data="certList" v-loading="certLoading" stripe>
        <el-table-column prop="tutorName" label="老师" width="100" />
        <el-table-column prop="phone" label="手机号" width="130" />
        <el-table-column prop="school" label="院校" width="150" show-overflow-tooltip />
        <el-table-column prop="major" label="专业" width="150" show-overflow-tooltip />
        <el-table-column prop="gradeLevel" label="年级" width="80" />
        <el-table-column label="证明类型" width="170">
          <template #default="{ row }">{{ row.certTypeLabel || certTypeLabel(row.certType) }}</template>
        </el-table-column>
        <el-table-column prop="certNo" label="报告编号" width="150" show-overflow-tooltip />
        <el-table-column label="提交时间" width="150">
          <template #default="{ row }">{{ formatDateTime(row.createTime) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="230" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openCertDetail(row)">查看详情</el-button>
            <el-button link type="success" size="small" @click="auditCertRow(row, true)">通过</el-button>
            <el-button link type="danger" size="small" @click="auditCertRow(row, false)">驳回</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-empty v-if="!certLoading && certList.length === 0" description="暂无待审核的资格认证" />
    </el-tab-pane>

    <!-- 家教信息详情弹窗 -->
    <el-dialog v-model="tutorDetailVisible" title="家教信息审核详情" width="760px" @closed="clearTutorCertPreview">
      <div v-if="currentTutor" class="detail-body">
        <div class="detail-head">
          <el-avatar :size="56" :src="avatarUrl(currentTutor.avatar) || undefined">{{ (currentTutor.tutorName || '?')[0] }}</el-avatar>
          <div>
            <div class="detail-name">{{ currentTutor.tutorName || '未实名' }}</div>
            <div class="detail-sub">账号：{{ currentTutor.username || '—' }} · 手机号：{{ currentTutor.phone || '—' }}</div>
          </div>
        </div>
        <div class="cert-info-block">
          <div class="preview-title">老师资格认证信息</div>
          <el-descriptions :column="2" border size="small">
            <el-descriptions-item label="认证状态">{{ certStatusLabel(currentTutor.certStatus ?? 0) }}</el-descriptions-item>
            <el-descriptions-item label="证明类型">{{ certTypeLabel(currentTutor.certType) }}</el-descriptions-item>
            <el-descriptions-item label="证明编号" :span="2">{{ currentTutor.certNo || '—' }}</el-descriptions-item>
            <el-descriptions-item label="认证说明" :span="2">{{ currentTutor.certNote || '—' }}</el-descriptions-item>
            <el-descriptions-item label="材料提交时间" :span="2">
              {{ currentTutor.certCreateTime ? formatDateTime(currentTutor.certCreateTime) : '—' }}
            </el-descriptions-item>
          </el-descriptions>
          <div class="preview-block">
            <div class="preview-title">资格认证凭证图片</div>
            <div v-if="tutorCertLoading" class="muted">材料加载中...</div>
            <div v-else-if="!currentTutor.certUrl" class="muted">该老师暂未上传认证凭证材料</div>
            <div v-else-if="tutorCertError" class="preview-error">{{ tutorCertError }}</div>
            <template v-else-if="tutorCertPreviewUrl">
              <el-image
                v-if="tutorCertKind === 'image'"
                :src="tutorCertPreviewUrl"
                :preview-src-list="[tutorCertPreviewUrl]"
                fit="contain"
                class="preview-image tutor-cert-image"
              />
              <iframe v-else-if="tutorCertKind === 'pdf'" :src="tutorCertPreviewUrl" class="preview-pdf tutor-cert-pdf"></iframe>
              <div v-else class="muted">该文件类型暂不支持页内预览</div>
            </template>
          </div>
        </div>
        <div class="preview-title sub-title">家教信息</div>
        <el-descriptions :column="2" border>
          <el-descriptions-item label="科目">{{ currentTutor.subjectName || '—' }}</el-descriptions-item>
          <el-descriptions-item label="所在城市">{{ currentTutor.city || '—' }}</el-descriptions-item>
          <el-descriptions-item label="辅导学段">{{ currentTutor.grade || '—' }}</el-descriptions-item>
          <el-descriptions-item label="时薪">{{ formatPrice(currentTutor.price) }}/小时</el-descriptions-item>
          <el-descriptions-item label="院校">{{ currentTutor.school || '—' }}</el-descriptions-item>
          <el-descriptions-item label="专业">{{ currentTutor.major || '—' }}</el-descriptions-item>
          <el-descriptions-item label="资格认证状态">{{ certStatusLabel(currentTutor.certStatus ?? 0) }}</el-descriptions-item>
          <el-descriptions-item label="信用分">{{ currentTutor.creditScore ?? 100 }}</el-descriptions-item>
          <el-descriptions-item label="提交时间" :span="2">{{ formatDateTime(currentTutor.createTime || '') }}</el-descriptions-item>
          <el-descriptions-item label="完整简介" :span="2">
            <div class="introduce-full">{{ currentTutor.introduce || '暂无简介' }}</div>
          </el-descriptions-item>
        </el-descriptions>
      </div>
      <template #footer>
        <el-button @click="tutorDetailVisible = false">关闭</el-button>
        <el-button type="danger" @click="audit(currentTutor!, false, true)">驳回</el-button>
        <el-button type="success" @click="audit(currentTutor!, true, true)">通过</el-button>
      </template>
    </el-dialog>

    <!-- 认证详情弹窗 -->
    <el-dialog v-model="certDetailVisible" title="资格认证审核详情" width="700px" @closed="clearPreview">
      <div v-if="currentCert" class="detail-body">
        <el-descriptions :column="2" border>
          <el-descriptions-item label="老师">{{ currentCert.tutorName || '未实名' }}</el-descriptions-item>
          <el-descriptions-item label="手机号">{{ currentCert.phone || '—' }}</el-descriptions-item>
          <el-descriptions-item label="院校">{{ currentCert.school || '—' }}</el-descriptions-item>
          <el-descriptions-item label="专业">{{ currentCert.major || '—' }}</el-descriptions-item>
          <el-descriptions-item label="年级">{{ currentCert.gradeLevel || '—' }}</el-descriptions-item>
          <el-descriptions-item label="证明类型">{{ currentCert.certTypeLabel || certTypeLabel(currentCert.certType) }}</el-descriptions-item>
          <el-descriptions-item label="报告编号" :span="2">{{ currentCert.certNo || '—' }}</el-descriptions-item>
          <el-descriptions-item label="备注" :span="2">{{ currentCert.note || '—' }}</el-descriptions-item>
          <el-descriptions-item label="提交时间" :span="2">{{ formatDateTime(currentCert.createTime) }}</el-descriptions-item>
        </el-descriptions>

        <div class="preview-block">
          <div class="preview-title">证明材料</div>
          <div v-if="previewLoading" class="muted">材料加载中...</div>
          <div v-else-if="!currentCert.certUrl" class="muted">老师未上传证明材料</div>
          <div v-else-if="previewError" class="preview-error">{{ previewError }}</div>
          <template v-else-if="previewUrl">
            <el-image
              v-if="previewKind === 'image'"
              :src="previewUrl"
              :preview-src-list="[previewUrl]"
              fit="contain"
              class="preview-image"
            />
            <iframe v-else-if="previewKind === 'pdf'" :src="previewUrl" class="preview-pdf"></iframe>
            <div v-else class="muted">该文件类型暂不支持页内预览，请通知老师上传图片或 PDF。</div>
          </template>
        </div>
      </div>
      <template #footer>
        <el-button @click="certDetailVisible = false">关闭</el-button>
        <el-button type="danger" @click="auditCertRow(currentCert!, false, true)">驳回</el-button>
        <el-button type="success" @click="auditCertRow(currentCert!, true, true)">通过</el-button>
      </template>
    </el-dialog>
  </el-tabs>
</template>

<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from 'vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import {
  pendingTutors,
  auditTutor,
  formatPrice,
  formatDateTime,
  pendingCerts,
  auditCert,
  getBlob,
  avatarUrl,
  certTypeLabel,
  certStatusLabel,
  type AdminTutorAuditVO,
  type TutorCertVO,
} from '@tutor-platform/frontend-common';

const tab = ref('tutor');
const loading = ref(false);
const list = ref<AdminTutorAuditVO[]>([]);
const certLoading = ref(false);
const certList = ref<TutorCertVO[]>([]);

const tutorDetailVisible = ref(false);
const currentTutor = ref<AdminTutorAuditVO | null>(null);
const certDetailVisible = ref(false);
const currentCert = ref<TutorCertVO | null>(null);
const previewLoading = ref(false);
const previewError = ref('');
const previewUrl = ref('');
const previewKind = ref<'image' | 'pdf' | 'other'>('other');
const tutorCertLoading = ref(false);
const tutorCertError = ref('');
const tutorCertPreviewUrl = ref('');
const tutorCertKind = ref<'image' | 'pdf' | 'other'>('other');

onMounted(() => {
  load();
  loadCerts();
});

onBeforeUnmount(() => {
  clearPreview();
  clearTutorCertPreview();
});

async function load() {
  loading.value = true;
  try {
    list.value = await pendingTutors();
  } catch (e) {
    ElMessage.error((e as Error).message);
  } finally {
    loading.value = false;
  }
}

async function loadCerts() {
  certLoading.value = true;
  try {
    certList.value = await pendingCerts();
  } catch (e) {
    ElMessage.error((e as Error).message);
  } finally {
    certLoading.value = false;
  }
}

async function openTutorDetail(row: AdminTutorAuditVO) {
  currentTutor.value = row;
  tutorDetailVisible.value = true;
  clearTutorCertPreview();
  if (!row.certUrl) return;
  tutorCertLoading.value = true;
  try {
    const blob = await getBlob(row.certUrl);
    const type = blob.type || '';
    if (type.includes('pdf') || /\.pdf($|\?)/i.test(row.certUrl)) {
      tutorCertKind.value = 'pdf';
      tutorCertPreviewUrl.value = URL.createObjectURL(new Blob([blob], { type: 'application/pdf' }));
    } else if (type.startsWith('image/')) {
      tutorCertKind.value = 'image';
      tutorCertPreviewUrl.value = URL.createObjectURL(blob);
    } else {
      tutorCertKind.value = 'other';
    }
  } catch (e) {
    tutorCertError.value = (e as Error).message || '认证材料加载失败';
  } finally {
    tutorCertLoading.value = false;
  }
}

function clearTutorCertPreview() {
  if (tutorCertPreviewUrl.value) {
    URL.revokeObjectURL(tutorCertPreviewUrl.value);
    tutorCertPreviewUrl.value = '';
  }
  tutorCertError.value = '';
  tutorCertKind.value = 'other';
}

/** 驳回理由校验：必填且不超过 100 字（认证 review_note 列为 varchar(255)，通知文案也有长度上限） */
function rejectReasonValidator(v: string): boolean | string {
  const text = (v || '').trim();
  if (text.length === 0) return '驳回理由不能为空';
  if (text.length > 100) return '驳回理由不超过 100 字';
  return true;
}

async function audit(row: AdminTutorAuditVO, pass: boolean, fromDialog = false) {
  try {
    let reason: string | undefined;
    if (pass) {
      await ElMessageBox.confirm('确认通过该家教信息并上架？', '通过审核', { type: 'warning' });
    } else {
      const res = await ElMessageBox.prompt('请填写驳回理由（必填），老师会看到这条说明', '驳回家教信息', {
        inputPlaceholder: '如：简介/价格信息不完整，请修改后重新提交',
        confirmButtonText: '确认驳回',
        inputValidator: rejectReasonValidator,
      });
      reason = res.value.trim();
    }
    await auditTutor(row.id, pass, reason);
    ElMessage.success('操作成功');
    if (fromDialog) tutorDetailVisible.value = false;
    await load();
  } catch (e) {
    if (e === 'cancel' || (e as Error)?.name === 'CanceledError') return;
    ElMessage.error((e as Error).message);
  }
}

/** 查看认证详情：材料在弹窗内预览，不再新开窗口 */
async function openCertDetail(row: TutorCertVO) {
  currentCert.value = row;
  certDetailVisible.value = true;
  clearPreview();
  if (!row.certUrl) return;
  previewLoading.value = true;
  try {
    const blob = await getBlob(row.certUrl);
    const type = blob.type || '';
    if (type.includes('pdf') || /\.pdf($|\?)/i.test(row.certUrl)) {
      previewKind.value = 'pdf';
      previewUrl.value = URL.createObjectURL(new Blob([blob], { type: 'application/pdf' }));
    } else if (type.startsWith('image/')) {
      previewKind.value = 'image';
      previewUrl.value = URL.createObjectURL(blob);
    } else {
      previewKind.value = 'other';
    }
  } catch (e) {
    previewError.value = (e as Error).message || '材料加载失败';
  } finally {
    previewLoading.value = false;
  }
}

function clearPreview() {
  if (previewUrl.value) {
    URL.revokeObjectURL(previewUrl.value);
    previewUrl.value = '';
  }
  previewError.value = '';
  previewKind.value = 'other';
}

async function auditCertRow(row: TutorCertVO, pass: boolean, fromDialog = false) {
  try {
    if (pass) {
      await ElMessageBox.confirm(
        `确认该老师（${row.tutorName || '未实名'}）的资格认证通过？通过后主页展示已认证标识与院校信息。`,
        '认证通过',
        { type: 'warning' }
      );
      await auditCert(row.id, true);
    } else {
      const { value } = await ElMessageBox.prompt('请填写驳回理由，老师会看到这条说明', '认证驳回', {
        inputPlaceholder: '如：学生证信息不清晰，请重新拍照上传',
        inputValidator: rejectReasonValidator,
      });
      await auditCert(row.id, false, value);
    }
    ElMessage.success('操作成功');
    if (fromDialog) certDetailVisible.value = false;
    await loadCerts();
  } catch (e) {
    if (e === 'cancel' || (e as Error)?.name === 'CanceledError') return;
    ElMessage.error((e as Error).message);
  }
}
</script>

<style scoped>
.muted { color: #909399; font-size: 12px; }
.tutor-cell { display: flex; align-items: center; gap: 8px; }
.detail-head { display: flex; align-items: center; gap: 14px; margin-bottom: 14px; }
.detail-name { font-size: 18px; font-weight: 700; }
.detail-sub { color: #64748b; font-size: 13px; margin-top: 4px; }
.introduce-full { white-space: pre-wrap; line-height: 1.7; }
.cert-info-block { margin: 0 0 14px; padding: 12px; background: #f8fafc; border: 1px solid #e2e8f0; border-radius: 8px; }
.sub-title { margin: 14px 0 8px; }
.preview-block { margin-top: 10px; }
.tutor-cert-image { max-height: 300px; }
.tutor-cert-pdf { height: 320px; }
.preview-title { font-weight: 600; margin-bottom: 8px; color: #1f2d3d; }
.preview-image { width: 100%; max-height: 420px; background: #f8fafc; border-radius: 8px; }
.preview-pdf { width: 100%; height: 440px; border: 1px solid #e2e8f0; border-radius: 8px; }
.preview-error { color: #f56c6c; font-size: 13px; }
</style>