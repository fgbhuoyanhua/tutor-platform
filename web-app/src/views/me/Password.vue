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
  </div>
</template>

<script setup lang="ts">
import { reactive, ref } from 'vue';
import { useRouter } from 'vue-router';
import { ElMessage, type FormInstance, type FormRules } from 'element-plus';
import { updatePassword } from '@tutor-platform/frontend-common';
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
  justify-content: center;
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
</style>
