# SweetBakery

Hệ thống quản lý và bán bánh gồm 3 phần:

| Thư mục | Công nghệ | Cổng |
|---|---|---|
| `SWEETBAKERY_BACKEND` | Spring Boot 3, Java 21, MySQL/MariaDB, Redis | 8082 |
| `SWEETBAKERY_FRONTEND` | React + Vite | 5173 |
| `SWEETBAKERY_MOBILE` | Expo (React Native) | Expo Go |

Bản demo trực tuyến (không cần cài gì): https://sweetbakery-ten.vercel.app

> Backend chạy trên gói miễn phí của Render, tự ngủ sau 15 phút không dùng. Lần truy cập đầu tiên có thể phải chờ 1–2 phút.

---

## 1. Cài phần mềm cần thiết

- **Java 21** (JDK)
- **MySQL hoặc MariaDB**, chạy ở cổng 3306
- **Redis**, chạy ở cổng 6379 (dùng cho OTP)
- **Node.js** bản 20 trở lên (cho web và mobile)
- **Git**

Trên macOS:

```bash
brew install openjdk@21 mariadb redis node
brew services start mariadb
brew services start redis
```

## 2. Lấy code

```bash
git clone https://github.com/nguyentranlongg/Project.git
cd Project
git checkout main
```

## 3. Tạo user cho database

```bash
sudo mysql -u root
```

```sql
CREATE USER 'bakery'@'localhost' IDENTIFIED BY 'bakery123';
GRANT ALL PRIVILEGES ON bakery_data.* TO 'bakery'@'localhost';
FLUSH PRIVILEGES;
```

### Nhập dữ liệu mẫu (bắt buộc, nếu không web sẽ trống)

File `data.sql` của backend chỉ nạp vai trò và quyền. Toàn bộ dữ liệu mẫu (bánh, danh mục, đơn hàng, kho, tài khoản…) nằm trong `SWEETBAKERY_BACKEND/sql/bakery_data_full.sql`. Chạy lệnh sau ở thư mục gốc `Project`:

```bash
mysql -u bakery -pbakery123 -e "CREATE DATABASE IF NOT EXISTS bakery_data CHARACTER SET utf8mb4"
mysql -u bakery -pbakery123 bakery_data < SWEETBAKERY_BACKEND/sql/bakery_data_full.sql
```

> File này xoá và tạo lại các bảng, nên chỉ chạy khi muốn đưa database về đúng dữ liệu mẫu.

## 4. Tạo file cấu hình `.env`

File `.env` chứa mật khẩu và API key nên **không có trên GitHub**. Bạn phải tự tạo file `SWEETBAKERY_BACKEND/.env`. Nên xin bản sao từ người quản lý dự án và gửi riêng, **không commit file này**.

```env
JWT_SECRET=
ADMIN_USERNAME=
ADMIN_PASSWORD=
ADMIN_GMAIL=
ADMIN_GMAIL_PASSWORD=
GEMINI_API_KEY=

DB_USERNAME=bakery
DB_PASSWORD=bakery123

# Thanh toán chuyển khoản VietQR
VIETQR_BANK_ID=
VIETQR_ACCOUNT_NUMBER=
VIETQR_ACCOUNT_NAME=

# VNPay: để true sẽ dùng cổng thanh toán giả lập, không cần tài khoản VNPay thật
VNPAY_DEMO_MODE=true
VNPAY_TMN_CODE=
VNPAY_HASH_SECRET=

# Đăng nhập bằng Google
GOOGLE_CLIENT_ID=
GOOGLE_CLIENT_SECRET=
```

Nếu muốn đăng nhập Google trên web, tạo thêm file `SWEETBAKERY_FRONTEND/.env.local`:

```env
VITE_GOOGLE_CLIENT_ID=
```

> Không sửa file trong thư mục `target/`. Thư mục này bị ghi đè mỗi lần build, mọi cấu hình phải đặt trong `.env`.

## 5. Chạy chương trình

Mở mỗi phần trong một cửa sổ terminal riêng.

### Backend

```bash
cd SWEETBAKERY_BACKEND
./mvnw spring-boot:run
```

Thấy dòng `Started SweetbakeryBackendApplication` là backend đã chạy ở http://localhost:8082.

### Web

```bash
cd SWEETBAKERY_FRONTEND
npm install
npm run dev
```

Mở http://localhost:5173. Web tự gọi backend ở `http://localhost:8082`. Muốn trỏ sang backend khác thì đặt biến `VITE_API_URL`.

### Mobile

```bash
cd SWEETBAKERY_MOBILE
npm install
npx expo start
```

Mở app **Expo Go** trên điện thoại rồi quét mã QR. Điện thoại và máy tính phải dùng **chung mạng Wi-Fi**.

## 6. Lỗi thường gặp

| Lỗi | Cách xử lý |
|---|---|
| `Port 8082 was already in use` | `lsof -ti:8082 \| xargs kill` rồi chạy lại |
| `Access denied for user` (MySQL) | Kiểm tra lại bước 3 và `DB_USERNAME`/`DB_PASSWORD` trong `.env` |
| Không gửi hoặc không xác thực được OTP | Redis chưa chạy: `brew services start redis` |
| Mobile không gọi được API | Kiểm tra điện thoại và máy tính có cùng Wi-Fi không, và backend đã chạy chưa |
| `./mvnw: Permission denied` | `chmod +x mvnw` |
| Web chạy nhưng không có bánh hay đơn hàng | Chưa nhập dữ liệu mẫu, xem mục 3 |
| `Unknown collation` khi nhập dữ liệu | Dùng MySQL 8 trở lên hoặc MariaDB 10.6 trở lên |
