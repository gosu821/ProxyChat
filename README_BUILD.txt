=== HUONG DAN BUILD APK TU DONG (KHONG CAN CAI ANDROID STUDIO) ===

Cach 1: Build APK mien phi tren GitHub Actions (2 phut co file .apk)
1. Giai nen file ProxyChatBridge-Android-Project.zip ra 1 thu muc.
2. Dang nhap github.com -> tao 1 Repository moi (chon Private).
3. Push hoac keo-tha toan bo file ben trong thu muc ProxyChatBridge (bao gom ca thu muc .github) len repo.
4. Vao tab "Actions" tren GitHub -> chon workflow "Build ProxyChatBridge APK" -> cho khoang 2 phut bao xanh.
5. Tai file artifact "ProxyChatBridge-debug-apk" -> giai nen lay app-debug.apk cai vao dien thoai Android.

Cach 2: Build tren Android Studio (neu may tinh da cai Android Studio)
1. Giai nen file zip -> mo Android Studio -> Open thu muc ProxyChatBridge.
2. Cho Gradle Sync xong -> chon Build -> Build Bundle(s) / APK(s) -> Build APK(s).

=== CAU HINH GOOGLE APPS SCRIPT ===
1. Mo du an Apps Script cua bot Google Chat ban da tao o buoc 1.
2. Dan noi dung trong google_apps_script/Code.gs va appsscript.json vao du an do.
3. Bam Deploy -> New deployment -> chon Web app -> Execute as: Me -> Who has access: Anyone -> copy URL ket thuc bang /exec.
4. Dan URL do vao app ProxyChatBridge tren dien thoai -> bam "BAT PROXY & DAY IP LEN GOOGLE CHAT".
