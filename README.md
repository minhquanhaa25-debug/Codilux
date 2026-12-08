# Codilux

**Tiếng Việt** | [English](README.en.md)

Ứng dụng đọc sách cho Android và Windows (beta), giao diện kính lỏng (liquid glass).

## Tính năng

- Đọc EPUB, PDF, CBZ, FB2, TXT ngay trên máy
- Tìm kiếm sách online từ nhiều nguồn mở: Gutenberg, Internet Archive, Open Library, OpenStax, Standard Ebooks, Wikisource
- AI tại máy: gợi ý tìm kiếm, trích xuất từ khoá, không gửi dữ liệu lên mây
- Tủ sách, thể loại, tiến độ đọc, đọc tiếp
- Đọc thành tiếng (TTS offline)
- Sao lưu và đồng bộ thư viện

## Yêu cầu

- Android 14 trở lên (minSdk 34)
- Windows 10/11 (64-bit): bản beta 1.8.0, file zip portable ở mục Releases
- iOS: sắp ra mắt

## Tải app

Vào mục Releases, tải file APK của từng phiên bản:
https://github.com/minhquanhaa25-debug/Codilux/releases

### Windows (beta 1.8.0, 64-bit)

Tải `Codilux-Windows-1.8.0-beta.zip` ở bản phát hành [windows-v1.8.0-beta](https://github.com/minhquanhaa25-debug/Codilux/releases/tag/windows-v1.8.0-beta), giải nén và chạy `Codilux.exe`. Bản portable (không cần cài đặt, runtime gói sẵn) và chưa ký số nên SmartScreen có thể cảnh báo khi mở lần đầu.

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
- v1.8.3.2: bản Android mới nhất
- Windows 1.8.0 beta: bản Windows đầu tiên (64-bit, portable, 08/12/2026)

## Lưu ý

- App đang phát triển, có thể còn lỗi.
- Chỉ tải APK từ Releases chính thức.
