import * as SecureStore from 'expo-secure-store';

import { API_URL } from '@/config';

const ACCESS_KEY = 'access_token';
const REFRESH_KEY = 'refresh_token';

export class ApiError extends Error {
  status: number;
  constructor(message: string, status: number) {
    super(message);
    this.status = status;
  }
}

// ---------------------------------------------------------------- token

let accessToken: string | null = null;
let refreshToken: string | null = null;
let onSessionExpired: (() => void) | null = null;

export async function loadTokens() {
  accessToken = await SecureStore.getItemAsync(ACCESS_KEY);
  refreshToken = await SecureStore.getItemAsync(REFRESH_KEY);
  return accessToken;
}

export async function saveTokens(access: string, refresh?: string | null) {
  accessToken = access;
  await SecureStore.setItemAsync(ACCESS_KEY, access);
  if (refresh) {
    refreshToken = refresh;
    await SecureStore.setItemAsync(REFRESH_KEY, refresh);
  }
}

export async function clearTokens() {
  accessToken = null;
  refreshToken = null;
  await SecureStore.deleteItemAsync(ACCESS_KEY);
  await SecureStore.deleteItemAsync(REFRESH_KEY);
}

export const getAccessToken = () => accessToken;

export function setSessionExpiredHandler(handler: () => void) {
  onSessionExpired = handler;
}

let refreshing: Promise<boolean> | null = null;

async function tryRefresh(): Promise<boolean> {
  if (!refreshToken) return false;
  if (!refreshing) {
    refreshing = (async () => {
      try {
        const res = await fetch(`${API_URL}/auth-management/api/v1/auth/refresh`, {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ refreshToken }),
        });
        if (!res.ok) return false;
        const json = await res.json();
        const data = json?.data;
        if (!data?.accessToken) return false;
        await saveTokens(data.accessToken, data.refreshToken);
        return true;
      } catch {
        return false;
      } finally {
        setTimeout(() => (refreshing = null), 0);
      }
    })();
  }
  return refreshing;
}

// ---------------------------------------------------------------- request

type Options = {
  method?: 'GET' | 'POST' | 'PUT' | 'DELETE';
  body?: unknown;
  auth?: boolean; // gửi kèm token (mặc định: có nếu đang đăng nhập)
  timeoutMs?: number;
};

function messageFrom(payload: unknown, status: number): string {
  if (typeof payload === 'string' && payload.trim()) return payload;
  if (payload && typeof payload === 'object' && 'message' in payload) {
    const m = (payload as { message?: unknown }).message;
    if (typeof m === 'string' && m) return m;
  }
  if (status === 401) return 'Phiên đăng nhập đã hết hạn, vui lòng đăng nhập lại.';
  if (status === 403) return 'Bạn không có quyền thực hiện thao tác này.';
  if (status === 404) return 'Không tìm thấy dữ liệu.';
  return 'Có lỗi xảy ra, vui lòng thử lại.';
}

export async function request<T = unknown>(path: string, opts: Options = {}, retried = false): Promise<T> {
  const headers: Record<string, string> = { Accept: 'application/json' };
  if (opts.body !== undefined) headers['Content-Type'] = 'application/json';
  if (opts.auth !== false && accessToken) headers.Authorization = `Bearer ${accessToken}`;

  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), opts.timeoutMs ?? 20000);
  let res: Response;
  try {
    res = await fetch(`${API_URL}${path}`, {
      method: opts.method ?? 'GET',
      headers,
      body: opts.body !== undefined ? JSON.stringify(opts.body) : undefined,
      signal: controller.signal,
    });
  } catch (e) {
    const aborted = e instanceof Error && e.name === 'AbortError';
    throw new ApiError(
      aborted
        ? 'Máy chủ phản hồi quá lâu, vui lòng thử lại.'
        : `Không kết nối được máy chủ (${API_URL}). Kiểm tra backend đã chạy và điện thoại cùng Wi-Fi với máy tính.`,
      0,
    );
  } finally {
    clearTimeout(timer);
  }

  if (res.status === 401 && accessToken && !retried && opts.auth !== false) {
    if (await tryRefresh()) return request<T>(path, opts, true);
    await clearTokens();
    onSessionExpired?.();
  }

  const text = await res.text();
  let payload: unknown = text;
  try {
    payload = text ? JSON.parse(text) : null;
  } catch {
    /* body không phải JSON */
  }

  if (!res.ok) throw new ApiError(messageFrom(payload, res.status), res.status);
  // Một số API bọc kết quả trong ApiResponse { code, message, data }
  if (payload && typeof payload === 'object' && 'code' in payload) {
    const p = payload as { code?: number; message?: string };
    if (typeof p.code === 'number' && p.code >= 400) throw new ApiError(messageFrom(payload, p.code), p.code);
  }
  return payload as T;
}

/** Lấy phần data trong ApiResponse { code, message, data } */
export async function requestData<T>(path: string, opts: Options = {}): Promise<T> {
  const res = await request<{ data: T }>(path, opts);
  return res?.data as T;
}
