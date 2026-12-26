<template>
  <div class="forgot-page">
    <div class="forgot-wrap">
      <div class="brand-row">
        <span class="brand-name">青蓝</span>
        <span class="brand-divider"></span>
        <span class="brand-sub">家教平台</span>
      </div>

      <div class="forgot-card">
        <div class="card-head">
          <h2 class="card-title">找回密码</h2>
          <p class="card-sub">
            {{ step === 1 ? '请输入用户名，通过注册时设置的密保重置密码' : '回答密保问题后即可设置新密码' }}
          </p>
        </div>

        <template v-if="step === 1">
          <el-form @submit.prevent="loadQuestion">
            <el-form-item>
              <el-input
                v-model="form.username"
                placeholder="用户名"
                size="large"
                :prefix-icon="User"
                class="custom-input"
                @keyup.enter="loadQuestion"
              />
            </el-form-item>
            <el-alert
              v-if="queryError"
              type="warning"
              :closable="false"
              show-icon
              class="inline-alert"
            >
              <template #title>
                <span>{{ queryError }}</span>
                <el-button link type="primary" class="alert-link" @click="openContact">联系管理员</el-button>
              </template>
            </el-alert>
            <el-button
              type="primary"
              size="large"
              class="submit-btn"
              :loading="loading"
              @click="loadQuestion"
            >
              下一步
            </el-button>
          </el-form>
        </template>

        <template v-else>
          <div class="question-box">
            <div class="question-label">我的密保问题</div>
            <div class="question-text">{{ question }}</div>
          </div>
          <el-form @submit.prevent="onReset">
            <el-form-item>
              <el-input
                v-model="form.answer"
                placeholder="请输入密保答案"
                size="large"
                :prefix-icon="Key"
                class="custom-input"
                @keyup.enter="onReset"
              />
            </el-form-item>
            <el-form-item>
              <el-input
                v-model="form.newPassword"
                type="password"
                show-password
                placeholder="新密码（6-20 位）"
                size="large"
                :prefix-icon="Lock"
                class="custom-input"
              />
            </el-form-item>
            <el-form-item>
              <el-input
                v-model="form.confirmPassword"
                type="password"
                show-password
                placeholder="确认新密码"
                size="large"
                :prefix-icon="Lock"
                class="custom-input"
                @keyup.enter="onReset"
              />
            </el-form-item>
            <el-button
              type="primary"
              size="large"
              class="submit-btn"
              :loading="loading"
              @click="onReset"
            >
              重置密码
            </el-button>
          </el-form>
          <div class="step-back">
            <el-button link type="info" @click="backToStep1">返回上一步</el-button>
          </div>
        </template>

        <div class="links">
          <el-link type="info" @click="openContact">密保也忘记了？联系管理员</el-link>
          <span class="link-sep">｜</span>
          <el-link type="primary" @click="$router.push('/login')">返回登录</el-link>
        </div>
      </div>
    </div>

    <el-dialog v-model="contactVisible" title="联系管理员" width="420px" append-to-body>
      <div v-if="contact" class="contact-box">
        <p class="contact-tip">{{ contact.tip }}</p>
        <div class="contact-row"><span>管理员</span><b>{{ contact.adminName }}</b></div>
        <div v-if="contact.email" class="contact-row"><span>邮箱</span><b class="copyable" @click="copyText(contact.email)">{{ contact.email }}</b></div>
        <div v-if="contact.phone" class="contact-row"><span>电话</span><b class="copyable" @click="copyText(contact.phone)">{{ contact.phone }}</b></div>
        <div v-if="contact.qq" class="contact-row"><span>QQ</span><b class="copyable" @click="copyText(contact.qq)">{{ contact.qq }}</b></div>
        <div v-if="contact.wechat" class="contact-row"><span>微信</span><b class="copyable" @click="copyText(contact.wechat)">{{ contact.wechat }}</b></div>
        <p class="contact-hint">点击内容可复制；请向管理员说明用户名申请重置密码。</p>
      </div>
      <div v-else class="contact-loading">加载中...</div>
      <template #footer>
        <el-button @click="contactVisible = false">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { reactive, ref } from 'vue';
import { useRouter } from 'vue-router';
import { ElMessage } from 'element-plus';
import { User, Lock, Key } from '@element-plus/icons-vue';
import {
  getAdminContact,
  getSecurityQuestion,
  resetPasswordBySecurity,
  type AdminContactVO,
} from '@tutor-platform/frontend-common';

const router = useRouter();
const step = ref<1 | 2>(1);
const loading = ref(false);
const question = ref('');
const queryError = ref('');
const contactVisible = ref(false);
const contact = ref<AdminContactVO | null>(null);
const form = reactive({
  username: '',
  answer: '',
  newPassword: '',
  confirmPassword: '',
});

async function loadQuestion() {
  if (loading.value) return;
  const username = form.username.trim();
  if (!username) {
    ElMessage.warning('请输入用户名');
    return;
  }
  loading.value = true;
  queryError.value = '';
  try {
    question.value = await getSecurityQuestion(username);
    form.username = username;
    step.value = 2;
  } catch (e) {
    const msg = (e as Error).message;
    queryError.value = msg;
    ElMessage.error(msg);
  } finally {
    loading.value = false;
  }
}

async function onReset() {
  if (loading.value) return;
  if (!form.answer.trim()) {
    ElMessage.warning('请输入密保答案');
    return;
  }
  if (form.newPassword.length < 6 || form.newPassword.length > 20) {
    ElMessage.warning('新密码长度需为 6-20 位');
    return;
  }
  if (form.newPassword !== form.confirmPassword) {
    ElMessage.warning('两次输入的新密码不一致');
    return;
  }
  loading.value = true;
  try {
    await resetPasswordBySecurity(form.username, form.answer.trim(), form.newPassword);
    ElMessage.success('密码已重置，请用新密码登录');
    router.replace('/login');
  } catch (e) {
    ElMessage.error((e as Error).message);
  } finally {
    loading.value = false;
  }
}

function backToStep1() {
  step.value = 1;
  form.answer = '';
  form.newPassword = '';
  form.confirmPassword = '';
}

async function openContact() {
  contactVisible.value = true;
  if (!contact.value) {
    try {
      contact.value = await getAdminContact();
    } catch (e) {
      ElMessage.error((e as Error).message);
    }
  }
}

async function copyText(text: string) {
  try {
    await navigator.clipboard.writeText(text);
    ElMessage.success('已复制：' + text);
  } catch {
    ElMessage.info(text);
  }
}
</script>

<style scoped>
.forgot-page {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 32px 16px;
  background: linear-gradient(145deg, #0f172a 0%, #1e3a5f 40%, #0e7490 100%);
  box-sizing: border-box;
}
.forgot-wrap {
  width: 100%;
  max-width: 440px;
}
.brand-row {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 12px;
  margin-bottom: 24px;
}
.brand-name {
  font-size: 28px;
  font-weight: 800;
  color: #fff;
  letter-spacing: 3px;
}
.brand-divider {
  width: 1px;
  height: 20px;
  background: rgba(255, 255, 255, 0.25);
}
.brand-sub {
  font-size: 15px;
  color: #67e8f9;
  letter-spacing: 1px;
}
.forgot-card {
  background: #fff;
  border-radius: 16px;
  padding: 36px 32px 28px;
  box-shadow: 0 20px 50px rgba(2, 6, 23, 0.25);
}
.card-head {
  margin-bottom: 24px;
}
.card-title {
  margin: 0 0 8px;
  font-size: 24px;
  font-weight: 800;
  color: #0f172a;
}
.card-sub {
  margin: 0;
  font-size: 14px;
  color: #64748b;
  line-height: 1.6;
}
:deep(.custom-input .el-input__wrapper) {
  border-radius: 12px;
  padding: 4px 16px;
  box-shadow: 0 0 0 1px #e2e8f0 inset;
}
:deep(.custom-input .el-input__wrapper.is-focus) {
  box-shadow: 0 0 0 2px #3b82f6 inset;
}
:deep(.custom-input .el-input__inner) {
  height: 44px;
  font-size: 15px;
}
.inline-alert {
  margin-bottom: 16px;
  border-radius: 8px;
}
.alert-link {
  margin-left: 8px;
  padding: 0;
}
.submit-btn {
  width: 100%;
  height: 48px;
  border: none;
  border-radius: 12px;
  font-size: 16px;
  font-weight: 700;
  background: linear-gradient(135deg, #3b82f6, #06b6d4);
  box-shadow: 0 8px 20px rgba(59, 130, 246, 0.3);
}
.question-box {
  background: #eff6ff;
  border: 1px solid #bfdbfe;
  border-radius: 12px;
  padding: 14px 16px;
  margin-bottom: 20px;
}
.question-label {
  font-size: 12px;
  color: #64748b;
  margin-bottom: 4px;
}
.question-text {
  font-size: 15px;
  font-weight: 600;
  color: #1e3a8a;
  line-height: 1.5;
}
.step-back {
  margin-top: 4px;
  text-align: center;
}
.links {
  display: flex;
  align-items: center;
  justify-content: center;
  flex-wrap: wrap;
  gap: 4px;
  margin-top: 22px;
  font-size: 13px;
  color: #64748b;
}
.link-sep {
  color: #cbd5e1;
  margin: 0 4px;
}
.contact-box { line-height: 1.8; }
.contact-tip { margin: 0 0 12px; color: #475569; }
.contact-row { display: flex; gap: 12px; padding: 6px 0; border-bottom: 1px dashed #e2e8f0; }
.contact-row span { width: 56px; color: #64748b; flex-shrink: 0; }
.contact-row b { color: #1e293b; word-break: break-all; }
.copyable { cursor: pointer; color: #2563eb !important; }
.contact-hint { margin: 12px 0 0; font-size: 12px; color: #94a3b8; }
.contact-loading { text-align: center; color: #94a3b8; padding: 20px 0; }
</style>