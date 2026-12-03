export type Pastry = {
  id: string;
  name: string;
  price: number | null;
  description?: string | null;
  imageUrl?: string | null;
  stockQuantity?: number;
  status?: string;
  categoryId?: string;
  categoryName?: string;
};

export type Category = { id: string; name: string; active?: boolean };

export type Role = { name: string } | string;

export type User = {
  id: string;
  firstName?: string | null;
  lastName?: string | null;
  username?: string | null;
  email?: string | null;
  phoneNumber?: string | null;
  address?: string | null;
  roles?: Role[];
};

export type OrderItem = {
  id?: string;
  pastryId?: string;
  name: string;
  qty: number;
  price?: number | null;
  image?: string | null;
};

export type Order = {
  id: string;
  ngayDatHang?: string;
  tongTien: number;
  paymentMethod?: string | null;
  paymentStatus?: string | null;
  trangThai?: string | null;
  customerName?: string | null;
  customerAddress?: string | null;
  lyDoHuy?: string | null;
  items?: OrderItem[];
};

export type QrPayment = {
  orderId: string;
  paymentUrl: string;
  amount: number;
  accountName?: string;
  accountNumber?: string;
  bankId?: string;
  addInfo?: string;
};
