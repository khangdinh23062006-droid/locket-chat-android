# Chạy thử thông báo Orbit

1. Trong Firebase Console, đăng ký ứng dụng Android với package `com.fpt.locketchat`. Đặt cấu hình tải về tại `android/app/google-services.json`, rồi sync Gradle và build lại.
2. Tại backend, chạy `npm ci`. Dùng database của Orbit và chạy `database/migrations/002_push_devices.sql`.
3. Bật Firebase Cloud Messaging API cho cùng project. Trên máy chạy server, đặt biến `GOOGLE_APPLICATION_CREDENTIALS` trỏ đến file tài khoản dịch vụ có quyền gửi FCM, lưu bên ngoài repo. Bổ sung `ORBIT_PUSH_ENABLED=true` trong `backend/.env` và khởi động lại server.
4. Dùng điện thoại Android có Google Play services hoặc Pixel 4 với system image Google Play. Đăng nhập B và cho phép thông báo. Có thể bật/tắt riêng kênh ảnh và tin nhắn trong Cài đặt Android → Ứng dụng → Orbit → Thông báo.
5. Đưa Orbit về nền trên thiết bị B. Từ thiết bị hoặc phiên khác, A gửi ảnh rồi gửi tin nhắn cho B. Chạm thông báo ảnh để mở ảnh tương ứng, kiểm tra widget và chạm thông báo chat để mở hội thoại. Đăng xuất B rồi lặp lại để kiểm tra thiết bị không hiển thị nội dung của B.
