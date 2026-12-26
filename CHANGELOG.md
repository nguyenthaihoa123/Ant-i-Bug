# Changelog

## 1.0.0 · Chuẩn bị phát hành

- **Web và dữ liệu.** JUnit 5 với Page Object dùng constructor mặc định, inject bằng annotation, Multi XPath và Multi Locator theo thứ tự khai báo. Hỗ trợ dữ liệu JSON, Excel, CSV và YAML, chọn case, ánh xạ cột và sinh dữ liệu theo seed.
- **Thao tác và vòng đời.** Locator và kiểm tra khả năng thao tác dùng chung ngân sách timeout. Kiểm tra sẵn sàng không phát sinh click. Khi không xác định được kết quả của click đã gửi, framework không tự gửi lại. Phiên và dữ liệu được cách ly theo lần chạy.
- **Báo cáo và công cụ.** Báo cáo HTML có lịch sử retry, ảnh bước và ảnh lỗi có masking, video tùy chọn và so sánh ảnh. Dùng `ant.traceOnFailure=false` để giữ ảnh lỗi và tắt trace. Trace bật có thể chứa dữ liệu DOM hoặc mạng.
- **API, JDBC và mobile.** Có kiểm tra HTTP/JSON, kết quả JDBC và luồng Appium cho Android/iOS. Phạm vi kiểm thử cục bộ dùng HTTP loopback, H2 và Appium mô phỏng.
- **Đóng gói và tích hợp.** Maven reactor và [Ant CLI](ant-cli/README.md) dùng phiên bản 1.0.0. CLI sinh dự án Maven, chọn suite/tag/shard và chạy lại case lỗi. [Plugin IntelliJ](ant-intellij/README.md) cho Platform 243 hỗ trợ sinh mã, ghi và phát lại locator trên fixture HTML cục bộ.

Phạm vi đã kiểm thử gồm Java 21, Chromium, Firefox và WebKit chạy song song, capture theo bước và khi lỗi, cùng dự án do Ant CLI sinh. Docker smoke và hai shard trên GitHub Actions đã qua kiểm tra. Plugin IntelliJ 243 đã qua luồng ghi mới từ Record đến Stop and Preview, chèn mã, Undo và replay. Mobile đã qua kiểm thử trên Android emulator API 34 với Appium UiAutomator2. Android trên thiết bị thật và iOS vẫn chờ môi trường thử nghiệm. Các gói 1.0.0 được chuẩn bị cục bộ và chưa phát hành.
