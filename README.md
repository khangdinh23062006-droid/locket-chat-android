# Orbit

Đồ án ứng dụng Android chia sẻ khoảnh khắc và trò chuyện.

## Cấu trúc

- android/ chứa ứng dụng Android Java.
- backend/ chứa REST API, Socket.IO và cấu hình MySQL.
- docs/ chứa hướng dẫn các chức năng.
- [Kiến trúc chat](KIEN_TRUC_CHAT.md).
- [Kế hoạch dự án](KE_HOACH_DU_AN.md).
- [Quy trình phát triển](QUY_TRINH_PHAT_TRIEN.md).

## Chạy dự án

Cài thư viện backend bằng npm install trong backend/, cấu hình database theo mã nguồn và chạy npm start.
Mở android/ trong Android Studio, cấu hình Android SDK và chạy trên thiết bị.
Đọc tài liệu trong docs/ để thực hiện migration và cấu hình từng chức năng.
Địa chỉ backend phải phù hợp với thiết bị thử nghiệm.

## Sử dụng AI

Dự án có sử dụng ChatGPT/Codex để hỗ trợ xây dựng và chỉnh sửa giao diện, chức năng chat, gọi thoại/video, lịch ảnh, đổi màu cuộc trò chuyện, sửa lỗi và viết kiểm tra.
Nhóm cần đối chiếu mã đã tích hợp, bổ sung phạm vi sử dụng các công cụ khác nếu có và bảo đảm thành viên phụ trách giải thích được phần mã khi vấn đáp.
Tài liệu AG Kit được giữ trong docs/tools/ theo nguồn gốc ban đầu.

## Kiểm thử và giới hạn

Chạy npm test trong backend/ và tác vụ :app:testDebugUnitTest trong Android.
Các chức năng gọi điện, thông báo nền và truy cập backend cần kiểm thử trên thiết bị thực tế với cấu hình mạng tương ứng.
Việc có mã nguồn hoặc unit test đạt chưa chứng minh mọi chức năng đã hoạt động đầy đủ khi demo.

## Backend setup (Windows)

1. Install Node.js and MySQL. Create the `locket_chat_db` database using the SQL setup files in `backend/database` if the project includes them.
2. Open PowerShell in the `backend` folder and install dependencies with `npm install`.
3. Copy the example environment file with `Copy-Item .env.example .env`.
4. Edit `.env` for the local MySQL account and use a private random value for `JWT_SECRET`. The `.env` file is ignored by Git and must remain on the developer machine.
5. Start the API with `npm start`. The API uses port 5000 by default.

### Optional TURN for local call testing

The backend can start a local TURN relay for testing devices on the same trusted Wi-Fi network. In `backend/.env`, set `LOCAL_TURN_ENABLED=true` and replace `LOCAL_TURN_RELAY_IP` with the computer's current LAN IPv4 address. Do not commit the actual `.env` file, passwords, or machine-specific IP address. Leave TURN disabled when not testing locally. This local relay is for development only and is not configured as an internet-facing production TURN service. Allow UDP port 3478 and the relay port range configured in `backend/src/local-turn.js` through the local firewall if needed.

