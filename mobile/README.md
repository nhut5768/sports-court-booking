# Sân Nhà – app Flutter

App Sân Nhà viết bằng Flutter. Nội dung lấy trực tiếp từ https://sannha.site trong WebView. Flutter lo phần khung app:

- màn hình chờ mang nhận diện Sân Nhà;
- thanh tab dưới, tự đổi sang bộ tab chủ sân khi đăng nhập bằng tài khoản chủ sân;
- thanh tiến trình khi tải trang và màn hình báo mất mạng có nút thử lại;
- nút Back quay lại trang trước;
- liên kết ngoài (ngân hàng, Zalo, bản đồ, điện thoại, web khác) mở bằng app tương ứng trên máy;
- chọn ảnh khi tải ảnh sân.

Chạy được trên **Windows** (cửa sổ cỡ điện thoại, dùng Edge WebView2; không cần Android hay máy ảo) và trên **Android**.

## Chạy trong VS Code, không cần Android

Cần: extension Flutter, Visual Studio có "Desktop development with C++", Edge WebView2 Runtime (Windows 11 có sẵn).

1. Cài Flutter SDK: trong VS Code nhấn `Ctrl+Shift+P` → **Flutter: New Project** → **Download SDK**, chọn thư mục (ví dụ `E:\dev`), rồi bấm **Add SDK to PATH**. Hoặc chạy `git clone --depth 1 -b stable https://github.com/flutter/flutter.git E:\dev\flutter`.
2. Mở thư mục `sannha-mobile` trong VS Code, mở terminal:
   ```
   flutter create --platforms=windows,android --org vn.uth --project-name sannha_app .
   flutter pub get
   ```
   (`flutter create .` chỉ sinh phần Windows/Android còn thiếu, không ghi đè `lib/`.)
3. Ở góc dưới bên phải VS Code chọn thiết bị **Windows (desktop)**, rồi nhấn `F5` (cấu hình "Sân Nhà (Windows, sannha.site)").

## Lệnh khác

- Kiểm thử: `flutter test`
- Build bản Windows: `flutter build windows` → `build\windows\x64\runner\Release\`
- Android (khi có Android SDK): `flutter run`, `flutter build apk --release`
- Thử với server trên máy: thêm `--dart-define=SANNHA_BASE_URL=http://localhost:8084` (máy ảo Android dùng `http://10.0.2.2:8084`).
