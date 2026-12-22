# Hồ sơ và cài đặt nhóm

Trước khi chạy backend trên cơ sở dữ liệu đã có, sao lưu dữ liệu rồi chạy một lần
`backend/database/migrations/005_profile_birth_date.sql` trong MySQL Workbench
trên schema `locket_chat_db`. Với cơ sở dữ liệu mới, dùng `backend/database/schema.sql`.

Trong màn Cá nhân, sửa họ tên, số điện thoại, chọn ngày sinh rồi bấm Lưu thay đổi.
Sau khi đổi số điện thoại, dùng số mới để đăng nhập lần tiếp theo.

Mở cuộc trò chuyện nhóm và chọn Cài đặt nhóm. Trưởng nhóm có thể đổi tên
hoặc thêm một người bạn chưa có trong nhóm. Backend kiểm tra quyền ADMIN
trước khi thực hiện thay đổi.
