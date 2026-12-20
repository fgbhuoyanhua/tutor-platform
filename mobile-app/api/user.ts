import { get, put, uploadFile } from '../utils/request'

export function getProfile(): Promise<UTSJSONObject> {
  return get('/users/profile', null)
}

export function updateProfile(realName: string, region: string): Promise<UTSJSONObject> {
  const body = new Map<string, any>()
  body.set('realName', realName)
  body.set('region', region)
  return put('/users/profile', body)
}

/** 上传头像，返回 data 字段里的相对路径（如 /api/users/avatar/4/xxx.png） */
export function uploadAvatar(filePath: string): Promise<UTSJSONObject> {
  return uploadFile('/users/avatar', filePath, 'file')
}

export function updatePassword(oldPwd: string, newPwd: string): Promise<UTSJSONObject> {
  const body = new Map<string, any>()
  body.set('oldPassword', oldPwd)
  body.set('newPassword', newPwd)
  return put('/users/password', body)
}