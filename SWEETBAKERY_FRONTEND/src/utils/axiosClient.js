import axios from "axios";
import { getAccessToken, getRefreshToken, updateTokens, clearTokens } from "./tokenStorage";
import { API_BASE_URL } from "./apiBase";

const axiosClient = axios.create({
  baseURL: API_BASE_URL,
  headers: {
    "Content-Type": "application/json",
  },
});

// --- NEW: axios riêng để gọi refresh (không có interceptor request) ---
const refreshClient = axios.create({
  baseURL: API_BASE_URL,
  headers: {
    "Content-Type": "application/json",
  },
});

// === BIẾN TOÀN CỤC CHO REFRESH TOKEN ===
let isRefreshing = false;
let failedQueue = [];

const processQueue = (error, token = null) => {
  failedQueue.forEach((prom) => {
    if (error) {
      prom.reject(error);
    } else {
      prom.resolve(token);
    }
  });
  failedQueue = [];
};

// 1. Request interceptor: gắn access_token
axiosClient.interceptors.request.use((config) => {
  const token = getAccessToken();
  if (token) {
    config.headers.Authorization = `Bearer ${token}`;
  }
  return config;
});

// 2. Response interceptor: bắt 401 → tự refresh
axiosClient.interceptors.response.use(
  (response) => response,
  async (error) => {
    const originalRequest = error.config;

    // nếu request là call tới refresh endpoint thì không retry tiếp
    if (originalRequest?.url?.includes("/auth-management/api/v1/auth/refresh")) {
      return Promise.reject(error);
    }

    if (error.response?.status === 401 && !originalRequest._retry) {
      if (isRefreshing) {
        // Đang có thằng khác refresh → xếp hàng chờ
        return new Promise((resolve, reject) => {
          failedQueue.push({ resolve, reject });
        })
          .then((token) => {
            originalRequest.headers.Authorization = `Bearer ${token}`;
            return axiosClient(originalRequest);
          })
          .catch((err) => Promise.reject(err));
      }

      originalRequest._retry = true;
      isRefreshing = true;

      const refreshToken = getRefreshToken();

      try {
        const rs = await refreshClient.post(
          "/auth-management/api/v1/auth/refresh",
          { refreshToken }
        );

        const { accessToken, refreshToken: newRefreshToken } = rs.data.data;

        updateTokens(accessToken, newRefreshToken);

        axiosClient.defaults.headers.common[
          "Authorization"
        ] = `Bearer ${accessToken}`;
        originalRequest.headers.Authorization = `Bearer ${accessToken}`;

        processQueue(null, accessToken);
        return axiosClient(originalRequest);
      } catch (refreshError) {
        processQueue(refreshError, null);
        clearTokens();

        try {
          localStorage.removeItem("cart");
          localStorage.removeItem("local_orders");
          window.dispatchEvent(new CustomEvent("cart_update"));
        } catch (e) {
          console.warn("Failed to clear local storage on 401", e);
        }

        if (window.location.pathname !== "/login") {
          window.location.href = "/login";
        }

        return Promise.reject(refreshError);
      } finally {
        isRefreshing = false;
      }
    }

    // Các lỗi khác (400, 403, 500, ...) => trả về cho caller xử lý
    return Promise.reject(error);
  }
);

export default axiosClient;
