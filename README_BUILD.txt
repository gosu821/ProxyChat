=== NETSYNC v2.0.0 (HTTP/HTTPS PROXY + GOOGLE APPS SCRIPT SYNC) ===

1. TINH NANG CHINH
- HTTP/HTTPS Proxy Server (minSdk 26, targetSdk 34), Basic Auth 407 voi so sanh constant-time.
- Dong bo 2 chieu voi Google Apps Script (action=sync, setDesired=ON/OFF, action=update_auth, xu ly 302 redirect).
- Adaptive polling: 4 giay khi Server ON, 10 giay khi Server OFF.
- Tu bat/tat theo desiredState; forceSync/forceNetworkSync/syncSeq ep quet lai Wi-Fi + rebind socket;
  authVersion tang -> cat ngay toan bo socket cu; blockedIps -> chan IP + ngat ket noi ngay;
  gioi han maxDevices IP dong thoi.
- Bao mat: LAN-only (10/8, 172.16/12, 192.168/16), chan loopback/SSRF/LAN/own IP, strip header proxy,
  khoa IP brute-force 407 qua 5 lan sai / 60 giay trong 5 phut, khong ghi log mat khau/IP.
- Chay nen 24/7: Foreground Service (specialUse tren Android 14+, dataSync tren Android 10-13),
  PARTIAL_WAKE_LOCK + WifiLock chi khi Proxy ON, NetworkCallback phat hien doi IP Wi-Fi.
- Ngon ngu & giao dien Nothing OS: nen den dot-matrix, card 24dp, mono font, Bento Grid,
  Stealth Decoy Screen + PIN + hold 3 giay, FLAG_SECURE, an khoi Recent Apps, R8/ProGuard.

2. CAU TRUC
- Package: com.netsync.utility | Ten hien thi: NetSync
- app/src/main/java/com/netsync/utility/
  ConfigStore.kt, SecurityGuard.kt, ProxyServerEngine.kt, BackendSyncManager.kt,
  ProxyForegroundService.kt, AppState.kt, BootReceiver.kt, MainActivity.kt
  ui/theme/NothingTheme.kt, ui/NothingComponents.kt, ui/DashboardScreen.kt,
  ui/SettingsSheet.kt, ui/DecoyScreen.kt
- app/proguard-rules.pro

3. CAU HINH BACKEND
- Mo google_apps_script/Code.gs -> Deploy -> New deployment -> Web app -> Execute as: Me,
  Who has access: Anyone -> copy URL dang https://script.google.com/macros/s/<ID>/exec.
- Trong App: Settings -> APPS SCRIPT WEB APP URL -> dan URL -> SAVE.
- Kiem tra nhanh: mo URL tren trinh duyet hoac:
  curl -L "https://script.google.com/macros/s/<ID>/exec?action=sync&ip=10.0.0.5&port=8080&ssid=Test&running=false&clients="
  Phai tra ve JSON co "ok": true, "desiredState", "authUser", "authPass", "authVersion", "blockedIps".

4. BUILD APK RELEASE CO KY SO
- Yeu cau: JDK 17, Android SDK Platform 34, Gradle 8.7 (Android Studio Ladybug tro len).
- Tao keystore (neu chua co):
  keytool -genkeypair -v -keystore netsync-release.jks -alias netsync -keyalg RSA -keysize 2048 -validity 10000
- Tao file keystore.properties o thu muc goc project:
  storeFile=netsync-release.jks
  storePassword=MAT_KHAU_KEYSTORE
  keyAlias=netsync
  keyPassword=MAT_KHAU_KEY
  (storeFile la duong dan tuong doi tu thu muc goc project, hoac duong dan tuyet doi)
- Build:
  gradle assembleRelease
  (hoac trong Android Studio: Build > Generate Signed App Bundle / APK > APK > chon keystore)
- APK: app/build/outputs/apk/release/app-release.apk
  Neu khong co keystore.properties, release se ky bang debug key de cai dat thu;
  muon phat hanh, luon dung keystore.properties rieng.
- Kiem tra chu ky:
  apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk
- Cai len dien thoai:
  adb install -r app/build/outputs/apk/release/app-release.apk

5. KIEM TRA PROXY TU MAY LAN
- Bat Proxy tren App (Hero Power Card). Xem IP:PORT tren the IP.
- Test Basic Auth 407 (khong truyen user/pass -> 407):
  curl -x http://10.239.x.x:8080 -I http://example.com
- Test thanh cong:
  curl -x http://10.239.x.x:8080 -U foxconn:fox2026 -I https://example.com
- Kiem tra header proxy da bi xoa (khong con Proxy-Authorization/Proxy-Connection/Via/X-Forwarded-For):
  Test voi endpoint http://httpbin.org/headers qua proxy.
- Test chan SSRF/LAN: curl -x http://10.239.x.x:8080 http://127.0.0.1:8080/ (phai 403).
- Test dong bo: bam FORCE SYNC tren bento BACKEND; tren Google Chat gui /start, /off, /user, /auth user pass.
  Trong vong ~4s App phai nhat lenh, cap nhat trang thai va cat phien cu khi doi pass.

6. BUILD TU DONG (GITHUB ACTIONS)
- Workflow .github/workflows/build-apk.yml build app-debug.apk tren GitHub Actions.
- Co the them buoc gradle assembleRelease (release fallback debug signing neu khong co keystore.properties).
