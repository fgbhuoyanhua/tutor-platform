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

/** 管理员联系方式（公开，用于忘记密码说明与联系管理员） */
export function getAdminContact(): Promise<AdminContactVO> {
  return get<AdminContactVO>('/messages/admin-contact');
}
