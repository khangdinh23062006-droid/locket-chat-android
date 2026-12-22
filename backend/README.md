# Orbit backend

Express + MySQL 8 + Socket.IO cho Orbit Android. Cần Node.js 20 trở lên và npm.

## Cài đặt và chạy

Từ thư mục `backend`:

```powershell
npm ci
if (-not (Test-Path .env)) { Copy-Item .env.example .env }
```

Điền DB_HOST, DB_PORT, DB_USER, DB_PASSWORD, DB_NAME và JWT_SECRET trong `.env`. File được đọc theo vị trí backend, không phụ thuộc thư mục đang mở terminal. Giữ JWT_SECRET ổn định giữa các lần restart; credentials và `.env` không đưa vào Git.

```powershell
npm run db:setup    # Database mới; tài khoản setup cần CREATE/ALTER
npm run db:migrate  # Database đã có bảng cốt lõi
npm start
```

Chọn lệnh phù hợp; không cần chạy cả hai. Setup/migration giữ dữ liệu cũ, theo dõi phiên bản trong schema_migrations và khóa để tránh hai tiến trình migrate đồng thời. Migration 001 nhận diện cột/index đã thêm thủ công; 005 nhận diện từng cột edited_at/deleted_at để chạy lại an toàn nếu bị ngắt. MySQL DDL không rollback toàn bộ: sửa lỗi rồi chạy lại migration chưa hoàn tất. Setup không chèn tài khoản/tin nhắn mẫu; đăng ký tài khoản qua app.

Các migration hiện có: 001 trạng thái đọc và UUID gửi tin; 002 thiết bị push; 003 vị trí; 004 hẹn gặp; 005 sửa/thu hồi tin và hàng đợi; 005_profile_birth_date thêm ngày sinh (kiểm tra cột để chạy lại an toàn); 006 Không gian/bài viết/bình luận/thông báo; 007 tài liệu/sự kiện/bình chọn/công việc. Runner theo dõi tên file đầy đủ nên hai migration có tiền tố 005 vẫn được chạy riêng.

- `GET /api/health`: 200 cho biết API còn chạy.
- `GET /api/ready`: 200 khi database/schema sẵn sàng; 503 MIGRATION_REQUIRED hoặc DATABASE_UNAVAILABLE nếu cần xử lý.
- Emulator Android: `http://10.0.2.2:5000/api/`. Điện thoại thật: IP LAN của máy chạy server.
- API và APK phải cập nhật cùng nhau: /uploads hiện yêu cầu JWT; Android đã gửi token cho ảnh, audio/video và tải tài liệu qua FileProvider.
- UPLOAD_DIR là đường dẫn tuyệt đối hoặc tương đối với backend, mặc định uploads. Chat/document tối đa 50 MB; ảnh hẹn gặp tối đa 20 MB.
- Lỗi JSON/upload sai field trả 400; quá giới hạn trả 413.

## Quyền truy cập dữ liệu

- File chat chỉ tải được khi tài khoản hiện còn là thành viên và tin chưa bị thu hồi. Không thể dùng MOMENT để tự cấp quyền vào file chat của người khác.
- Ảnh khoảnh khắc/feed/reaction chỉ dành cho chủ ảnh hoặc bạn đã chấp nhận. Tham số userId không bỏ qua giới hạn này.
- Avatar tải bởi tài khoản đã đăng nhập. File không có nguồn dữ liệu hợp lệ trả 404.
- File tài liệu Không gian tải qua API riêng; không được phục vụ công khai bằng đường dẫn uploads.
- Không gian công khai cho phép xem metadata và tự tham gia; bài viết/công cụ vẫn yêu cầu thành viên. Không gian riêng cần chủ/admin duyệt yêu cầu.
- Khi rời/bị xóa khỏi Không gian, API bài viết/tài liệu/thông báo mất quyền ngay ở các yêu cầu tiếp theo.
- Kết bạn ghi cả hai chiều trong cùng transaction; tài khoản đã bị chặn không được tự chuyển lại thành ACCEPTED.

## API chat

Các route cũ tiếp tục trả success/data:

| Method | Route | Body / hành vi |
|---|---|---|
| GET | /api/chat/conversations | Hội thoại, preview và unread_count |
| POST | /api/chat/direct | targetUserId; các request đồng thời dùng chung phòng 1-1 |
| POST | /api/chat/group | title, memberIds; 2–100 bạn, người tạo ADMIN |
| GET | /api/chat/conversations/:id/messages | Lịch sử theo ID tăng dần; tùy chọn afterId, limit 1–100, trả hasMore/nextAfterId |
| POST | /api/chat/messages | conversationId, content, messageType, clientMessageId; multipart field file cho media/tài liệu |
| POST | /api/chat/conversations/:id/read | messageId; acknowledgement chỉ tăng và phải thuộc phòng |
| GET | /api/chat/conversations/:id/members | Danh sách thành viên |
| PATCH | /api/chat/conversations/:id | title; ADMIN |
| POST | /api/chat/conversations/:id/members | memberIds; ADMIN thêm bạn đã chấp nhận |
| PATCH | /api/chat/conversations/:id/members/:userId | role ADMIN/MEMBER; không bỏ admin cuối cùng |
| DELETE | /api/chat/conversations/:id/members/:userId | ADMIN xóa MEMBER; demote admin trước nếu cần |
| POST | /api/chat/conversations/:id/leave | Tự rời nhóm; chuyển admin nếu cần, xóa phòng khi không còn thành viên |
| PATCH | /api/chat/messages/:id | content; người gửi sửa TEXT chưa thu hồi |
| DELETE | /api/chat/messages/:id | Người gửi thu hồi; lưu tombstone, bỏ link file, lặp lại an toàn |
| GET | /api/chat/conversations/:id/messages/search | q, beforeId, limit; tìm literal có kiểm tra thành viên |

Tin mới trả 201. Retry giữ cùng clientMessageId dạng UUID, trả 200 với bản đã lưu và không tạo job khác. Sửa nội dung mới phải dùng UUID mới. Lịch sử giữ tombstone để cache offline cập nhật trạng thái thu hồi.

Socket.IO nhận `auth: {token}`, server join room user_<id>. Client nhận new_message, message_updated, conversation_changed, moment_broadcast và notification. Client phải gộp theo ID; Android đã nhận message_updated để thay tin trong danh sách/SQLite.

## API Không gian và thông báo

Tất cả yêu cầu đều dùng Authorization: Bearer token. Danh sách hỗ trợ limit 1–100, beforeId; trả data, hasMore, nextBeforeId.

| Method | Route | Body / hành vi |
|---|---|---|
| GET / POST | /api/spaces | q tìm tên; tạo bằng name, description, visibility PUBLIC/PRIVATE |
| GET / PATCH / DELETE | /api/spaces/:id | Metadata; admin sửa, OWNER lưu trữ Không gian |
| POST | /api/spaces/:id/join | PUBLIC vào ngay; PRIVATE trả PENDING |
| GET | /api/spaces/:id/requests | Admin xem yêu cầu chờ duyệt |
| PATCH | /api/spaces/:id/requests/:userId | status APPROVED/REJECTED |
| GET | /api/spaces/:id/members | Thành viên hiện tại |
| PATCH | /api/spaces/:id/members/:userId | OWNER đổi ADMIN/MEMBER |
| DELETE | /api/spaces/:id/members/:userId | Admin xóa thành viên, không xóa OWNER |
| PATCH | /api/spaces/:id/owner | userId; OWNER chuyển quyền cho thành viên |
| POST | /api/spaces/:id/leave | Chuyển OWNER tự động nếu cần; lưu trữ nếu người cuối rời |
| GET / POST | /api/spaces/:id/posts | q tìm trong Không gian; tạo bằng body |
| GET / PATCH / DELETE | /api/spaces/:id/posts/:postId | Đọc, sửa hoặc xóa mềm; tác giả/admin |
| GET / POST | /api/spaces/:id/posts/:postId/comments | Tạo bằng body |
| PATCH / DELETE | /api/spaces/:id/posts/:postId/comments/:commentId | Tác giả/admin |
| GET | /api/spaces/search/posts | q; chỉ tìm trong Không gian đang là thành viên |
| GET | /api/notifications | Thông báo của chính tài khoản, kèm unread |
| POST | /api/notifications/:id/read | Chỉ chủ thông báo còn quyền Không gian được đánh dấu đọc |

Bài viết, bình luận và công cụ mới tạo thông báo bền vững cho thành viên khác trong transaction. Nội dung đã xóa/lưu trữ không còn đọc được qua API. Giao diện Android cho các API quản trị nhóm và Không gian/công cụ mới chưa được bổ sung trong đợt backend này.

## Công cụ trong Không gian

Các route bên dưới có prefix `/api/spaces/:spaceId`; tất cả yêu cầu thành viên.

| Method | Route | Body / hành vi |
|---|---|---|
| GET / POST | /documents | Multipart file; danh sách tên/dung lượng/file_url |
| GET | /documents/:id/file | Download có kiểm tra quyền |
| DELETE | /documents/:id | Người tải lên/admin |
| GET / POST | /events | title, place, startsAt, endsAt; ISO date hoặc epoch milliseconds, start tương lai và end > start |
| PATCH / DELETE | /events/:id | Người tạo/admin |
| GET / POST | /polls | question, options 2–10 chuỗi khác nhau, endsAt tùy chọn |
| GET | /polls/:id | Lựa chọn, số phiếu và myOptionId |
| PUT | /polls/:id/vote | optionId thuộc đúng poll; mỗi tài khoản một phiếu, được đổi lựa chọn khi poll mở |
| POST | /polls/:id/close | Người tạo/admin đóng poll |
| DELETE | /polls/:id | Người tạo/admin |
| GET / POST | /tasks | title, description, assigneeId, dueAt; assignee phải là thành viên |
| PATCH | /tasks/:id | Người tạo/admin sửa; người được giao chỉ đổi status TODO/IN_PROGRESS/DONE |
| DELETE | /tasks/:id | Người tạo/admin |

## Hàng đợi thông báo và Firebase

Tin nhắn/ảnh/hẹn gặp được ghi cùng notification_jobs trong transaction. Worker tự chạy khi npm start, claim job bằng khóa và SKIP LOCKED; job chưa hoàn tất được khôi phục khi restart, hoặc sau lease 2 phút nếu worker bị ngắt. Lỗi tạm được thử lại với backoff tối đa 1 giờ. Token Firebase hết hạn bị xóa, lỗi Firebase tạm giữ job lại. Worker lọc lại thành viên hiện tại trước khi giao dữ liệu.

Đây là cơ chế **at least once**: nếu worker ngắt sau khi đã gửi nhưng trước khi đánh dấu xong, có thể gửi lại cùng ID. Client cần deduplicate theo ID và đồng bộ lịch sử khi reconnect. Không có cam kết gửi đúng một lần đến thiết bị. ORBIT_PUSH_ENABLED=false tắt giao FCM; các job realtime vẫn hoàn tất, không phát bù toàn bộ tin cũ khi bật FCM sau đó.

```powershell
npm run jobs:status
npm run jobs:retry
```

jobs:retry đưa các job chưa xong và chưa được worker giữ về trạng thái sẵn sàng; cần quyền database của ứng dụng. Xem ../docs/orbit-notifications.md để cấu hình Firebase.

```powershell
npm run test:fcm          # Dry-run, không gửi thông báo thiết bị
npm run test:fcm -- --send
```

Cần GOOGLE_APPLICATION_CREDENTIALS (file ngoài repo) và ORBIT_TEST_FCM_TOKEN. Gửi thật còn cần ORBIT_TEST_FCM_OWNER, ORBIT_TEST_FCM_CONVERSATION, ORBIT_TEST_FCM_MESSAGE của tài khoản/thiết bị thử. Lệnh không in token hoặc khóa bí mật.

## Kiểm thử

```powershell
npm test
npm run test:db
```

npm test không cần MySQL/Firebase: controller DB double, HTTP/JWT/upload thực, Socket.IO thực, migration và xử lý lỗi push.

test:db dùng MySQL cấu hình trong .env, tạo riêng database orbit_backend_test_<pid>_<timestamp> rồi xóa đúng database và file thử đó; không dùng/xóa DB_NAME hiện tại. Tài khoản test cần CREATE/DROP và TRIGGER để kiểm tra rollback. Nếu process bị dừng cưỡng bức có thể còn database tạm; kiểm tra tên trước khi dọn.

Trên Windows có MySQL Server đã cài, chạy không cần mật khẩu/dịch vụ MySQL đang dùng:

```powershell
npm run test:db:isolated
```

Script dùng mysqld.exe đã cài, tạo dữ liệu dưới .tools, chọn cổng localhost trống, tự khởi động/chạy test/dừng/dọn. Đường dẫn mặc định C:/Program Files/MySQL/MySQL Server 8.0/bin/mysqld.exe; đặt ORBIT_MYSQLD nếu khác. Không thay đổi dịch vụ MySQL hoặc mật khẩu root hiện có.

## Kết quả đã xác nhận

Tính năng gọi thoại/video 1–1 và gọi thoại nhóm tối đa 6 người: xem [cấu hình, giới hạn và kiểm thử](../docs/audio-video-calls.md).

- 55 test backend mặc định qua, gồm 8 test gọi 1–1 và 7 test gọi nhóm.
- 26 test tích hợp MySQL 8 thực qua: migration, rollback, phòng đồng thời, retry tin, quyền file/feed, nhóm, sửa/thu hồi, Không gian/công cụ, khôi phục lease, nhiều worker, cập nhật hồ sơ, cài đặt nhóm, lịch ảnh và quyền gọi 1–1/nhóm trong hội thoại.
- Đã kiểm tra script MySQL độc lập tự dừng và dọn dữ liệu.
- Android build debug và 19 unit test qua sau khi cập nhật tải media có JWT.
- Chưa có Firebase service account/token thiết bị theo xác nhận của người dùng: kiểm tra retry bằng SDK giả lập đã qua; chưa gửi FCM thật. Database ứng dụng hiện có chưa được thay đổi; cần cấu hình .env và chạy db:migrate trước khi dùng backend mới.
