=== PROXYCHATBRIDGE ANDROID v1.1 (TU NHAN DIEN MANG 10.23x) ===

DIEM MOI TRONG BAN v1.1:
1. Mac dinh nhan dien dai mang "10.23x" (tu 10.230.x.x den 10.239.x.x), ho tro nhieu dai cach nhau dau phay.
2. Dung ConnectivityManager.NetworkCallback lang nghe Wi-Fi theo thoi gian thuc:
   - Vua ket noi Wi-Fi 10.23x (hoac doi IP DHCP) -> tu dong bat Proxy va day IP moi len Google Chat ngay.
   - Khi roi mang 10.23x (ra 4G/5G hoac Wi-Fi nha) -> khong day nham IP la, tam tat Proxy va bao trang thai cho mang 10.23x de Extension tren laptop tu chuyen ve Direct.
3. Giu che do cho nen (Standby) de sang hom sau vao cong ty la tu bat & day IP khong can mo app.

CACH BUILD FILE APK (2 PHUT TREN GITHUB ACTIONS):
1. Giai nen file ProxyChatBridge-Android-Project-v1.1.zip.
2. Tai de toan bo thu muc/tep ben trong "ProxyChatBridge" (giu nguyen thu muc .github) len repo GitHub cua ban.
3. Vao tab Actions -> cho workflow "Build ProxyChatBridge APK" chay xong -> tai Artifact "ProxyChatBridge-debug-apk".
4. Cai de file app-debug.apk len dien thoai Android (khong mat URL da luu).
   Luu y: Neu truoc day o so 3 dang luu "10.239.", hay sua thanh "10.23x" roi bam "BAT DICH VU & TU DAY IP 10.23x".
