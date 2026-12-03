import { request, requestData } from './client';
import type { Category, Order, Pastry, QrPayment, User } from './types';

export * from './types';

// ---------------------------------------------------------------- công khai
export const pastryApi = {
  list: (categoryId?: string) =>
    requestData<Pastry[]>(
      `/pastry-management/api/v1/pastries${categoryId ? `?category=${encodeURIComponent(categoryId)}` : ''}`,
      { auth: false },
    ),
  search: (keyword: string) =>
    requestData<Pastry[]>(`/pastry-management/api/v1/pastries/search?keyword=${encodeURIComponent(keyword)}`, {
      auth: false,
    }),
  get: (id: string) => requestData<Pastry>(`/pastry-management/api/v1/pastries/${encodeURIComponent(id)}`, { auth: false }),
};

export const categoryApi = {
  list: () => requestData<Category[]>('/category-management/api/v1/categories', { auth: false }),
};

// ---------------------------------------------------------------- tài khoản
export const authApi = {
  login: (identifier: string, password: string) =>
    requestData<{ accessToken: string; refreshToken: string }>('/auth-management/api/v1/auth/log-in', {
      method: 'POST',
      body: { identifier, password },
      auth: false,
    }),
  register: (body: {
    firstName: string;
    lastName: string;
    username: string;
    email: string;
    phoneNumber: string;
    address: string;
    password: string;
    confirmPassword: string;
  }) => request('/customer-management/api/v1/customers/register', { method: 'POST', body, auth: false }),
  me: () => requestData<User>('/user-management/api/v1/users/information'),
  updateAddress: (address: string) =>
    requestData<User>('/user-management/api/v1/users/infor', { method: 'PUT', body: { address } }),
};

// ---------------------------------------------------------------- đơn hàng (khách)
export const orderApi = {
  checkout: (items: { pastryId: string; qty: number }[], paymentMethod: 'CASH' | 'VIETQR', address?: string) =>
    request<Order>('/orders/checkout', { method: 'POST', body: { items, paymentMethod, address } }),
  list: () => request<Order[]>('/orders'),
  get: (id: string) => request<Order>(`/orders/${encodeURIComponent(id)}`),
  qr: (id: string) => request<QrPayment>(`/orders/${encodeURIComponent(id)}/qr-payment`),
  cancel: (id: string, lyDoHuy: string) =>
    request<Order>(`/orders/${encodeURIComponent(id)}/cancel`, { method: 'PUT', body: { lyDoHuy } }),
};

// ---------------------------------------------------------------- VNPay
export const vnpayApi = {
  /** Tạo giao dịch VNPay; đơn hàng chỉ được tạo sau khi thanh toán thành công (mã đơn = txnRef). */
  create: (items: { pastryId: string; qty: number }[], address: string, appReturnUrl: string) =>
    request<{ paymentUrl: string; txnRef: string }>('/payments/vnpay/create', {
      method: 'POST',
      body: { items, address, paymentMethod: 'VNPAY', appReturnUrl },
    }),
};

// ---------------------------------------------------------------- chat AI
export type ChatTurn = { role: 'user' | 'bot'; text: string };
export const chatApi = {
  send: (message: string, history: ChatTurn[]) =>
    request<{ reply: string }>('/api/chat', { method: 'POST', body: { message, history }, auth: false, timeoutMs: 60000 }),
};

// ---------------------------------------------------------------- nhân viên