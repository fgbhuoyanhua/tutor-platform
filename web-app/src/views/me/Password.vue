<template>
  <div class="pwd-page">
    <el-card class="pwd-card" shadow="never">
      <template #header>
        <div class="card-head">
          <span class="card-title">修改密码</span>
          <span class="card-hint">修改成功后需要重新登录</span>
        </div>
      </template>

      <el-form
        ref="formRef"
        :model="form"
        :rules="rules"
        label-width="96px"
        @keyup.enter="onSubmit"
      >
        <el-form-item label="原密码" prop="oldPassword">
          <el-input
            v-model="form.oldPassword"
            type="password"
            show-password
            placeholder="请输入当前密码"
            autocomplete="current-password"
          />
        </el-form-item>
        <el-form-item label="新密码" prop="newPassword">
          <el-input
            v-model="form.newPassword"
            type="password"
            show-password
            placeholder="6-20 位"
            autocomplete="new-password"
          />
        </el-form-item>
        <el-form-item label="确认密码" prop="confirmPassword">
          <el-input
            v-model="form.confirmPassword"
            type="password"
            show-password
            placeholder="再次输入新密码"
            autocomplete="new-password"
          />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="saving" @click="onSubmit">确认修改</el-button>
          <el-button @click="onBack">返回</el-button>
        </el-form-item>
      </el-form>

      <el-alert type="info" :closable="false" show-icon class="tip">
        新密码需为 6-20 位，且不能与原密码相同。为保障账号安全，修改后当前登录状态会失效，请用新密码重新登录。
      </el-alert>
    </el-card>

    <el-card class="pwd-card" shadow="never">
      <template #header>
        <div class="card-head">
          <span class="card-title">密保设置</span>
          <span class="card-hint">忘记密码时通过密保问题找回</span>
        </div>
      </template>

      <el-alert
        v-if="currentQuestion"
        type="success"
        :closable="false"
        show-icon
        class="tip security-tip"
      >
        当前密保问题：{{ currentQuestion }}。如需更换，请在下方填写新的密保问题与答案。
      </el-alert>
      <el-alert
        v-else
        type="warning"
        :closable="false"
        show-icon
        class="tip security-tip"
      >
        尚未设置密保问题。设置后可在忘记密码时通过密保自助重置；若密保也忘记，则需联系管理员重置密码。
      </el-alert>

      <el-form
        ref="secFormRef"
        :model="secForm"
        :rules="secRules"
        label-width="96px"
        @keyup.enter="onSaveSecurity"
      >
        <el-form-item label="密保问题" prop="securityQuestion">
          <el-input
            v-model="secForm.securityQuestion"
            :placeholder="currentQuestion || '如：我的小学校名是什么？'"
            maxlength="50"
            show-word-limit
          />
        </el-form-item>
        <el-form-item label="密保答案" prop="securityAnswer">
          <el-input
            v-model="secForm.securityAnswer"
            placeholder="2-30 位，忘记密码时用于验证（不区分英文大小写）"
            maxlength="30"
            show-word-limit
          />
        </el-form-item>
        <el-form-item label="当前密码" prop="currentPassword">
          <el-input
            v-model="secForm.currentPassword"
            type="password"
            show-password
            placeholder="请输入当前登录密码以确认身份"
            autocomplete="current-password"
          />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="secSaving" @click="onSaveSecurity">
            {{ currentQuestion ? '保存密保' : '设置密保' }}
          </el-button>
        </el-form-item>
      </el-form>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue';
import { useRouter } from 'vue-router';
import { ElMessage, type FormInstance, type FormRules } from 'element-plus';
import { getProfile, updatePassword, updateSecurityQuestion } from '@tutor-platform/frontend-common';
import { useUserStore } from '@/stores/user';

const router = useRouter();
const userStore = useUserStore();

const formRef = ref<FormInstance>();
const saving = ref(false);
const form = reactive({
  oldPassword: '',
  newPassword: '',
  confirmPassword: '',
});

/** 与后端 PasswordUpdateDTO 的校验口径保持一致（6-20 位），前端先拦一遍减少无效请求 */
const rules: FormRules = {
  oldPassword: [{ required: true, message: '请输入原密码', trigger: 'blur' }],
  newPassword: [
    { required: true, message: '请输入新密码', trigger: 'blur' },
    { min: 6, max: 20, message: '新密码长度需为 6-20 位', trigger: 'blur' },
    {
      validator: (_rule, value: string, cb) => {
        if (value && value === form.oldPassword) {
          cb(new Error('新密码不能与原密码相同'));
        } else {
          cb();
        }
      },
      trigger: 'blur',
    },
  ],
  confirmPassword: [
    { required: true, message: '请再次输入新密码', trigger: 'blur' },
    {
      validator: (_rule, value: string, cb) => {
        if (value !== form.newPassword) {
          cb(new Error('两次输入的密码不一致'));
        } else {
          cb();
        }
      },
      trigger: 'blur',
    },
  ],
};

const secFormRef = ref<FormInstance>();
const secSaving = ref(false);
const currentQuestion = ref('');
const secForm = reactive({
  securityQuestion: '',
  securityAnswer: '',
  currentPassword: '',
});
const secRules: FormRules = {
  securityQuestion: [
    { required: true, message: '请输入密保问题', trigger: 'blur' },
    { min: 2, max: 50, message: '密保问题长度需为 2-50 位', trigger: 'blur' },
  ],
  securityAnswer: [
    { required: true, message: '请输入密保答案', trigger: 'blur' },
    { min: 2, max: 30, message: '密保答案长度需为 2-30 位', trigger: 'blur' },
  ],
  currentPassword: [{ required: true, message: '请输入当前密码', trigger: 'blur' }],
};

async function loadSecurityQuestion() {
  try {
    const profile = await getProfile();
    currentQuestion.value = profile.securityQuestion || '';
  } catch {
    // 资料加载失败不阻断修改密码
  }
}

async function onSaveSecurity() {
  const valid = await secFormRef.value?.validate().catch(() => false);
  if (!valid) return;
  secSaving.value = true;
  try {
    await updateSecurityQuestion(
      secForm.currentPassword,
      secForm.securityQuestion.trim(),
      secForm.securityAnswer.trim()
    );
    ElMessage.success('密保已保存');
    currentQuestion.value = secForm.securityQuestion.trim();
    secForm.securityQuestion = '';
    secForm.securityAnswer = '';
    secForm.currentPassword = '';
    secFormRef.value?.clearValidate();
  } catch (e) {
    ElMessage.error((e as Error).message);
  } finally {
    secSaving.value = false;
  }
}

onMounted(loadSecurityQuestion);

async function onSubmit() {
  const valid = await formRef.value?.validate().catch(() => false);
  if (!valid) return;
  saving.value = true;
  try {
    await updatePassword(form.oldPassword, form.newPassword);
    ElMessage.success('密码已修改，请用新密码重新登录');
    // 密码变更后旧 Token 不再可信，主动退出要求重新登录
    userStore.logout();
    router.push('/login');
  } catch (e) {
    ElMessage.error((e as Error).message);
  } finally {
    saving.value = false;
  }
}

function onBack() {
  router.back();
}
</script>

<style scoped>
.pwd-page {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 16px;
}
.pwd-card {
  width: 100%;
  max-width: 560px;
  border-radius: var(--radius);
}
.card-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
}
.card-title {
  font-size: 16px;
  font-weight: 700;
  color: var(--text);
}
.card-hint {
  font-size: 12px;
  color: var(--text-muted);
}
.tip {
  margin-top: 8px;
  border-radius: 8px;
}
.security-tip {
  margin-top: 0;
  margin-bottom: 18px;
}
</style>
