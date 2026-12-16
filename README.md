# Gom tin nhắn · Shop 0.5.15

[APK công khai mới nhất](https://github.com/hung36058a-cmyk/gom-tin-nhan-android/releases/latest/download/Gom-tin-nhan.apk) · [Các phiên bản](https://github.com/hung36058a-cmyk/gom-tin-nhan-android/releases)

Mở app sau khi cập nhật để bắt đầu tính thời gian. Cấp quyền đọc thông báo và quyền gửi bản tin. Shop chỉ hiện tin bán hàng mới từ Zalo và Telegram. Lịch sử cũ vẫn ở trong cơ sở dữ liệu mã hóa trên máy và không tham gia so giá.

## Cách dùng

- Mỗi 100 phút, app quét thông báo còn hiển thị và gửi một bản tin nếu có tin bán mới. Android có thể trì hoãn lịch. Bật xem trước nội dung, có thể để im lặng. Tin đã xóa, ẩn nội dung hoặc chỉ có ảnh có thể bị bỏ sót.
- Trong **Đồng bộ nền**, có thể đăng nhập Telegram để đọc thêm tin gần đây qua TDLib. Ứng dụng chỉ đọc, không gửi tin và không đánh dấu đã đọc. Mỗi lượt xem tối đa 400 cuộc trò chuyện chính và 400 cuộc trò chuyện lưu trữ, tối đa 12 trang mỗi nguồn. Không đọc chat bí mật. Zalo chỉ sử dụng thông báo Android.
- **Tin bán** gồm cả tin không có giá, ưu đãi, nhập hàng và hết hàng. Trong **Nguồn**, tắt nguồn để ngừng thu thập và ẩn tin của nguồn đó. Các cuộc trò chuyện trùng tên sau chuẩn hóa trên cùng nền tảng dùng chung lựa chọn.
- **So giá** ưu tiên báo giá mới nhất. Giá tốt phải thấp hơn ít nhất 10% so với nguồn khác có mặt hàng, kỳ hạn, hạn mức và điều kiện nhận diện được tương đương trong 7 ngày. Tồn kho và bảo hành do người bán đăng. Giá USD quy đổi ước tính. Giá TWD giữ trong tin gốc.
- Bộ lọc và phép so sánh chạy trên điện thoại. Có thể nạp Gemma 3 1B ở **Cài đặt** và chọn **Phân tích tin** trong một nguồn. Không gửi nội dung tin nhắn sang API AI.

## Kiểm thử

Dùng JDK 17, Android SDK 34 và Gradle 8.5. Chạy `gradle testDebugUnitTest assembleRelease`. GitHub Actions kiểm tra chữ ký APK trước khi phát hành.
