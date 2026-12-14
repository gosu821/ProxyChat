var CONFIG_ = {
  ADMIN_EMAIL: "tungntt@fih-foxconn.com",
  ALLOWED_DOMAIN: "@fih-foxconn.com",
  DEFAULT_PROXY_USER: "foxconn",
  DEFAULT_PROXY_PASS: "fox2026",
  DEFAULT_MAX_DEVICES: 5,     // So may ket noi dong thoi toi da (Admin doi duoc trong /user)
  AUTO_DELETE_MS: 5000,       // Tu xoa lenh nhanh sau 5 giay
  PANEL_EXPIRE_SEC: 60,       // Tu quet xoa bang tuong tac neu quen dong sau 60 giay
  ACTIVE_WINDOW_MS: 45000,    // Coi may dang hoat dong neu dien thoai bao trong 45s gan nhat
  MAX_RECENT_DEVICES: 20,     // Luu lich su 20 may gan nhat da dang nhap
  CLEAN_ALL_IN_5S: false,     // Doi thanh true neu muon MOI tin nhan bot deu xoa sau 5 giay
  // Link cai Proxy Switcher and Manager chinh chu tren Store
  PROXY_SWITCHER_URL: "https://chromewebstore.google.com/detail/proxy-switcher-and-manage/onnfghpihccifgojkpnnncpagjcdbjod?hl=en"
};

function getProp_() {
  return PropertiesService.getScriptProperties();
}

function nowVn_() {
  return new Date().toLocaleString("vi-VN", { timeZone: "Asia/Ho_Chi_Minh" });
}

function generateRandomPass_() {
  var chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
  var out = "";
  for (var i = 0; i < 6; i++) {
    out += chars.charAt(Math.floor(Math.random() * chars.length));
  }
  return out;
}

function sanitizeCredField_(val, fallback) {
  var clean = String(val || "").replace(/[\r\n:]/g, "").trim();
  return clean || fallback;
}

// ===== BASIC AUTH CHUNG (ADMIN TU THAY TRONG CHAT / HUB BOT / APP APK) =====

function getSharedAuth_() {
  var raw = getProp_().getProperty("SHARED_AUTH");
  if (raw) {
    try {
      var parsed = JSON.parse(raw);
      if (parsed && parsed.username && parsed.password) {
        return {
          username: String(parsed.username),
          password: String(parsed.password),
          requireAuth: parsed.requireAuth !== false,
          updatedAt: parsed.updatedAt || "",
          updatedBy: parsed.updatedBy || "Admin",
          version: Number(parsed.version || 1)
        };
      }
    } catch (e) {}
  }
  var init = {
    username: CONFIG_.DEFAULT_PROXY_USER,
    password: CONFIG_.DEFAULT_PROXY_PASS,
    requireAuth: true,
    updatedAt: nowVn_(),
    updatedBy: "Mặc định",
    version: 1
  };
  getProp_().setProperty("SHARED_AUTH", JSON.stringify(init));
  return init;
}

function updateSharedAuth_(newUser, newPass, newRequireAuth, updatedBy) {
  var lock = LockService.getScriptLock();
  lock.tryLock(3000);
  try {
    var cur = getSharedAuth_();
    var u = (newUser !== undefined && newUser !== null && String(newUser).trim() !== "")
      ? sanitizeCredField_(newUser, cur.username)
      : cur.username;
    var p = (newPass !== undefined && newPass !== null && String(newPass).trim() !== "")
      ? sanitizeCredField_(newPass, cur.password)
      : cur.password;
    var req = (typeof newRequireAuth === "boolean") ? newRequireAuth : cur.requireAuth;

    var next = {
      username: u,
      password: p,
      requireAuth: req,
      updatedAt: nowVn_(),
      updatedBy: updatedBy || "Admin",
      version: Number(cur.version || 1) + 1
    };
    getProp_().setProperty("SHARED_AUTH", JSON.stringify(next));
    return next;
  } finally {
    lock.releaseLock();
  }
}

function getMaxDevices_() {
  var raw = Number(getProp_().getProperty("MAX_DEVICES_LIMIT"));
  if (!raw || isNaN(raw) || raw < 1) return CONFIG_.DEFAULT_MAX_DEVICES;
  return Math.min(100, Math.floor(raw));
}

function setMaxDevices_(val) {
  var n = Math.floor(Number(val));
  if (isNaN(n) || n < 1) n = 1;
  if (n > 100) n = 100;
  getProp_().setProperty("MAX_DEVICES_LIMIT", String(n));
  return n;
}

function getDesiredState_() {
  return getProp_().getProperty("DESIRED_STATE") || "OFF";
}

function setDesiredState_(state) {
  var clean = String(state || "").trim().toUpperCase();
  if (clean === "ON" || clean === "OFF") {
    getProp_().setProperty("DESIRED_STATE", clean);
  }
  return getDesiredState_();
}

function getDeviceReport_() {
  var raw = getProp_().getProperty("DEVICE_REPORT");
  if (!raw) return null;
  try {
    return JSON.parse(raw);
  } catch (e) {
    return null;
  }
}

function setDeviceReport_(data) {
  var report = {
    ip: String(data.ip || "").trim(),
    port: Number(data.port || 8080),
    ssid: String(data.ssid || "").trim(),
    running: data.running === true || data.running === "1" || data.running === "true",
    updatedAt: nowVn_(),
    updatedMs: Date.now()
  };
  getProp_().setProperty("DEVICE_REPORT", JSON.stringify(report));
  return report;
}

// ===== THEO DOI IP / TEN MAY DANG NHAP & CHAN IP =====

function getBlockedIps_() {
  var raw = getProp_().getProperty("BLOCKED_IPS");
  if (!raw) return {};
  try {
    return JSON.parse(raw);
  } catch (e) {
    return {};
  }
}

function saveBlockedIps_(obj) {
  getProp_().setProperty("BLOCKED_IPS", JSON.stringify(obj));
}

function getDeviceMonitorState_() {
  var raw = getProp_().getProperty("DEVICE_MONITOR");
  if (!raw) return { reportedAtMs: 0, reportedAt: "", live: {}, recent: {} };
  try {
    var parsed = JSON.parse(raw);
    return {
      reportedAtMs: Number(parsed.reportedAtMs || 0),
      reportedAt: parsed.reportedAt || "",
      live: parsed.live || {},
      recent: parsed.recent || {}
    };
  } catch (e) {
    return { reportedAtMs: 0, reportedAt: "", live: {}, recent: {} };
  }
}

// Format tu Android: "ip|hostname|conns|idleSec,ip2|hostname2|conns2|idleSec2"
function saveLiveDevicesFromPhone_(rawClientsStr) {
  var lock = LockService.getScriptLock();
  lock.tryLock(2000);
  try {
    var st = getDeviceMonitorState_();
    var nowStr = nowVn_();
    var nowMs = Date.now();
    var liveMap = {};
    var recentMap = st.recent || {};
    var str = String(rawClientsStr || "").trim();

    if (str) {
      var entries = str.split(",");
      for (var i = 0; i < entries.length && i < 50; i++) {
        var parts = entries[i].split("|");
        var ip = String(parts[0] || "").trim();
        if (!ip) continue;
        var host = String(parts[1] || "").trim();
        var conns = Math.max(0, Number(parts[2] || 0));
        var idleSec = Math.max(0, Number(parts[3] || 0));

        liveMap[ip] = {
          ip: ip,
          hostname: host,
          conns: conns,
          idleSec: idleSec
        };

        var prev = recentMap[ip] || {};
        recentMap[ip] = {
          ip: ip,
          hostname: host || prev.hostname || "",
          lastSeen: nowStr,
          lastSeenMs: nowMs,
          conns: conns
        };
      }
    }

    // Giu toi da MAX_RECENT_DEVICES may gan nhat
    var rKeys = Object.keys(recentMap);
    if (rKeys.length > CONFIG_.MAX_RECENT_DEVICES) {
      rKeys.sort(function(a, b) {
        return Number(recentMap[b].lastSeenMs || 0) - Number(recentMap[a].lastSeenMs || 0);
      });
      var trimmed = {};
      for (var k = 0; k < CONFIG_.MAX_RECENT_DEVICES; k++) {
        trimmed[rKeys[k]] = recentMap[rKeys[k]];
      }
      recentMap = trimmed;
    }

    var nextState = {
      reportedAtMs: nowMs,
      reportedAt: nowStr,
      live: liveMap,
      recent: recentMap
    };
    getProp_().setProperty("DEVICE_MONITOR", JSON.stringify(nextState));
    return nextState;
  } finally {
    lock.releaseLock();
  }
}

function clearDeviceHistory_() {
  var lock = LockService.getScriptLock();
  lock.tryLock(2000);
  try {
    var st = getDeviceMonitorState_();
    st.recent = {};
    getProp_().setProperty("DEVICE_MONITOR", JSON.stringify(st));
  } finally {
    lock.releaseLock();
  }
}

function buildDeviceListForUi_() {
  var report = getDeviceReport_();
  var mon = getDeviceMonitorState_();
  var isFresh = Boolean(report && report.running && mon.reportedAtMs && (Date.now() - mon.reportedAtMs <= CONFIG_.ACTIVE_WINDOW_MS));
  var liveMap = isFresh ? (mon.live || {}) : {};
  var recentMap = mon.recent || {};
  var merged = {};

  Object.keys(recentMap).forEach(function(ip) {
    var r = recentMap[ip];
    merged[ip] = {
      ip: ip,
      hostname: r.hostname || "",
      active: false,
      conns: 0,
      idleSec: 999,
      lastSeen: r.lastSeen || "",
      lastSeenMs: Number(r.lastSeenMs || 0)
    };
  });

  Object.keys(liveMap).forEach(function(ip) {
    var l = liveMap[ip];
    var isActive = (l.conns > 0 || l.idleSec <= 45);
    var prev = merged[ip] || {};
    merged[ip] = {
      ip: ip,
      hostname: l.hostname || prev.hostname || "",
      active: isActive,
      conns: l.conns,
      idleSec: l.idleSec,
      lastSeen: prev.lastSeen || mon.reportedAt || "",
      lastSeenMs: prev.lastSeenMs || mon.reportedAtMs || 0
    };
  });

  var rows = Object.keys(merged).map(function(ip) { return merged[ip]; });
  rows.sort(function(a, b) {
    if (a.active !== b.active) return a.active ? -1 : 1;
    if (b.conns !== a.conns) return b.conns - a.conns;
    return b.lastSeenMs - a.lastSeenMs;
  });

  var activeCount = rows.filter(function(r) { return r.active; }).length;
  return { rows: rows, activeCount: activeCount, reportedAt: mon.reportedAt || "" };
}

function formatDeviceTitle_(dev) {
  if (dev.hostname && dev.hostname !== dev.ip) {
    return dev.hostname + " (" + dev.ip + ")";
  }
  return dev.ip;
}

// ===== CHAT REST API & HANG DOI AUTO-CLEAN =====

function base64Url_(input) {
  var bytes = (typeof input === "string") ? Utilities.newBlob(input).getBytes() : input;
  return Utilities.base64EncodeWebSafe(bytes).replace(/=+$/, "");
}

function getChatBotToken_() {
  var cache = CacheService.getScriptCache();
  var cached = cache.get("CHAT_BOT_TOKEN");
  if (cached) return cached;

  var rawSa = getProp_().getProperty("SA_JSON");
  if (!rawSa) return "";

  var sa = JSON.parse(rawSa);
  var privateKey = String(sa.private_key || "").replace(/\\n/g, "\n");
  var nowSec = Math.floor(Date.now() / 1000);
  var header = { alg: "RS256", typ: "JWT" };
  var claimSet = {
    iss: sa.client_email,
    scope: "https://www.googleapis.com/auth/chat.bot",
    aud: "https://oauth2.googleapis.com/token",
    exp: nowSec + 3600,
    iat: nowSec
  };
  var signingInput = base64Url_(JSON.stringify(header)) + "." + base64Url_(JSON.stringify(claimSet));
  var sig = Utilities.computeRsaSha256Signature(signingInput, privateKey);
  var jwt = signingInput + "." + base64Url_(sig);

  var res = UrlFetchApp.fetch("https://oauth2.googleapis.com/token", {
    method: "post",
    payload: {
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion: jwt
    },
    muteHttpExceptions: true
  });
  if (res.getResponseCode() !== 200) {
    Logger.log("Token error: " + res.getContentText());
    return "";
  }
  var token = (JSON.parse(res.getContentText()) || {}).access_token || "";
  if (token) cache.put("CHAT_BOT_TOKEN", token, 3000);
  return token;
}

function createChatMessage_(spaceName, messageObj, viewerName, isDm) {
  if (!spaceName) return "";
  var token = getChatBotToken_();
  if (!token) return "";

  var payload = Object.assign({}, messageObj);
  if (!isDm && viewerName) {
    payload.privateMessageViewer = { name: viewerName };
  }
  var res = UrlFetchApp.fetch("https://chat.googleapis.com/v1/" + spaceName + "/messages", {
    method: "post",
    contentType: "application/json",
    headers: { Authorization: "Bearer " + token },
    payload: JSON.stringify(payload),
    muteHttpExceptions: true
  });
  if (res.getResponseCode() < 200 || res.getResponseCode() >= 300) {
    Logger.log("Create error (" + res.getResponseCode() + "): " + res.getContentText());
    return "";
  }
  var created = JSON.parse(res.getContentText());
  return (created && created.name) ? String(created.name) : "";
}

function deleteChatMessage_(messageName) {
  if (!messageName) return false;
  var token = getChatBotToken_();
  if (!token) return false;

  var res = UrlFetchApp.fetch("https://chat.googleapis.com/v1/" + messageName, {
    method: "delete",
    headers: { Authorization: "Bearer " + token },
    muteHttpExceptions: true
  });
  var code = res.getResponseCode();
  if (code < 200 || code >= 300) {
    Logger.log("Delete error (" + code + "): " + res.getContentText());
    return false;
  }
  return true;
}

function getCleanState_() {
  var raw = getProp_().getProperty("CLEAN_STATE");
  if (!raw) return { lastByUser: {}, queue: [] };
  try {
    var parsed = JSON.parse(raw);
    return {
      lastByUser: parsed.lastByUser || {},
      queue: Array.isArray(parsed.queue) ? parsed.queue : []
    };
  } catch (e) {
    return { lastByUser: {}, queue: [] };
  }
}

function saveCleanState_(state) {
  getProp_().setProperty("CLEAN_STATE", JSON.stringify(state));
}

function trackAndReplacePanel_(userKey, newMsgName) {
  if (!newMsgName) return;
  var lock = LockService.getScriptLock();
  lock.tryLock(3000);
  try {
    var st = getCleanState_();
    var oldName = st.lastByUser[userKey];
    if (oldName && oldName !== newMsgName) {
      deleteChatMessage_(oldName);
      st.queue = st.queue.filter(function(item) { return item.name !== oldName; });
    }
    st.lastByUser[userKey] = newMsgName;
    st.queue.push({
      name: newMsgName,
      expireAt: Date.now() + (CONFIG_.PANEL_EXPIRE_SEC * 1000)
    });
    saveCleanState_(st);
  } finally {
    lock.releaseLock();
  }
}

function extendPanelExpiry_(msgName) {
  if (!msgName) return;
  var lock = LockService.getScriptLock();
  lock.tryLock(2000);
  try {
    var st = getCleanState_();
    var updated = false;
    for (var i = 0; i < st.queue.length; i++) {
      if (st.queue[i].name === msgName) {
        st.queue[i].expireAt = Date.now() + (CONFIG_.PANEL_EXPIRE_SEC * 1000);
        updated = true;
      }
    }
    if (updated) saveCleanState_(st);
  } finally {
    lock.releaseLock();
  }
}

function untrackMessage_(msgName) {
  if (!msgName) return;
  var lock = LockService.getScriptLock();
  lock.tryLock(2000);
  try {
    var st = getCleanState_();
    st.queue = st.queue.filter(function(item) { return item.name !== msgName; });
    Object.keys(st.lastByUser).forEach(function(k) {
      if (st.lastByUser[k] === msgName) delete st.lastByUser[k];
    });
    saveCleanState_(st);
  } finally {
    lock.releaseLock();
  }
}

function autoCleanExpiredMessages() {
  var lock = LockService.getScriptLock();
  if (!lock.tryLock(3000)) return;
  try {
    var st = getCleanState_();
    if (st.queue.length === 0) return;
    var now = Date.now();
    var remain = [];
    for (var i = 0; i < st.queue.length; i++) {
      var item = st.queue[i];
      if (now >= item.expireAt) {
        deleteChatMessage_(item.name);
        Object.keys(st.lastByUser).forEach(function(k) {
          if (st.lastByUser[k] === item.name) delete st.lastByUser[k];
        });
      } else {
        remain.push(item);
      }
    }
    st.queue = remain;
    saveCleanState_(st);
  } finally {
    lock.releaseLock();
  }
}

function cleanAllTrackedNow_() {
  var lock = LockService.getScriptLock();
  lock.tryLock(3000);
  try {
    var st = getCleanState_();
    var deleted = {};
    st.queue.forEach(function(item) {
      if (!deleted[item.name]) {
        deleteChatMessage_(item.name);
        deleted[item.name] = true;
      }
    });
    Object.keys(st.lastByUser).forEach(function(k) {
      var n = st.lastByUser[k];
      if (n && !deleted[n]) {
        deleteChatMessage_(n);
        deleted[n] = true;
      }
    });
    saveCleanState_({ lastByUser: {}, queue: [] });
    return Object.keys(deleted).length;
  } finally {
    lock.releaseLock();
  }
}

function sendCleanMessage_(spaceName, userKey, messageObj, viewerName, isDm, autoDelete5s) {
  var msgName = createChatMessage_(spaceName, messageObj, viewerName, isDm);
  if (!msgName) return false;

  if (autoDelete5s || CONFIG_.CLEAN_ALL_IN_5S) {
    Utilities.sleep(CONFIG_.AUTO_DELETE_MS);
    deleteChatMessage_(msgName);
  } else {
    trackAndReplacePanel_(userKey, msgName);
  }
  return true;
}

// ===== TRICH XUAT DU LIEU SU KIEN GOOGLE CHAT =====

function extractActor_(event, allowMessageSender) {
  var u = null;
  if (event && event.chat && event.chat.user) u = event.chat.user;
  else if (event && event.user) u = event.user;
  else if (allowMessageSender && event && event.chat && event.chat.messagePayload &&
    event.chat.messagePayload.message && event.chat.messagePayload.message.sender) {
    u = event.chat.messagePayload.message.sender;
  }
  return {
    name: u && u.name ? String(u.name) : "",
    email: u && u.email ? String(u.email).trim().toLowerCase() : ""
  };
}

function extractSpace_(event) {
  if (event && event.chat && event.chat.appCommandPayload && event.chat.appCommandPayload.space) return event.chat.appCommandPayload.space;
  if (event && event.chat && event.chat.messagePayload && event.chat.messagePayload.space) return event.chat.messagePayload.space;
  if (event && event.chat && event.chat.buttonClickedPayload && event.chat.buttonClickedPayload.space) return event.chat.buttonClickedPayload.space;
  if (event && event.chat && event.chat.space) return event.chat.space;
  if (event && event.space) return event.space;
  return null;
}

function isDmSpace_(event) {
  var space = extractSpace_(event);
  return Boolean(space && (space.type === "DM" || space.singleUserBotDm === true));
}

function extractClickedMessageName_(event) {
  if (event && event.chat && event.chat.buttonClickedPayload &&
    event.chat.buttonClickedPayload.message && event.chat.buttonClickedPayload.message.name) {
    return String(event.chat.buttonClickedPayload.message.name);
  }
  if (event && event.message && event.message.name) return String(event.message.name);
  return "";
}

function isValidCompanyEmail_(email) {
  var suffix = CONFIG_.ALLOWED_DOMAIN.toLowerCase();
  return Boolean(email) && email.length > suffix.length && email.slice(-suffix.length) === suffix;
}

function checkChatAccess_(email) {
  if (email === CONFIG_.ADMIN_EMAIL.toLowerCase()) {
    return { allowed: true, isAdmin: true };
  }
  if (!isValidCompanyEmail_(email)) {
    return { allowed: false, error: "Chỉ hỗ trợ email đuôi " + CONFIG_.ALLOWED_DOMAIN + "." };
  }
  return { allowed: true, isAdmin: false };
}

function extractParam_(event, key) {
  if (event && event.commonEventObject && event.commonEventObject.parameters && event.commonEventObject.parameters[key]) {
    return String(event.commonEventObject.parameters[key]);
  }
  if (event && event.common && event.common.parameters && event.common.parameters[key]) {
    return String(event.common.parameters[key]);
  }
  return "";
}

function extractFormInput_(event, fieldName) {
  try {
    var inputs = event && event.commonEventObject && event.commonEventObject.formInputs;
    if (inputs && inputs[fieldName] && inputs[fieldName].stringInputs && inputs[fieldName].stringInputs.value) {
      return String(inputs[fieldName].stringInputs.value[0]);
    }
  } catch (e) {}
  return "";
}

function extractDropdownValue_(event) {
  return (extractFormInput_(event, "proxy_menu") || "STATUS").trim().toUpperCase();
}

function extractRawMessageText_(event) {
  var msg = null;
  if (event && event.chat && event.chat.messagePayload && event.chat.messagePayload.message) msg = event.chat.messagePayload.message;
  else if (event && event.message) msg = event.message;
  if (!msg) return "";
  var raw = (msg.argumentText !== undefined && msg.argumentText !== null) ? msg.argumentText : (msg.text || "");
  return String(raw).trim();
}

function wrapCreate_(messageObj, viewerName, isDm) {
  if (!isDm && viewerName) messageObj.privateMessageViewer = { name: viewerName };
  return { hostAppDataAction: { chatDataAction: { createMessageAction: { message: messageObj } } } };
}

function wrapUpdate_(messageObj) {
  return { hostAppDataAction: { chatDataAction: { updateMessageAction: { message: messageObj } } } };
}

function wrapSilentAck_(toastText) {
  return {
    action: {
      notification: {
        text: toastText || "Đã xong."
      }
    }
  };
}

// ===== GIAO DIEN THE GOOGLE CHAT (HUB BOT + BASIC AUTH + IP/TEN MAY) =====

function buildLauncherCard_() {
  var buttons = [{
    text: "Mở bảng Proxy & Lấy User/Pass",
    onClick: { action: { function: "onOpenPrivatePanel" } }
  }];
  if (CONFIG_.PROXY_SWITCHER_URL) {
    buttons.push({
      text: "Cài Proxy Switcher (Store)",
      onClick: { openLink: { url: CONFIG_.PROXY_SWITCHER_URL } }
    });
  }

  return {
    cardsV2: [{
      cardId: "proxy_launcher_card",
      card: {
        header: {
          title: "Foxconn Proxy Hub",
          subtitle: "Basic Auth (User/Pass) • Nhập vào Proxy Switcher"
        },
        sections: [{
          widgets: [
            {
              textParagraph: {
                text: "Bấm <b>Mở bảng Proxy</b> (hoặc gõ <b>/status</b>) để xem <b>IP:Port</b> và <b>User/Pass Basic Auth</b> hiện tại (chỉ mình bạn thấy). Admin có thể đổi User/Pass trực tiếp ngay trong bảng này."
              }
            },
            { buttonList: { buttons: buttons } }
          ]
        }]
      }
    }]
  };
}

function buildQuickReplyText_(cmd, isAdmin, noteText) {
  var desired = getDesiredState_();
  var report = getDeviceReport_();
  var auth = getSharedAuth_();
  var devInfo = buildDeviceListForUi_();
  var endpoint = (report && report.ip) ? (report.ip + ":" + report.port) : "Chưa có IP";
  var runningText = (report && report.running) ? "ĐANG BẬT" : "ĐANG TẮT";
  var timeText = (report && report.updatedAt) ? report.updatedAt : "Chưa cập nhật";
  var sec = Math.round(CONFIG_.AUTO_DELETE_MS / 1000);
  var authLine = auth.requireAuth
    ? ("*Basic Auth:* `" + auth.username + "` / `" + auth.password + "`")
    : "*Basic Auth:* Đang tắt (không cần mật khẩu)";

  if (noteText) {
    return { text: noteText + "\n_(Tự xóa sau " + sec + "s)_" };
  }
  if (cmd === "PING") {
    return {
      text: "*PONG!* `" + endpoint + "` | " + runningText + " | Đang kết nối: *" + devInfo.activeCount + " máy*\nCập nhật: " + timeText + "\n_(Tự xóa sau " + sec + "s)_"
    };
  }
  var extra = isAdmin ? (" | Lệnh ĐT: " + desired + " | Đang chạy: " + devInfo.activeCount + " máy") : "";
  return {
    text: "*Proxy:* `" + endpoint + "`\n*Trạng thái:* " + ((report && report.ssid) ? report.ssid : "Wi-Fi") + " | " + runningText + extra + "\n" + authLine + "\n*Cập nhật:* " + timeText + "\n_(Tự xóa sau " + sec + "s — bấm thẻ Hub nếu muốn mở lâu hơn để copy)_"
  };
}

function buildPrivateCard_(isAdmin, viewMode, noteText) {
  var mode = (viewMode === "PING" || ((viewMode === "USERS" || viewMode === "AUTH") && isAdmin)) ? viewMode : "STATUS";
  var desired = getDesiredState_();
  var report = getDeviceReport_();
  var auth = getSharedAuth_();
  var devInfo = buildDeviceListForUi_();
  var maxDev = getMaxDevices_();
  var endpoint = (report && report.ip) ? (report.ip + ":" + report.port) : "Chưa có IP từ điện thoại";
  var runningText = (report && report.running) ? "ĐANG BẬT" : "ĐANG TẮT";
  var timeText = (report && report.updatedAt) ? report.updatedAt : "Chưa cập nhật";

  var items = [
    { text: "Xem IP & Basic Auth (/status)", value: "STATUS", selected: mode === "STATUS" },
    { text: "Ping kiểm tra (/ping)", value: "PING", selected: mode === "PING" }
  ];
  if (isAdmin) {
    items.push({ text: "[Admin] Máy đang đăng nhập (/user)", value: "USERS", selected: mode === "USERS" });
    items.push({ text: "[Admin] Đổi User/Pass Basic Auth", value: "AUTH", selected: mode === "AUTH" });
    items.push({ text: "[Admin] Bật Server điện thoại (/start)", value: "START", selected: false });
    items.push({ text: "[Admin] Tắt Server điện thoại (/off)", value: "OFF", selected: false });
  }

  var widgets = [{
    selectionInput: {
      name: "proxy_menu",
      label: "Chuyển mục (tự dọn bảng cũ)",
      type: "DROPDOWN",
      items: items,
      onChangeAction: { function: "onDropdownChange" }
    }
  }];

  if (mode === "AUTH" && isAdmin) {
    widgets.push({
      decoratedText: {
        topLabel: "Basic Auth hiện tại (đồng bộ sang điện thoại sau ~4s)",
        text: (auth.requireAuth ? "🔒 ĐANG BẬT 407" : "🔓 ĐANG TẮT") + " | " + auth.username + " / " + auth.password
      }
    });
    widgets.push({
      textInput: {
        name: "auth_user",
        label: "Username Basic Auth",
        value: auth.username
      }
    });
    widgets.push({
      textInput: {
        name: "auth_pass",
        label: "Password Basic Auth (đổi sẽ cắt ngay các máy đang dùng pass cũ)",
        value: auth.password
      }
    });
    widgets.push({
      buttonList: {
        buttons: [
          { text: "Lưu User/Pass", onClick: { action: { function: "onSaveBasicAuth" } } },
          { text: "Đổi Pass ngẫu nhiên", onClick: { action: { function: "onRandomBasicPass" } } },
          {
            text: auth.requireAuth ? "Tắt Auth 407" : "Bật Auth 407",
            onClick: { action: { function: "onToggleRequireAuth" } }
          }
        ]
      }
    });
    widgets.push({
      textParagraph: {
        text: "<i>Mẹo nhanh: bạn cũng có thể gõ thẳng <b>auth user mới pass mới</b> hoặc <b>pass matkhaumoi</b> trong khung chat. Cập nhật lần cuối: " + (auth.updatedAt || "--") + " (" + auth.updatedBy + ").</i>"
      }
    });
  } else if (mode === "PING") {
    widgets.push({ decoratedText: { topLabel: "Kết quả Ping", text: "PONG! " + endpoint + " | " + runningText } });
    widgets.push({ decoratedText: { topLabel: "Máy đang kết nối", text: devInfo.activeCount + " / " + maxDev + " máy tối đa" } });
    widgets.push({ decoratedText: { topLabel: "Đồng bộ gần nhất", text: timeText } });
  } else if (mode === "USERS" && isAdmin) {
    widgets.push({
      decoratedText: {
        topLabel: "Theo dõi máy đã đăng nhập (Tên máy / IP LAN)",
        text: "Đang dùng: " + devInfo.activeCount + " máy | Giới hạn: " + maxDev + " máy đồng thời"
      }
    });

    widgets.push({
      buttonList: {
        buttons: [
          { text: "-1 Máy", onClick: { action: { function: "onChangeLimit", parameters: [{ key: "delta", value: "-1" }] } } },
          { text: "+1 Máy", onClick: { action: { function: "onChangeLimit", parameters: [{ key: "delta", value: "1" }] } } },
          { text: "Đổi Pass (Ngắt hết)", onClick: { action: { function: "onRandomBasicPass", parameters: [{ key: "returnMode", value: "USERS" }] } } }
        ]
      }
    });

    var blockedIps = getBlockedIps_();
    if (devInfo.rows.length === 0) {
      widgets.push({ textParagraph: { text: "<i>Chưa có máy nào đăng nhập Proxy.</i>" } });
    } else {
      for (var i = 0; i < devInfo.rows.length; i++) {
        var d = devInfo.rows[i];
        var isBlocked = Boolean(blockedIps[d.ip]);
        var stateTxt = d.active
          ? ("🟢 ĐANG DÙNG • " + d.conns + " luồng kết nối")
          : ("⚪ Đã ngắt • Gần nhất: " + (d.lastSeen || "--"));
        widgets.push({
          decoratedText: {
            topLabel: (i + 1) + ". " + formatDeviceTitle_(d),
            text: isBlocked ? ("🔒 Đang bị chặn IP | " + stateTxt) : stateTxt,
            button: {
              text: isBlocked ? "Bỏ chặn" : "Chặn IP",
              onClick: {
                action: {
                  function: isBlocked ? "onUnblockIp" : "onBlockIp",
                  parameters: [{ key: "targetIp", value: d.ip }]
                }
              }
            }
          }
        });
      }
    }

    var bKeys = Object.keys(blockedIps);
    if (bKeys.length > 0) {
      widgets.push({ textParagraph: { text: "<b>Danh sách IP đang chặn (" + bKeys.length + "):</b>" } });
      for (var j = 0; j < bKeys.length; j++) {
        var bip = bKeys[j];
        widgets.push({
          decoratedText: {
            topLabel: "🔒 " + bip,
            text: "Chặn từ " + blockedIps[bip],
            button: {
              text: "Bỏ chặn",
              onClick: {
                action: {
                  function: "onUnblockIp",
                  parameters: [{ key: "targetIp", value: bip }]
                }
              }
            }
          }
        });
      }
    }

    if (devInfo.rows.length > 0) {
      widgets.push({
        buttonList: {
          buttons: [{
            text: "Xóa lịch sử máy đã ngắt",
            onClick: { action: { function: "onClearHistory" } }
          }]
        }
      });
    }
  } else {
    widgets.push({ decoratedText: { topLabel: "Địa chỉ Proxy (HTTP / HTTPS)", text: endpoint } });
    widgets.push({
      decoratedText: {
        topLabel: "Server điện thoại",
        text: ((report && report.ssid) ? report.ssid : "Wi-Fi") + " | " + runningText + (isAdmin ? (" (Lệnh: " + desired + " • " + devInfo.activeCount + " máy đang dùng)") : "")
      }
    });

    var authWidget = {
      topLabel: "Basic Auth (nhập vào Proxy Switcher)",
      text: auth.requireAuth
        ? ("User: " + auth.username + "   |   Pass: " + auth.password)
        : "Đang tắt xác thực (không cần User/Pass)"
    };
    if (isAdmin) {
      authWidget.button = {
        text: "Đổi User/Pass",
        onClick: {
          action: {
            function: "onRefreshPanel",
            parameters: [{ key: "mode", value: "AUTH" }]
          }
        }
      };
    }
    widgets.push({ decoratedText: authWidget });
    widgets.push({ decoratedText: { topLabel: "Cập nhật lần cuối", text: timeText } });
  }

  if (noteText) widgets.push({ textParagraph: { text: "<i>" + noteText + "</i>" } });

  var footerBtns = [
    {
      text: "Làm mới",
      onClick: {
        action: {
          function: "onRefreshPanel",
          parameters: [{ key: "mode", value: mode }]
        }
      }
    },
    {
      text: "Đóng & Xóa",
      onClick: { action: { function: "onDismissPrivate" } }
    }
  ];
  if (CONFIG_.PROXY_SWITCHER_URL && mode === "STATUS") {
    footerBtns.unshift({
      text: "Proxy Switcher (Store)",
      onClick: { openLink: { url: CONFIG_.PROXY_SWITCHER_URL } }
    });
  }

  widgets.push({ buttonList: { buttons: footerBtns } });

  var sub = CONFIG_.CLEAN_ALL_IN_5S
    ? ("Tự xóa sau " + Math.round(CONFIG_.AUTO_DELETE_MS / 1000) + "s")
    : ("Riêng tư • Tự dọn sau " + CONFIG_.PANEL_EXPIRE_SEC + "s nếu quên đóng");

  return {
    cardsV2: [{
      cardId: "proxy_private_panel",
      card: {
        header: {
          title: isAdmin ? "Proxy Panel (Admin)" : "Proxy Panel (User)",
          subtitle: sub
        },
        sections: [{ widgets: widgets }]
      }
    }]
  };
}

function handleCommand_(event, rawCmd, isUpdate, allowMessageSender, autoDeleteQuick) {
  var actor = extractActor_(event, allowMessageSender);
  var space = extractSpace_(event);
  var spaceName = (space && space.name) ? String(space.name) : "";
  var isDm = isDmSpace_(event);
  var userKey = spaceName + "|" + (actor.email || actor.name || "anon");
  var access = checkChatAccess_(actor.email);

  if (!access.allowed) {
    if (!isUpdate && sendCleanMessage_(spaceName, userKey, { text: access.error }, actor.name, isDm, true)) {
      return wrapSilentAck_("Đã tự dọn tin nhắn.");
    }
    return isUpdate
      ? wrapUpdate_({ cardsV2: [{ cardId: "proxy_denied", card: { sections: [{ widgets: [{ textParagraph: { text: access.error } }] }] } }] })
      : wrapCreate_({ text: access.error }, actor.name, isDm);
  }

  var cmd = String(rawCmd || "STATUS").toUpperCase();
  if (cmd === "START") cmd = "ON";
  var viewMode = "STATUS";
  var note = "";

  if (cmd === "ON" || cmd === "OFF") {
    if (!access.isAdmin) {
      note = "Từ chối: chỉ Admin mới bật/tắt Proxy trên điện thoại (/start, /off).";
    } else {
      setDesiredState_(cmd);
      var cmdLabel = (cmd === "ON") ? "/start (Bật Server điện thoại)" : "/off (Tắt Server điện thoại)";
      note = "Đã gửi lệnh *" + cmdLabel + "* (điện thoại áp dụng sau ~4 giây).";
    }
  } else if (cmd === "USERS" || cmd === "USER") {
    if (!access.isAdmin) note = "Từ chối: chỉ Admin mới xem được danh sách máy đăng nhập (/user).";
    else viewMode = "USERS";
  } else if (cmd === "AUTH") {
    if (!access.isAdmin) note = "Từ chối: chỉ Admin mới đổi được User/Pass Basic Auth.";
    else viewMode = "AUTH";
  } else if (cmd === "PING") {
    viewMode = "PING";
  }

  if (isUpdate) {
    extendPanelExpiry_(extractClickedMessageName_(event));
    return wrapUpdate_(buildPrivateCard_(access.isAdmin, viewMode, note));
  }

  if (autoDeleteQuick && viewMode !== "USERS" && viewMode !== "AUTH") {
    var quickMsg = buildQuickReplyText_(cmd, access.isAdmin, note);
    if (sendCleanMessage_(spaceName, userKey, quickMsg, actor.name, isDm, true)) {
      return wrapSilentAck_("Đã tự dọn tin nhắn.");
    }
  }

  var card = buildPrivateCard_(access.isAdmin, viewMode, note);
  if (sendCleanMessage_(spaceName, userKey, card, actor.name, isDm, false)) {
    return wrapSilentAck_("Đã mở bảng Proxy.");
  }
  return wrapCreate_(card, actor.name, isDm);
}

// ===== SU KIEN GOOGLE CHAT =====

function onAddedToSpace(event) {
  return wrapCreate_(buildLauncherCard_(), "", true);
}

function onAppCommand(event) {
  try {
    var meta = event && event.chat && event.chat.appCommandPayload && event.chat.appCommandPayload.appCommandMetadata;
    var id = meta ? Number(meta.appCommandId) : 1;
    // Command ID: 1=/status, 2=/ping, 3=/start, 4=/off, 5=/user
    var map = {
      1: "STATUS",
      2: "PING",
      3: "START",
      4: "OFF",
      5: "USERS"
    };
    return handleCommand_(event, map[id] || "STATUS", false, false, true);
  } catch (err) {
    return wrapCreate_({ text: "Lỗi lệnh /: " + String(err) }, "", true);
  }
}

function onMessage(event) {
  try {
    var actor = extractActor_(event, true);
    var space = extractSpace_(event);
    var spaceName = (space && space.name) ? String(space.name) : "";
    var isDm = isDmSpace_(event);
    var rawText = extractRawMessageText_(event);
    var lower = rawText.toLowerCase();
    var isAdmin = (actor.email === CONFIG_.ADMIN_EMAIL.toLowerCase());

    if (lower === "panel" || lower === "/panel") {
      if (!isAdmin) {
        if (sendCleanMessage_(spaceName, actor.email, { text: "Chỉ Admin mới tạo được thẻ ghim." }, actor.name, isDm, true)) {
          return wrapSilentAck_("Đã tự dọn tin nhắn.");
        }
        return wrapCreate_({ text: "Chỉ Admin mới tạo được thẻ ghim." }, actor.name, isDm);
      }
      return wrapCreate_(buildLauncherCard_(), "", true);
    }

    if (lower === "clean" || lower === "/clean") {
      if (isAdmin) {
        var n = cleanAllTrackedNow_();
        if (sendCleanMessage_(spaceName, actor.email, { text: "Đã dọn sạch " + n + " thẻ bot cũ." }, actor.name, isDm, true)) {
          return wrapSilentAck_("Đã dọn sạch " + n + " thẻ cũ.");
        }
        return wrapCreate_({ text: "Đã dọn sạch " + n + " thẻ bot cũ." }, actor.name, isDm);
      }
    }

    // Lenh doi nhanh Basic Auth trong chat: "auth user pass" hoac "pass newpass" hoac "pass random"
    if (lower === "auth" || lower === "/auth") {
      return handleCommand_(event, "AUTH", false, true, false);
    }

    if (lower.indexOf("auth ") === 0 || lower.indexOf("/auth ") === 0) {
      if (!isAdmin) {
        if (sendCleanMessage_(spaceName, actor.email, { text: "Chỉ Admin mới đổi được User/Pass Basic Auth." }, actor.name, isDm, true)) {
          return wrapSilentAck_("Đã tự dọn tin nhắn.");
        }
        return wrapCreate_({ text: "Chỉ Admin mới đổi được User/Pass Basic Auth." }, actor.name, isDm);
      }
      var parts = rawText.split(/\s+/);
      if (parts.length < 3) {
        return handleCommand_(event, "AUTH", false, true, false);
      }
      var updated = updateSharedAuth_(parts[1], parts[2], true, "Chat Admin");
      var okMsg = "Đã đổi Basic Auth thành `" + updated.username + "` / `" + updated.password + "` (điện thoại áp dụng & cắt phiên cũ sau ~4s).";
      if (sendCleanMessage_(spaceName, actor.email, { text: okMsg }, actor.name, isDm, true)) {
        return wrapSilentAck_("Đã đổi Basic Auth.");
      }
      return wrapCreate_({ text: okMsg }, actor.name, isDm);
    }

    if (lower.indexOf("pass ") === 0 || lower.indexOf("/pass ") === 0) {
      if (!isAdmin) {
        if (sendCleanMessage_(spaceName, actor.email, { text: "Chỉ Admin mới đổi được mật khẩu Proxy." }, actor.name, isDm, true)) {
          return wrapSilentAck_("Đã tự dọn tin nhắn.");
        }
        return wrapCreate_({ text: "Chỉ Admin mới đổi được mật khẩu Proxy." }, actor.name, isDm);
      }
      var pParts = rawText.split(/\s+/);
      var reqPass = pParts[1] || "";
      var nextPass = (reqPass.toLowerCase() === "random" || reqPass.toLowerCase() === "rand")
        ? generateRandomPass_()
        : reqPass;
      var upd = updateSharedAuth_(null, nextPass, true, "Chat Admin");
      var pMsg = "Đã đổi mật khẩu Basic Auth: `" + upd.username + "` / `" + upd.password + "` (điện thoại cắt phiên cũ sau ~4s).";
      if (sendCleanMessage_(spaceName, actor.email, { text: pMsg }, actor.name, isDm, true)) {
        return wrapSilentAck_("Đã đổi mật khẩu.");
      }
      return wrapCreate_({ text: pMsg }, actor.name, isDm);
    }

    if (lower.indexOf("limit ") === 0 || lower.indexOf("/limit ") === 0) {
      if (!isAdmin) {
        if (sendCleanMessage_(spaceName, actor.email, { text: "Chỉ Admin mới đổi được giới hạn số máy." }, actor.name, isDm, true)) {
          return wrapSilentAck_("Đã tự dọn tin nhắn.");
        }
        return wrapCreate_({ text: "Chỉ Admin mới đổi được giới hạn số máy." }, actor.name, isDm);
      }
      var num = Number(rawText.split(/\s+/)[1]);
      var saved = setMaxDevices_(num);
      var msgTxt = "Đã cập nhật giới hạn tối đa thành *" + saved + " máy đồng thời*.";
      if (sendCleanMessage_(spaceName, actor.email, { text: msgTxt }, actor.name, isDm, true)) {
        return wrapSilentAck_("Đã cập nhật giới hạn.");
      }
      return wrapCreate_({ text: msgTxt }, actor.name, isDm);
    }

    var cmd = "STATUS";
    if (lower === "ping" || lower === "/ping") cmd = "PING";
    else if (lower === "start" || lower === "/start" || lower === "on" || lower === "/on" || lower === "bật" || lower === "bat") cmd = "START";
    else if (lower === "off" || lower === "/off" || lower === "tắt" || lower === "tat") cmd = "OFF";
    else if (lower === "user" || lower === "/user" || lower === "users" || lower === "/users") cmd = "USERS";

    return handleCommand_(event, cmd, false, true, true);
  } catch (err) {
    return wrapCreate_({ text: "Lỗi onMessage: " + String(err) }, "", true);
  }
}

function onOpenPrivatePanel(event) {
  return handleCommand_(event, "STATUS", false, false, false);
}

function onDropdownChange(event) {
  return handleCommand_(event, extractDropdownValue_(event), true, false, false);
}

function onRefreshPanel(event) {
  var mode = extractParam_(event, "mode") || "STATUS";
  return handleCommand_(event, mode, true, false, false);
}

function onSaveBasicAuth(event) {
  try {
    var actor = extractActor_(event, false);
    if (actor.email !== CONFIG_.ADMIN_EMAIL.toLowerCase()) {
      return wrapUpdate_(buildPrivateCard_(false, "STATUS", "Chỉ Admin mới đổi được Basic Auth."));
    }
    var newUser = extractFormInput_(event, "auth_user").trim();
    var newPass = extractFormInput_(event, "auth_pass").trim();
    if (!newUser || !newPass) {
      return wrapUpdate_(buildPrivateCard_(true, "AUTH", "Username và Password không được để trống."));
    }
    var saved = updateSharedAuth_(newUser, newPass, true, "Hub Bot");
    extendPanelExpiry_(extractClickedMessageName_(event));
    return wrapUpdate_(buildPrivateCard_(true, "AUTH", "Đã lưu: " + saved.username + " / " + saved.password + " (điện thoại đồng bộ & cắt phiên cũ sau ~4s)."));
  } catch (err) {
    return wrapUpdate_(buildPrivateCard_(true, "AUTH", "Lỗi lưu Basic Auth: " + String(err)));
  }
}

function onRandomBasicPass(event) {
  try {
    var actor = extractActor_(event, false);
    if (actor.email !== CONFIG_.ADMIN_EMAIL.toLowerCase()) {
      return wrapUpdate_(buildPrivateCard_(false, "STATUS", "Chỉ Admin mới đổi được mật khẩu."));
    }
    var returnMode = extractParam_(event, "returnMode") || "AUTH";
    var saved = updateSharedAuth_(null, generateRandomPass_(), true, "Hub Bot");
    extendPanelExpiry_(extractClickedMessageName_(event));
    return wrapUpdate_(buildPrivateCard_(true, returnMode, "Đã đổi Pass mới: " + saved.username + " / " + saved.password + " — các máy cũ bị ngắt sau ~4s."));
  } catch (err) {
    return wrapUpdate_(buildPrivateCard_(true, "AUTH", "Lỗi đổi Pass: " + String(err)));
  }
}

function onToggleRequireAuth(event) {
  try {
    var actor = extractActor_(event, false);
    if (actor.email !== CONFIG_.ADMIN_EMAIL.toLowerCase()) {
      return wrapUpdate_(buildPrivateCard_(false, "STATUS", "Chỉ Admin mới bật/tắt Auth 407."));
    }
    var cur = getSharedAuth_();
    var saved = updateSharedAuth_(null, null, !cur.requireAuth, "Hub Bot");
    extendPanelExpiry_(extractClickedMessageName_(event));
    return wrapUpdate_(buildPrivateCard_(true, "AUTH", saved.requireAuth ? "Đã BẬT bắt buộc Basic Auth 407." : "Đã TẮT yêu cầu Basic Auth (mở tự do)."));
  } catch (err) {
    return wrapUpdate_(buildPrivateCard_(true, "AUTH", "Lỗi đổi trạng thái Auth: " + String(err)));
  }
}

function onChangeLimit(event) {
  try {
    var actor = extractActor_(event, false);
    if (actor.email !== CONFIG_.ADMIN_EMAIL.toLowerCase()) {
      return wrapUpdate_(buildPrivateCard_(false, "STATUS", "Chỉ Admin mới đổi được giới hạn số máy."));
    }
    var delta = Number(extractParam_(event, "delta") || 0);
    var nextLimit = setMaxDevices_(getMaxDevices_() + delta);
    extendPanelExpiry_(extractClickedMessageName_(event));
    return wrapUpdate_(buildPrivateCard_(true, "USERS", "Đã đổi giới hạn thành " + nextLimit + " máy đồng thời."));
  } catch (err) {
    return wrapUpdate_(buildPrivateCard_(true, "USERS", "Lỗi đổi giới hạn: " + String(err)));
  }
}

function onBlockIp(event) {
  try {
    var actor = extractActor_(event, false);
    if (actor.email !== CONFIG_.ADMIN_EMAIL.toLowerCase()) {
      return wrapUpdate_(buildPrivateCard_(false, "STATUS", "Chỉ Admin mới có quyền chặn IP."));
    }
    var targetIp = extractParam_(event, "targetIp").trim();
    if (targetIp) {
      var lock = LockService.getScriptLock();
      lock.tryLock(3000);
      try {
        var blocked = getBlockedIps_();
        blocked[targetIp] = nowVn_();
        saveBlockedIps_(blocked);
      } finally {
        lock.releaseLock();
      }
    }
    extendPanelExpiry_(extractClickedMessageName_(event));
    return wrapUpdate_(buildPrivateCard_(true, "USERS", "Đã chặn IP " + targetIp + " (điện thoại cắt kết nối sau ~4s)."));
  } catch (err) {
    return wrapUpdate_(buildPrivateCard_(true, "USERS", "Lỗi chặn IP: " + String(err)));
  }
}

function onUnblockIp(event) {
  try {
    var actor = extractActor_(event, false);
    if (actor.email !== CONFIG_.ADMIN_EMAIL.toLowerCase()) {
      return wrapUpdate_(buildPrivateCard_(false, "STATUS", "Chỉ Admin mới có quyền bỏ chặn IP."));
    }
    var targetIp = extractParam_(event, "targetIp").trim();
    if (targetIp) {
      var lock = LockService.getScriptLock();
      lock.tryLock(3000);
      try {
        var blocked = getBlockedIps_();
        delete blocked[targetIp];
        saveBlockedIps_(blocked);
      } finally {
        lock.releaseLock();
      }
    }
    extendPanelExpiry_(extractClickedMessageName_(event));
    return wrapUpdate_(buildPrivateCard_(true, "USERS", "Đã bỏ chặn IP " + targetIp + "."));
  } catch (err) {
    return wrapUpdate_(buildPrivateCard_(true, "USERS", "Lỗi bỏ chặn IP: " + String(err)));
  }
}

function onClearHistory(event) {
  try {
    var actor = extractActor_(event, false);
    if (actor.email !== CONFIG_.ADMIN_EMAIL.toLowerCase()) {
      return wrapUpdate_(buildPrivateCard_(false, "STATUS", "Chỉ Admin mới xóa được lịch sử."));
    }
    clearDeviceHistory_();
    extendPanelExpiry_(extractClickedMessageName_(event));
    return wrapUpdate_(buildPrivateCard_(true, "USERS", "Đã dọn lịch sử các máy cũ."));
  } catch (err) {
    return wrapUpdate_(buildPrivateCard_(true, "USERS", "Lỗi dọn lịch sử: " + String(err)));
  }
}

function onDismissPrivate(event) {
  var msgName = extractClickedMessageName_(event);
  untrackMessage_(msgName);
  if (deleteChatMessage_(msgName)) return wrapSilentAck_("Đã đóng và xóa bảng Proxy.");
  return wrapUpdate_({
    cardsV2: [{
      cardId: "proxy_dismissed",
      card: { sections: [{ widgets: [{ textParagraph: { text: "<i>Đã đóng bảng Proxy.</i>" } }] }] }
    }]
  });
}

// ===== ENDPOINT WEB APP (DONG BO 2 CHIEU VOI APP ANDROID PROXY SERVER) =====

function buildPhoneSyncResponse_(report) {
  var auth = getSharedAuth_();
  var blockedObj = getBlockedIps_();
  return {
    ok: true,
    desiredState: getDesiredState_(),
    requireAuth: auth.requireAuth,
    authUser: auth.username,
    authPass: auth.password,
    authVersion: auth.version,
    maxDevices: getMaxDevices_(),
    blockedIps: Object.keys(blockedObj),
    report: report || getDeviceReport_()
  };
}

function doGet(e) {
  var params = (e && e.parameter) ? e.parameter : {};
  var action = String(params.action || "").trim().toLowerCase();

  if (params.setDesired === "ON" || params.setDesired === "OFF") {
    setDesiredState_(params.setDesired);
  }

  // Admin cap nhat User/Pass truc tiep tu App Android -> dong bo nguoc len Bot
  if (action === "update_auth" || params.setAuthUser || params.setAuthPass) {
    var reqParam = params.setRequireAuth;
    var reqBool = (reqParam === "1" || reqParam === "true") ? true
      : ((reqParam === "0" || reqParam === "false") ? false : undefined);
    updateSharedAuth_(params.setAuthUser || null, params.setAuthPass || null, reqBool, "App Android");
  }

  var report = getDeviceReport_();
  if (action === "sync" || action === "report" || params.ip !== undefined) {
    report = setDeviceReport_({
      ip: params.ip || "",
      port: params.port || 8080,
      ssid: params.ssid || "",
      running: params.running
    });
  }
  if (params.clients !== undefined) {
    saveLiveDevicesFromPhone_(params.clients);
  }

  return ContentService
    .createTextOutput(JSON.stringify(buildPhoneSyncResponse_(report)))
    .setMimeType(ContentService.MimeType.JSON);
}

function doPost(e) {
  try {
    var body = (e && e.postData && e.postData.contents) ? JSON.parse(e.postData.contents) : {};
    if (body.desiredState === "ON" || body.desiredState === "OFF") {
      setDesiredState_(body.desiredState);
    }
    if (body.setAuthUser || body.setAuthPass || body.action === "update_auth") {
      var reqBool = (typeof body.setRequireAuth === "boolean") ? body.setRequireAuth : undefined;
      updateSharedAuth_(body.setAuthUser || null, body.setAuthPass || null, reqBool, "App Android");
    }
    if (body.type === "report" || body.ip !== undefined) {
      setDeviceReport_(body);
    }
    if (body.clients !== undefined) {
      saveLiveDevicesFromPhone_(body.clients);
    }
    return ContentService
      .createTextOutput(JSON.stringify(buildPhoneSyncResponse_(getDeviceReport_())))
      .setMimeType(ContentService.MimeType.JSON);
  } catch (err) {
    return ContentService
      .createTextOutput(JSON.stringify({ ok: false, error: String(err) }))
      .setMimeType(ContentService.MimeType.JSON);
  }
}

// ===== 2 HAM KIEM TRA & BAT AUTO-CLEAN TRONG APPS SCRIPT =====

function testServiceAccount() {
  var token = getChatBotToken_();
  Logger.log(token ? ("TOKEN OK (do dai " + token.length + ")") : "LOI: Chua co SA_JSON hoac key sai");
}

function setupAutoCleanTrigger() {
  ScriptApp.getProjectTriggers().forEach(function(t) {
    if (t.getHandlerFunction() === "autoCleanExpiredMessages") {
      ScriptApp.deleteTrigger(t);
    }
  });
  ScriptApp.newTrigger("autoCleanExpiredMessages").timeBased().everyMinutes(1).create();
  Logger.log("AUTO-CLEAN TRIGGER OK (quet moi 1 phut)");
}
