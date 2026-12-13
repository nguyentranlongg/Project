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

Trên Windows (PowerShell):

```powershell
winget install EclipseAdoptium.Temurin.21.JDK
winget install Oracle.MySQL
winget install OpenJS.NodeJS.LTS
winget install Git.Git
```

- Cài xong, **đóng và mở lại PowerShell** để nhận các lệnh mới.
- **MySQL:** có thể dùng XAMPP hoặc Laragon thay cho bản cài riêng.
- **Redis** không có bản chính thức cho Windows. Chọn một trong các cách:
  - Có Docker Desktop: `docker run -d --name redis -p 6379:6379 redis`
  - Cài [Memurai](https://www.memurai.com/) (bản tương thích Redis cho Windows)
  - Dùng WSL: `wsl --install`, rồi trong Ubuntu chạy `sudo apt install redis-server && sudo service redis-server start`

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

Trên Windows: `& $mysql -u root -p`. Biến `$mysql` được giải thích trong phần [Windows](#windows-powershell) bên dưới. Với XAMPP thì root không có mật khẩu: dùng `-u root` và bỏ `-p`.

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

#### Windows (PowerShell)

Trên Windows, lệnh `mysql` thường **không có trong PATH**, và PowerShell không hỗ trợ dấu `<` để nhập file. Vì vậy phải chỉ đường dẫn đầy đủ tới `mysql.exe` và dùng `source`:

```powershell
# Sửa đường dẫn cho đúng với máy bạn
$mysql = "C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe"

& $mysql -u bakery -pbakery123 -e "CREATE DATABASE IF NOT EXISTS bakery_data CHARACTER SET utf8mb4"
& $mysql -u bakery -pbakery123 --default-character-set=utf8mb4 bakery_data -e "source SWEETBAKERY_BACKEND/sql/bakery_data_full.sql"
```

Đường dẫn `mysql.exe` thường gặp:

| Cài bằng | Đường dẫn |
|---|---|
| MySQL Installer | `C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe` (số phiên bản có thể khác) |
| XAMPP | `C:\xampp\mysql\bin\mysql.exe` |
| Laragon | `C:\laragon\bin\mysql\mysql-<phiên bản>\bin\mysql.exe` |

Không biết nằm ở đâu thì tìm bằng:

```powershell
Get-ChildItem C:\ -Recurse -Filter mysql.exe -ErrorAction SilentlyContinue | Select-Object FullName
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

Trên Windows (PowerShell):

```powershell
cd SWEETBAKERY_BACKEND
.\mvnw.cmd spring-boot:run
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
| `Port 8082 was already in use` | macOS: `lsof -ti:8082 \| xargs kill`. Windows: `netstat -ano \| findstr :8082` để lấy số PID, rồi `taskkill /PID <PID> /F` |
| Windows: `mysql is not recognized` | Dùng đường dẫn đầy đủ tới `mysql.exe`, xem mục [Windows](#windows-powershell) |
| Windows: `JAVA_HOME not found` khi chạy `mvnw.cmd` | Cài JDK 21 rồi mở lại PowerShell, hoặc đặt biến môi trường `JAVA_HOME` trỏ tới thư mục JDK |
| Windows: `npm ... running scripts is disabled` | `Set-ExecutionPolicy -Scope CurrentUser RemoteSigned` |
| `Access denied for user` (MySQL) | Kiểm tra lại bước 3 và `DB_USERNAME`/`DB_PASSWORD` trong `.env` |
| Không gửi hoặc không xác thực được OTP | Redis chưa chạy: `brew services start redis` |
| Mobile không gọi được API | Kiểm tra điện thoại và máy tính có cùng Wi-Fi không, và backend đã chạy chưa |
| `./mvnw: Permission denied` | `chmod +x mvnw` |
| Web chạy nhưng không có bánh hay đơn hàng | Chưa nhập dữ liệu mẫu, xem mục 3 |
| `Unknown collation` khi nhập dữ liệu | Dùng MySQL 8 trở lên hoặc MariaDB 10.6 trở lên |
