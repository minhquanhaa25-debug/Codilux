# Codilux

**Tiếng Việt** | [English](README.en.md) | [Trang chủ chính thức](https://minhquanhaa25-debug.github.io/Codilux/) · [Tải bản mới nhất (Releases)](https://github.com/minhquanhaa25-debug/Codilux/releases) · [Giấy phép Apache-2.0](LICENSE)

Ứng dụng đọc sách mã nguồn mở cho Android, iOS (beta) và Windows (beta), giao diện kính lỏng (liquid glass).

## Xem trước

![Demo Codilux](docs/media/demo.gif)

[▶ Video demo đầy đủ (31s, có tiếng)](docs/media/demo.mp4)

| Thư viện | Chi tiết sách | Đọc sách |
| --- | --- | --- |
| <img src="docs/media/library.jpg" width="220"> | <img src="docs/media/book-detail.jpg" width="220"> | <img src="docs/media/reader.jpg" width="220"> |

## Tính năng

- Đọc EPUB, PDF, CBZ, FB2, TXT ngay trên máy
- Tìm kiếm sách online từ nhiều nguồn mở: Gutenberg, Internet Archive, Open Library, OpenStax, Standard Ebooks, Wikisource
- AI tại máy: gợi ý tìm kiếm, trích xuất từ khoá, không gửi dữ liệu lên mây
- Tủ sách, thể loại, tiến độ đọc, đọc tiếp
- Đọc thành tiếng (TTS offline)
- Sao lưu và đồng bộ thư viện

## Yêu cầu

- Android 14 trở lên (hoặc Android 7+ với bản Lite)
- iOS 16 trở lên: bản [iOS 1.0 beta](https://github.com/minhquanhaa25-debug/Codilux/releases/tag/ios-v1.0-beta) (có file `.ipa` và Simulator `.zip`)
- Windows 10/11 (64-bit): bản beta 1.8.0, file zip portable ở mục Releases

## Tải app

Vào mục Releases, tải file APK của từng phiên bản:
https://github.com/minhquanhaa25-debug/Codilux/releases

### Windows (beta 1.8.0, 64-bit)

Tải `Codilux-Windows-1.8.0-beta.zip` ở bản phát hành [windows-v1.8.0-beta](https://github.com/minhquanhaa25-debug/Codilux/releases/tag/windows-v1.8.0-beta), giải nén và chạy `Codilux.exe`. Bản portable (không cần cài đặt, runtime gói sẵn) và chưa ký số nên SmartScreen có thể cảnh báo khi mở lần đầu.

### Codilux Lite (thiết bị yếu)

`Codilux-Lite-1.3.apk` dành cho máy cũ/yếu (Android 7+, hỗ trợ cả 32-bit như Galaxy J7 Prime): giữ nguyên toàn bộ tính năng và giao diện, tự động thay lớp kính blur/shader nặng bằng mặt phẳng gradient nhẹ, giảm animation và bật chế độ nạp tiết kiệm. Bản Lite đánh số riêng, hiện là 1.3.

## Build

./gradlew :app:assembleRelease

File APK nằm tại app/build/outputs/apk/release/app-release.apk.

## Lịch sử phiên bản

- v1.0-beta: bản beta đầu tiên
- v1.0: bản 1.0 hoàn thiện nhất (beta)
- v1.5.2: bản 1.5.2 tốt nhất
- v1.6.0: bản 1.6.0
- v1.7.7: bản trước đó
- v1.8.0: Codilux Liquid Glass 120Hz, thanh điều hướng kiểu SimpMusic (My Books / Gợi ý), icon mới
- v1.8.3.1
- v1.8.3.2
- Windows 1.8.0 beta: bản Windows đầu tiên (64-bit, portable, 08/12/2026)
- v1.9.0: bản Android chính thức (10/12/2026)
- Codilux Lite 1.3: ấn bản chính thức cho thiết bị yếu (09/12/2026)
- v1.9.5: icon Editorial Ink mới, tinh chỉnh Liquid Glass, TTS & đồng bộ thư viện (17/12/2026)
- iOS 1.0 beta: bản port SwiftUI cho iPhone kèm Simulator build (17/12/2026)

## Giấy phép

Phát hành theo giấy phép **Apache License 2.0** — xem [LICENSE](LICENSE) và ghi nhận thư viện bên thứ ba trong [NOTICE](NOTICE).

### 1.9.0 có gì mới

- **Mèo Mực** - linh vật mèo mực pixel đồng hành ở mọi tab chính và ngay trong trình đọc: đi lang thang trong trang sách, kéo/thả, ném bay, vuốt ve, trò chuyện. Lịch sử chat được lưu lại giữa các phiên.
- **Mèo Mực như mini agent** - nghe lệnh bằng tiếng Việt để mở thư viện, cửa hàng, cài đặt, về trang chủ, tìm sách, sang trang trước/sau hoặc đóng sách.
- **Liquid Glass tinh chỉnh** - vành sáng liền mạch, tán sắc màu nhẹ ở mép, quầng sáng góc và dải caustic; tấm chi tiết sách chuyển sang kính thật mượt sau khi animation dừng, không còn cú nhảy một frame.
- **Lật trang mượt hơn** - texture lật ở nửa độ phân giải, chỉ chụp trang nền một lần, tách cache front/under; khi lật không hết thì lớp trang cũ mờ dần thay vì cắt đột ngột.
- **Âm thanh lật trang** - tiếng giấy lật nhẹ cho EPUB, PDF và truyện tranh.
- **TTS** - nạp sẵn trọng số khi mở sách và giữ nguyên trong phiên đọc, khoảng nghỉ câu/dấu phẩy tự nhiên hơn.
- **Thư viện** - giảm rớt frame khi cuộn và khi mở tấm chi tiết sách.

## Lưu ý

- App đang phát triển, có thể còn lỗi.
- Chỉ tải APK từ Releases chính thức.
