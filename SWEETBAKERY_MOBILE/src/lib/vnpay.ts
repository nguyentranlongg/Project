import * as Linking from 'expo-linking';
import * as WebBrowser from 'expo-web-browser';

import { vnpayApi } from '@/api';

export type VnpayResult =
  | { status: 'success'; orderId: string }
  | { status: 'failed'; orderId?: string; code?: string }
  | { status: 'cancelled' };

/** Đọc kết quả backend gắn vào deep link: ...payment-result?status=success&orderId=...&code=00 */
export function parseVnpayReturn(url: string): VnpayResult {
  const { queryParams } = Linking.parse(url);
  const get = (k: string) => {
    const v = queryParams?.[k];
    return Array.isArray(v) ? v[0] : v ?? undefined;
  };
  const status = get('status');
  const orderId = get('orderId');
  if (status === 'success' && orderId) return { status: 'success', orderId };
  return { status: 'failed', orderId, code: get('code') };
}

/**
 * Thanh toán VNPay:
 * 1. Backend tạo giao dịch + URL thanh toán (kèm deep link quay về app).
 * 2. Mở trang VNPay trong trình duyệt trong app.
 * 3. VNPay -> backend /payments/vnpay/return (kiểm tra chữ ký, tạo đơn) -> chuyển về deep link -> trình duyệt tự đóng.
 */
export async function payWithVnpay(items: { pastryId: string; qty: number }[], address: string): Promise<VnpayResult> {
  const appReturnUrl = Linking.createURL('payment-result');
  const { paymentUrl } = await vnpayApi.create(items, address, appReturnUrl);
  if (!paymentUrl) throw new Error('Không tạo được liên kết thanh toán VNPay.');

  const result = await WebBrowser.openAuthSessionAsync(paymentUrl, appReturnUrl);
  if (result.type === 'success') return parseVnpayReturn(result.url);
  return { status: 'cancelled' };
}

/** Mô tả mã lỗi VNPay thường gặp */
export function vnpayMessage(code?: string) {
  switch (code) {
    case '24':
      return 'Bạn đã huỷ giao dịch.';
    case '11':
      return 'Hết thời gian thanh toán, vui lòng thử lại.';
    case '51':
      return 'Tài khoản không đủ số dư.';
    case '65':
      return 'Tài khoản vượt quá hạn mức giao dịch trong ngày.';
    case '75':
      return 'Ngân hàng đang bảo trì.';
    case '79':
    case '13':
      return 'Nhập sai mật khẩu / OTP quá số lần quy định.';
    default:
      return 'Thanh toán không thành công. Bạn chưa bị trừ tiền.';
  }
}
