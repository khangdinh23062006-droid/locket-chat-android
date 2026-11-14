# Orbit: lộ trình chuyển đổi

Orbit là ứng dụng kết nối và cộng tác dành cho sinh viên. Ba chức năng trọng tâm:
bảng tin, cộng đồng (Không gian) và trò chuyện. Mỗi đợt là một thay đổi độc lập
để kiểm tra trên máy ảo và commit trước khi sang phần tiếp theo.

## Đợt 1: Nhận diện và đăng nhập/đăng ký

- Tên hiển thị Orbit, biểu tượng vector quỹ đạo dùng cho màn hình đăng nhập và launcher.
- Nền sáng `#F6F7FB`, indigo `#4F46E5`, chữ xanh đen `#18223B`.
- Theme và style ô nhập riêng; các màn hình cũ tiếp tục dùng theme hiện có.
- Đăng nhập/đăng ký có nhãn ô nhập, hiện/ẩn mật khẩu, báo lỗi tại trường nhập,
  trạng thái đang gửi và thao tác Done từ bàn phím.
- Cập nhật tiêu đề và nội dung khi đổi chế độ; giữ chế độ đăng ký khi Activity được tạo lại.
- Có nội dung tiếng Việt và tiếng Anh theo cơ chế ngôn ngữ hiện tại.
- Khai báo telephony là phần cứng tùy chọn để lint không chặn build trên thiết bị không có SIM.

Giữ nguyên applicationId/package Java, API, database và tên SharedPreferences
để cài đè được lên bản cũ và giữ phiên đăng nhập. Các màn hình sau đăng nhập
và widget vẫn là giao diện cũ, sẽ được chuyển đổi trong những đợt sau.

### Kiểm tra đợt 1

Từ thư mục `android`, dùng JDK 17:

```powershell
.\gradlew.bat :app:assembleDebug :app:lintDebug
```

Đã kiểm tra trên Pixel 4 API 34: mở đăng nhập, chuyển đăng ký và quay lại,
báo lỗi tên trống và số điện thoại không hợp lệ. Đã xem ảnh chụp bố cục
đăng nhập/đăng ký; phiên có sẵn được khôi phục sau kiểm tra.
Chưa kiểm tra tạo tài khoản thật và đăng nhập mới qua backend trong đợt này.

Để xem giao diện mới khi đã đăng nhập: đăng xuất từ hồ sơ rồi mở lại app;
không cần xóa dữ liệu ứng dụng hoặc database.

Commit gợi ý: `feat(android): introduce Orbit branding and auth UI`.
Chỉ đưa source Android và tài liệu đợt này vào commit; không đưa `.env`,
`local.properties`, thư mục build hoặc cấu hình IDE vào Git.

## Đợt 2: Trang chủ và điều hướng

- Chuyển từ camera làm màn hình chính sang bảng tin.
- Bốn mục: Trang chủ, Không gian, Tin nhắn, Cá nhân.
- Tách các màn hình và state để tránh dồn thêm tính năng vào MainActivity.
- Kết nối dữ liệu hiện có, hiển thị trạng thái trống/tải/lỗi thực tế.

## Đợt 3: Cộng đồng và tương tác

- Tạo/tham gia Không gian, bài viết, bình luận, tìm kiếm và thông báo.
- Thiết kế API/database tương ứng trước khi mở chức năng cho người dùng.

## Đợt 4: Công cụ trong Không gian

Thêm tài liệu, sự kiện, bình chọn và công việc nhóm theo nhu cầu. Các công cụ
nằm trong từng Không gian để thanh điều hướng chính giữ được bốn mục.
