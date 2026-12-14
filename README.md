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

## Inbox và bản tin

- Trong **Inbox → Cài đặt**, cấp quyền đọc thông báo và bật Zalo, Messenger. Bật thông báo và xem trước nội dung trong từng nhóm. Có thể chọn chế độ im lặng để tránh âm thanh.
- **Quét lại tin nhóm** kiểm tra các thông báo Zalo và Messenger vẫn còn hiển thị. App không thể lấy lịch sử đã bị xóa khỏi thanh thông báo hoặc nội dung nhóm không gửi cho Android. Nếu chỉ có số lượng, Inbox lưu thông báo đó một lần thay vì tạo tin giả.
- Tin nhóm Zalo vẫn có mặt trong Inbox kể cả khi có giá trong Shop. Dữ liệu giá nhập từ tệp và website được tách riêng. Các ứng dụng ngoài danh sách mặc định cần có dấu hiệu tin nhắn hoặc email. Có thể tắt từng nguồn trong **Các ứng dụng khác**.
- Bản tin hiện số chưa đọc trong Inbox theo ứng dụng mỗi 75 phút, kể cả khi bằng 0. Cấp quyền gửi thông báo rồi bấm **Gửi thử ngay**. Android có thể trì hoãn khi tiết kiệm pin. Đọc tin trong ứng dụng gốc không tự xóa trạng thái chưa đọc trong Inbox.
- Tên nhận diện lượt nhắc được chỉnh tại **Tóm tắt Inbox**. Bản tin chạy trên máy, không gửi nội dung tới API AI.
