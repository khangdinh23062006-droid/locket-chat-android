# Chạy thử thông báo Orbit

1. Trong Firebase Console, đăng ký ứng dụng Android với package `com.fpt.locketchat`. Đặt cấu hình tải về tại `android/app/google-services.json`, rồi sync Gradle và build lại.
2. Tại backend, chạy `npm ci`. Cấu hình `.env`, sau đó chạy `npm run db:setup` cho database mới hoặc `npm run db:migrate` cho database đã có; bảng push được cập nhật cùng các migration khác.
3. Bật Firebase Cloud Messaging API cho cùng project. Trên máy chạy server, đặt biến `GOOGLE_APPLICATION_CREDENTIALS` trỏ đến file tài khoản dịch vụ có quyền gửi FCM, lưu bên ngoài repo. Bổ sung `ORBIT_PUSH_ENABLED=true` trong `backend/.env` và khởi động lại server.
4. Dùng điện thoại Android có Google Play services hoặc Pixel 4 với system image Google Play. Đăng nhập B và cho phép thông báo. Có thể bật/tắt riêng kênh ảnh và tin nhắn trong Cài đặt Android → Ứng dụng → Orbit → Thông báo.
5. Đưa Orbit về nền trên thiết bị B. Từ thiết bị hoặc phiên khác, A gửi ảnh rồi gửi tin nhắn cho B. Chạm thông báo ảnh để mở ảnh tương ứng, kiểm tra widget và chạm thông báo chat để mở hội thoại. Đăng xuất B rồi lặp lại để kiểm tra thiết bị không hiển thị nội dung của B.

Backend hiện ghi `notification_jobs` trong cùng transaction với tin/ảnh/hẹn gặp. Worker tự chạy khi `npm start`, giữ job khi FCM lỗi tạm, khôi phục lease bị bỏ dở sau 2 phút và thử lại khi restart. Giao ít nhất một lần; client cần gộp cùng ID. `npm run jobs:status` xem số job, `npm run jobs:retry` đưa job chưa được giữ về trạng thái sẵn sàng.

Kiểm tra cấu hình trước bằng `npm run test:fcm`: đặt `GOOGLE_APPLICATION_CREDENTIALS` và `ORBIT_TEST_FCM_TOKEN` trong môi trường cục bộ. Đây là dry-run, không gửi notification tới thiết bị. Muốn gửi thật, thêm `ORBIT_TEST_FCM_OWNER`, `ORBIT_TEST_FCM_CONVERSATION`, `ORBIT_TEST_FCM_MESSAGE` tương ứng tài khoản thử, rồi chạy `npm run test:fcm -- --send`. Không đưa token hoặc file service account vào Git.

Người dùng hiện chưa có cấu hình Firebase. Đã test lỗi SDK/queue bằng giả lập và MySQL thật; nghiệm thu gửi/nhận FCM trên thiết bị còn chờ cấu hình bên ngoài này.
