// Địa chỉ backend: đặt VITE_API_URL khi deploy (vd: https://sweetbakery-api.onrender.com)
export const API_BASE_URL = (import.meta.env.VITE_API_URL || "http://localhost:8082").replace(/\/$/, "");
