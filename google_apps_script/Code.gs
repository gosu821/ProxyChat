var CONFIG_ = {
  ADMIN_EMAIL: "tungntt@fih-foxconn.com",
  ALLOWED_DOMAIN: "@fih-foxconn.com",
  DEFAULT_MAX_USERS: 5,
  AUTO_DELETE_MS: 5000,      // Tu xoa lenh nhanh sau 5 giay
  PANEL_EXPIRE_SEC: 60,      // Tu quet xoa bang tuong tac neu quen dong sau 60 giay
  SPACE_CACHE_SEC: 30,       // Cache danh sach thanh vien Space trong 30 giay
  ACTIVE_WINDOW_MS: 45000,   // Coi user dang chay neu dien thoai bao co luu luong trong 45s gan nhat
  CLEAN_ALL_IN_5S: false,    // Doi thanh true neu muon MOI tin nhan bot deu xoa sau 5 giay
  // Bat buoc xac thuc User/Pass (HTTP 407) tren dien thoai
  REQUIRE_PROXY_AUTH: true,
  // Tu dong thu hoi quyen Proxy neu thanh vien roi khoi Space (can Admin go "bind" 1 lan trong Space)
  AUTO_SYNC_SPACE_MEMBERS: true,
  // (Tuy chon) Dan co dinh Space ID dang "spaces/AAAA..."; de trong bot se tu luu khi Admin go "bind" hoac "panel"
  SPACE_NAME: "",
  // Link cai Proxy Switcher and Manager chinh chu tren Store
  PROXY_SWITCHER_URL: "https://chromewebstore.google.com/detail/proxy-switcher-and-manage/onnfghpihccifgojkpnnncpagjcdbjod?hl=en"
};

function getProp_() {
  return PropertiesService.getScriptProperties();
}

function nowVn_() {
  return new Date().toLocaleString("vi-VN", { timeZone: "Asia/Ho_Chi_Minh" });
}

function normalizeUserId_(rawId) {
  var s = String(rawId || "").trim();
  if (!s) return "";
  if (s.indexOf("users/") === 0) s = s.substring(6);
  return s;
}

function emailToUsername_(email) {
  var clean = String(email || "").trim().toLowerCase();
  var idx = clean.indexOf("@");
  return idx > 0 ? clean.substring(0, idx) : clean;
}

function generateProxyPass_() {
  var chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
  var out = "";
  for (var i = 0; i < 6; i++) {
    out += chars.charAt(Math.floor(Math.random() * chars.length));
  }
  return out;
}

function getPrimarySpaceName_() {
  if (CONFIG_.SPACE_NAME && CONFIG_.SPACE_NAME.indexOf("spaces/") === 0) {
    return CONFIG_.SPACE_NAME.trim();
  }
  return String(getProp_().getProperty("PRIMARY_SPACE_NAME") || "").trim();
}

function setPrimarySpaceName_(spaceName) {
  var clean = String(spaceName || "").trim();
  if (clean.indexOf("spaces/") === 0) {
    getProp_().setProperty("PRIMARY_SPACE_NAME", clean);
    CacheService.getScriptCache().remove("SPACE_MEMBERS_CACHE");
  }
  return getPrimarySpaceName_();
}

function maybeBindPrimarySpace_(event, isAdmin) {
  if (!isAdmin || isDmSpace_(event)) return;
  var space = extractSpace_(event);
  if (!space || !space.name) return;
  if (!getPrimarySpaceName_()) {
    setPrimarySpaceName_(space.name);
  }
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

function getBlockedUsers_() {
  var raw = getProp_().getProperty("BLOCKED_USERS");
  if (!raw) return {};
  try {
    return JSON.parse(raw);
  } catch (e) {
    return {};
  }
}

function saveBlockedUsers_(obj) {
  getProp_().setProperty("BLOCKED_USERS", JSON.stringify(obj));
}

function getAdminProxyCred_() {
  var raw = getProp_().getProperty("ADMIN_PROXY_CRED");
  if (raw) {
    try {
      var parsed = JSON.parse(raw);
      if (parsed && parsed.username && parsed.password) return parsed;
    } catch (e) {}
  }
  var email = CONFIG_.ADMIN_EMAIL.toLowerCase();
  var init = {
    email: email,
    username: emailToUsername_(email),
    password: generateProxyPass_(),
    chatUserId: "",
    displayName: "Admin"
  };
  saveAdminProxyCred_(init);
  return init;
}

function saveAdminProxyCred_(cred) {
  getProp_().setProperty("ADMIN_PROXY_CRED", JSON.stringify(cred));
}

// Luu danh sach nguoi dung dang co luu luong thuc te do App Android bao cao len
function getActiveProxyClients_() {
  var raw = getProp_().getProperty("ACTIVE_PROXY_CLIENTS");
  if (!raw) return { reportedAtMs: 0, reportedAt: "", clients: {} };
  try {
    var parsed = JSON.parse(raw);
    return {
      reportedAtMs: Number(parsed.reportedAtMs || 0),
      reportedAt: parsed.reportedAt || "",
      clients: parsed.clients || {}
    };
  } catch (e) {
    return { reportedAtMs: 0, reportedAt: "", clients: {} };
  }
}

function parseAndSaveActiveClients_(rawClientsStr) {
  var map = {};
  var str = String(rawClientsStr || "").trim();
  if (str) {
    var entries = str.split(",");
    for (var i = 0; i < entries.length && i < 50; i++) {
      var parts = entries[i].split("|");
      var u = String(parts[0] || "").trim().toLowerCase();
      if (!u) continue;
      map[u] = {
        username: u,
        clientIp: String(parts[1] || "").trim(),
        conns: Math.max(0, Number(parts[2] || 0)),
        idleSec: Math.max(0, Number(parts[3] || 0))
      };
    }
  }
  var payload = {
    reportedAtMs: Date.now(),
    reportedAt: nowVn_(),
    clients: map
  };
  getProp_().setProperty("ACTIVE_PROXY_CLIENTS", JSON.stringify(payload));
  return payload;
}

function getLiveClientForUser_(username, activeData, report) {
  if (!report || !report.running) return null;
  if (!activeData || !activeData.reportedAtMs) return null;
  if ((Date.now() - activeData.reportedAtMs) > CONFIG_.ACTIVE_WINDOW_MS) return null;
  var key = String(username || "").trim().toLowerCase();
  var c = activeData.clients && activeData.clients[key] ? activeData.clients[key] : null;
  if (!c) return null;
  if (c.conns > 0 || c.idleSec <= 45) return c;
  return null;
}

// ===== CHAT REST API: TOKEN, SPACE MEMBERS & AUTO-CLEAN =====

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

function fetchSpaceMembers_(forceRefresh) {
  var spaceName = getPrimarySpaceName_();
  if (!spaceName) {
    return { ok: false, spaceName: "", members: [], byId: {}, byEmail: {}, error: "Chưa liên kết Space." };
  }

  var cache = CacheService.getScriptCache();
  if (!forceRefresh) {
    var cachedStr = cache.get("SPACE_MEMBERS_CACHE");
    if (cachedStr) {
      try {
        var cachedObj = JSON.parse(cachedStr);
        if (cachedObj && cachedObj.spaceName === spaceName) return cachedObj;
      } catch (e) {}
    }
  }

  var token = getChatBotToken_();
  if (!token) {
    return { ok: false, spaceName: spaceName, members: [], byId: {}, byEmail: {}, error: "Thiếu SA_JSON." };
  }

  var members = [];
  var byId = {};
  var byEmail = {};
  var pageToken = "";
  var pages = 0;

  try {
    do {
      var url = "https://chat.googleapis.com/v1/" + spaceName + "/members?pageSize=100&filter=" +
        encodeURIComponent('member.type = "HUMAN"');
      if (pageToken) url += "&pageToken=" + encodeURIComponent(pageToken);

      var res = UrlFetchApp.fetch(url, {
        method: "get",
        headers: { Authorization: "Bearer " + token },
        muteHttpExceptions: true
      });
      var code = res.getResponseCode();
      if (code < 200 || code >= 300) {
        Logger.log("List members error (" + code + "): " + res.getContentText());
        return { ok: false, spaceName: spaceName, members: [], byId: {}, byEmail: {}, error: "HTTP " + code };
      }

      var data = JSON.parse(res.getContentText());
      var list = (data && Array.isArray(data.memberships)) ? data.memberships : [];
      for (var i = 0; i < list.length; i++) {
        var m = list[i];
        var usr = m && m.member ? m.member : null;
        if (!usr || usr.type !== "HUMAN") continue;
        var st = String(m.state || "JOINED").toUpperCase();
        if (st !== "JOINED") continue;

        var uid = normalizeUserId_(usr.name);
        var em = String(usr.email || "").trim().toLowerCase();
        var item = {
          userId: uid,
          displayName: usr.displayName ? String(usr.displayName) : "",
          email: em
        };
        members.push(item);
        if (uid) byId[uid] = item;
        if (em) byEmail[em] = item;
      }

      pageToken = data && data.nextPageToken ? String(data.nextPageToken) : "";
      pages++;
    } while (pageToken && pages < 5);

    var result = {
      ok: true,
      spaceName: spaceName,
      members: members,
      byId: byId,
      byEmail: byEmail,
      fetchedAt: nowVn_()
    };
    cache.put("SPACE_MEMBERS_CACHE", JSON.stringify(result), CONFIG_.SPACE_CACHE_SEC);
    return result;
  } catch (err) {
    Logger.log("fetchSpaceMembers_ error: " + String(err));
    return { ok: false, spaceName: spaceName, members: [], byId: {}, byEmail: {}, error: String(err) };
  }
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

// ===== TRICH XUAT DU LIEU, PHAN QUYEN & CAP TAI KHOAN PROXY (AUTH 407) =====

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
    userId: normalizeUserId_(u && u.name ? u.name : ""),
    displayName: u && u.displayName ? String(u.displayName) : "",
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

function authorizeAndTrack_(actor) {
  var email = actor.email;
  var uid = actor.userId;
  var dName = actor.displayName || "";

  if (email === CONFIG_.ADMIN_EMAIL.toLowerCase()) {
    var adm = getAdminProxyCred_();
    if (uid && adm.chatUserId !== uid) {
      adm.chatUserId = uid;
      if (dName) adm.displayName = dName;
      saveAdminProxyCred_(adm);
    }
    return { allowed: true, isAdmin: true, userRecord: adm };
  }
  if (!isValidCompanyEmail_(email)) {
    return { allowed: false, error: "Chỉ hỗ trợ email đuôi " + CONFIG_.ALLOWED_DOMAIN + "." };
  }

  var blocked = getBlockedUsers_();
  if (blocked[email]) {
    return { allowed: false, error: "Tài khoản Proxy của bạn đang bị Admin khóa. Liên hệ " + CONFIG_.ADMIN_EMAIL + "." };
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
      if (uid) users[email].chatUserId = uid;
      if (dName) users[email].displayName = dName;
      if (!users[email].username) users[email].username = emailToUsername_(email);
      if (!users[email].password) users[email].password = generateProxyPass_();
    } else {
      if (Object.keys(users).length >= maxUsers) {
        return {
          allowed: false,
          error: "Đã đủ giới hạn " + maxUsers + "/" + maxUsers + " tài khoản Proxy. Liên hệ " + CONFIG_.ADMIN_EMAIL + " để mở thêm slot."
        };
      }
      users[email] = {
        email: email,
        username: emailToUsername_(email),
        password: generateProxyPass_(),
        chatUserId: uid,
        displayName: dName,
        firstSeen: now,
        lastSeen: now,
        hits: 1
      };
    }
    saveTrackedUsers_(users);
    return { allowed: true, isAdmin: false, userRecord: users[email] };
  } finally {
    lock.releaseLock();
  }
}

function buildAllowedCredentialsForPhone_() {
  var list = [];
  var adm = getAdminProxyCred_();
  list.push({
    u: adm.username,
    e: adm.email,
    p: adm.password,
    admin: true
  });

  var users = getTrackedUsers_();
  var blocked = getBlockedUsers_();
  var spaceInfo = CONFIG_.AUTO_SYNC_SPACE_MEMBERS ? fetchSpaceMembers_(false) : { ok: false, byId: {}, byEmail: {} };
  var changed = false;

  Object.keys(users).forEach(function(email) {
    if (blocked[email]) return;
    var u = users[email];
    if (!u) return;

    // Neu da lien ket Space va bi xoa khoi Space -> tu dong loai khoi danh sach cap quyen tren dien thoai
    var uid = normalizeUserId_(u.chatUserId);
    if (CONFIG_.AUTO_SYNC_SPACE_MEMBERS && spaceInfo.ok && uid) {
      var stillInSpace = Boolean(spaceInfo.byId[uid] || spaceInfo.byEmail[email]);
      if (!stillInSpace) {
        delete users[email];
        changed = true;
        return;
      }
    }

    if (!u.username) {
      u.username = emailToUsername_(email);
      changed = true;
    }
    if (!u.password) {
      u.password = generateProxyPass_();
      changed = true;
    }
    list.push({
      u: u.username,
      e: email,
      p: u.password,
      admin: false
    });
  });

  if (changed) {
    saveTrackedUsers_(users);
  }
  return list;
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

// ===== GIAO DIEN THE GOOGLE CHAT (DUNG VOI PROXY SWITCHER TREN STORE) =====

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
          subtitle: "Cài Proxy Switcher từ Store → nhập IP + User/Pass riêng của bạn"
        },
        sections: [{
          widgets: [
            {
              textParagraph: {
                text: "Bấm <b>Mở bảng Proxy</b> (hoặc gõ <b>/status</b>) để xem IP hiện tại cùng <b>Username / Password</b> riêng (chỉ mình bạn thấy). Proxy tự chặn người không có tài khoản hợp lệ."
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
  var uname = (userRec && userRec.username) ? userRec.username : "-";
  var upass = (userRec && userRec.password) ? userRec.password : "-";

  if (noteText) {
    return { text: noteText + "\n_(Tự xóa sau " + sec + "s)_" };
  }
  if (cmd === "PING") {
    return {
      text: "*PONG!* `" + endpoint + "` | Server: " + runningText + "\nCập nhật: " + timeText + "\n_(Tự xóa sau " + sec + "s)_"
    };
  }
  var extra = isAdmin ? (" | Lệnh ĐT: " + desired) : "";
  return {
    text: "*Proxy:* `" + endpoint + "`\n*Trạng thái:* " + ((report && report.ssid) ? report.ssid : "Wi-Fi") + " | " + runningText + extra + "\n*Tài khoản của bạn:* `" + uname + "` / `" + upass + "`\n*Cập nhật:* " + timeText + "\n_(Tự xóa sau " + sec + "s — bấm thẻ Hub nếu cần giữ lâu hơn để copy)_"
  };
}

function buildPrivateCard_(isAdmin, userRec, viewMode, noteText) {
  var mode = (viewMode === "PING" || (viewMode === "USERS" && isAdmin)) ? viewMode : "STATUS";
  var desired = getDesiredState_();
  var report = getDeviceReport_();
  var activeData = getActiveProxyClients_();
  var endpoint = (report && report.ip) ? (report.ip + ":" + report.port) : "Chưa có IP từ điện thoại";
  var runningText = (report && report.running) ? "ĐANG BẬT" : "ĐANG TẮT";
  var timeText = (report && report.updatedAt) ? report.updatedAt : "Chưa cập nhật";
  var uname = (userRec && userRec.username) ? userRec.username : "-";
  var upass = (userRec && userRec.password) ? userRec.password : "-";
  var myLive = getLiveClientForUser_(uname, activeData, report);
  var myConnText = myLive
    ? ("🟢 Đang kết nối (" + myLive.conns + " luồng • IP: " + (myLive.clientIp || "LAN") + ")")
    : "⚪ Chưa thấy lưu lượng từ tài khoản này";

  var items = [
    { text: "Xem IP & Tài khoản Proxy (/status)", value: "STATUS", selected: mode === "STATUS" },
    { text: "Ping kiểm tra (/ping)", value: "PING", selected: mode === "PING" }
  ];
  if (isAdmin) {
    items.push({ text: "[Admin] Ai đang dùng & Khóa (/user)", value: "USERS", selected: mode === "USERS" });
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

  if (mode === "PING") {
    widgets.push({ decoratedText: { topLabel: "Kết quả Ping", text: "PONG! " + endpoint + " | " + runningText } });
    widgets.push({ decoratedText: { topLabel: "Trạng thái kết nối của bạn", text: myConnText } });
    widgets.push({ decoratedText: { topLabel: "Đồng bộ gần nhất", text: timeText } });
  } else if (mode === "USERS" && isAdmin) {
    var users = getTrackedUsers_();
    var keys = Object.keys(users);
    var maxUsers = getMaxUsers_();
    var activeCount = 0;

    var rows = [];
    for (var i = 0; i < keys.length; i++) {
      var u = users[keys[i]];
      var live = getLiveClientForUser_(u.username || emailToUsername_(u.email), activeData, report);
      if (live) activeCount++;
      rows.push({ u: u, live: live });
    }
    // Dua nguoi dang ket noi thuc te len dau danh sach
    rows.sort(function(a, b) {
      var la = a.live ? 1 : 0;
      var lb = b.live ? 1 : 0;
      if (la !== lb) return lb - la;
      return String(a.u.email).localeCompare(String(b.u.email));
    });

    var spaceName = getPrimarySpaceName_();
    var topSummary = spaceName
      ? ("Xác thực HTTP 407 • Đã gắn Space")
      : ("Xác thực HTTP 407 • Gõ 'bind' trong Space để tự thu hồi khi rời nhóm");

    widgets.push({
      decoratedText: {
        topLabel: topSummary,
        text: "Đang chạy thực tế: " + activeCount + " máy | Đã cấp slot: " + keys.length + "/" + maxUsers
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

    if (rows.length === 0) {
      widgets.push({ textParagraph: { text: "<i>Chưa có đồng nghiệp nào lấy tài khoản Proxy.</i>" } });
    } else {
      for (var r = 0; r < rows.length; r++) {
        var usr = rows[r].u;
        var lv = rows[r].live;
        var unameRow = usr.username || emailToUsername_(usr.email);
        var stateTxt = lv
          ? ("🟢 ĐANG DÙNG (" + lv.conns + " luồng • " + (lv.clientIp || "LAN") + ")")
          : ("⚪ Chưa chạy • Gọi bot: " + (usr.lastSeen || "--"));
        widgets.push({
          decoratedText: {
            topLabel: (r + 1) + ". " + usr.email + " (User: " + unameRow + ")",
            text: stateTxt,
            button: {
              text: "Khóa",
              onClick: {
                action: {
                  function: "onKickUser",
                  parameters: [{ key: "targetEmail", value: usr.email }]
                }
              }
            }
          }
        });
      }
    }

    var blocked = getBlockedUsers_();
    var bKeys = Object.keys(blocked);
    if (bKeys.length > 0) {
      widgets.push({ textParagraph: { text: "<b>Đã khóa (" + bKeys.length + ") — trả lỗi 407 ngay lập tức:</b>" } });
      for (var j = 0; j < bKeys.length; j++) {
        var bEmail = bKeys[j];
        widgets.push({
          decoratedText: {
            topLabel: "🔒 " + bEmail,
            text: "Đã ngắt từ " + blocked[bEmail],
            button: {
              text: "Mở khóa",
              onClick: {
                action: {
                  function: "onUnblockUser",
                  parameters: [{ key: "targetEmail", value: bEmail }]
                }
              }
            }
          }
        });
      }
    }
  } else {
    widgets.push({ decoratedText: { topLabel: "Địa chỉ Proxy (HTTP)", text: endpoint } });
    widgets.push({
      decoratedText: {
        topLabel: "Server điện thoại",
        text: ((report && report.ssid) ? report.ssid : "Wi-Fi") + " | " + runningText + (isAdmin ? (" (Lệnh: " + desired + ")") : "")
      }
    });
    widgets.push({
      decoratedText: {
        topLabel: "Username & Password riêng (nhập vào Proxy Switcher)",
        text: "User: " + uname + "   |   Pass: " + upass,
        button: {
          text: "Đổi Pass",
          onClick: { action: { function: "onResetMyPass" } }
        }
      }
    });
    widgets.push({ decoratedText: { topLabel: "Kết nối của bạn", text: myConnText } });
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
  var auth = authorizeAndTrack_(actor);

  if (auth.allowed && auth.isAdmin) {
    maybeBindPrimarySpace_(event, true);
  }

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

  if (cmd === "ON" || cmd === "OFF") {
    if (!auth.isAdmin) {
      note = "Từ chối: chỉ Admin mới bật/tắt Proxy trên điện thoại (/start, /off). Bạn bật/tắt trên trình duyệt bằng icon Proxy Switcher.";
    } else {
      setDesiredState_(cmd);
      var cmdLabel = (cmd === "ON") ? "/start (Bật Server điện thoại)" : "/off (Tắt Server điện thoại)";
      note = "Đã gửi lệnh *" + cmdLabel + "* (điện thoại áp dụng sau ~4 giây).";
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

  if (autoDeleteQuick && viewMode !== "USERS") {
    var quickMsg = buildQuickReplyText_(cmd, auth.isAdmin, userRec, note);
    if (sendCleanMessage_(spaceName, userKey, quickMsg, actor.name, isDm, true)) {
      return wrapSilentAck_("Đã tự dọn tin nhắn.");
    }
  }

  var card = buildPrivateCard_(auth.isAdmin, userRec, viewMode, note);
  if (sendCleanMessage_(spaceName, userKey, card, actor.name, isDm, false)) {
    return wrapSilentAck_("Đã mở bảng Proxy.");
  }
  return wrapCreate_(card, actor.name, isDm);
}

// ===== SU KIEN GOOGLE CHAT =====

function onAddedToSpace(event) {
  var actor = extractActor_(event, false);
  if (actor.email === CONFIG_.ADMIN_EMAIL.toLowerCase()) {
    var space = extractSpace_(event);
    if (space && space.name && !isDmSpace_(event)) {
      setPrimarySpaceName_(space.name);
    }
  }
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
    var text = extractMessageText_(event);
    var isAdmin = (actor.email === CONFIG_.ADMIN_EMAIL.toLowerCase());

    if (isAdmin && !isDm && spaceName) {
      maybeBindPrimarySpace_(event, true);
    }

    if (text === "bind" || text === "/bind") {
      if (!isAdmin) {
        if (sendCleanMessage_(spaceName, actor.email, { text: "Chỉ Admin mới liên kết được Space." }, actor.name, isDm, true)) {
          return wrapSilentAck_("Đã tự dọn tin nhắn.");
        }
        return wrapCreate_({ text: "Chỉ Admin mới liên kết được Space." }, actor.name, isDm);
      }
      if (isDm || !spaceName) {
        return wrapCreate_({ text: "Hãy gõ lệnh bind bên trong Space nhóm (không phải chat 1-1)." }, actor.name, isDm);
      }
      setPrimarySpaceName_(spaceName);
      var sp = fetchSpaceMembers_(true);
      var bindTxt = sp.ok
        ? ("Đã liên kết Space `" + spaceName + "` (" + sp.members.length + " thành viên). Ai rời khỏi Space sẽ tự động bị ngắt Proxy (407).")
        : ("Đã lưu Space `" + spaceName + "`, nhưng chưa đọc được danh sách thành viên (" + sp.error + ").");
      if (sendCleanMessage_(spaceName, actor.email, { text: bindTxt }, actor.name, isDm, true)) {
        return wrapSilentAck_("Đã liên kết Space.");
      }
      return wrapCreate_({ text: bindTxt }, actor.name, isDm);
    }

    if (text === "panel" || text === "/panel") {
      if (!isAdmin) {
        if (sendCleanMessage_(spaceName, actor.email, { text: "Chỉ Admin mới tạo được thẻ ghim." }, actor.name, isDm, true)) {
          return wrapSilentAck_("Đã tự dọn tin nhắn.");
        }
        return wrapCreate_({ text: "Chỉ Admin mới tạo được thẻ ghim." }, actor.name, isDm);
      }
      if (!isDm && spaceName) setPrimarySpaceName_(spaceName);
      return wrapCreate_(buildLauncherCard_(), "", true);
    }

    if (text === "clean" || text === "/clean") {
      if (isAdmin) {
        var n = cleanAllTrackedNow_();
        if (sendCleanMessage_(spaceName, actor.email, { text: "Đã dọn sạch " + n + " thẻ bot cũ." }, actor.name, isDm, true)) {
          return wrapSilentAck_("Đã dọn sạch " + n + " thẻ cũ.");
        }
        return wrapCreate_({ text: "Đã dọn sạch " + n + " thẻ bot cũ." }, actor.name, isDm);
      }
    }

    if (text.indexOf("limit ") === 0 || text.indexOf("/limit ") === 0) {
      if (!isAdmin) {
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

function onDropdownChange(event) {
  return handleCommand_(event, extractDropdownValue_(event), true, false, false);
}

function onRefreshPanel(event) {
  var mode = extractParam_(event, "mode") || "STATUS";
  return handleCommand_(event, mode, true, false, false);
}

function onResetMyPass(event) {
  try {
    var actor = extractActor_(event, false);
    var auth = authorizeAndTrack_(actor);
    if (!auth.allowed) {
      return wrapUpdate_({ cardsV2: [{ cardId: "proxy_denied", card: { sections: [{ widgets: [{ textParagraph: { text: auth.error } }] }] } }] });
    }
    var newPass = generateProxyPass_();
    var lock = LockService.getScriptLock();
    lock.tryLock(3000);
    var updatedRec = auth.userRecord;
    try {
      if (auth.isAdmin) {
        var adm = getAdminProxyCred_();
        adm.password = newPass;
        saveAdminProxyCred_(adm);
        updatedRec = adm;
      } else {
        var users = getTrackedUsers_();
        if (users[actor.email]) {
          users[actor.email].password = newPass;
          saveTrackedUsers_(users);
          updatedRec = users[actor.email];
        }
      }
    } finally {
      lock.releaseLock();
    }
    extendPanelExpiry_(extractClickedMessageName_(event));
    return wrapUpdate_(buildPrivateCard_(auth.isAdmin, updatedRec, "STATUS", "Đã đổi mật khẩu mới: " + newPass + " (điện thoại cắt phiên cũ sau ~4 giây)."));
  } catch (err) {
    return wrapUpdate_(buildPrivateCard_(false, null, "STATUS", "Lỗi đổi mật khẩu: " + String(err)));
  }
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
    return wrapUpdate_(buildPrivateCard_(true, getAdminProxyCred_(), "USERS", "Đã đổi giới hạn thành " + nextLimit + " đồng nghiệp."));
  } catch (err) {
    return wrapUpdate_(buildPrivateCard_(true, getAdminProxyCred_(), "USERS", "Lỗi đổi giới hạn: " + String(err)));
  }
}

function onKickUser(event) {
  try {
    var actor = extractActor_(event, false);
    if (actor.email !== CONFIG_.ADMIN_EMAIL.toLowerCase()) {
      return wrapUpdate_(buildPrivateCard_(false, null, "STATUS", "Chỉ Admin mới có quyền khóa."));
    }
    var target = extractParam_(event, "targetEmail").trim().toLowerCase();
    var lock = LockService.getScriptLock();
    lock.tryLock(3000);
    try {
      var users = getTrackedUsers_();
      delete users[target];
      saveTrackedUsers_(users);
      var blocked = getBlockedUsers_();
      blocked[target] = nowVn_();
      saveBlockedUsers_(blocked);
    } finally {
      lock.releaseLock();
    }
    extendPanelExpiry_(extractClickedMessageName_(event));
    return wrapUpdate_(buildPrivateCard_(true, getAdminProxyCred_(), "USERS", "Đã khóa " + target + " — điện thoại tự ngắt mọi kết nối & chặn 407 sau ~4 giây."));
  } catch (err) {
    return wrapUpdate_(buildPrivateCard_(true, getAdminProxyCred_(), "USERS", "Lỗi khóa: " + String(err)));
  }
}

function onUnblockUser(event) {
  try {
    var actor = extractActor_(event, false);
    if (actor.email !== CONFIG_.ADMIN_EMAIL.toLowerCase()) {
      return wrapUpdate_(buildPrivateCard_(false, null, "STATUS", "Chỉ Admin mới có quyền mở khóa."));
    }
    var target = extractParam_(event, "targetEmail").trim().toLowerCase();
    var lock = LockService.getScriptLock();
    lock.tryLock(3000);
    try {
      var blocked = getBlockedUsers_();
      delete blocked[target];
      saveBlockedUsers_(blocked);
    } finally {
      lock.releaseLock();
    }
    extendPanelExpiry_(extractClickedMessageName_(event));
    return wrapUpdate_(buildPrivateCard_(true, getAdminProxyCred_(), "USERS", "Đã mở khóa cho " + target + " (họ gõ /status để nhận mật khẩu mới)."));
  } catch (err) {
    return wrapUpdate_(buildPrivateCard_(true, getAdminProxyCred_(), "USERS", "Lỗi mở khóa: " + String(err)));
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

// ===== ENDPOINT WEB APP (CHI DONG BO VOI APP ANDROID PROXY SERVER) =====

function doGet(e) {
  var params = (e && e.parameter) ? e.parameter : {};
  var action = String(params.action || "").trim().toLowerCase();

  if (params.setDesired === "ON" || params.setDesired === "OFF") {
    setDesiredState_(params.setDesired);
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
    parseAndSaveActiveClients_(params.clients);
  }

  var creds = buildAllowedCredentialsForPhone_();
  return ContentService
    .createTextOutput(JSON.stringify({
      ok: true,
      desiredState: getDesiredState_(),
      requireAuth: Boolean(CONFIG_.REQUIRE_PROXY_AUTH),
      maxUsers: getMaxUsers_(),
      credentials: creds,
      report: report
    }))
    .setMimeType(ContentService.MimeType.JSON);
}

function doPost(e) {
  try {
    var body = (e && e.postData && e.postData.contents) ? JSON.parse(e.postData.contents) : {};
    if (body.desiredState === "ON" || body.desiredState === "OFF") {
      setDesiredState_(body.desiredState);
    }
    if (body.type === "report" || body.ip !== undefined) {
      setDeviceReport_(body);
    }
    if (body.clients !== undefined) {
      parseAndSaveActiveClients_(body.clients);
    }
    return ContentService
      .createTextOutput(JSON.stringify({
        ok: true,
        desiredState: getDesiredState_(),
        requireAuth: Boolean(CONFIG_.REQUIRE_PROXY_AUTH),
        maxUsers: getMaxUsers_(),
        credentials: buildAllowedCredentialsForPhone_(),
        report: getDeviceReport_()
      }))
      .setMimeType(ContentService.MimeType.JSON);
  } catch (err) {
    return ContentService
      .createTextOutput(JSON.stringify({ ok: false, error: String(err) }))
      .setMimeType(ContentService.MimeType.JSON);
  }
}

// ===== 3 HAM KIEM TRA & KICH HOAT TRONG APPS SCRIPT =====

function testServiceAccount() {
  var token = getChatBotToken_();
  Logger.log(token ? ("TOKEN OK (do dai " + token.length + ")") : "LOI: Chua co SA_JSON hoac key sai");
}

function testSpaceMembers() {
  var info = fetchSpaceMembers_(true);
  Logger.log("SPACE: " + info.spaceName + " | OK=" + info.ok + " | Count=" + info.members.length + (info.error ? (" | ERR=" + info.error) : ""));
  Logger.log(JSON.stringify(info.members));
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
