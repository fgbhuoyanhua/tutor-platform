import { postForm, put } from './request';

/** 上传头像（multipart，字段名 file；后端限制 ≤2MB、仅 jpg/jpeg/png），返回相对路径 */
export function uploadAvatar(file: File): Promise<string> {
  const form = new FormData();
  form.append('file', file);
  return postForm<string>('/users/avatar', form);
}

/** 更新个人资料（真实姓名/头像），头像传相对路径 */
export function updateProfile(data: { realName?: string; avatar?: string }): Promise<void> {
  return put<void>('/users/profile', data);
}
