import axiosClient from "./axiosClient";

// Khớp với điều kiện ở backend (InvoiceServiceImpl.isPaid)
export function canExportInvoice(order) {
  if (!order) return false;
  const payment = String(order.paymentStatus || "").toUpperCase();
  const status = String(order.trangThai || "").toUpperCase();
  return payment === "PAID" || status === "PAID" || status === "COMPLETED";
}

/**
 * Tải hoá đơn PDF.
 * @param {string} orderId
 * @param {"customer"|"staff"} scope  customer: /orders/{id}/invoice, staff: /admin/api/v1/orders/{id}/invoice
 */
export async function downloadInvoice(orderId, scope = "customer") {
  const url =
    scope === "staff" ? `/admin/api/v1/orders/${orderId}/invoice` : `/orders/${orderId}/invoice`;
  try {
    const res = await axiosClient.get(url, { responseType: "blob" });
    const blobUrl = URL.createObjectURL(new Blob([res.data], { type: "application/pdf" }));
    const a = document.createElement("a");
    a.href = blobUrl;
    a.download = `hoa-don-${orderId}.pdf`;
    document.body.appendChild(a);
    a.click();
    a.remove();
    setTimeout(() => URL.revokeObjectURL(blobUrl), 1000);
  } catch (err) {
    // Lỗi trả về dạng blob -> đọc ra JSON để lấy message
    let message = "Không xuất được hoá đơn. Vui lòng thử lại.";
    const data = err?.response?.data;
    if (data instanceof Blob) {
      try {
        message = JSON.parse(await data.text())?.message || message;
      } catch {
        /* giữ message mặc định */
      }
    }
    throw new Error(message);
  }
}
