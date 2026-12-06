import { getToken } from './token';

/**
 * 头像相对路径 → 可加载 URL。
 * 后端头像接口要求登录，但 <img>/<image> 无法带 Authorization 头，
 * 所以对本站相对路径（/api/users/avatar/...）追加 ?token=，JWT 仍然会被后端校验。
 */
export function avatarUrl(path?: string | null): string {
  if (!path) return '';
  if (/^https?:\/\//i.test(path)) return path;
  const token = getToken();
  if (!token) return path;
  const sep = path.includes('?') ? '&' : '?';
  return `${path}${sep}token=${encodeURIComponent(token)}`;
}
