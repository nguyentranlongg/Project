import Constants from 'expo-constants';

const BACKEND_PORT = 8082;

/**
 * Địa chỉ backend.
 * - Ưu tiên biến môi trường EXPO_PUBLIC_API_URL (khai báo trong file .env của app mobile).
 * - Nếu không có: tự lấy IP máy đang chạy `npx expo start` (điện thoại và máy tính cùng Wi-Fi),
 *   ghép với cổng 8082 của Spring Boot.
 */
function resolveApiUrl(): string {
  const fromEnv = process.env.EXPO_PUBLIC_API_URL;
  if (fromEnv) return fromEnv.replace(/\/$/, '');

  const hostUri = Constants.expoConfig?.hostUri; // ví dụ "192.168.1.23:8081"
  const host = hostUri?.split(':')[0];
  if (host) return `http://${host}:${BACKEND_PORT}`;

  return `http://localhost:${BACKEND_PORT}`;
}

export const API_URL = resolveApiUrl();
