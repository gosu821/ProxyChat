=== PROXYCHATBRIDGE v1.3 (BASIC AUTH CHUNG + HIEN TEN MAY / IP DANG NHAP) ===

TINH NANG CHINH:
1. Basic Auth (1 User / 1 Pass chung do Admin kiem soat):
   - Doi User/Pass 2 chieu:
     * Ngay trong Hub Bot Google Chat: Mo bang Proxy -> bam "Doi User/Pass" (hoac chon muc "[Admin] Doi User/Pass Basic Auth").
     * Go lenh nhanh trong Google Chat: "auth usermoi passmoi", "pass matkhaumoi", hoac "pass random".
     * Ngay tren App Android: sua o so 4 & so 5 roi bam "DAY USER/PASS NAY LEN GOOGLE CHAT BOT".
   - Moi khi doi User/Pass, dien thoai tu dong cat ngay toan bo phien cu sau ~4 giay va bat nhap lai.
2. Hien Ten may (Hostname) hoac IP cua tung nguoi dang nhap:
   - Dien thoai tu dong tra ten may qua Reverse DNS + NetBIOS (UDP 137) cho may Windows trong mang LAN.
   - Hien thi trong /user cua Google Chat va tren man hinh App Android (VD: DESKTOP-FOX01 (10.239.x.x) • 4 luong).
   - Admin co nut "Chan IP" / "Bo chan", chinh gioi han so may dong thoi (-1/+1 May), hoac "Doi Pass (Ngat het)".
3. Tu dong nhan dien dai mang 10.23x (NetworkCallback), chong day nham IP 4G/Wi-Fi nha.

CAP NHAT NHANH:
1. Apps Script: Dan Code_gs_BasicAuth.txt (hoac google_apps_script/Code.gs) vao Code.gs -> Ctrl+S -> Deploy -> Manage deployments -> Edit Web app -> New version -> Deploy.
2. Build & cai de APK v1.3: Tai thu muc ProxyChatBridge len GitHub Actions -> tai app-debug.apk -> cai de len dien thoai.
3. Trong Google Chat Space: Go "panel" de cap nhat the Foxconn Proxy Hub moi.
