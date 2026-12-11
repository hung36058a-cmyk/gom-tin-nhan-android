# Gom tin nhắn (gom-tin-nhan-android)

Gom notification từ Messenger / Zalo / LINE / Telegram / Gmail / SMS trên Android,
lưu **local mã hoá SQLCipher**, tìm kiếm xuyên app. Không cloud, không auto-send.

## Cách lấy APK (không cần cài Android Studio)

1. Mở https://github.com/hung36058a-cmyk/gom-tin-nhan-android/actions
2. Chọn workflow **build** mới nhất (dấu ✓ xanh)
3. Cuộn xuống mục **Artifacts** → tải `Gom-tin-nhan-debug-apk`
4. Giải nén, chép `app-debug.apk` vào điện thoại → cài (cho phép "cài từ nguồn không xác định")

Mỗi lần push code lên `main`, GitHub tự build lại APK.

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
