# Hồ sơ và cài đặt nhóm

Từ thư mục `backend`, cấu hình `.env`, chạy `npm run db:migrate` cho database đã có hoặc `npm run db:setup` cho database mới. Migration `005_profile_birth_date.sql` được nhận diện riêng bằng tên file; runner kiểm tra cột đã tồn tại để tránh thêm trùng khi khởi tạo mới hoặc chạy lại.

Trong màn Cá nhân, sửa họ tên, số điện thoại, chọn ngày sinh rồi bấm Lưu thay đổi.
Sau khi đổi số điện thoại, dùng số mới để đăng nhập lần tiếp theo.

Mở cuộc trò chuyện nhóm và chọn Cài đặt nhóm. Trưởng nhóm có thể đổi tên
hoặc thêm một người bạn chưa có trong nhóm. Backend kiểm tra quyền ADMIN
trước khi thực hiện thay đổi.
