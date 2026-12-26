<template>
  <div class="register-page">
    <div class="register-card">
      <!-- 顶部蓝色品牌区 -->
      <div class="card-hero">
        <div class="brand-pill">
          <span class="brand-name">青蓝</span>
          <span class="brand-divider"></span>
          <span class="brand-sub">家教平台</span>
        </div>
        <h1 class="hero-title">创建账号</h1>
        <p class="hero-desc">选择身份，完善资料，开启家教之旅</p>
      </div>

      <div class="card-body">
        <!-- 步骤条 -->
        <div class="steps">
          <div class="step-item">
            <span :class="['step-dot', step === 1 ? 'step-dot-active' : 'step-dot-done']">1</span>
            <span :class="['step-label', step === 1 ? 'step-label-active' : 'step-label-done']">身份与账号</span>
          </div>
          <div :class="['step-line', step === 2 ? 'step-line-done' : '']"></div>
          <div class="step-item">
            <span :class="['step-dot', step === 2 ? 'step-dot-active' : '']">2</span>
            <span :class="['step-label', step === 2 ? 'step-label-active' : '']">
              {{ form.role === ROLE_STUDENT ? '学习情况' : '教学资料' }}
            </span>
          </div>
        </div>

        <el-form ref="formRef" :model="form" :rules="rules" label-width="0" class="register-form">
          <!-- 第一步：身份与账号 -->
          <template v-if="step === 1">
            <div class="section-title">选择身份</div>
            <div class="role-cards">
              <button
                type="button"
                :class="['role-card', form.role === ROLE_STUDENT ? 'role-card-active' : '']"
                @click="selectRole(ROLE_STUDENT)"
              >
                <span class="role-name">我是学生</span>
                <span class="role-desc">找老师 · 预约课程</span>
              </button>
              <button
                type="button"
                :class="['role-card', form.role === ROLE_TUTOR ? 'role-card-active' : '']"
                @click="selectRole(ROLE_TUTOR)"
              >
                <span class="role-name">我是老师</span>
                <span class="role-desc">发布资料 · 接单授课</span>
              </button>
            </div>

            <div class="section-title">账号信息</div>
            <el-form-item prop="username">
              <el-input
                v-model="form.username"
                placeholder="用户名（登录用，3-20位）"
                size="large"
                :prefix-icon="User"
                class="custom-input"
                maxlength="20"
              />
            </el-form-item>
            <el-form-item prop="realName">
              <el-input
                v-model="form.realName"
                placeholder="姓名 / 称呼（2-20位）"
                size="large"
                :prefix-icon="Avatar"
                class="custom-input"
                maxlength="20"
              />
            </el-form-item>
            <el-form-item prop="region">
              <el-input
                v-model="form.region"
                placeholder="所在城市（如：苏州）"
                size="large"
                :prefix-icon="Location"
                class="custom-input"
                maxlength="64"
              />
            </el-form-item>

            <div class="section-title">账号安全</div>
            <div class="grid-2">
              <el-form-item prop="password">
                <el-input
                  v-model="form.password"
                  type="password"
                  placeholder="密码（6-20位）"
                  size="large"
                  show-password
                  :prefix-icon="Lock"
                  class="custom-input"
                  maxlength="20"
                />
              </el-form-item>
              <el-form-item prop="confirmPassword">
                <el-input
                  v-model="form.confirmPassword"
                  type="password"
                  placeholder="确认密码"
                  size="large"
                  show-password
                  :prefix-icon="Lock"
                  class="custom-input"
                  maxlength="20"
                />
              </el-form-item>
            </div>
            <el-form-item prop="securityQuestion">
              <el-input
                v-model="form.securityQuestion"
                placeholder="密保问题（如：我的小学校名是什么？）"
                size="large"
                :prefix-icon="QuestionFilled"
                class="custom-input"
                maxlength="50"
              />
            </el-form-item>
            <el-form-item prop="securityAnswer">
              <el-input
                v-model="form.securityAnswer"
                placeholder="密保答案（忘记密码时验证，2-30位）"
                size="large"
                :prefix-icon="Key"
                class="custom-input"
                maxlength="30"
              />
            </el-form-item>

            <el-button type="primary" size="large" class="submit-btn" @click="goNext">
              下一步
            </el-button>
          </template>

          <!-- 第二步：按身份完善资料 -->
          <template v-else>
            <div class="step-summary">
              <div class="summary-main">
                <span class="summary-tag">{{ form.role === ROLE_STUDENT ? '我是学生' : '我是老师' }}</span>
                <span class="summary-text">账号：{{ form.username }}</span>
              </div>
              <el-link type="primary" @click="backToStep1">修改</el-link>
            </div>

            <!-- 学生资料 -->
            <template v-if="form.role === ROLE_STUDENT">
              <div class="section-title">学习情况</div>
              <div class="grid-2">
                <el-form-item prop="gradeStage">
                  <el-select v-model="form.gradeStage" placeholder="当前年级" size="large" class="custom-select">
                    <el-option v-for="g in studentGrades" :key="g" :label="g" :value="g" />
                  </el-select>
                </el-form-item>
                <el-form-item prop="learningSubject">
                  <el-select v-model="form.learningSubject" placeholder="辅导科目" size="large" class="custom-select">
                    <el-option v-for="s in subjects" :key="s.id" :label="s.name" :value="s.name" />
                  </el-select>
                </el-form-item>
              </div>
              <el-form-item prop="learningGoal">
                <el-input
                  v-model="form.learningGoal"
                  type="textarea"
                  :rows="3"
                  placeholder="学习需求 / 目标（选填，如：数学函数薄弱，想同步提高）"
                  maxlength="200"
                  show-word-limit
                />
              </el-form-item>
            </template>

            <!-- 老师资料 -->
            <template v-else>
              <div class="section-title">教学资料</div>
              <div class="grid-2">
                <el-form-item prop="school">
                  <el-input v-model="form.school" placeholder="就读 / 毕业院校（如：苏州大学）" size="large" maxlength="100" />
                </el-form-item>
                <el-form-item prop="major">
                  <el-input v-model="form.major" placeholder="专业（如：计算机科学与技术）" size="large" maxlength="100" />
                </el-form-item>
              </div>
              <div class="grid-2">
                <el-form-item prop="gradeLevel">
                  <el-select v-model="form.gradeLevel" placeholder="当前年级" size="large" class="custom-select">
                    <el-option v-for="g in teacherGrades" :key="g" :label="g" :value="g" />
                  </el-select>
                </el-form-item>
                <el-form-item prop="teachGrade">
                  <el-select v-model="form.teachGrade" placeholder="可教学段" size="large" class="custom-select">
                    <el-option v-for="g in teachGrades" :key="g" :label="g" :value="g" />
                  </el-select>
                </el-form-item>
              </div>
              <div class="grid-2">
                <el-form-item prop="subjectId">
                  <el-select v-model="form.subjectId" placeholder="可教学科" size="large" class="custom-select">
                    <el-option v-for="s in subjects" :key="s.id" :label="s.name" :value="s.id" />
                  </el-select>
                </el-form-item>
                <el-form-item prop="price">
                  <el-input-number
                    v-model="form.price"
                    :min="1"
                    :max="2000"
                    :step="10"
                    :precision="0"
                    controls-position="right"
                    placeholder="期望时薪（元/小时）"
                    class="price-input"
                  />
                </el-form-item>
              </div>
              <el-form-item prop="introduce">
                <el-input
                  v-model="form.introduce"
                  type="textarea"
                  :rows="3"
                  placeholder="教学经验 / 个人简介（10-300字，如：有两年高中数学家教经验，擅长函数与几何）"
                  maxlength="300"
                  show-word-limit
                />
              </el-form-item>
            </template>

            <div class="btn-row">
              <el-button size="large" class="back-btn" @click="backToStep1">上一步</el-button>
              <el-button type="primary" size="large" class="submit-btn submit-btn-final" :loading="loading" @click="onSubmit">
                完成注册
              </el-button>
            </div>
          </template>
        </el-form>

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
    </div>

    <el-dialog v-model="policyVisible" title="隐私政策" width="520px">
      <div class="policy-text">本平台仅用于毕业设计学习与演示，收集的账号、姓名、城市、年级/科目、订单信息仅用于家教预约流程展示，认证材料仅老师本人与审核管理员可查看，不用于任何商业用途。</div>
      <template #footer><el-button type="primary" @click="policyVisible = false">我知道了</el-button></template>
    </el-dialog>
    <el-dialog v-model="agreementVisible" title="用户协议" width="520px">
      <div class="policy-text">使用本平台即表示同意如实填写注册与认证信息、遵守预约时间与调课规则、不得发布违法违规信息；违规账号将被限制接单或封禁。</div>
      <template #footer><el-button type="primary" @click="agreementVisible = false">我知道了</el-button></template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue';
import { useRouter } from 'vue-router';
import { ElMessage, type FormInstance, type FormRules } from 'element-plus';
import { User, Lock, Avatar, Location, QuestionFilled, Key } from '@element-plus/icons-vue';
import { ROLE_STUDENT, ROLE_TUTOR, listSubjects, type RegisterDTO } from '@tutor-platform/frontend-common';
import { useUserStore } from '@/stores/user';

const router = useRouter();
const policyVisible = ref(false);
const agreementVisible = ref(false);
const userStore = useUserStore();
const step = ref(1);

const studentGrades = ['小学', '初一', '初二', '初三', '高一', '高二', '高三', '大学', '成人'];
const teacherGrades = ['大一', '大二', '大三', '大四', '研一', '研二', '研三'];
const teachGrades = ['小学', '初中', '高中', '全学段'];
const fallbackSubjects = [
  { id: 1, name: '语文' },
  { id: 2, name: '数学' },
  { id: 3, name: '英语' },
  { id: 4, name: '物理' },
  { id: 5, name: '化学' },
  { id: 6, name: '编程' },
];
const subjects = ref<{ id: number; name: string }[]>(fallbackSubjects);

onMounted(async () => {
  try {
    const list = await listSubjects();
    if (list && list.length > 0) {
      subjects.value = list.map((s) => ({ id: s.id, name: s.name }));
    }
  } catch {
    // 科目接口异常时保留默认科目
  }
});

const formRef = ref<FormInstance>();
const loading = ref(false);
const form = reactive({
  role: ROLE_STUDENT,
  username: '',
  realName: '',
  region: '',
  gradeStage: '',
  learningSubject: '',
  learningGoal: '',
  school: '',
  major: '',
  gradeLevel: '',
  teachGrade: '',
  subjectId: undefined as number | undefined,
  price: undefined as number | undefined,
  introduce: '',
  password: '',
  confirmPassword: '',
  securityQuestion: '',
  securityAnswer: '',
});

function validateConfirmPassword(_rule: unknown, value: string, callback: (err?: Error) => void) {
  if (!value) {
    callback(new Error('请再次输入密码'));
  } else if (value !== form.password) {
    callback(new Error('两次输入的密码不一致'));
  } else {
    callback();
  }
}

const rules: FormRules = {
  username: [
    { required: true, message: '请输入用户名', trigger: 'blur' },
    { min: 3, max: 20, message: '用户名长度 3-20 位', trigger: 'blur' },
  ],
  realName: [
    { required: true, message: '请输入姓名或称呼', trigger: 'blur' },
    { min: 2, max: 20, message: '姓名长度 2-20 位', trigger: 'blur' },
  ],
  region: [
    { required: true, message: '请输入所在城市', trigger: 'blur' },
    { min: 2, max: 64, message: '城市名称 2-64 位', trigger: 'blur' },
  ],
  gradeStage: [{ required: true, message: '请选择当前年级', trigger: 'change' }],
  learningSubject: [{ required: true, message: '请选择辅导科目', trigger: 'change' }],
  school: [
    { required: true, message: '请输入就读或毕业院校', trigger: 'blur' },
    { min: 2, max: 100, message: '院校名称 2-100 位', trigger: 'blur' },
  ],
  major: [
    { required: true, message: '请输入专业', trigger: 'blur' },
    { min: 2, max: 100, message: '专业名称 2-100 位', trigger: 'blur' },
  ],
  gradeLevel: [{ required: true, message: '请选择当前年级', trigger: 'change' }],
  teachGrade: [{ required: true, message: '请选择可教学段', trigger: 'change' }],
  subjectId: [{ required: true, message: '请选择可教学科', trigger: 'change' }],
  price: [
    { required: true, message: '请输入期望时薪', trigger: 'change' },
    { type: 'number', min: 1, max: 2000, message: '期望时薪需在 1-2000 元之间', trigger: 'change' },
  ],
  introduce: [
    { required: true, message: '请填写教学经验或个人简介', trigger: 'blur' },
    { min: 10, max: 300, message: '教学经验/个人简介需为 10-300 字', trigger: 'blur' },
  ],
  password: [
    { required: true, message: '请输入密码', trigger: 'blur' },
    { min: 6, max: 20, message: '密码长度 6-20 位', trigger: 'blur' },
  ],
  confirmPassword: [{ required: true, validator: validateConfirmPassword, trigger: 'blur' }],
  securityQuestion: [
    { required: true, message: '请输入密保问题', trigger: 'blur' },
    { min: 2, max: 50, message: '密保问题长度需为 2-50 位', trigger: 'blur' },
  ],
  securityAnswer: [
    { required: true, message: '请输入密保答案', trigger: 'blur' },
    { min: 2, max: 30, message: '密保答案长度需为 2-30 位', trigger: 'blur' },
  ],
};

function selectRole(role: number) {
  form.role = role;
  formRef.value?.clearValidate();
}

function scrollToTop() {
  window.scrollTo({ top: 0, behavior: 'smooth' });
}

async function validateCurrentStep(): Promise<boolean> {
  if (!formRef.value) return false;
  return await new Promise<boolean>((resolve) => {
    formRef.value?.validate((valid) => resolve(valid));
  });
}

async function goNext() {
  const valid = await validateCurrentStep();
  if (!valid) return;
  step.value = 2;
  scrollToTop();
}

function backToStep1() {
  step.value = 1;
  formRef.value?.clearValidate();
  scrollToTop();
}

async function onSubmit() {
  const valid = await validateCurrentStep();
  if (!valid) return;
  loading.value = true;
  try {
    const payload: RegisterDTO = {
      username: form.username.trim(),
      password: form.password,
      realName: form.realName.trim(),
      region: form.region.trim(),
      role: form.role,
      securityQuestion: form.securityQuestion.trim(),
      securityAnswer: form.securityAnswer.trim(),
    };
    if (form.role === ROLE_STUDENT) {
      payload.gradeStage = form.gradeStage;
      payload.learningSubject = form.learningSubject;
      payload.learningGoal = form.learningGoal.trim();
    } else {
      payload.school = form.school.trim();
      payload.major = form.major.trim();
      payload.gradeLevel = form.gradeLevel;
      payload.teachGrade = form.teachGrade;
      payload.subjectId = form.subjectId;
      payload.price = form.price;
      payload.introduce = form.introduce.trim();
    }
    await userStore.register(payload);
    ElMessage.success(
      form.role === ROLE_STUDENT ? '注册成功，请登录' : '注册成功，家教资料已提交审核，请登录'
    );
    router.push('/login');
  } catch (e) {
    ElMessage.error((e as Error).message);
  } finally {
    loading.value = false;
  }
}
</script>

<style scoped>
.register-page {
  min-height: 100vh;
  padding: 32px 16px 48px;
  background: #f5f8ff;
  display: flex;
  justify-content: center;
  align-items: flex-start;
  box-sizing: border-box;
}
.register-card {
  width: 100%;
  max-width: 580px;
  background: #fff;
  border-radius: 20px;
  overflow: hidden;
  box-shadow: 0 12px 36px rgba(37, 99, 235, 0.12);
}
.card-hero {
  padding: 30px 36px 28px;
  background: linear-gradient(135deg, #1d5ff0 0%, #2f7bff 60%, #4a9bff 100%);
  color: #fff;
}
.brand-pill {
  display: inline-flex;
  align-items: center;
  padding: 5px 14px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.16);
  font-size: 13px;
  letter-spacing: 1px;
  margin-bottom: 16px;
}
.brand-name { font-weight: 700; }
.brand-divider {
  width: 1px;
  height: 12px;
  background: rgba(255, 255, 255, 0.45);
  margin: 0 8px;
}
.brand-sub { opacity: 0.92; }
.hero-title {
  margin: 0 0 8px;
  font-size: 28px;
  font-weight: 800;
  letter-spacing: 1px;
}
.hero-desc {
  margin: 0;
  font-size: 14px;
  opacity: 0.88;
}
.card-body {
  padding: 20px 36px 28px;
}
.steps {
  display: flex;
  align-items: center;
  margin-bottom: 14px;
}
.step-item {
  display: flex;
  align-items: center;
  flex-shrink: 0;
}
.step-dot {
  width: 26px;
  height: 26px;
  border-radius: 50%;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 13px;
  font-weight: 700;
  color: #94a3b8;
  background: #f1f5f9;
  border: 1px solid #e2e8f0;
  box-sizing: border-box;
}
.step-dot-active {
  color: #fff;
  background: #2563eb;
  border-color: #2563eb;
  box-shadow: 0 2px 6px rgba(37, 99, 235, 0.25);
}
.step-dot-done {
  color: #2563eb;
  background: #eff6ff;
  border-color: #93c5fd;
}
.step-label {
  margin-left: 8px;
  font-size: 14px;
  font-weight: 500;
  color: #94a3b8;
}
.step-label-active {
  color: #1d4ed8;
  font-weight: 700;
}
.step-label-done { color: #2563eb; }
.step-line {
  flex: 1;
  height: 2px;
  margin: 0 12px;
  background: #e2e8f0;
  border-radius: 1px;
}
.step-line-done { background: #93c5fd; }
.step-summary {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 10px 14px;
  margin-bottom: 4px;
  background: #f8fafc;
  border: 1px solid #e2e8f0;
  border-radius: 12px;
  font-size: 14px;
  color: #475569;
}
.summary-main {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}
.summary-tag {
  padding: 2px 10px;
  border-radius: 999px;
  background: #eff6ff;
  color: #1d4ed8;
  font-size: 12px;
  font-weight: 700;
  white-space: nowrap;
}
.summary-text {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.section-title {
  margin: 18px 0 12px;
  padding-left: 10px;
  border-left: 4px solid #2563eb;
  font-size: 15px;
  font-weight: 700;
  color: #0f172a;
  line-height: 1.2;
}
.section-title:first-child { margin-top: 4px; }
.role-cards {
  display: flex;
  gap: 12px;
  margin-bottom: 4px;
}
.role-card {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4px;
  padding: 13px 10px;
  background: #f8fafc;
  border: 1.5px solid #e2e8f0;
  border-radius: 12px;
  cursor: pointer;
  transition: all 0.2s;
  font-family: inherit;
}
.role-card:hover { border-color: #93c5fd; }
.role-card-active {
  background: #eff6ff;
  border-color: #2563eb;
  box-shadow: 0 2px 8px rgba(37, 99, 235, 0.12);
}
.role-name {
  font-size: 15px;
  font-weight: 700;
  color: #334155;
}
.role-card-active .role-name { color: #1d4ed8; }
.role-desc {
  font-size: 12px;
  color: #94a3b8;
}
.role-card-active .role-desc { color: #3b82f6; }
.grid-2 {
  display: flex;
  gap: 12px;
}
.grid-2 > * { flex: 1; min-width: 0; }

:deep(.el-form-item) { margin-bottom: 14px; }
:deep(.custom-input .el-input__wrapper) {
  border-radius: 10px;
  padding: 2px 14px;
  box-shadow: 0 0 0 1px #e2e8f0 inset;
  transition: all 0.2s;
}
:deep(.custom-input .el-input__wrapper:hover) { box-shadow: 0 0 0 1px #94a3b8 inset; }
:deep(.custom-input .el-input__wrapper.is-focus) { box-shadow: 0 0 0 1.5px #2563eb inset; }
:deep(.custom-input .el-input__inner) { height: 42px; font-size: 14px; }
:deep(.custom-select .el-select__wrapper) {
  border-radius: 10px;
  min-height: 46px;
  box-shadow: 0 0 0 1px #e2e8f0 inset;
  font-size: 14px;
}
:deep(.custom-select .el-select__wrapper.is-focused) { box-shadow: 0 0 0 1.5px #2563eb inset; }
:deep(.price-input) { width: 100%; }
:deep(.price-input .el-input__wrapper) {
  border-radius: 10px;
  min-height: 46px;
  box-shadow: 0 0 0 1px #e2e8f0 inset;
}
:deep(.el-textarea__inner) {
  border-radius: 10px;
  box-shadow: 0 0 0 1px #e2e8f0 inset;
  font-size: 14px;
  padding: 10px 12px;
}
:deep(.el-textarea__inner:focus) { box-shadow: 0 0 0 1.5px #2563eb inset; }

.submit-btn {
  width: 100%;
  height: 48px;
  margin-top: 6px;
  border: none;
  border-radius: 12px;
  font-size: 16px;
  font-weight: 700;
  letter-spacing: 4px;
  background: linear-gradient(135deg, #2563eb, #3b82f6);
  box-shadow: 0 6px 16px rgba(37, 99, 235, 0.28);
  transition: all 0.2s;
}
.submit-btn:hover { background: linear-gradient(135deg, #1d4ed8, #2563eb); }
.btn-row {
  display: flex;
  gap: 12px;
  margin-top: 6px;
}
.btn-row .el-button + .el-button { margin-left: 0; }
.back-btn {
  flex: 1;
  height: 48px;
  border-radius: 12px;
  font-size: 16px;
  font-weight: 600;
  color: #475569;
  background: #f8fafc;
  border: 1px solid #e2e8f0;
}
.back-btn:hover {
  color: #2563eb;
  border-color: #93c5fd;
  background: #eff6ff;
}
.submit-btn-final {
  flex: 2;
  width: auto;
  margin-top: 0;
}
.links {
  margin-top: 18px;
  text-align: center;
  font-size: 14px;
  color: #64748b;
}
.auth-footer {
  margin-top: 14px;
  padding-top: 12px;
  border-top: 1px solid #f1f5f9;
  text-align: center;
  font-size: 12px;
  color: #94a3b8;
}
.auth-links { display: inline-flex; align-items: center; margin-left: 6px; }
.policy-text { line-height: 1.8; color: #606266; font-size: 14px; }

@media (max-width: 640px) {
  .register-page { padding: 16px 10px 32px; }
  .card-hero { padding: 24px 22px 22px; }
  .card-body { padding: 16px 22px 22px; }
  .grid-2 { flex-direction: column; gap: 0; }
  .step-label { font-size: 13px; }
  .step-line { margin: 0 8px; }
}
</style>