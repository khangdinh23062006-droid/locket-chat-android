# Gọi thoại và video 1–1

Nhánh: `feature/audio-video-call`, tạo từ `develop` sau khi ghép `main` (`4f0420d`).

Trong hội thoại 1–1, chọn **Gọi thoại** hoặc **Gọi video**. Người nhận thấy tên người gọi và có thể Trả lời/Từ chối. Màn hình gọi có tắt/bật micro, đổi loa trong/ngoài, tắt/bật camera, đổi camera và kết thúc. Chỉ mở micro/camera sau khi hai bên chấp nhận, có quyền Android cần thiết. Xoay màn hình giữ kết nối. Khi hủy/từ chối/quá hạn/mất kết nối, hai bên giải phóng phiên gọi, camera, micro, renderer và trả lại chế độ âm thanh trước đó.

## Phạm vi hiện tại

- Gọi 1–1 trong app khi **hai bên đang mở ứng dụng và có kết nối**. Đưa app xuống nền hoặc khóa màn hình sẽ kết thúc cuộc gọi sau khoảng một giây.
- Chưa hỗ trợ nhận cuộc gọi khi app đóng, foreground service, thông báo cuộc gọi qua FCM/CallStyle, lịch sử cuộc gọi hoặc gọi nhóm. Firebase hiện chưa được cấu hình.
- Backend giữ phiên cuộc gọi trong RAM trên **một tiến trình Node**; khởi động lại server sẽ ngắt cuộc gọi. Khi triển khai nhiều instance cần thay phần quản lý phiên bằng kho dùng chung và Socket.IO adapter.
- Không ghi hoặc lưu âm thanh/video. Socket.IO chỉ chuyển tín hiệu; media do thư viện WebRTC xử lý.

## Chạy backend và Android

1. Trong `backend`, cấu hình `.env`, cài dependencies rồi chạy `npm run db:setup` (database mới) hoặc `npm run db:migrate` (database đã có), sau đó `npm start`.
2. Sửa `ApiClient.BASE_URL` trỏ tới cùng backend: emulator dùng `http://10.0.2.2:5000/api/`; điện thoại thật dùng IP LAN hoặc tên miền của máy chủ. Khi triển khai thực tế dùng HTTPS.
3. Cài APK lên hai thiết bị, đăng nhập hai tài khoản, kết bạn và mở hội thoại 1–1. Cả hai giữ app mở.
4. Trên máy gọi chọn Gọi thoại/video; cấp quyền micro và camera khi Android hỏi. Trên máy nhận chọn Trả lời rồi cấp quyền tương ứng.

Thư viện Android: [WebRTC SDK trên Maven Central](https://central.sonatype.com/artifact/io.github.webrtc-sdk/android/144.7559.05), dependency được cố định ở `144.7559.05`.

## STUN/TURN

Mặc định dùng STUN. Để kiểm thử giữa hai mạng có NAT hoặc tường lửa chặn kết nối trực tiếp, cấu hình máy chủ TURN đang hoạt động trong biến môi trường `CALL_ICE_SERVERS` của backend rồi khởi động lại:

```dotenv
CALL_ICE_SERVERS=[{"urls":["stun:stun.l.google.com:19302"]},{"urls":["turn:YOUR_TURN_HOST:3478?transport=udp","turn:YOUR_TURN_HOST:3478?transport=tcp"],"username":"YOUR_TURN_USER","credential":"YOUR_TURN_PASSWORD"}]
```

Thay các giá trị mẫu bằng thông tin máy chủ của bạn. Không đưa mật khẩu thật vào Git hoặc mã Android. Backend trả cấu hình ICE cho bên gọi được xác thực và bên nhận sau khi chấp nhận. Chưa có TURN thật được cấu hình/nghiệm thu trong phiên làm việc này; STUN không đảm bảo kết nối được trên mọi mạng.

## Giao thức Socket.IO

Socket được xác thực bằng JWT hiện có. Mỗi yêu cầu sau có callback acknowledgement `{ok:true,...}` hoặc `{ok:false,code}`.

| Sự kiện client gửi | Nội dung | Kết quả |
|---|---|---|
| `call:presence` | `{available:true/false}` | Đăng ký thiết bị đang sẵn sàng nhận cuộc gọi |
| `call:start` | `{conversationId,mode:"audio"/"video"}` | Kiểm tra DIRECT có đúng hai thành viên; trả `callId`, `iceServers` |
| `call:accept` | `{callId}` | Chọn một thiết bị nhận; trả `iceServers` |
| `call:signal` | `{callId,data}` | Chuyển offer/answer/candidate cho đúng socket đối tác |
| `call:end` | `{callId}` | Hủy, từ chối hoặc kết thúc |

Server gửi `call:incoming` (callId/mode/conversationId/callerName), `call:accepted`, `call:signal` và `call:ended` (callId/reason). Không nhận sender/recipient do client khai báo. Một tài khoản chỉ có một cuộc gọi; thiết bị chưa được chọn không thể gửi tín hiệu hoặc kết thúc cuộc gọi đã được nhận trên thiết bị khác. Ring timeout 30 giây, kết nối timeout 45 giây. Giới hạn SDP 64 KiB và 256 ICE candidate mỗi socket/cuộc gọi.

## Kiểm thử

```bash
cd backend
npm test
npm run test:db:isolated
```

Backend đã qua 48 test mặc định, gồm 8 test cuộc gọi với Socket.IO thật và DB giả lập; 25 test tích hợp MySQL thật, gồm kiểm tra quyền hội thoại khi gọi. Android đã build debug và qua 19 unit test sẵn có.

Đã thêm `RtcPeerTest` để kiểm tra hai peer native kết nối và nhận frame video, bật/tắt micro và giải phóng tài nguyên. Chạy trên thiết bị thử hoặc emulator có tăng tốc:

```bash
cd android
.\gradlew.bat :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.fpt.locketchat.calls.RtcPeerTest
```

Hai test trên thiết bị **chưa chạy được**: máy hiện không có thiết bị Android kết nối và emulator báo thiếu hypervisor driver. Bộ test cấp quyền micro/camera trên thiết bị thử; khi dùng emulator nên tắt âm thanh và chọn camera mô phỏng.

Trước khi nghiệm thu, thử trên hai điện thoại: gọi thoại/video hai chiều; từ chối; hủy trước khi trả lời; không trả lời 30 giây; người nhận offline/đang bận; xoay màn hình; tắt/bật micro/camera; chuyển camera; từ chối quyền; thoát app; ngắt Wi-Fi; đăng xuất; và gọi giữa hai mạng qua TURN. Các thao tác media trên hai thiết bị thật chưa được xác nhận.
