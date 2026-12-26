/**
 * 找家教本地偏好：搜索历史 + 最近浏览老师（按用户 id 隔离，存 localStorage）
 * 未登录 / 管理员（uid 无效）不记录、不展示。
 */
export interface RecentTutor {
  id: number;
  tutorName: string;
  subjectName: string;
  price: number;
  city?: string;
}

export const MAX_SEARCH_HISTORY = 10;
export const MAX_RECENT_TUTORS = 8;

const SEARCH_PREFIX = 'tutor_search_history:';
const RECENT_PREFIX = 'recent_tutors:';

function storage(): Storage | null {
  try {
    if (typeof window === 'undefined' || !window.localStorage) return null;
    return window.localStorage;
  } catch {
    return null;
  }
}

function keyOf(prefix: string, uid: number | string | null | undefined): string | null {
  const id = Number(uid);
  if (!id || Number.isNaN(id)) return null;
  return prefix + id;
}

function readList<T>(key: string | null): T[] {
  if (!key) return [];
  const s = storage();
  if (!s) return [];
  try {
    const raw = s.getItem(key);
    if (!raw) return [];
    const parsed = JSON.parse(raw);
    return Array.isArray(parsed) ? (parsed as T[]) : [];
  } catch {
    return [];
  }
}

function writeList(key: string | null, arr: unknown[]): void {
  if (!key) return;
  const s = storage();
  if (!s) return;
  try {
    s.setItem(key, JSON.stringify(arr));
  } catch {
    /* 存储不可用（隐私模式/配额满）时静默降级 */
  }
}

function removeKey(key: string | null): void {
  if (!key) return;
  const s = storage();
  if (!s) return;
  try {
    s.removeItem(key);
  } catch {
    /* 忽略 */
  }
}

/** 读取搜索历史（最新在前，最多 10 条） */
export function loadSearchHistory(uid: number | string | null | undefined): string[] {
  const key = keyOf(SEARCH_PREFIX, uid);
  const arr = readList<unknown>(key);
  const out: string[] = [];
  for (const item of arr) {
    if (typeof item === 'string' && item.trim() !== '' && !out.includes(item)) out.push(item);
    if (out.length >= MAX_SEARCH_HISTORY) break;
  }
  return out;
}

/** 记录一次搜索：去首尾空格、非空才记、忽略大小写去重后移到最前、最多 10 条 */
export function addSearchHistory(uid: number | string | null | undefined, keyword: string): string[] {
  const key = keyOf(SEARCH_PREFIX, uid);
  const kw = (keyword || '').trim();
  const cur = loadSearchHistory(uid);
  if (!key || !kw) return cur;
  const lower = kw.toLowerCase();
  const next = [kw, ...cur.filter((x) => x.toLowerCase() !== lower)].slice(0, MAX_SEARCH_HISTORY);
  writeList(key, next);
  return next;
}

export function clearSearchHistory(uid: number | string | null | undefined): void {
  removeKey(keyOf(SEARCH_PREFIX, uid));
}

function normalizeRecent(x: unknown): RecentTutor | null {
  if (!x || typeof x !== 'object') return null;
  const o = x as Record<string, unknown>;
  const id = Number(o.id);
  if (!id || Number.isNaN(id)) return null;
  return {
    id,
    tutorName: typeof o.tutorName === 'string' && o.tutorName.trim() !== '' ? o.tutorName : '老师',
    subjectName: typeof o.subjectName === 'string' ? o.subjectName : '',
    price: typeof o.price === 'number' && !Number.isNaN(o.price) ? o.price : 0,
    city: typeof o.city === 'string' ? o.city : '',
  };
}

/** 读取最近浏览老师（最新在前，最多 8 位，脏数据自动丢弃） */
export function loadRecentTutors(uid: number | string | null | undefined): RecentTutor[] {
  const key = keyOf(RECENT_PREFIX, uid);
  const arr = readList<unknown>(key);
  const out: RecentTutor[] = [];
  for (const item of arr) {
    const n = normalizeRecent(item);
    if (!n) continue;
    if (out.some((x) => x.id === n.id)) continue;
    out.push(n);
    if (out.length >= MAX_RECENT_TUTORS) break;
  }
  return out;
}

/** 记录浏览老师：重复浏览去重并移到最前，最多 8 位 */
export function addRecentTutor(
  uid: number | string | null | undefined,
  tutor: { id: number; tutorName?: string | null; subjectName?: string | null; price?: number | null; city?: string | null }
): RecentTutor[] {
  const key = keyOf(RECENT_PREFIX, uid);
  const cur = loadRecentTutors(uid);
  const id = Number(tutor?.id);
  if (!key || !id || Number.isNaN(id)) return cur;
  const snap: RecentTutor = {
    id,
    tutorName: (tutor.tutorName || '').trim() || '老师',
    subjectName: tutor.subjectName || '',
    price: typeof tutor.price === 'number' && !Number.isNaN(tutor.price) ? tutor.price : 0,
    city: tutor.city || '',
  };
  const next = [snap, ...cur.filter((x) => x.id !== id)].slice(0, MAX_RECENT_TUTORS);
  writeList(key, next);
  return next;
}

/** 移除某条失效记录（老师下架/不存在时） */
export function removeRecentTutor(uid: number | string | null | undefined, tutorId: number): RecentTutor[] {
  const key = keyOf(RECENT_PREFIX, uid);
  const next = loadRecentTutors(uid).filter((x) => x.id !== tutorId);
  if (key) writeList(key, next);
  return next;
}

export function clearRecentTutors(uid: number | string | null | undefined): void {
  removeKey(keyOf(RECENT_PREFIX, uid));
}
