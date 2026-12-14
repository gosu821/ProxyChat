=== PROXYCHATBRIDGE v1.2 (HTTP PROXY AUTH 407 + 10.23x AUTO-DETECT — KHONG CAN EXTENSION TU VIET) ===

TINH NANG CHINH:
1. Xac thuc HTTP Proxy Basic Auth (407) ngay tren dien thoai Android:
   - Dong nghiep cai Proxy Switcher and Manager chinh chu tren Store (Chrome / Edge / Firefox).
   - Go /status hoac bam "Mo bang Proxy" trong Space de lay IP:Port + Username & Password (6 ky tu) rieng.
   - Dien thoai dong bo danh sach User/Pass moi 4 giay, ghi nhan chinh xac Username nao dang chay luu luong thuc te (kem IP laptop va so luong ket noi) va gui len /user cua Google Chat.
   - Khi Admin bam "Khoa" trong /user, doi pass, hoac nguoi do roi khoi Space -> dien thoai CAT NGAY moi socket dang mo va tra loi 407 sau ~4 giay.
2. Giu nguyen tu dong nhan dien dai mang 10.23x (NetworkCallback):
   - Vao Wi-Fi 10.23x -> tu bat Proxy va day IP len Google Chat.
   - Roi mang 10.23x -> khong day nham IP 4G/nha, tam tat Proxy cho den khi vao lai mang.

CACH CAP NHAT:
1. Apps Script: Dan file google_apps_script/Code.gs (hoac Code_gs_Auth.txt) vao Code.gs tren script.google.com -> Ctrl+S -> Deploy -> Manage deployments -> Edit Web app -> New version -> Deploy.
2. Google Cloud Console: Vao Google Chat API -> Configuration -> Commands -> xoa 2 lenh /run (ID 6) va /stop (ID 7) neu da them truoc do (chi giu 5 lenh: 1=/status, 2=/ping, 3=/start, 4=/off, 5=/user) -> Save.
3. Build & cai de APK v1.2: Tai thu muc ProxyChatBridge len GitHub Actions de build app-debug.apk -> cai de len dien thoai -> tich chon "Bat buoc xac thuc User/Pass (HTTP 407)" -> bam "BAT DICH VU & TU DAY IP 10.23x".
4. Trong Google Chat Space: Go "bind" (de tu thu hoi Proxy khi ai do roi Space) va go "panel" de cap nhat the ghim moi.
