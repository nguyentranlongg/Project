import * as FileSystem from 'expo-file-system/legacy';
import * as Sharing from 'expo-sharing';

import { getAccessToken } from '@/api/client';
import { API_URL } from '@/config';

/**
 * Tải hoá đơn PDF rồi mở bảng chia sẻ của hệ điều hành (xem / lưu vào Tệp / gửi Zalo, email...).
 */
export async function downloadAndShareInvoice(orderId: string) {
  const path = `/orders/${encodeURIComponent(orderId)}/invoice`;
  const token = getAccessToken();
  if (!token) throw new Error('Bạn cần đăng nhập để xuất hoá đơn.');

  const safeId = orderId.replace(/[^A-Za-z0-9_-]/g, '');
  const fileUri = `${FileSystem.cacheDirectory}hoa-don-${safeId}.pdf`;
  const result = await FileSystem.downloadAsync(`${API_URL}${path}`, fileUri, {
    headers: { Authorization: `Bearer ${token}` },
  });

  if (result.status !== 200) {
    // Backend trả JSON lỗi -> đọc message
    let message = 'Không xuất được hoá đơn.';
    try {
      const text = await FileSystem.readAsStringAsync(result.uri);
      message = JSON.parse(text)?.message || message;
    } catch {
      /* giữ message mặc định */
    }
    await FileSystem.deleteAsync(result.uri, { idempotent: true });
    throw new Error(message);
  }

  if (!(await Sharing.isAvailableAsync())) {
    throw new Error('Thiết bị không hỗ trợ mở file. File đã được lưu tạm: ' + result.uri);
  }
  await Sharing.shareAsync(result.uri, {
    mimeType: 'application/pdf',
    UTI: 'com.adobe.pdf',
    dialogTitle: 'Hoá đơn ' + orderId,
  });
}
