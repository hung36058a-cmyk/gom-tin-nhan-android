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

- **P1 (xong)**: NotificationListenerService + Room/SQLCipher + FTS4 search không dấu + UI 3 tab + tự dò tên hiển thị
- **P2 (xong — v0.2.0)**: lọc app rác mặc định + chọn app trong Cài đặt, gom thread chuẩn + màn xem chi tiết hội thoại, bóc 5 nhóm việc bằng regex, tóm tắt sáng 7:30 theo luật (thẻ trong app + thông báo)
- **P3 (tiếp theo)**: LLM on-device (Gemma-3-1B qua MediaPipe) — digest / bóc việc / draft reply, hàng chờ duyệt; tiếng Trung ở mức beta, bật trong Cài đặt
- **P4**: suppress notification (DND theo lịch + per-app silent), tuning pin One UI

## Kiến trúc

- `collector/` — NotificationListenerService, rebind khi bị kill, backfill khi reconnect, dedupe bằng hash
- `data/` — Room + SQLCipher, key bọc bằng AndroidKeyStore; FTS4 với cột không dấu (unicode61 không fold dấu tiếng Việt)
- `ui/` — Compose 3 tab: Hộp thư hợp nhất / Việc cần làm / Nháp
- `llm/` (P3) — interface LlmEngine, chạy trong process `:llm` riêng
