import { get, post, put } from './request';
import type { AdminContactVO, LoginVO, RegisterDTO } from '../models';

/** 发送短信验证码（Redis 可用时有效） */
export function sendCode(phone: string): Promise<void> {
  return get<void>('/auth/code', { phone });
}

/** 注册（手机号+验证码） */
export function register(data: RegisterDTO): Promise<void> {
  return post<void>('/auth/register', data);
}

/** 登录，返回 JWT 与角色信息 */
export function login(username: string, password: string): Promise<LoginVO> {
  return post<LoginVO>('/auth/login', { username, password });
}

/**
 * 修改密码（登录后所有角色可用）
 * 后端会校验：原密码是否正确、新密码 6-20 位、新密码不能与原密码相同
 */
export function updatePassword(oldPassword: string, newPassword: string): Promise<void> {
  return put<void>('/users/password', { oldPassword, newPassword });
}

/** 管理员联系方式（公开，用于忘记密码/密保也忘记时联系管理员） */
export function getAdminContact(): Promise<AdminContactVO> {
  return get<AdminContactVO>('/messages/admin-contact');
}

/** 忘记密码第一步：按用户名查询密保问题 */
export function getSecurityQuestion(username: string): Promise<string> {
  return post<string>('/auth/forgot/question', { username });
}

/** 忘记密码第二步：校验密保答案并重置密码 */
export function resetPasswordBySecurity(
  username: string,
  securityAnswer: string,
  newPassword: string
): Promise<void> {
  return post<void>('/auth/forgot/reset', { username, securityAnswer, newPassword });
}
