import { get, postForm, put } from './request';
import type { UserEntity } from '../models';

/** 上传头像（multipart，字段名 file；后端限制 ≤5MB、仅 jpg/jpeg/png），返回相对路径 */
export function uploadAvatar(file: File): Promise<string> {
  const form = new FormData();
  form.append('file', file);
  return postForm<string>('/users/avatar', form);
}

/** 当前登录用户资料（含地区） */
export function getProfile(): Promise<UserEntity & { region?: string | null }> {
  return get('/users/profile');
}

/** 更新个人资料（真实姓名/头像/地区），头像传相对路径 */
export function updateProfile(data: { realName?: string; avatar?: string; region?: string }): Promise<void> {
  return put<void>('/users/profile', data);
}

/** 设置或修改密保问题与答案（需校验当前密码） */
export function updateSecurityQuestion(
  currentPassword: string,
  securityQuestion: string,
  securityAnswer: string
): Promise<void> {
  return put<void>('/users/security-question', { currentPassword, securityQuestion, securityAnswer });
}
