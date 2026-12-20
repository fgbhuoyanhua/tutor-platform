import { get, post } from '../utils/request'

export function login(username: string, password: string): Promise<UTSJSONObject> {
  const body = new Map<string, any>()
  body.set('username', username)
  body.set('password', password)
  return post('/auth/login', body)
}

export function register(
  username: string,
  password: string,
  role: number,
  realName: string,
  phone: string,
  region: string
): Promise<UTSJSONObject> {
  const body = new Map<string, any>()
  body.set('username', username)
  body.set('password', password)
  body.set('role', role)
  body.set('realName', realName)
  body.set('phone', phone)
  body.set('region', region)
  body.set('code', '123456')
  return post('/auth/register', body)
}

/** 管理员联系方式（公开：登录页忘记密码、联系管理员入口） */
export function getAdminContact(): Promise<UTSJSONObject> {
  return get('/messages/admin-contact', null)
}