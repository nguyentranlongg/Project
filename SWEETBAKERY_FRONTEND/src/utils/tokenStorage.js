/**
 * Lưu token đăng nhập.
 *
 * - Trang khách hàng: localStorage (dùng chung mọi tab, đóng trình duyệt vẫn còn đăng nhập).
 * - Trang quản trị: sessionStorage (riêng từng tab). Nhờ vậy có thể mở admin ở tab này
 *   và nhân viên (kế toán, kho...) ở tab khác mà F5 không bị "nhảy" sang tài khoản kia.
 *
 * Khi đọc: ưu tiên token của tab (sessionStorage), không có thì dùng localStorage.
 */
const ACCESS = "access_token";
const REFRESH = "refresh_token";

const safe = (fn, fallback = null) => {
  try {
    return fn();
  } catch {
    return fallback;
  }
};

/** Tab này đang dùng phiên riêng (đăng nhập trang quản trị)? */
export const isTabSession = () => !!safe(() => sessionStorage.getItem(ACCESS));

export const getAccessToken = () =>
  safe(() => sessionStorage.getItem(ACCESS)) || safe(() => localStorage.getItem(ACCESS));

export const getRefreshToken = () =>
  isTabSession()
    ? safe(() => sessionStorage.getItem(REFRESH))
    : safe(() => localStorage.getItem(REFRESH));

/** Lưu token cho riêng tab hiện tại (dùng khi đăng nhập trang quản trị). */
export const setTabTokens = (accessToken, refreshToken) => {
  safe(() => {
    sessionStorage.setItem(ACCESS, accessToken);
    if (refreshToken) sessionStorage.setItem(REFRESH, refreshToken);
  });
};

/** Cập nhật token sau khi refresh: ghi đúng vào nơi token hiện tại đang nằm. */
export const updateTokens = (accessToken, refreshToken) => {
  const store = isTabSession() ? sessionStorage : localStorage;
  safe(() => {
    store.setItem(ACCESS, accessToken);
    if (refreshToken) store.setItem(REFRESH, refreshToken);
  });
};

/** Xoá token của tab hiện tại (nếu là phiên riêng của tab thì không đụng tới tab khác). */
export const clearTokens = () => {
  if (isTabSession()) {
    safe(() => {
      sessionStorage.removeItem(ACCESS);
      sessionStorage.removeItem(REFRESH);
    });
  } else {
    safe(() => {
      localStorage.removeItem(ACCESS);
      localStorage.removeItem(REFRESH);
    });
  }
};
