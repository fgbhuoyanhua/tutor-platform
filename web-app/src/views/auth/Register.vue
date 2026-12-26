<template>
  <div class="auth-page">
    <!-- 左侧品牌区 -->
    <div class="brand-side">
      <div class="brand-bg">
        <div class="blob blob-1"></div>
        <div class="blob blob-2"></div>
        <div class="blob blob-3"></div>
      </div>
      <div class="brand-content">
        <div class="logo-row">
          <span class="logo-text">青蓝</span>
          <span class="logo-divider"></span>
          <span class="logo-sub">家教平台</span>
        </div>
        <h1 class="brand-title">
          加入青蓝<br />
          <span class="highlight">开启知识传递之旅</span>
        </h1>
        <p class="brand-sub">
          无论你是想以己之长授业解惑的大学生，还是寻找良师伴行的求学者，这里都是你的起点
        </p>
        <div class="brand-stats">
          <div class="stat">
            <b>2,000+</b>
            <span>大学生老师</span>
          </div>
          <div class="stat-divider"></div>
          <div class="stat">
            <b>50,000+</b>
            <span>成功课时</span>
          </div>
          <div class="stat-divider"></div>
          <div class="stat">
            <b>98%</b>
            <span>好评率</span>
          </div>
        </div>
      </div>
    </div>

    <!-- 右侧表单区 -->
    <div class="form-side">
      <div class="form-wrap">
        <div class="form-header">
          <h2 class="welcome">创建账号</h2>
          <p class="welcome-sub">注册后即可预约家教或成为老师</p>
        </div>

        <el-form ref="formRef" :model="form" :rules="rules" label-width="0">
          <el-form-item prop="username">
            <el-input
              v-model="form.username"
              placeholder="用户名（登录用）"
              size="large"
              :prefix-icon="User"
              class="custom-input"
            />
          </el-form-item>
          <el-form-item prop="realName">
            <el-input
              v-model="form.realName"
              placeholder="真实姓名"
              size="large"
              :prefix-icon="Avatar"
              class="custom-input"
            />
          </el-form-item>
          <el-form-item prop="phone">
            <el-input
              v-model="form.phone"
              placeholder="手机号"
              size="large"
              :prefix-icon="Iphone"
              class="custom-input"
            />
          </el-form-item>
          <el-form-item prop="region">
            <el-input
              v-model="form.region"
              placeholder="所在地区/城市（如：苏州，用于默认筛选家教）"
              size="large"
              :prefix-icon="Location"
              class="custom-input"
            />
          </el-form-item>
          <el-form-item prop="password">
            <el-input
              v-model="form.password"
              type="password"
              placeholder="密码（至少6位）"
              size="large"
              show-password
              :prefix-icon="Lock"
              class="custom-input"
            />
          </el-form-item>
          <el-form-item prop="securityQuestion">
            <el-input
              v-model="form.securityQuestion"
              placeholder="密保问题（如：我的小学校名是什么？）"
              size="large"
              :prefix-icon="QuestionFilled"
              class="custom-input"
            />
          </el-form-item>
          <el-form-item prop="securityAnswer">
            <el-input
              v-model="form.securityAnswer"
              placeholder="密保答案（忘记密码时用于验证）"
              size="large"
              :prefix-icon="Key"
              class="custom-input"
            />
          </el-form-item>
          <el-form-item prop="role">
            <el-radio-group v-model="form.role" class="role-group">
              <el-radio-button :value="ROLE_STUDENT">
                <el-icon><Reading /></el-icon>
                我是学生
              </el-radio-button>
              <el-radio-button :value="ROLE_TUTOR">
                <el-icon><EditPen /></el-icon>
                我是老师
              </el-radio-button>
            </el-radio-group>
          </el-form-item>
          <el-button
            type="primary"
            size="large"
            class="submit-btn"
            :loading="loading"
            @click="onSubmit"
          >
            注 册
          </el-button>
        </el-form>

        <div class="divider">
          <span>或</span>
        </div>

        <div class="links">
          已有账号？
          <el-link type="primary" @click="$router.push('/login')">去登录</el-link>
        </div>
        <div class="auth-footer">
          大学生家教服务预约平台 · © 2026 · 仅供学习与演示使用
          <span class="auth-links">
            <el-button link type="primary" size="small" @click="policyVisible = true">隐私政策</el-button>
            <el-button link type="primary" size="small" @click="agreementVisible = true">用户协议</el-button>
          </span>
        </div>
      </div>
      <el-dialog v-model="policyVisible" title="隐私政策" width="520px">
        <div class="policy-text">本平台仅用于毕业设计学习与演示，收集的账号、手机号、地区与订单信息仅用于家教预约流程展示，认证材料仅老师本人与审核管理员可查看，不用于任何商业用途。</div>
        <template #footer><el-button type="primary" @click="policyVisible = false">我知道了</el-button></template>
      </el-dialog>
      <el-dialog v-model="agreementVisible" title="用户协议" width="520px">
        <div class="policy-text">使用本平台即表示同意如实填写注册与认证信息、遵守预约时间与调课规则、不得发布违法违规信息；违规账号将被限制接单或封禁。</div>
        <template #footer><el-button type="primary" @click="agreementVisible = false">我知道了</el-button></template>
      </el-dialog>
    </div>
  </div>
</template>

<script setup lang="ts">
import { reactive, ref } from 'vue';
import { useRouter } from 'vue-router';
import { ElMessage, type FormInstance, type FormRules } from 'element-plus';
import { User, Lock, Avatar, Iphone, Reading, EditPen, Location, QuestionFilled, Key } from '@element-plus/icons-vue';
import { ROLE_STUDENT, ROLE_TUTOR } from '@tutor-platform/frontend-common';
import { useUserStore } from '@/stores/user';

const router = useRouter();
const policyVisible = ref(false);
const agreementVisible = ref(false);
const userStore = useUserStore();

const formRef = ref<FormInstance>();
const loading = ref(false);
const form = reactive({
  username: '',
  realName: '',
  phone: '',
  region: '',
  password: '',
  securityQuestion: '',
  securityAnswer: '',
  role: ROLE_STUDENT,
});

const rules: FormRules = {
  username: [
    { required: true, message: '请输入用户名', trigger: 'blur' },
    { min: 3, max: 20, message: '用户名长度 3-20 位', trigger: 'blur' },
  ],
  realName: [{ required: true, message: '请输入真实姓名', trigger: 'blur' }],
  phone: [
    { required: true, message: '请输入手机号', trigger: 'blur' },
    { pattern: /^1[3-9]\d{9}$/, message: '手机号格式不正确', trigger: 'blur' },
  ],
  password: [
    { required: true, message: '请输入密码', trigger: 'blur' },
    { min: 6, message: '密码至少 6 位', trigger: 'blur' },
  ],
  securityQuestion: [
    { required: true, message: '请输入密保问题', trigger: 'blur' },
    { min: 2, max: 50, message: '密保问题长度需为 2-50 位', trigger: 'blur' },
  ],
  securityAnswer: [
    { required: true, message: '请输入密保答案', trigger: 'blur' },
    { min: 2, max: 30, message: '密保答案长度需为 2-30 位', trigger: 'blur' },
  ],
  role: [{ required: true, message: '请选择身份', trigger: 'change' }],
};

async function onSubmit() {
  const valid = await formRef.value?.validate().catch(() => false);
  if (!valid) return;
  loading.value = true;
  try {
    await userStore.register({
      username: form.username,
      realName: form.realName,
      region: form.region,
      phone: form.phone,
      password: form.password,
      securityQuestion: form.securityQuestion.trim(),
      securityAnswer: form.securityAnswer.trim(),
      code: '123456',
      role: form.role,
    });
    ElMessage.success('注册成功，请登录');
    router.push('/login');
  } catch (e) {
    ElMessage.error((e as Error).message);
  } finally {
    loading.value = false;
  }
}
</script>

<style scoped>
.auth-page {
  display: flex;
  min-height: 100vh;
  background: #f8fafc;
}

/* ===== 左侧品牌区 ===== */
.brand-side {
  flex: 1.1;
  position: relative;
  display: flex;
  align-items: center;
  justify-content: center;
  background: linear-gradient(145deg, #0f172a 0%, #1e3a5f 40%, #0e7490 100%);
  overflow: hidden;
}
.brand-bg {
  position: absolute;
  inset: 0;
}
.blob {
  position: absolute;
  border-radius: 50%;
  filter: blur(80px);
  opacity: 0.5;
}
.blob-1 {
  width: 500px;
  height: 500px;
  background: #06b6d4;
  top: -150px;
  right: -100px;
  animation: float 8s ease-in-out infinite;
}
.blob-2 {
  width: 400px;
  height: 400px;
  background: #3b82f6;
  bottom: -100px;
  left: -80px;
  animation: float 10s ease-in-out infinite reverse;
}
.blob-3 {
  width: 300px;
  height: 300px;
  background: #8b5cf6;
  top: 50%;
  left: 40%;
  opacity: 0.3;
  animation: float 12s ease-in-out infinite;
}
@keyframes float {
  0%, 100% { transform: translate(0, 0) scale(1); }
  50% { transform: translate(30px, -30px) scale(1.05); }
}

.brand-content {
  position: relative;
  z-index: 1;
  padding: 60px;
  max-width: 560px;
  animation: fadeUp 0.8s ease;
}
@keyframes fadeUp {
  from { opacity: 0; transform: translateY(30px); }
  to { opacity: 1; transform: translateY(0); }
}
.logo-row {
  display: flex;
  align-items: baseline;
  gap: 12px;
  margin-bottom: 60px;
}
.logo-text {
  font-size: 32px;
  font-weight: 800;
  color: #fff;
  letter-spacing: 4px;
}
.logo-divider {
  width: 1px;
  height: 24px;
  background: rgba(255,255,255,0.2);
  margin: 0 4px;
  align-self: center;
}
.logo-sub {
  font-size: 16px;
  color: #22d3ee;
  letter-spacing: 2px;
}
.brand-title {
  font-size: 44px;
  font-weight: 800;
  color: #fff;
  line-height: 1.25;
  margin: 0 0 24px;
  letter-spacing: -1px;
}
.highlight {
  background: linear-gradient(135deg, #22d3ee, #60a5fa);
  -webkit-background-clip: text;
  -webkit-text-fill-color: transparent;
  background-clip: text;
}
.brand-sub {
  font-size: 16px;
  color: rgba(255,255,255,0.7);
  line-height: 1.7;
  margin: 0 0 56px;
  max-width: 440px;
}
.brand-stats {
  display: flex;
  align-items: center;
  gap: 32px;
}
.stat {
  display: flex;
  flex-direction: column;
}
.stat b {
  font-size: 28px;
  font-weight: 800;
  color: #fff;
}
.stat span {
  font-size: 13px;
  color: rgba(255,255,255,0.6);
  margin-top: 4px;
}
.stat-divider {
  width: 1px;
  height: 40px;
  background: rgba(255,255,255,0.15);
}

/* ===== 右侧表单区 ===== */
.form-side {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  background: #f8fafc;
  overflow-y: auto;
}
.form-wrap {
  width: 100%;
  max-width: 400px;
  padding: 40px 20px;
  margin-top: auto;
  animation: fadeUp 0.8s ease 0.2s backwards;
}
.auth-footer {
  width: 100%;
  margin-top: auto;
  padding: 12px 16px;
  text-align: center;
  font-size: 12px;
  color: #94a3b8;
}
.auth-links { display: inline-flex; align-items: center; margin-left: 6px; }
.policy-text { line-height: 1.8; color: #606266; font-size: 14px; }
.form-header {
  margin-bottom: 32px;
}
.welcome {
  font-size: 28px;
  font-weight: 800;
  color: #0f172a;
  margin: 0 0 8px;
  letter-spacing: -0.5px;
}
.welcome-sub {
  font-size: 15px;
  color: #64748b;
  margin: 0;
}

:deep(.custom-input .el-input__wrapper) {
  border-radius: 12px;
  padding: 4px 16px;
  box-shadow: 0 0 0 1px #e2e8f0 inset;
  transition: all 0.25s;
}
:deep(.custom-input .el-input__wrapper:hover) {
  box-shadow: 0 0 0 1px #94a3b8 inset;
}
:deep(.custom-input .el-input__wrapper.is-focus) {
  box-shadow: 0 0 0 2px #3b82f6 inset;
}
:deep(.custom-input .el-input__inner) {
  height: 44px;
  font-size: 15px;
}

.role-group {
  width: 100%;
  display: flex;
}
:deep(.role-group .el-radio-button) {
  flex: 1;
}
:deep(.role-group .el-radio-button__inner) {
  width: 100%;
  text-align: center;
  border-radius: 12px !important;
  padding: 12px 0;
  font-size: 15px;
  font-weight: 600;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
}
:deep(.role-group .el-radio-button.is-active .el-radio-button__inner) {
  background: linear-gradient(135deg, #3b82f6, #06b6d4);
  border-color: transparent;
  box-shadow: 0 4px 12px rgba(59,130,246,0.3);
}

.submit-btn {
  width: 100%;
  height: 48px;
  margin-top: 8px;
  border: none;
  border-radius: 12px;
  font-size: 16px;
  font-weight: 700;
  letter-spacing: 4px;
  background: linear-gradient(135deg, #3b82f6, #06b6d4);
  box-shadow: 0 8px 20px rgba(59,130,246,0.35);
  transition: all 0.25s;
}
.submit-btn:hover {
  transform: translateY(-2px);
  box-shadow: 0 12px 28px rgba(59,130,246,0.45);
}
.submit-btn:active {
  transform: translateY(0);
}

.divider {
  display: flex;
  align-items: center;
  gap: 16px;
  margin: 24px 0;
  color: #94a3b8;
  font-size: 13px;
}
.divider::before,
.divider::after {
  content: '';
  flex: 1;
  height: 1px;
  background: #e2e8f0;
}

.links {
  text-align: center;
  font-size: 14px;
  color: #64748b;
}

@media (max-width: 900px) {
  .brand-side { display: none; }
  .form-side { flex: 1; }
}
</style>
