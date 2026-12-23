# Orbit

Ứng dụng Android chia sẻ khoảnh khắc và trò chuyện, gồm backend REST API, Socket.IO và cơ sở dữ liệu MySQL.

## Tính năng chính

- Chia sẻ ảnh và xem khoảnh khắc của bạn bè.
- Nhắn tin cá nhân và nhóm, gửi tệp đính kèm và tin nhắn thoại.
- Gọi thoại, gọi video và xem lịch sử trò chuyện.
- Hồ sơ cá nhân, lịch ảnh và tùy chỉnh màu cuộc trò chuyện.

> Một số tính năng cần backend, cơ sở dữ liệu hoặc cấu hình thiết bị phù hợp. Hãy kiểm thử trên môi trường thực tế trước khi trình diễn.

## Cấu trúc repository

```text
android/    Ứng dụng Android viết bằng Java
backend/    REST API, Socket.IO và dịch vụ hỗ trợ cuộc gọi
backend/database/ Lược đồ và migration MySQL
docs/       Tài liệu chức năng và hướng dẫn dự án
```

Tài liệu liên quan:

- [Kiến trúc chat](KIEN_TRUC_CHAT.md)
- [Kế hoạch dự án](KE_HOACH_DU_AN.md)
- [Quy trình phát triển](QUY_TRINH_PHAT_TRIEN.md)

## Yêu cầu môi trường

- Android Studio và Android SDK tương thích với cấu hình trong `android/`.
- JDK tương thích với Android Gradle Plugin của dự án.
- Node.js và npm.
- MySQL.

## Chạy backend trên Windows

Mở PowerShell tại thư mục `backend`:

```powershell
npm install
Copy-Item .env.example .env
```

Mở `backend/.env`, cập nhật thông tin kết nối MySQL và thay `JWT_SECRET` bằng một chuỗi bí mật riêng. Tạo cơ sở dữ liệu `locket_chat_db`, sau đó nạp lược đồ và các migration có trong `backend/database/` theo thứ tự. Không đưa file `.env` lên GitHub vì file này chứa cấu hình riêng của máy.

Khởi chạy API:

```powershell
npm start
```

Backend mặc định chạy cổng `5000`. Thiết bị Android phải truy cập được địa chỉ máy chạy backend. Khi thử trên điện thoại hoặc máy ảo, cập nhật địa chỉ backend trong cấu hình Android cho đúng môi trường mạng. `localhost` trên điện thoại trỏ về chính điện thoại, không phải máy tính chạy backend.

### TURN tùy chọn khi thử cuộc gọi trong mạng nội bộ

TURN cục bộ được tắt mặc định trong `.env.example`. Để thử các thiết bị trên cùng mạng Wi-Fi, bật `LOCAL_TURN_ENABLED=true` trong file `.env` và thay `LOCAL_TURN_RELAY_IP` bằng địa chỉ IPv4 nội bộ hiện tại của máy chạy backend. Mở các cổng UDP cần thiết theo cấu hình trong `backend/src/local-turn.js` nếu firewall chặn kết nối.

Thiết lập này dành cho phát triển và thử nghiệm trong mạng tin cậy, không phải cấu hình TURN triển khai công khai. Không commit file `.env`, địa chỉ IP riêng hoặc mật khẩu lên GitHub.

## Chạy ứng dụng Android

1. Mở thư mục `android/` bằng Android Studio.
2. Chờ Gradle đồng bộ và cài Android SDK nếu IDE yêu cầu.
3. Chọn máy ảo hoặc thiết bị Android đã bật USB debugging.
4. Cập nhật địa chỉ backend cho thiết bị thử nghiệm và bảo đảm backend đang chạy.
5. Chạy cấu hình `app` từ Android Studio.

## Kiểm thử

Backend:

```powershell
cd backend
npm test
```

Android, chạy từ thư mục `android/`:

```powershell
.\gradlew.bat :app:testDebugUnitTest
```

Kiểm thử cuộc gọi thoại/video, thông báo nền, quyền camera/micro và kết nối mạng trên thiết bị thật. Kết quả unit test không tự xác nhận toàn bộ tính năng hoạt động đúng trong mọi cấu hình.

## Tài liệu và ghi nhận

### Tài liệu tham khảo

- `KIEN_TRUC_CHAT.md` mô tả kiến trúc chat.
- `KE_HOACH_DU_AN.md` trình bày kế hoạch dự án.
- `QUY_TRINH_PHAT_TRIEN.md` ghi lại quy trình phát triển.
- `backend/database/schema.sql` định nghĩa cấu trúc cơ sở dữ liệu ban đầu.
- `backend/database/migrations/` chứa các migration cơ sở dữ liệu.
- `docs/` chứa tài liệu chi tiết cho các chức năng.

Trước khi bàn giao, chạy các lệnh kiểm thử ở mục [Kiểm thử](#kiểm-thử) và kiểm tra các luồng chính trên thiết bị phù hợp. Kết quả kiểm thử cần được xem xét cùng với cấu hình backend và mạng thực tế.
