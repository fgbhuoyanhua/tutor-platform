import { get, post } from '../utils/request'

export function login(username: string, password: string): Promise<UTSJSONObject> {
  const body = new Map<string, any>()
  body.set('username', username)
  body.set('password', password)
  return post('/auth/login', body)
}

/** 注册：账号密码 + 密保 + 按身份填写的资料（无手机号/验证码） */
export function register(body: Map<string, any>): Promise<UTSJSONObject> {
  return post('/auth/register', body)
}

/** 管理员联系方式（公开：密保也忘记时联系管理员） */
export function getAdminContact(): Promise<UTSJSONObject> {
  return get('/messages/admin-contact', null)
}

/** 忘记密码第一步：按用户名查询密保问题（返回体 data 为问题字符串） */
export function getSecurityQuestion(username: string): Promise<UTSJSONObject> {
  const body = new Map<string, any>()
  body.set('username', username)
  return post('/auth/forgot/question', body)
}

/** 忘记密码第二步：校验密保答案并重置密码 */
export function resetPasswordBySecurity(
  username: string,
  securityAnswer: string,
  newPassword: string
): Promise<UTSJSONObject> {
  const body = new Map<string, any>()
  body.set('username', username)
  body.set('securityAnswer', securityAnswer)
  body.set('newPassword', newPassword)
  return post('/auth/forgot/reset', body)
}