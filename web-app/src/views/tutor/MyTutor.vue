<template>
  <div>
    <el-card style="margin-bottom: 16px">
      <div class="head">
        <h3>资格认证</h3>
        <el-tag :type="certTag(cert.certStatus)" size="small">{{ certStatusLabel(cert.certStatus) }}</el-tag>
      </div>

      <!-- 已认证：展示完整材料，可重新认证更新材料 -->
      <div v-if="cert.certStatus === 2 && !showCertForm">
        <p>院校：{{ cert.school }}　专业：{{ cert.major }}　年级：{{ cert.gradeLevel }}</p>
        <p>证明类型：{{ certTypeLabel(cert.certType) }}<span v-if="cert.certNo">　编号：{{ cert.certNo }}</span></p>
        <p v-if="cert.note">补充说明：{{ cert.note }}</p>
        <div v-if="cert.certUrl" class="cert-inline-block">
          <div class="cert-inline-head">
            <span class="cert-inline-title">证明材料</span>
            <el-button link type="primary" size="small" class="cert-link" @click="openCertPreview(cert.certUrl)">放大查看</el-button>
          </div>
          <div v-if="certInlineLoading" class="hint">材料加载中...</div>
          <div v-else-if="certInlineError" class="preview-error">{{ certInlineError }}</div>
          <div v-else-if="certInlinePdf" class="hint">PDF 材料请点击“放大查看”预览</div>
          <el-image v-else-if="certInlineUrl" :src="certInlineUrl" fit="contain" class="cert-inline-img" title="点击放大查看" @click="openCertPreview(cert.certUrl)" />
        </div>
        <p v-if="cert.createTime" class="hint">提交时间：{{ formatDateTime(cert.createTime) }}</p>
        <p v-if="cert.reviewTime" class="hint">认证通过时间：{{ formatDateTime(cert.reviewTime) }}</p>
        <el-button size="small" style="margin-top: 8px" @click="startRecert">更新认证材料（重新认证）</el-button>
      </div>

      <!-- 待审：提示 + 可查看已提交材料 -->
      <div v-else-if="cert.certStatus === 1">
        <el-alert
          type="warning"
          :closable="false"
          title="认证材料已提交，等待管理员审核，审核结果会通过站内消息通知你"
        />
        <div style="margin-top: 12px">
          <p>院校：{{ cert.school }}　专业：{{ cert.major }}　年级：{{ cert.gradeLevel }}</p>
          <p>证明类型：{{ certTypeLabel(cert.certType) }}<span v-if="cert.certNo">　编号：{{ cert.certNo }}</span></p>
          <p v-if="cert.note">补充说明：{{ cert.note }}</p>
          <div v-if="cert.certUrl" class="cert-inline-block">
            <div class="cert-inline-head">
              <span class="cert-inline-title">已提交的证明材料</span>
              <el-button link type="primary" size="small" class="cert-link" @click="openCertPreview(cert.certUrl)">放大查看</el-button>
            </div>
            <div v-if="certInlineLoading" class="hint">材料加载中...</div>
            <div v-else-if="certInlineError" class="preview-error">{{ certInlineError }}</div>
            <div v-else-if="certInlinePdf" class="hint">PDF 材料请点击“放大查看”预览</div>
            <el-image v-else-if="certInlineUrl" :src="certInlineUrl" fit="contain" class="cert-inline-img" title="点击放大查看" @click="openCertPreview(cert.certUrl)" />
          </div>
          <p v-if="cert.createTime" class="hint">提交时间：{{ formatDateTime(cert.createTime) }}</p>
        </div>
      </div>

      <!-- 未提交、已驳回或点击更新认证：表单 -->
      <div v-else>
        <el-alert
          v-if="cert.certStatus === 3"
          type="error"
          :closable="false"
          :title="'上次认证未通过：' + (cert.reviewNote || '材料不清晰') + '，请核对后重新提交'"
          style="margin-bottom: 12px"
        />
        <div v-if="cert.certStatus === 2" class="recert-tip">
          <span>正在更新认证材料，重新提交后需管理员重新审核。</span>
          <el-button link type="info" size="small" @click="showCertForm = false">取消更新</el-button>
        </div>
        <el-form :model="certForm" label-width="100px" style="max-width: 560px">
          <el-form-item label="就读院校" required>
            <el-input v-model="certForm.school" placeholder="如：苏州大学" maxlength="100" />
          </el-form-item>
          <el-form-item label="专业" required>
            <el-input v-model="certForm.major" placeholder="如：计算机科学与技术" maxlength="100" />
          </el-form-item>
          <el-form-item label="年级" required>
            <el-select v-model="certForm.gradeLevel" placeholder="选择年级" style="width: 100%">
              <el-option v-for="g in grades" :key="g" :label="g" :value="g" />
            </el-select>
          </el-form-item>
          <el-form-item label="证明类型" required>
            <el-select v-model="certForm.certType" style="width: 100%">
              <el-option v-for="t in certTypes" :key="t.value" :label="t.label" :value="t.value" />
            </el-select>
          </el-form-item>
          <el-form-item v-if="certForm.certType === 2" label="报告编号" required>
            <el-input v-model="certForm.certNo" placeholder="学信网在线验证报告编号" maxlength="64" />
          </el-form-item>
          <el-form-item label="证明材料">
            <el-upload :show-file-list="false" :http-request="doUpload" accept=".jpg,.jpeg,.png,.pdf">
              <el-button :loading="uploading">选择文件（jpg/png/pdf，不超过5MB）</el-button>
            </el-upload>
            <span v-if="certForm.certUrl" class="uploaded">已上传，可提交</span>
            <el-button v-if="certForm.certUrl" link type="primary" size="small" class="cert-link" style="margin-left: 8px" @click="openCertPreview(certForm.certUrl)">查看已上传材料</el-button>
          </el-form-item>
          <el-form-item label="补充说明">
            <el-input v-model="certForm.note" type="textarea" :rows="2" maxlength="500" show-word-limit />
          </el-form-item>
          <el-form-item>
            <el-button type="primary" :loading="certSaving" @click="submitCertForm">提交认证</el-button>
          </el-form-item>
        </el-form>
      </div>
    </el-card>

    <el-card>
      <div class="head">
        <h3>我的家教信息</h3>
        <el-button type="primary" @click="openEdit(null)">发布家教信息</el-button>
      </div>

      <el-table :data="list" v-loading="loading" stripe>
        <el-table-column prop="subjectName" label="科目" width="100" />
        <el-table-column prop="grade" label="辅导学段" width="120" />
        <el-table-column prop="city" label="所在城市" width="100">
          <template #default="{ row }">{{ row.city || '—' }}</template>
        </el-table-column>
        <el-table-column label="价格" width="110">
          <template #default="{ row }">{{ formatPrice(row.price) }}/小时</template>
        </el-table-column>
        <el-table-column prop="introduce" label="简介" show-overflow-tooltip />
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="statusTag(row.status)" size="small">{{ tutorStatusLabel(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="210" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openEdit(row)">编辑</el-button>
            <el-button
              v-if="row.status === 1"
              link
              type="danger"
              size="small"
              @click="toggleOnline(row)"
            >
              下架
            </el-button>
            <el-button
              v-else-if="row.status === 2"
              link
              type="success"
              size="small"
              @click="toggleOnline(row)"
            >
              重新上架
            </el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-empty v-if="!loading && list.length === 0" description="还没有发布家教信息，点击右上角发布" />
    </el-card>

    <!-- 证明材料页内预览（携带 token 拉 Blob，避免裸链接 401） -->
    <el-dialog v-model="certPreviewVisible" title="证明材料预览" width="720px" @closed="closeCertPreview">
      <div v-loading="certPreviewLoading" class="cert-preview-box">
        <div v-if="certPreviewError" class="preview-error">{{ certPreviewError }}</div>
        <template v-else-if="certPreviewUrl">
          <el-image v-if="certPreviewKind === 'image'" :src="certPreviewUrl" fit="contain" class="preview-img" />
          <iframe v-else-if="certPreviewKind === 'pdf'" :src="certPreviewUrl" class="preview-pdf" title="证明材料预览" />
          <div v-else class="preview-other">
            该文件暂不支持页内预览，<a :href="certPreviewUrl" :download="certPreviewName || '证明材料'">点击下载查看</a>
          </div>
        </template>
      </div>
      <template #footer><el-button type="primary" @click="certPreviewVisible = false">关闭</el-button></template>
    </el-dialog>

    <el-dialog v-model="dialogVisible" :title="editing ? '编辑家教信息' : '发布家教信息'" width="480px">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="90px">
        <el-form-item label="科目" prop="subjectId">
          <el-select v-model="form.subjectId" placeholder="选择科目" style="width: 100%">
            <el-option v-for="s in subjects" :key="s.id" :label="s.name" :value="s.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="辅导学段" prop="grade">
          <el-input v-model="form.grade" placeholder="如：初中/高中、小学" />
        </el-form-item>
        <el-form-item label="所在城市" prop="city">
          <el-input v-model="form.city" maxlength="50" placeholder="选填，如：苏州" />
        </el-form-item>
        <el-form-item label="时薪(元)" prop="price">
          <el-input-number v-model="form.price" :min="1" :max="2000" :precision="2" style="width: 100%" />
        </el-form-item>
        <el-form-item label="简介" prop="introduce">
          <el-input v-model="form.introduce" type="textarea" :rows="4" maxlength="300" show-word-limit placeholder="介绍教学经验、擅长科目、可授课时间等" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submit">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { onBeforeUnmount, onMounted, reactive, ref } from 'vue';
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus';
import {
  getMyTutor,
  publishTutor,
  updateTutor,
  offlineTutor,
  onlineTutor,
  listSubjects,
  tutorStatusLabel,
  formatPrice,
  formatDateTime,
  getMyCert,
  submitCert,
  uploadCertFile,
  certStatusLabel,
  getBlob,
  type TutorVO,
  type TutorCertVO,
  type SubjectEntity,
} from '@tutor-platform/frontend-common';

const loading = ref(false);
const list = ref<TutorVO[]>([]);
const subjects = ref<SubjectEntity[]>([]);
const dialogVisible = ref(false);
const saving = ref(false);
const editing = ref<TutorVO | null>(null);
const formRef = ref<FormInstance>();

// ---------- 资格认证 ----------
const grades = ['大一', '大二', '大三', '大四', '研一', '研二', '研三'];
const certTypes = [
  { value: 1, label: '学生证' },
  { value: 2, label: '学信网在线验证报告' },
  { value: 3, label: '校园卡' },
  { value: 4, label: '校园邮箱' },
  { value: 5, label: '其他' },
];
const cert = ref<TutorCertVO>({
  id: 0, tutorId: 0, tutorName: null, school: null, major: null, gradeLevel: null,
  certType: null, certNo: null, certUrl: null, note: null, status: 0,
  reviewNote: null, reviewTime: null, createTime: '', certStatus: 0,
});
const certForm = reactive({
  school: '',
  major: '',
  gradeLevel: '',
  certType: 1,
  certNo: '',
  certUrl: '',
  note: '',
});
const uploading = ref(false);
const certSaving = ref(false);
const showCertForm = ref(false);
const certPreviewVisible = ref(false);
const certPreviewLoading = ref(false);
const certPreviewUrl = ref('');
const certPreviewKind = ref<'image' | 'pdf' | 'other'>('other');
const certPreviewError = ref('');
const certPreviewName = ref('');
const certInlineUrl = ref('');
const certInlineLoading = ref(false);
const certInlineError = ref('');
const certInlinePdf = ref(false);

function clearCertInline() {
  if (certInlineUrl.value) {
    URL.revokeObjectURL(certInlineUrl.value);
    certInlineUrl.value = '';
  }
  certInlineError.value = '';
  certInlineLoading.value = false;
  certInlinePdf.value = false;
}

async function loadCertInline(url?: string | null) {
  clearCertInline();
  if (!url) return;
  if (/\.pdf($|\?)/i.test(url)) {
    certInlinePdf.value = true;
    return;
  }
  certInlineLoading.value = true;
  try {
    const blob = await getBlob(url);
    certInlineUrl.value = URL.createObjectURL(blob);
  } catch (e) {
    certInlineError.value = (e as Error).message || '证明材料加载失败';
  } finally {
    certInlineLoading.value = false;
  }
}

onBeforeUnmount(() => {
  closeCertPreview();
  clearCertInline();
});

function closeCertPreview() {
  if (certPreviewUrl.value) {
    URL.revokeObjectURL(certPreviewUrl.value);
    certPreviewUrl.value = '';
  }
  certPreviewError.value = '';
}

async function openCertPreview(url: string) {
  certPreviewVisible.value = true;
  certPreviewLoading.value = true;
  certPreviewError.value = '';
  closeCertPreview();
  try {
    const blob = await getBlob(url);
    const type = blob.type || '';
    if (type.includes('pdf') || /\.pdf($|\?)/i.test(url)) {
      certPreviewKind.value = 'pdf';
      certPreviewUrl.value = URL.createObjectURL(new Blob([blob], { type: 'application/pdf' }));
    } else if (type.startsWith('image/')) {
      certPreviewKind.value = 'image';
      certPreviewUrl.value = URL.createObjectURL(blob);
    } else {
      certPreviewKind.value = 'other';
      certPreviewUrl.value = URL.createObjectURL(blob);
    }
    certPreviewName.value = url.split('/').pop()?.split('?')[0] || '证明材料';
  } catch (e) {
    certPreviewError.value = (e as Error).message || '证明材料加载失败';
  } finally {
    certPreviewLoading.value = false;
  }
}

function certTypeLabel(type?: number | null): string {
  return certTypes.find((t) => t.value === type)?.label || '未填写';
}

function startRecert() {
  certForm.school = cert.value.school || '';
  certForm.major = cert.value.major || '';
  certForm.gradeLevel = cert.value.gradeLevel || '';
  certForm.certType = cert.value.certType || 1;
  certForm.certNo = cert.value.certNo || '';
  certForm.certUrl = cert.value.certUrl || '';
  certForm.note = cert.value.note || '';
  showCertForm.value = true;
}

function certTag(status?: number): 'success' | 'warning' | 'danger' | 'info' {
  if (status === 2) return 'success';
  if (status === 1) return 'warning';
  if (status === 3) return 'danger';
  return 'info';
}

async function loadCert() {
  try {
    const res = await getMyCert();
    cert.value = res;
    await loadCertInline(res.certUrl);
    if (res.certStatus !== 1 && (res.certStatus === 3 || res.certStatus === 2)) {
      certForm.school = res.school || '';
      certForm.major = res.major || '';
      certForm.gradeLevel = res.gradeLevel || '';
      certForm.certType = res.certType || 1;
      certForm.certNo = res.certNo || '';
      certForm.certUrl = res.certUrl || '';
      certForm.note = res.note || '';
    }
  } catch (e) {
    ElMessage.error((e as Error).message);
  }
}

async function doUpload(options: { file: File }) {
  uploading.value = true;
  try {
    certForm.certUrl = await uploadCertFile(options.file);
    ElMessage.success('上传成功');
  } catch (e) {
    ElMessage.error((e as Error).message);
  } finally {
    uploading.value = false;
  }
}

async function submitCertForm() {
  if (!certForm.school.trim() || !certForm.major.trim() || !certForm.gradeLevel) {
    ElMessage.warning('请填写院校、专业和年级');
    return;
  }
  if (certForm.certType === 2 && !certForm.certNo.trim()) {
    ElMessage.warning('学信网报告需填写报告编号');
    return;
  }
  certSaving.value = true;
  try {
    await submitCert({
      school: certForm.school.trim(),
      major: certForm.major.trim(),
      gradeLevel: certForm.gradeLevel,
      certType: certForm.certType,
      certNo: certForm.certNo.trim() || undefined,
      certUrl: certForm.certUrl || undefined,
      note: certForm.note.trim() || undefined,
    });
    ElMessage.success('已提交，等待管理员审核');
    showCertForm.value = false;
    await loadCert();
  } catch (e) {
    ElMessage.error((e as Error).message);
  } finally {
    certSaving.value = false;
  }
}

const form = reactive({
  subjectId: undefined as number | undefined,
  grade: '',
  city: '',
  price: 100,
  introduce: '',
});

const rules: FormRules = {
  subjectId: [{ required: true, message: '请选择科目', trigger: 'change' }],
  grade: [{ required: true, message: '请填写辅导学段', trigger: 'blur' }],
  introduce: [{ required: true, message: '请填写简介', trigger: 'blur' }],
};

function statusTag(status: number): 'success' | 'warning' | 'info' | 'danger' {
  if (status === 1) return 'success';
  if (status === 0) return 'warning';
  if (status === 2) return 'info';
  return 'danger';
}

onMounted(async () => {
  try {
    subjects.value = await listSubjects();
  } catch {
    /* 忽略 */
  }
  await load();
  await loadCert();
});

async function load() {
  loading.value = true;
  try {
    const mine = await getMyTutor();
    list.value = mine ? [mine] : [];
  } catch (e) {
    ElMessage.error((e as Error).message);
  } finally {
    loading.value = false;
  }
}

async function toggleOnline(row: TutorVO) {
  const isOffline = row.status === 1;
  try {
    await ElMessageBox.confirm(
      isOffline
        ? (row.ongoingCount && row.ongoingCount > 0
          ? `该老师还有 ${row.ongoingCount} 个进行中订单，下架后这些已预约订单将继续履约，学生端将不再展示新的家教信息，确认下架？`
          : '下架后学生端将看不到你的家教信息，确认下架？')
        : '重新上架后学生端会恢复展示，确认上架？',
      isOffline ? '下架家教信息' : '重新上架',
      { type: 'warning', confirmButtonText: isOffline ? '确认下架' : '确认上架' }
    );
    if (isOffline) {
      await offlineTutor(row.id);
      ElMessage.success('已下架，学生端不再展示');
    } else {
      await onlineTutor(row.id);
      ElMessage.success('已重新上架');
    }
    await load();
  } catch (e) {
    if (e === 'cancel' || e === 'close' || (e as Error)?.name === 'CanceledError') return;
    ElMessage.error((e as Error).message);
  }
}

function openEdit(row: TutorVO | null) {
  editing.value = row;
  if (row) {
    form.subjectId = row.subjectId;
    form.grade = row.grade || '';
    form.city = row.city || '';
    form.price = row.price;
    form.introduce = row.introduce || '';
  } else {
    form.subjectId = undefined;
    form.grade = '';
    form.city = '';
    form.price = 100;
    form.introduce = '';
  }
  dialogVisible.value = true;
}

async function submit() {
  const valid = await formRef.value?.validate().catch(() => false);
  if (!valid || form.subjectId === undefined) return;
  saving.value = true;
  try {
    if (editing.value) {
      await updateTutor(editing.value.id, { ...form, subjectId: form.subjectId });
      ElMessage.success('已保存，重新进入待审核');
    } else {
      await publishTutor({ ...form, subjectId: form.subjectId });
      ElMessage.success('发布成功，等待管理员审核');
    }
    dialogVisible.value = false;
    await load();
  } catch (e) {
    ElMessage.error((e as Error).message);
  } finally {
    saving.value = false;
  }
}
</script>

<style scoped>
.head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 16px;
}
.head h3 {
  margin: 0;
}
.hint {
  color: #909399;
  font-size: 13px;
}
.uploaded {
  margin-left: 12px;
  color: #67c23a;
  font-size: 13px;
}
.cert-link { color: #409eff; text-decoration: underline; }
.cert-inline-block { margin: 12px 0; }
.cert-inline-head { display: flex; align-items: center; gap: 10px; margin-bottom: 8px; }
.cert-inline-title { font-weight: 600; color: #303133; }
.cert-inline-img { width: 100%; max-width: 420px; max-height: 260px; border: 1px solid #e2e8f0; border-radius: 8px; background: #f8fafc; cursor: zoom-in; display: block; }
.recert-tip {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 10px;
  padding: 8px 12px;
  background: #fdf6ec;
  border-radius: 6px;
  color: #b88230;
  font-size: 13px;
}
.cert-link { padding: 0; }
.cert-preview-box { min-height: 220px; display: flex; align-items: center; justify-content: center; }
.preview-img { max-height: 65vh; width: 100%; }
.preview-pdf { width: 100%; height: 65vh; border: none; }
.preview-error { color: #f56c6c; font-size: 14px; }
.preview-other { color: #606266; font-size: 14px; }
</style>
