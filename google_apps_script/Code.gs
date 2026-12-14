var CONFIG_ = {
  ADMIN_EMAIL: "tungntt@fih-foxconn.com",
  ALLOWED_DOMAIN: "@fih-foxconn.com",
  DEFAULT_MAX_USERS: 5,
  AUTO_DELETE_MS: 5000,   // Tu xoa lenh nhanh sau 5 giay
  PANEL_EXPIRE_SEC: 60,   // Tu quet xoa bang tuong tac neu quen dong sau 60 giay
  ONLINE_WINDOW_MS: 45000,// Coi Extension dang online neu dong bo trong vong 45 giay
  CLEAN_ALL_IN_5S: false, // Doi thanh true neu muon MOI tin nhan bot deu xoa sau 5 giay
  // Bat buoc dong nghiep da duoc moi vao Google Chat Space va go /status hoac /run it nhat 1 lan
  REQUIRE_SPACE_ACTIVATION: true,
  // Dan Web App URL (/exec) cua ban vao day de bat nut "Tu ket noi 1-Click" trong Google Chat
  WEB_APP_URL: "",
  // Dan link cai Extension (Edge Add-ons Unlisted / Chrome Web Store Unlisted / Firefox .xpi / Drive .zip)
  EXT_INSTALL_URL: ""
};

function getProp_() {
  return PropertiesService.getScriptProperties();
}

function nowVn_() {
  return new Date().toLocaleString("vi-VN", { timeZone: "Asia/Ho_Chi_Minh" });
}

function getWebAppUrl_() {
  if (CONFIG_.WEB_APP_URL && CONFIG_.WEB_APP_URL.indexOf("http") === 0) {
    return CONFIG_.WEB_APP_URL.trim();
  }
  var saved = getProp_().getProperty("WEB_APP_URL");
  if (saved && saved.indexOf("http") === 0) return saved.trim();
  try {
    var autoUrl = ScriptApp.getService().getUrl();
    if (autoUrl && autoUrl.indexOf("/exec") !== -1) return autoUrl;
  } catch (e) {}
  return "";
}

function getExtInstallUrl_() {
  if (CONFIG_.EXT_INSTALL_URL && CONFIG_.EXT_INSTALL_URL.indexOf("http") === 0) {
    return CONFIG_.EXT_INSTALL_URL.trim();
  }
  var saved = getProp_().getProperty("EXT_INSTALL_URL");
  return (saved && saved.indexOf("http") === 0) ? saved.trim() : "";
}

function buildMagicSetupUrl_(email) {
  var base = getWebAppUrl_();
  if (!base || !email) return "";
  return base + "?action=ext_setup&email=" + encodeURIComponent(email);
}

function getMaxUsers_() {
  var raw = Number(getProp_().getProperty("MAX_USERS_LIMIT"));
  if (!raw || isNaN(raw) || raw < 1) return CONFIG_.DEFAULT_MAX_USERS;
  return Math.min(100, Math.floor(raw));
}

function setMaxUsers_(val) {
  var n = Math.floor(Number(val));
  if (isNaN(n) || n < 1) n = 1;
  if (n > 100) n = 100;
  getProp_().setProperty("MAX_USERS_LIMIT", String(n));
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

function getTrackedUsers_() {
  var raw = getProp_().getProperty("TRACKED_USERS");
  if (!raw) return {};
  try {
    return JSON.parse(raw);
  } catch (e) {
    return {};
  }
}

function saveTrackedUsers_(usersObj) {
  getProp_().setProperty("TRACKED_USERS", JSON.stringify(usersObj));
}

function getAdminExtState_() {
  var raw = getProp_().getProperty("ADMIN_EXT_STATE");
  if (raw) {
    try {
      var parsed = JSON.parse(raw);
      if (parsed && parsed.email) return parsed;
    } catch (e) {}
  }
  var init = {
    email: CONFIG_.ADMIN_EMAIL.toLowerCase(),
    browserDesired: false,
    extRunning: false,
    stateVersion: 1,
    lastHeartbeat: "",
    lastHeartbeatMs: 0,
    browserName: ""
  };
  saveAdminExtState_(init);
  return init;
}

function saveAdminExtState_(st) {
  getProp_().setProperty("ADMIN_EXT_STATE", JSON.stringify(st));
}

function isUserExtOnline_(u) {
  if (!u || !u.lastHeartbeatMs) return false;
  return (Date.now() - Number(u.lastHeartbeatMs)) <= CONFIG_.ONLINE_WINDOW_MS;
}

function hasEverConnectedExt_(u) {
  return Boolean(u && Number(u.lastHeartbeatMs) > 0);
}

function countActiveBrowserUsers_(usersObj) {
  var count = 0;
  Object.keys(usersObj).forEach(function(k) {
    var u = usersObj[k];
    if (isUserExtOnline_(u) && u.extRunning) count++;
  });
  return count;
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

// ===== TRICH XUAT DU LIEU, PHAN QUYEN & TRANG THAI BROWSER =====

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

function authorizeAndTrack_(email) {
  if (email === CONFIG_.ADMIN_EMAIL.toLowerCase()) {
    return { allowed: true, isAdmin: true, userRecord: getAdminExtState_() };
  }
  if (!isValidCompanyEmail_(email)) {
    return { allowed: false, error: "Chỉ hỗ trợ email đuôi " + CONFIG_.ALLOWED_DOMAIN + "." };
  }
  var maxUsers = getMaxUsers_();
  var lock = LockService.getScriptLock();
  lock.tryLock(3000);
  try {
    var users = getTrackedUsers_();
    var now = nowVn_();
    if (users[email]) {
      users[email].lastSeen = now;
      users[email].hits = (users[email].hits || 0) + 1;
      if (typeof users[email].browserDesired !== "boolean") users[email].browserDesired = false;
      if (!users[email].stateVersion) users[email].stateVersion = 1;
    } else {
      if (Object.keys(users).length >= maxUsers) {
        return {
          allowed: false,
          error: "Đã đủ giới hạn " + maxUsers + "/" + maxUsers + " người dùng. Liên hệ " + CONFIG_.ADMIN_EMAIL + " để mở thêm slot."
        };
      }
      users[email] = {
        email: email,
        firstSeen: now,
        lastSeen: now,
        hits: 1,
        browserDesired: false,
        extRunning: false,
        stateVersion: 1,
        lastHeartbeat: "",
        lastHeartbeatMs: 0,
        browserName: ""
      };
    }
    saveTrackedUsers_(users);
    return { allowed: true, isAdmin: false, userRecord: users[email] };
  } finally {
    lock.releaseLock();
  }
}

function setUserBrowserDesired_(email, isAdmin, desiredBool) {
  var lock = LockService.getScriptLock();
  lock.tryLock(3000);
  try {
    if (isAdmin) {
      var adm = getAdminExtState_();
      adm.browserDesired = Boolean(desiredBool);
      adm.stateVersion = (Number(adm.stateVersion) || 1) + 1;
      saveAdminExtState_(adm);
      return adm;
    }
    var users = getTrackedUsers_();
    var u = users[email];
    if (!u) return null;
    u.browserDesired = Boolean(desiredBool);
    u.stateVersion = (Number(u.stateVersion) || 1) + 1;
    u.lastSeen = nowVn_();
    saveTrackedUsers_(users);
    return u;
  } finally {
    lock.releaseLock();
  }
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

function extractDropdownValue_(event) {
  try {
    var inputs = event && event.commonEventObject && event.commonEventObject.formInputs;
    if (inputs && inputs.proxy_menu && inputs.proxy_menu.stringInputs && inputs.proxy_menu.stringInputs.value) {
      return String(inputs.proxy_menu.stringInputs.value[0]).trim().toUpperCase();
    }
  } catch (e) {}
  return "STATUS";
}

function extractMessageText_(event) {
  var msg = null;
  if (event && event.chat && event.chat.messagePayload && event.chat.messagePayload.message) msg = event.chat.messagePayload.message;
  else if (event && event.message) msg = event.message;
  if (!msg) return "";
  var raw = (msg.argumentText !== undefined && msg.argumentText !== null) ? msg.argumentText : (msg.text || "");
  return String(raw).trim().toLowerCase();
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

// ===== GIAO DIEN THE GOOGLE CHAT (KHONG CAN KEY) =====

function buildLauncherCard_() {
  var extUrl = getExtInstallUrl_();
  var buttons = [{
    text: "Mở bảng Proxy (Chỉ mình bạn thấy)",
    onClick: { action: { function: "onOpenPrivatePanel" } }
  }];

  if (extUrl) {
    buttons.push({
      text: "Cài Extension trình duyệt",
      onClick: { openLink: { url: extUrl } }
    });
  } else {
    buttons.push({
      text: "Hướng dẫn cài Extension",
      onClick: { action: { function: "onOpenInstallGuide" } }
    });
  }

  return {
    cardsV2: [{
      cardId: "proxy_launcher_card",
      card: {
        header: {
          title: "Foxconn Proxy Hub",
          subtitle: "Không cần Key — Cài Extension 1 lần rồi dùng /run, /stop"
        },
        sections: [{
          widgets: [
            {
              textParagraph: {
                text: "Thành viên trong Space được dùng trực tiếp: bấm <b>Cài Extension</b> rồi bấm <b>Tự kết nối 1-Click</b> trong bảng Proxy (không cần nhập Key)."
              }
            },
            { buttonList: { buttons: buttons } }
          ]
        }]
      }
    }]
  };
}

function buildQuickReplyText_(cmd, isAdmin, userRec, noteText) {
  var desired = getDesiredState_();
  var report = getDeviceReport_();
  var endpoint = (report && report.ip) ? (report.ip + ":" + report.port) : "Chưa có IP";
  var runningText = (report && report.running) ? "ĐANG BẬT" : "ĐANG TẮT";
  var timeText = (report && report.updatedAt) ? report.updatedAt : "Chưa cập nhật";
  var sec = Math.round(CONFIG_.AUTO_DELETE_MS / 1000);
  var browserLabel = (userRec && userRec.browserDesired) ? "ĐANG CHẠY (/run)" : "ĐANG TẮT (/stop)";
  var installHint = hasEverConnectedExt_(userRec)
    ? ""
    : "\n💡 _Chưa cài Extension? Gõ *install* hoặc bấm thẻ Foxconn Proxy Hub để cài & tự kết nối 1-Click (không cần Key)._";

  if (noteText) {
    return { text: noteText + installHint + "\n_(Tự xóa sau " + sec + "s)_" };
  }
  if (cmd === "PING") {
    return {
      text: "*PONG!* `" + endpoint + "` | Server: " + runningText + "\nTrình duyệt của bạn: *" + browserLabel + "*\nCập nhật: " + timeText + installHint + "\n_(Tự xóa sau " + sec + "s)_"
    };
  }
  var extra = isAdmin ? (" | Lệnh ĐT: " + desired) : "";
  return {
    text: "*Proxy:* `" + endpoint + "`\n*Điện thoại:* " + ((report && report.ssid) ? report.ssid : "Wi-Fi") + " | " + runningText + extra + "\n*Trình duyệt của bạn:* " + browserLabel + "\n*Cập nhật:* " + timeText + installHint + "\n_(Tự xóa sau " + sec + "s)_"
  };
}

function buildPrivateCard_(isAdmin, userRec, viewMode, noteText) {
  var mode = (viewMode === "PING" || viewMode === "INSTALL" || (viewMode === "USERS" && isAdmin)) ? viewMode : "STATUS";
  var desired = getDesiredState_();
  var report = getDeviceReport_();
  var endpoint = (report && report.ip) ? (report.ip + ":" + report.port) : "Chưa có IP từ điện thoại";
  var runningText = (report && report.running) ? "ĐANG BẬT" : "ĐANG TẮT";
  var timeText = (report && report.updatedAt) ? report.updatedAt : "Chưa cập nhật";
  var userEmail = (userRec && userRec.email) ? userRec.email : "";
  var bDesired = Boolean(userRec && userRec.browserDesired);
  var bOnline = isUserExtOnline_(userRec);
  var everConnected = hasEverConnectedExt_(userRec);
  var extUrl = getExtInstallUrl_();
  var magicUrl = buildMagicSetupUrl_(userEmail);

  var browserStatusText = bOnline
    ? (userRec.extRunning ? "🟢 Đang dùng qua Extension" : "⚪ Extension online (Đang tắt)")
    : (everConnected
      ? (bDesired ? "🟡 Đã bật /run (Mở trình duyệt để đồng bộ)" : "⚪ Đang tắt (/stop)")
      : "🟠 Chưa cài Extension trên trình duyệt");

  var items = [
    { text: "Xem IP & Trạng thái (/status)", value: "STATUS", selected: mode === "STATUS" },
    { text: "Cài & Tự kết nối Extension", value: "INSTALL", selected: mode === "INSTALL" },
    { text: "Bật Proxy trình duyệt (/run)", value: "RUN", selected: false },
    { text: "Tắt Proxy trình duyệt (/stop)", value: "STOP", selected: false },
    { text: "Ping kiểm tra (/ping)", value: "PING", selected: mode === "PING" }
  ];
  if (isAdmin) {
    items.push({ text: "[Admin] Theo dõi & Giới hạn (/user)", value: "USERS", selected: mode === "USERS" });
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

  if (mode === "INSTALL") {
    widgets.push({
      decoratedText: {
        topLabel: "Bước 1 — Cài Extension (1 lần duy nhất)",
        text: extUrl
          ? "Bấm nút '1. Cài Extension' bên dưới để thêm vào trình duyệt."
          : "Giải nén gói Extension từ Admin → Chrome/Edge mở chrome://extensions → bật Developer mode → Load unpacked chọn thư mục chrome-extension."
      }
    });
    widgets.push({
      decoratedText: {
        topLabel: "Bước 2 — Kết nối không cần Key",
        text: magicUrl
          ? "Cài xong bấm nút '2. Tự kết nối 1-Click' bên dưới — Extension tự nhận Email của bạn ngay lập tức."
          : ("Mở icon Extension → chỉ cần nhập email " + userEmail + " → bấm Kết nối (không cần Key).")
      }
    });

    var installBtns = [];
    if (extUrl) {
      installBtns.push({ text: "1. Cài Extension", onClick: { openLink: { url: extUrl } } });
    }
    if (magicUrl) {
      installBtns.push({ text: "2. Tự kết nối 1-Click", onClick: { openLink: { url: magicUrl } } });
    }
    if (installBtns.length > 0) {
      widgets.push({ buttonList: { buttons: installBtns } });
    }
  } else if (mode === "PING") {
    widgets.push({ decoratedText: { topLabel: "Kết quả Ping", text: "PONG! " + endpoint + " | " + runningText } });
    widgets.push({ decoratedText: { topLabel: "Trình duyệt của bạn", text: browserStatusText } });
    widgets.push({ decoratedText: { topLabel: "Đồng bộ gần nhất", text: timeText } });
  } else if (mode === "USERS" && isAdmin) {
    var users = getTrackedUsers_();
    var keys = Object.keys(users);
    var maxUsers = getMaxUsers_();
    var activeNow = countActiveBrowserUsers_(users);

    widgets.push({
      decoratedText: {
        topLabel: "Tổng quan đồng nghiệp",
        text: "Đang chạy Extension: " + activeNow + " | Đã kích hoạt: " + keys.length + "/" + maxUsers
      }
    });

    widgets.push({
      buttonList: {
        buttons: [
          { text: "-1 Slot", onClick: { action: { function: "onChangeLimit", parameters: [{ key: "delta", value: "-1" }] } } },
          { text: "+1 Slot", onClick: { action: { function: "onChangeLimit", parameters: [{ key: "delta", value: "1" }] } } },
          { text: "+5 Slot", onClick: { action: { function: "onChangeLimit", parameters: [{ key: "delta", value: "5" }] } } }
        ]
      }
    });

    if (keys.length === 0) {
      widgets.push({ textParagraph: { text: "<i>Chưa có đồng nghiệp nào truy cập.</i>" } });
    } else {
      for (var i = 0; i < keys.length; i++) {
        var u = users[keys[i]];
        var online = isUserExtOnline_(u);
        var stateTag = (online && u.extRunning)
          ? "🟢 ĐANG DÙNG"
          : (online ? "⚪ Đã tắt" : (hasEverConnectedExt_(u) ? (u.browserDesired ? "🟡 Đã /run (Offline)" : "⚫ Offline") : "🟠 Chưa cài Ext"));
        var bName = u.browserName ? (" [" + u.browserName + "]") : "";
        var seenText = u.lastHeartbeat ? ("Ext: " + u.lastHeartbeat) : ("Chat: " + u.lastSeen);
        widgets.push({
          decoratedText: {
            topLabel: (i + 1) + ". " + u.email + bName,
            text: stateTag + " | " + seenText,
            button: {
              text: "Xóa",
              onClick: {
                action: {
                  function: "onKickUser",
                  parameters: [{ key: "targetEmail", value: u.email }]
                }
              }
            }
          }
        });
      }
    }
  } else {
    widgets.push({ decoratedText: { topLabel: "Địa chỉ Proxy (IP:Port)", text: endpoint } });
    widgets.push({
      decoratedText: {
        topLabel: "Server điện thoại",
        text: ((report && report.ssid) ? report.ssid : "Wi-Fi") + " | " + runningText + (isAdmin ? (" (Lệnh: " + desired + ")") : "")
      }
    });
    widgets.push({ decoratedText: { topLabel: "Trình duyệt của bạn", text: browserStatusText } });
    widgets.push({ decoratedText: { topLabel: "Cập nhật lần cuối", text: timeText } });

    if (!everConnected) {
      widgets.push({
        textParagraph: {
          text: "<b>💡 Gợi ý:</b> Bạn chưa kết nối Extension. Cài Extension rồi bấm <b>Tự kết nối 1-Click</b> (không cần nhập Key)."
        }
      });
      var quickSetupBtns = [];
      if (extUrl) {
        quickSetupBtns.push({ text: "Cài Extension", onClick: { openLink: { url: extUrl } } });
      } else {
        quickSetupBtns.push({
          text: "Cách cài Extension",
          onClick: { action: { function: "onRefreshPanel", parameters: [{ key: "mode", value: "INSTALL" }] } }
        });
      }
      if (magicUrl) {
        quickSetupBtns.push({ text: "Tự kết nối 1-Click", onClick: { openLink: { url: magicUrl } } });
      }
      if (quickSetupBtns.length > 0) {
        widgets.push({ buttonList: { buttons: quickSetupBtns } });
      }
    }
  }

  if (noteText) widgets.push({ textParagraph: { text: "<i>" + noteText + "</i>" } });

  widgets.push({
    buttonList: {
      buttons: [
        {
          text: bDesired ? "Tắt trình duyệt (/stop)" : "Bật trình duyệt (/run)",
          onClick: {
            action: {
              function: "onToggleMyBrowser",
              parameters: [{ key: "cmd", value: bDesired ? "STOP" : "RUN" }, { key: "mode", value: mode }]
            }
          }
        },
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
      ]
    }
  });

  var sub = CONFIG_.CLEAN_ALL_IN_5S
    ? ("Tự xóa sau " + Math.round(CONFIG_.AUTO_DELETE_MS / 1000) + "s")
    : ("Tự dọn sau " + CONFIG_.PANEL_EXPIRE_SEC + "s nếu quên đóng");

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
  var auth = authorizeAndTrack_(actor.email);

  if (!auth.allowed) {
    if (!isUpdate && sendCleanMessage_(spaceName, userKey, { text: auth.error }, actor.name, isDm, true)) {
      return wrapSilentAck_("Đã tự dọn tin nhắn.");
    }
    return isUpdate
      ? wrapUpdate_({ cardsV2: [{ cardId: "proxy_denied", card: { sections: [{ widgets: [{ textParagraph: { text: auth.error } }] }] } }] })
      : wrapCreate_({ text: auth.error }, actor.name, isDm);
  }

  var cmd = String(rawCmd || "STATUS").toUpperCase();
  if (cmd === "START") cmd = "ON";
  var viewMode = "STATUS";
  var note = "";
  var userRec = auth.userRecord;
  var forceOpenInstallCard = false;

  if (cmd === "INSTALL") {
    viewMode = "INSTALL";
  } else if (cmd === "ON" || cmd === "OFF") {
    if (!auth.isAdmin) {
      note = "Từ chối: chỉ Admin mới bật/tắt Proxy trên điện thoại (/start, /off). Bạn hãy dùng */run* hoặc */stop* cho trình duyệt của mình.";
    } else {
      setDesiredState_(cmd);
      var cmdLabel = (cmd === "ON") ? "/start (Bật Server điện thoại)" : "/off (Tắt Server điện thoại)";
      note = "Đã gửi lệnh *" + cmdLabel + "* (áp dụng sau ~4 giây).";
    }
  } else if (cmd === "RUN" || cmd === "STOP") {
    var wantRun = (cmd === "RUN");
    userRec = setUserBrowserDesired_(actor.email, auth.isAdmin, wantRun) || userRec;
    var rpt = getDeviceReport_();
    if (wantRun) {
      if (!hasEverConnectedExt_(userRec)) {
        viewMode = "INSTALL";
        forceOpenInstallCard = true;
        note = "Đã kích hoạt tài khoản và ghi nhận lệnh /run! Hãy cài Extension và bấm 'Tự kết nối 1-Click' bên trên (không cần nhập Key).";
      } else {
        var srvWarn = (rpt && rpt.running && rpt.ip)
          ? ("Proxy hiện tại: `" + rpt.ip + ":" + rpt.port + "`.")
          : "Lưu ý: Proxy trên điện thoại hiện chưa bật, Extension sẽ tự chạy ngay khi Admin bật.";
        note = "Đã gửi lệnh */run* — Extension trình duyệt của bạn sẽ tự BẬT Proxy sau ~5 giây.\n" + srvWarn;
      }
    } else {
      note = "Đã gửi lệnh */stop* — Extension trình duyệt của bạn sẽ tự TẮT Proxy sau ~5 giây.";
    }
  } else if (cmd === "USERS" || cmd === "USER") {
    if (!auth.isAdmin) note = "Từ chối: chỉ Admin mới xem được danh sách /user.";
    else viewMode = "USERS";
  } else if (cmd === "PING") {
    viewMode = "PING";
  }

  if (isUpdate) {
    extendPanelExpiry_(extractClickedMessageName_(event));
    return wrapUpdate_(buildPrivateCard_(auth.isAdmin, userRec, viewMode, note));
  }

  if (autoDeleteQuick && viewMode !== "USERS" && viewMode !== "INSTALL" && !forceOpenInstallCard) {
    var quickMsg = buildQuickReplyText_(cmd, auth.isAdmin, userRec, note);
    if (sendCleanMessage_(spaceName, userKey, quickMsg, actor.name, isDm, true)) {
      return wrapSilentAck_("Đã tự dọn tin nhắn.");
    }
  }

  var card = buildPrivateCard_(auth.isAdmin, userRec, viewMode, note);
  if (sendCleanMessage_(spaceName, userKey, card, actor.name, isDm, false)) {
    return wrapSilentAck_(forceOpenInstallCard ? "Hãy cài Extension để chạy /run." : "Đã mở bảng Proxy.");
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
    // Command ID: 1=/status, 2=/ping, 3=/start, 4=/off, 5=/user, 6=/run, 7=/stop
    var map = {
      1: "STATUS",
      2: "PING",
      3: "START",
      4: "OFF",
      5: "USERS",
      6: "RUN",
      7: "STOP"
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
    var text = extractMessageText_(event);

    if (text === "panel" || text === "/panel") {
      if (actor.email !== CONFIG_.ADMIN_EMAIL.toLowerCase()) {
        if (sendCleanMessage_(spaceName, actor.email, { text: "Chỉ Admin mới tạo được thẻ ghim." }, actor.name, isDm, true)) {
          return wrapSilentAck_("Đã tự dọn tin nhắn.");
        }
        return wrapCreate_({ text: "Chỉ Admin mới tạo được thẻ ghim." }, actor.name, isDm);
      }
      return wrapCreate_(buildLauncherCard_(), "", true);
    }

    if (text === "clean" || text === "/clean") {
      if (actor.email === CONFIG_.ADMIN_EMAIL.toLowerCase()) {
        var n = cleanAllTrackedNow_();
        if (sendCleanMessage_(spaceName, actor.email, { text: "Đã dọn sạch " + n + " thẻ bot cũ." }, actor.name, isDm, true)) {
          return wrapSilentAck_("Đã dọn sạch " + n + " thẻ cũ.");
        }
        return wrapCreate_({ text: "Đã dọn sạch " + n + " thẻ bot cũ." }, actor.name, isDm);
      }
    }

    if (text.indexOf("limit ") === 0 || text.indexOf("/limit ") === 0) {
      if (actor.email !== CONFIG_.ADMIN_EMAIL.toLowerCase()) {
        if (sendCleanMessage_(spaceName, actor.email, { text: "Chỉ Admin mới đổi được giới hạn người dùng." }, actor.name, isDm, true)) {
          return wrapSilentAck_("Đã tự dọn tin nhắn.");
        }
        return wrapCreate_({ text: "Chỉ Admin mới đổi được giới hạn người dùng." }, actor.name, isDm);
      }
      var num = Number(text.split(/\s+/)[1]);
      var saved = setMaxUsers_(num);
      var msgTxt = "Đã cập nhật giới hạn tối đa thành *" + saved + " đồng nghiệp*.";
      if (sendCleanMessage_(spaceName, actor.email, { text: msgTxt }, actor.name, isDm, true)) {
        return wrapSilentAck_("Đã cập nhật giới hạn.");
      }
      return wrapCreate_({ text: msgTxt }, actor.name, isDm);
    }

    var cmd = "STATUS";
    if (text === "ping" || text === "/ping") cmd = "PING";
    else if (text === "install" || text === "/install" || text === "ext" || text === "extension") cmd = "INSTALL";
    else if (text === "run" || text === "/run") cmd = "RUN";
    else if (text === "stop" || text === "/stop") cmd = "STOP";
    else if (text === "start" || text === "/start" || text === "on" || text === "/on" || text === "bật" || text === "bat") cmd = "START";
    else if (text === "off" || text === "/off" || text === "tắt" || text === "tat") cmd = "OFF";
    else if (text === "user" || text === "/user" || text === "users" || text === "/users") cmd = "USERS";

    return handleCommand_(event, cmd, false, true, true);
  } catch (err) {
    return wrapCreate_({ text: "Lỗi onMessage: " + String(err) }, "", true);
  }
}

function onOpenPrivatePanel(event) {
  return handleCommand_(event, "STATUS", false, false, false);
}

function onOpenInstallGuide(event) {
  return handleCommand_(event, "INSTALL", false, false, false);
}

function onDropdownChange(event) {
  return handleCommand_(event, extractDropdownValue_(event), true, false, false);
}

function onToggleMyBrowser(event) {
  var cmd = extractParam_(event, "cmd") || "RUN";
  return handleCommand_(event, cmd, true, false, false);
}

function onRefreshPanel(event) {
  var mode = extractParam_(event, "mode") || "STATUS";
  return handleCommand_(event, mode, true, false, false);
}

function onChangeLimit(event) {
  try {
    var actor = extractActor_(event, false);
    if (actor.email !== CONFIG_.ADMIN_EMAIL.toLowerCase()) {
      return wrapUpdate_(buildPrivateCard_(false, null, "STATUS", "Chỉ Admin mới đổi được giới hạn slot."));
    }
    var delta = Number(extractParam_(event, "delta") || 0);
    var nextLimit = setMaxUsers_(getMaxUsers_() + delta);
    extendPanelExpiry_(extractClickedMessageName_(event));
    return wrapUpdate_(buildPrivateCard_(true, getAdminExtState_(), "USERS", "Đã đổi giới hạn thành " + nextLimit + " đồng nghiệp."));
  } catch (err) {
    return wrapUpdate_(buildPrivateCard_(true, getAdminExtState_(), "USERS", "Lỗi đổi giới hạn: " + String(err)));
  }
}

function onKickUser(event) {
  try {
    var actor = extractActor_(event, false);
    if (actor.email !== CONFIG_.ADMIN_EMAIL.toLowerCase()) {
      return wrapUpdate_(buildPrivateCard_(false, null, "STATUS", "Chỉ Admin mới có quyền xóa slot."));
    }
    var target = extractParam_(event, "targetEmail").trim().toLowerCase();
    var lock = LockService.getScriptLock();
    lock.tryLock(3000);
    try {
      var users = getTrackedUsers_();
      delete users[target];
      saveTrackedUsers_(users);
    } finally {
      lock.releaseLock();
    }
    extendPanelExpiry_(extractClickedMessageName_(event));
    return wrapUpdate_(buildPrivateCard_(true, getAdminExtState_(), "USERS", "Đã xóa slot của " + target + " (Extension của họ sẽ tự ngắt Proxy)."));
  } catch (err) {
    return wrapUpdate_(buildPrivateCard_(true, getAdminExtState_(), "USERS", "Lỗi xóa slot: " + String(err)));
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

// ===== TRANG TU DONG KET NOI 1-CLICK (KHONG CAN KEY) =====

function escHtml_(s) {
  return String(s || "").replace(/[&<>"']/g, function(c) {
    return { "&": "&amp;", "<": "&lt;", ">": "&gt;", "\"": "&quot;", "'": "&#39;" }[c];
  });
}

function buildMagicSetupHtml_(email) {
  var cleanEmail = String(email || "").trim().toLowerCase();
  var extUrl = getExtInstallUrl_();
  var webUrl = getWebAppUrl_();

  var installBlock = extUrl
    ? ('<a class="btn" href="' + escHtml_(extUrl) + '" target="_blank" rel="noopener">Mở trang Cài Extension</a>')
    : '<div class="hint">Chưa gắn link cài tự động (EXT_INSTALL_URL). Hãy giải nén file Extension do Admin gửi → mở <b>chrome://extensions</b> → bật Developer mode → <b>Load unpacked</b>.</div>';

  var html = '<!DOCTYPE html><html lang="vi"><head><meta charset="utf-8">' +
    '<meta name="viewport" content="width=device-width,initial-scale=1">' +
    '<title>Foxconn Proxy Bridge — Kết nối 1-Click</title>' +
    '<style>' +
    'body{font-family:Segoe UI,Arial,sans-serif;background:#0f172a;color:#f8fafc;margin:0;padding:28px 16px;}' +
    '.box{max-width:520px;margin:0 auto;background:#1e293b;border:1px solid #334155;border-radius:12px;padding:22px;}' +
    'h2{margin:0 0 10px;color:#38bdf8;font-size:20px;}' +
    '.hint{font-size:13px;color:#cbd5e1;line-height:1.5;margin:10px 0;}' +
    '.btn{display:inline-block;background:#0284c7;color:#fff;text-decoration:none;padding:10px 16px;border-radius:8px;font-weight:700;font-size:13px;margin:10px 0;}' +
    '.kv{background:#0f172a;border:1px solid #334155;border-radius:8px;padding:12px;margin-top:14px;font-size:13px;word-break:break-all;}' +
    '.kv div{margin:6px 0;} .lbl{color:#94a3b8;} code{color:#38bdf8;font-weight:700;}' +
    '.note{margin-top:14px;font-size:12px;color:#94a3b8;}' +
    '</style></head><body><div class="box">' +
    '<h2>Foxconn Proxy Bridge — Kết nối Extension (Không cần Key)</h2>' +
    '<div class="hint">Nếu bạn <b>đã cài Extension</b>, thanh thông báo tự động kết nối sẽ xuất hiện ở đầu trang này sau 1–2 giây.</div>' +
    '<div class="hint">Nếu bạn <b>chưa cài Extension</b>, hãy cài theo bước dưới rồi bấm <b>F5 (Tải lại trang này)</b> để tự nhận cấu hình:</div>' +
    installBlock +
    '<div class="kv">' +
    '<div><span class="lbl">Email đã kích hoạt trong Space:</span> <code>' + escHtml_(cleanEmail) + '</code></div>' +
    (webUrl ? ('<div><span class="lbl">Web App URL:</span> <code>' + escHtml_(webUrl) + '</code></div>') : '') +
    '</div>' +
    '<div class="note">Sau khi kết nối xong, bạn chỉ cần gõ <b>/run</b> hoặc <b>/stop</b> trong Google Chat hoặc gạt nút trên icon Extension.</div>' +
    '</div></body></html>';

  return HtmlService.createHtmlOutput(html)
    .setTitle("Foxconn Proxy Bridge — Tự kết nối 1-Click")
    .addMetaTag("viewport", "width=device-width, initial-scale=1");
}

// ===== API DONG BO EXTENSION TRINH DUYET (KHONG CAN KEY) =====

function handleExtensionApi_(params) {
  var action = String(params.action || "").trim().toLowerCase();
  var email = String(params.email || "").trim().toLowerCase();
  var browserName = String(params.browser || "").trim().slice(0, 24);
  var extRunningParam = params.extRunning;
  var enabledParam = params.enabled;

  if (!email) {
    return { ok: false, error: "Vui lòng nhập email @fih-foxconn.com (hoặc bấm Tự kết nối 1-Click trên Google Chat)." };
  }

  var isAdmin = (email === CONFIG_.ADMIN_EMAIL.toLowerCase());
  if (!isAdmin && !isValidCompanyEmail_(email)) {
    return { ok: false, revoked: true, error: "Chỉ chấp nhận email có đuôi " + CONFIG_.ALLOWED_DOMAIN + "." };
  }

  var lock = LockService.getScriptLock();
  lock.tryLock(3000);
  try {
    var rec = null;
    var users = null;

    if (isAdmin) {
      rec = getAdminExtState_();
    } else {
      users = getTrackedUsers_();
      rec = users[email];
      if (!rec) {
        if (CONFIG_.REQUIRE_SPACE_ACTIVATION) {
          return {
            ok: false,
            revoked: true,
            error: "Email chưa kích hoạt trong Google Chat Space (hoặc đã bị Admin xóa slot). Hãy vào Space gõ /status hoặc /run 1 lần rồi thử lại."
          };
        }
        var maxUsers = getMaxUsers_();
        if (Object.keys(users).length >= maxUsers) {
          return {
            ok: false,
            revoked: true,
            error: "Đã đủ giới hạn " + maxUsers + "/" + maxUsers + " người dùng. Liên hệ " + CONFIG_.ADMIN_EMAIL + "."
          };
        }
        var nowInit = nowVn_();
        rec = {
          email: email,
          firstSeen: nowInit,
          lastSeen: nowInit,
          hits: 1,
          browserDesired: false,
          extRunning: false,
          stateVersion: 1,
          lastHeartbeat: "",
          lastHeartbeatMs: 0,
          browserName: ""
        };
        users[email] = rec;
      }
    }

    var nowStr = nowVn_();
    var nowMs = Date.now();
    rec.lastHeartbeat = nowStr;
    rec.lastHeartbeatMs = nowMs;
    if (browserName) rec.browserName = browserName;

    if (action === "ext_set") {
      var nextVal = (enabledParam === "1" || enabledParam === "true" || enabledParam === true);
      rec.browserDesired = nextVal;
      rec.extRunning = nextVal;
      rec.stateVersion = (Number(rec.stateVersion) || 1) + 1;
    } else if (extRunningParam !== undefined && extRunningParam !== "") {
      rec.extRunning = (extRunningParam === "1" || extRunningParam === "true" || extRunningParam === true);
    }

    if (isAdmin) {
      saveAdminExtState_(rec);
    } else {
      users[email] = rec;
      saveTrackedUsers_(users);
    }

    var report = getDeviceReport_();
    var resp = {
      ok: true,
      role: isAdmin ? "ADMIN" : "USER",
      email: email,
      browserDesired: Boolean(rec.browserDesired),
      stateVersion: Number(rec.stateVersion) || 1,
      serverDesired: getDesiredState_(),
      report: report,
      maxUsers: getMaxUsers_(),
      serverTime: nowStr
    };

    if (isAdmin) {
      var allU = getTrackedUsers_();
      resp.activeUsers = countActiveBrowserUsers_(allU);
      resp.slotCount = Object.keys(allU).length;
    }
    return resp;
  } finally {
    lock.releaseLock();
  }
}

// ===== ENDPOINT WEB APP (PHUC VU APP ANDROID + EXTENSION + MAGIC SETUP) =====

function doGet(e) {
  var params = (e && e.parameter) ? e.parameter : {};
  var action = String(params.action || "").trim().toLowerCase();

  if (action === "ext_setup") {
    return buildMagicSetupHtml_(params.email || "");
  }

  if (action === "ext_sync" || action === "ext_set") {
    return ContentService
      .createTextOutput(JSON.stringify(handleExtensionApi_(params)))
      .setMimeType(ContentService.MimeType.JSON);
  }

  if (params.setDesired === "ON" || params.setDesired === "OFF") {
    setDesiredState_(params.setDesired);
  }
  var report = getDeviceReport_();
  if (action === "sync" || action === "report" || params.ip) {
    report = setDeviceReport_({
      ip: params.ip || "",
      port: params.port || 8080,
      ssid: params.ssid || "",
      running: params.running
    });
  }
  return ContentService
    .createTextOutput(JSON.stringify({ ok: true, desiredState: getDesiredState_(), report: report }))
    .setMimeType(ContentService.MimeType.JSON);
}

function doPost(e) {
  try {
    var body = (e && e.postData && e.postData.contents) ? JSON.parse(e.postData.contents) : {};
    var action = String(body.action || "").trim().toLowerCase();
    if (action === "ext_sync" || action === "ext_set") {
      return ContentService
        .createTextOutput(JSON.stringify(handleExtensionApi_(body)))
        .setMimeType(ContentService.MimeType.JSON);
    }
    if (body.desiredState === "ON" || body.desiredState === "OFF") setDesiredState_(body.desiredState);
    if (body.type === "report" || body.ip) setDeviceReport_(body);
    return ContentService
      .createTextOutput(JSON.stringify({ ok: true, desiredState: getDesiredState_(), report: getDeviceReport_() }))
      .setMimeType(ContentService.MimeType.JSON);
  } catch (err) {
    return ContentService
      .createTextOutput(JSON.stringify({ ok: false, error: String(err) }))
      .setMimeType(ContentService.MimeType.JSON);
  }
}

// ===== 2 HAM CHAY 1 LAN DE KIEM TRA & BAT AUTO-CLEAN =====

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
