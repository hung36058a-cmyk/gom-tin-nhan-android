# Gom tin nhắn

**[Tải APK Android mới nhất](https://github.com/hung36058a-cmyk/gom-tin-nhan-android/releases/latest/download/Gom-tin-nhan.apk)** · [Xem các bản phát hành](https://github.com/hung36058a-cmyk/gom-tin-nhan-android/releases/latest)

Mở tệp APK trên điện thoại để cài hoặc cập nhật. Trong app, mở **Cài đặt** để xem phiên bản đang cài và chọn **Xem bản mới** để mở GitHub Releases.

Gom notification từ Messenger / Zalo / LINE / Telegram / Gmail / SMS trên Android,
lưu **local mã hoá SQLCipher**, tìm kiếm xuyên app. Không cloud, không auto-send.

## So sánh giá SaaS

Trong **Shop**, chọn **Nhập JSON**, **Dán giá** hoặc **Trang web**. App nhận giá từ thông báo Telegram và Zalo có nội dung. Nhóm đã tắt thông báo có thể bị bỏ sót. Đồng bộ qua Telegram API cần đăng nhập riêng. Lịch đọc lại trang web đã lưu có thể trễ khi Android tiết kiệm pin.

### Nhập lịch sử Telegram

- Trong Telegram Desktop, chọn **Settings → Advanced → Export Telegram data** và chọn phần trò chuyện dạng **JSON**. Hoặc mở một shop → **⋮ → Export chat history → JSON**. Có thể bỏ ảnh, video và tệp đính kèm.
- Trên Android, chép `result.json` qua USB, mở **Shop → Nhập JSON**. Chọn một hay nhiều tệp, kiểm tra các nguồn rồi lưu. Có thể ẩn từng nguồn trong **Chọn shop**. Tệp xuất có thể chứa nội dung riêng tư dạng văn bản. Giữ tệp ngoài thư mục dự án và không tải lên GitHub.
- Trên máy tính, mở [So-gia-Telegram.html](tools/So-gia-Telegram.html) bằng trình duyệt, chọn JSON hoặc dán giá. Bản này chỉ giữ kết quả trong phiên và đọc tối đa 160 MB mỗi tệp. Để kiểm tra bằng dữ liệu giả, chạy `node tools/check-telegram.cjs` trên Node 24.
- Android đọc lần lượt nội dung chữ và nhãn nút có trong JSON. Chỉ các dòng có giá được chọn mới lưu vào cơ sở dữ liệu mã hóa. Tiền USD ước tính theo 25.500đ. So sánh giá mới nhất theo từng gói và từng đơn vị. Kiểm tra ngày, dòng gốc và điều kiện bán trước khi mua.
- Lịch sử là ảnh chụp tại lúc xuất. [Telegram](https://core.telegram.org/import-export) giới hạn nội dung xuất từ nhóm và kênh công khai. Bảng giá nằm trong hình, tin ẩn hoặc nút không có trong tệp cần nhập qua **Dán giá**. Để nhận tin tiếp theo, bật thông báo và xem trước nội dung cho shop trong Telegram, cấp quyền đọc thông báo cho app. Có thể nhập lại lịch sử nếu bị thiếu.

## Trạng thái

- **P1 (xong)**: NotificationListenerService + Room/SQLCipher + FTS4 search không dấu + UI + tự dò tên hiển thị
- **P2 + P2.5 (xong)**: lọc app rác mặc định + chọn app trong Cài đặt, gom thread chuẩn + màn xem chi tiết hội thoại, bóc 5 nhóm việc regex, tóm tắt sáng 7:30, gom & so sánh giá shop Telegram (acc/API/SaaS) kèm nút mở thẳng shop
- **P3 (xong — v0.3.0)**: LLM on-device (Gemma-3-1B qua MediaPipe `tasks-genai`) chạy ở process `:llm` riêng + chế độ Nháp nhanh dự phòng + tab **Nháp** (hàng chờ duyệt trước khi gửi, không auto-send) + cố định debug keystore để cài đè mãi mãi
- **P4 (tiếp theo)**: suppress notification (DND theo lịch 22:00–7:00 + per-app silent), tuning pin One UI

## Kiến trúc

- `collector/` — NotificationListenerService, rebind khi bị kill, backfill khi reconnect, dedupe bằng hash
- `data/` — Room + SQLCipher, key bọc bằng AndroidKeyStore; FTS4 với cột không dấu (unicode61 không fold dấu tiếng Việt)
- `ui/` — Compose 3 tab: Hộp thư hợp nhất / Việc cần làm / Nháp
- `llm/` (P3) — interface LlmEngine, chạy trong process `:llm` riêng
