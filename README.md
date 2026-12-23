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
