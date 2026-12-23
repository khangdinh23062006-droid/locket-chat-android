# Gọi thoại và video
Mở một cuộc trò chuyện và chọn Gọi thoại hoặc Gọi video. Gọi nhóm hỗ trợ tối đa 6 người.
Video mặc định 360p 15 fps, có lựa chọn 240p. Đây là kết nối mesh, nhóm đông tăng tải thiết bị.
Ứng dụng phải có quyền micro, camera khi gọi video và quyền thông báo để nhận cuộc gọi đến.
Cuộc gọi hiện kết thúc khi rời màn hình gọi. Chưa hỗ trợ duy trì cuộc gọi nền.
## Firebase cho thông báo khi app không mở
Đăng ký ứng dụng Android com.fpt.locketchat trong dự án Firebase.
Đặt google-services.json tải từ Firebase vào android/app/google-services.json rồi build lại.
Bật ORBIT_PUSH_ENABLED=true trên backend và cấu hình GOOGLE_APPLICATION_CREDENTIALS trỏ đến khóa service account của cùng dự án.
Không commit khóa service account. Khởi động lại backend, đăng nhập lại để đăng ký token thiết bị.
Máy ảo cần bản Android có Google Play Services. Không nhận push khi ứng dụng bị Buộc dừng.
Chưa cấu hình Firebase thì cuộc gọi đến chỉ hiện khi app có kết nối Socket.io và được phép hiển thị thông báo.
## Kết nối
Hiện dùng STUN, chưa cấu hình TURN. Một số mạng di động, NAT hoặc tường lửa cần TURN để kết nối.
Hai máy ảo trên cùng máy có thể tranh chấp webcam/micro, hãy test âm thanh bằng tai nghe hoặc hai thiết bị thật.
## Kiểm chứng
Đã có bài kiểm tra backend cho thành viên, chuyển tín hiệu và từ chối lời mời.
Cần kiểm thử đầu cuối với hai thiết bị trước khi dùng thực tế.

Cấu hình TURN trong backend/.env bằng máy chủ TURN bạn quản lý hoặc tài khoản nhà cung cấp.
TURN_URLS=turn:YOUR_SERVER:3478?transport=udp,turn:YOUR_SERVER:3478?transport=tcp
TURN_USERNAME=YOUR_USERNAME
TURN_PASSWORD=YOUR_PASSWORD
Backend chỉ gửi cấu hình này cho thành viên đã được phép tham gia cuộc gọi.
Dùng thông tin có thời hạn ngắn khi triển khai thật. Không commit .env chứa mật khẩu.
Khởi động lại backend sau khi cấu hình và cài APK mới trên cả hai máy.

Chế độ test không Firebase: ứng dụng chạy dịch vụ remoteMessaging với thông báo thường trực để giữ Socket.io. Sau khi đăng nhập, cấp quyền thông báo. Dịch vụ chỉ chờ tín hiệu, không tự bật micro/camera. Android có thể dừng dịch vụ. Buộc dừng app chặn nhận cuộc gọi đến cho đến khi mở lại. Đây chưa thay thế FCM cho bản phát hành. Cấu hình TURN local phụ thuộc IP Wi-Fi và các thiết bị phải truy cập được địa chỉ đó.
