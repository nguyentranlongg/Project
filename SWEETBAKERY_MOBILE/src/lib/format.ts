import type { Order, Role, User } from '@/api';
import { colors } from '@/constants/theme';

export function money(v: number | null | undefined): string {
  if (v == null || Number.isNaN(v)) return 'Liên hệ';
  return `${Math.round(v).toLocaleString('vi-VN')}đ`;
}

export function dateTime(s?: string | null): string {
  if (!s) return '';
  const d = new Date(s);
  if (Number.isNaN(d.getTime())) return s;
  const p = (n: number) => String(n).padStart(2, '0');
  return `${p(d.getDate())}/${p(d.getMonth() + 1)}/${d.getFullYear()} ${p(d.getHours())}:${p(d.getMinutes())}`;
}

export function fullName(u?: User | null): string {
  if (!u) return '';
  const n = `${u.lastName ?? ''} ${u.firstName ?? ''}`.trim();
  return n || u.username || u.email || '';
}

export const roleNames = (roles?: Role[]) =>
  (roles ?? []).map((r) => (typeof r === 'string' ? r : r?.name)).filter(Boolean) as string[];

export const STAFF_ROLES = ['ADMIN', 'EMPLOYEE', 'SALES', 'IMPORT_STAFF', 'INVENTORY_MANAGER', 'ACCOUNTANT'];

export function paymentMethodKey(m?: string | null) {
  const k = String(m ?? '').trim().toUpperCase().replace(/[-\s]/g, '_');
  if (k.includes('QR') || k.includes('TRANSFER')) return 'VIETQR';
  if (k.includes('VNPAY') || k === 'VN_PAY') return 'VNPAY';
  return k || 'CASH';
}

export function paymentMethodLabel(m?: string | null) {
  switch (paymentMethodKey(m)) {
    case 'VIETQR':
      return 'Chuyển khoản (VietQR)';
    case 'VNPAY':
      return 'VNPay';
    case 'CASH':
      return 'Tiền mặt';
    default:
      return m ?? '';
  }
}

const STATUS: Record<string, { label: string; color: string; bg: string }> = {
  PENDING: { label: 'Chờ xử lý', color: colors.warning, bg: colors.warningSoft },
  PAID: { label: 'Đã thanh toán', color: colors.info, bg: colors.infoSoft },
  CONFIRMED: { label: 'Đã xác nhận', color: colors.info, bg: colors.infoSoft },
  COMPLETED: { label: 'Hoàn thành', color: colors.success, bg: colors.successSoft },
  REFUND_PENDING: { label: 'Chờ hoàn tiền', color: colors.danger, bg: colors.dangerSoft },
  CANCELLED: { label: 'Đã huỷ', color: colors.textMuted, bg: '#F1ECE6' },
};

export const orderStatus = (s?: string | null) =>
  STATUS[String(s ?? '').toUpperCase()] ?? { label: s ?? '', color: colors.textMuted, bg: '#F1ECE6' };

/** Khớp backend InvoiceServiceImpl.isPaid */
export function isOrderPaid(o?: Order | null) {
  if (!o) return false;
  const p = String(o.paymentStatus ?? '').toUpperCase();
  const s = String(o.trangThai ?? '').toUpperCase();
  return p === 'PAID' || s === 'PAID' || s === 'COMPLETED';
}

/** Đơn chuyển khoản chưa được xác nhận nhận tiền */
export function needsQrConfirm(o?: Order | null) {
  if (!o) return false;
  const s = String(o.trangThai ?? '').toUpperCase();
  return (
    paymentMethodKey(o.paymentMethod) === 'VIETQR' &&
    String(o.paymentStatus ?? '').toUpperCase() !== 'PAID' &&
    s !== 'CANCELLED' &&
    s !== 'COMPLETED' &&
    s !== 'REFUND_PENDING'
  );
}
