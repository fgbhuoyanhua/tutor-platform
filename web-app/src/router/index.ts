import { createRouter, createWebHistory } from 'vue-router';
import { getToken, getUserJSON } from '@tutor-platform/frontend-common';

const ROLE_ADMIN = 3;

function currentRole(): number {
  const raw = getUserJSON();
  if (!raw) return 0;
  try {
    return (JSON.parse(raw) as { role?: number }).role ?? 0;
  } catch {
    return 0;
  }
}

const router = createRouter({
  history: createWebHistory(),
  routes: [
    {
      path: '/login',
      name: 'login',
      component: () => import('@/views/auth/Login.vue'),
      meta: { public: true, title: '登录' },
    },
    {
      path: '/register',
      name: 'register',
      component: () => import('@/views/auth/Register.vue'),
      meta: { public: true, title: '注册' },
    },
    {
      path: '/forgot-password',
      name: 'forgotPassword',
      component: () => import('@/views/auth/ForgotPassword.vue'),
      meta: { public: true, title: '找回密码' },
    },
    {
      path: '/',
      component: () => import('@/components/layout/MainLayout.vue'),
      redirect: '/home',
      children: [
        {
          path: 'home',
          name: 'home',
          component: () => import('@/views/dashboard/Home.vue'),
          meta: { title: '工作台' },
        },
        {
          path: 'tutors',
          name: 'tutors',
          component: () => import('@/views/tutor/TutorList.vue'),
          meta: { title: '找家教', roles: [1] },
        },
        {
          path: 'favorites',
          name: 'favorites',
          component: () => import('@/views/tutor/FavoriteList.vue'),
          meta: { title: '我的收藏', roles: [1] },
        },
        {
          path: 'my-tutor',
          name: 'myTutor',
          component: () => import('@/views/tutor/MyTutor.vue'),
          meta: { title: '我的家教信息', roles: [2] },
        },
        {
          path: 'tutor/waitlist',
          name: 'tutorWaitlist',
          component: () => import('@/views/tutor/TutorWaitlist.vue'),
          meta: { title: '候补队列', roles: [2] },
        },
        {
          path: 'tutor/calendar',
          name: 'tutorCalendar',
          component: () => import('@/views/tutor/TutorCalendar.vue'),
          meta: { title: '授课日历', roles: [2] },
        },
        {
          path: 'tutor/availability',
          name: 'tutorAvailability',
          component: () => import('@/views/tutor/TutorAvailability.vue'),
          meta: { title: '授课时间', roles: [2] },
        },
        {
          path: 'tutor/students',
          name: 'tutorStudents',
          component: () => import('@/views/tutor/MyStudents.vue'),
          meta: { title: '我的学生', roles: [2] },
        },
        {
          path: 'tutor/evaluations',
          name: 'tutorEvals',
          component: () => import('@/views/tutor/MyEvaluations.vue'),
          meta: { title: '我的评价', roles: [2] },
        },
        {
          path: 'tutor/income',
          name: 'tutorIncome',
          component: () => import('@/views/tutor/TutorIncome.vue'),
          meta: { title: '收入统计', roles: [2] },
        },
        {
          path: 'tutor/bill',
          name: 'tutorBill',
          component: () => import('@/views/tutor/TutorBill.vue'),
          meta: { title: '课时账单', roles: [2] },
        },
        {
          path: 'student/complaints',
          name: 'studentComplaints',
          component: () => import('@/views/student/Complaint.vue'),
          meta: { title: '投诉举报', roles: [1] },
        },
        {
          path: 'student/evaluations',
          name: 'studentEvaluations',
          component: () => import('@/views/student/MyEvaluations.vue'),
          meta: { title: '我的评价', roles: [1] },
        },
        {
          path: 'student/reports',
          name: 'studentReports',
          component: () => import('@/views/student/MyReports.vue'),
          meta: { title: '学习报告', roles: [1] },
        },
        {
          path: 'orders',
          name: 'orders',
          component: () => import('@/views/order/OrderList.vue'),
          meta: { title: '我的订单', roles: [1, 2] },
        },
        {
          path: 'student/calendar',
          name: 'studentCalendar',
          component: () => import('@/views/student/StudentCalendar.vue'),
          meta: { title: '我的课程表', roles: [1] },
        },
        {
          path: 'messages',
          name: 'messages',
          component: () => import('@/views/message/MessageCenter.vue'),
          meta: { title: '我的消息', roles: [1, 2, ROLE_ADMIN] },
        },
        {
          path: 'me/password',
          name: 'password',
          component: () => import('@/views/me/Password.vue'),
          meta: { title: '修改密码', roles: [1, 2, ROLE_ADMIN] },
        },
        {
          path: 'admin/stats',
          name: 'adminStats',
          component: () => import('@/views/admin/Stats.vue'),
          meta: { title: '数据统计', roles: [ROLE_ADMIN] },
        },
        {
          path: 'admin/orders',
          name: 'adminOrders',
          component: () => import('@/views/admin/OrderManage.vue'),
          meta: { title: '订单管理', roles: [ROLE_ADMIN] },
        },
        {
          path: 'admin/tutor-audit',
          name: 'adminTutorAudit',
          component: () => import('@/views/admin/TutorAudit.vue'),
          meta: { title: '家教审核', roles: [ROLE_ADMIN] },
        },
        {
          path: 'admin/tutor-availability',
          name: 'adminTutorAvailability',
          component: () => import('@/views/admin/AdminTutorAvailability.vue'),
          meta: { title: '老师排班', roles: [ROLE_ADMIN] },
        },
        {
          path: 'admin/subjects',
          name: 'adminSubjects',
          component: () => import('@/views/admin/SubjectManage.vue'),
          meta: { title: '科目管理', roles: [ROLE_ADMIN] },
        },
        {
          path: 'admin/users',
          name: 'adminUsers',
          component: () => import('@/views/admin/UserManage.vue'),
          meta: { title: '用户管理', roles: [ROLE_ADMIN] },
        },
        {
          path: 'admin/complaints',
          name: 'adminComplaints',
          component: () => import('@/views/admin/ComplaintManage.vue'),
          meta: { title: '投诉处理', roles: [ROLE_ADMIN] },
        },
        {
          path: 'admin/pending-orders',
          name: 'adminPendingOrders',
          component: () => import('@/views/admin/PendingOrders.vue'),
          meta: { title: '待介入订单', roles: [ROLE_ADMIN] },
        },
        {
          path: 'admin/violations',
          name: 'adminViolations',
          component: () => import('@/views/admin/ViolationList.vue'),
          meta: { title: '违规记录', roles: [ROLE_ADMIN] },
        },
        {
          path: 'waitlist',
          name: 'waitlist',
          component: () => import('@/views/student/Waitlist.vue'),
          meta: { title: '我的候补', roles: [1] },
        },
        {
          path: 'announcements',
          name: 'announcements',
          component: () => import('@/views/announcement/AnnouncementList.vue'),
          meta: { title: '系统公告' },
        },
        {
          path: 'admin/announcements',
          name: 'adminAnnouncements',
          component: () => import('@/views/admin/AnnouncementManage.vue'),
          meta: { title: '公告管理', roles: [ROLE_ADMIN] },
        },
        {
          path: 'admin/logs',
          name: 'adminLogs',
          component: () => import('@/views/admin/AdminLog.vue'),
          meta: { title: '操作日志', roles: [ROLE_ADMIN] },
        },
      ],
    },
  ],
});

router.beforeEach((to) => {
  document.title = to.meta.title ? `${to.meta.title as string} - 家教预约平台` : '家教预约平台';
  if (to.meta.public) {
    return true;
  }
  if (!getToken()) {
    return { path: '/login', query: { redirect: to.fullPath } };
  }
  // 角色守卫：路由声明了允许角色而当前用户不匹配时，重定向回工作台
  const allowed = to.meta.roles as number[] | undefined;
  if (allowed && !allowed.includes(currentRole())) {
    return { path: '/home' };
  }
  return true;
});

export default router;
