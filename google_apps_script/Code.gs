const PROP = PropertiesService.getScriptProperties();

function getDesiredState() {
  return PROP.getProperty("DESIRED_STATE") || "OFF";
}

function setDesiredState(state) {
  const clean = String(state || "").trim().toUpperCase();
  if (clean === "ON" || clean === "OFF") {
    PROP.setProperty("DESIRED_STATE", clean);
  }
  return getDesiredState();
}

function getDeviceReport() {
  const raw = PROP.getProperty("DEVICE_REPORT");
  if (!raw) return null;
  try {
    return JSON.parse(raw);
  } catch (e) {
    return null;
  }
}

function setDeviceReport(data) {
  const prev = getDeviceReport();
  const report = {
    ip: String(data.ip || "").trim(),
    port: Number(data.port || 8080),
    ssid: String(data.ssid || "").trim(),
    running: data.running === true || data.running === "1" || data.running === "true",
    updatedAt: new Date().toLocaleString("vi-VN", { timeZone: "Asia/Ho_Chi_Minh" })
  };
  PROP.setProperty("DEVICE_REPORT", JSON.stringify(report));

  // Optional proactive push if user sets CHAT_WEBHOOK_URL in Script Properties
  const webhook = PROP.getProperty("CHAT_WEBHOOK_URL");
  const changed = !prev || prev.ip !== report.ip || prev.running !== report.running || prev.port !== report.port;
  if (webhook && changed && report.ip) {
    try {
      const stateLabel = report.running ? "ĐANG BẬT" : "ĐANG TẮT";
      UrlFetchApp.fetch(webhook, {
        method: "post",
        contentType: "application/json",
        payload: JSON.stringify({
          text: `[ProxyChatBridge] ${stateLabel} | ${report.ip}:${report.port} (${report.ssid || "Wi-Fi"}) lúc ${report.updatedAt}`
        }),
        muteHttpExceptions: true
      });
    } catch (e) {}
  }

  return report;
}

function buildControlCard() {
  const desired = getDesiredState();
  const report = getDeviceReport();

  const endpointLine = report && report.ip
    ? `${report.ip}:${report.port}`
    : "Chưa nhận được IP từ điện thoại";
  const netLine = report
    ? `${report.ssid || "Wi-Fi"} | Proxy: ${report.running ? "ĐANG BẬT" : "ĐANG TẮT"}`
    : "Chưa có báo cáo từ điện thoại";
  const timeLine = report && report.updatedAt
    ? report.updatedAt
    : "Chưa cập nhật";

  return {
    cardsV2: [
      {
        cardId: "proxychatbridge_control_card",
        card: {
          header: {
            title: "ProxyChatBridge Remote",
            subtitle: `Lệnh hiện tại: ${desired}`
          },
          sections: [
            {
              widgets: [
                {
                  decoratedText: {
                    topLabel: "Địa chỉ Proxy (IP:Port)",
                    text: endpointLine
                  }
                },
                {
                  decoratedText: {
                    topLabel: "Mạng & Trạng thái thực tế",
                    text: netLine
                  }
                },
                {
                  decoratedText: {
                    topLabel: "Cập nhật lần cuối",
                    text: timeLine
                  }
                },
                {
                  buttonList: {
                    buttons: [
                      {
                        text: "Bật Proxy",
                        onClick: {
                          action: {
                            function: "onCardClick",
                            parameters: [{ key: "cmd", value: "ON" }]
                          }
                        }
                      },
                      {
                        text: "Tắt Proxy",
                        onClick: {
                          action: {
                            function: "onCardClick",
                            parameters: [{ key: "cmd", value: "OFF" }]
                          }
                        }
                      },
                      {
                        text: "Làm mới IP",
                        onClick: {
                          action: {
                            function: "onCardClick",
                            parameters: [{ key: "cmd", value: "STATUS" }]
                          }
                        }
                      }
                    ]
                  }
                }
              ]
            }
          ]
        }
      }
    ]
  };
}

function extractCommand(event) {
  if (!event) return "STATUS";
  if (event.common && event.common.parameters && event.common.parameters.cmd) {
    return String(event.common.parameters.cmd).toUpperCase();
  }
  if (event.action && Array.isArray(event.action.parameters)) {
    for (let i = 0; i < event.action.parameters.length; i++) {
      const p = event.action.parameters[i];
      if (p && p.key === "cmd" && p.value) {
        return String(p.value).toUpperCase();
      }
    }
  }
  return "STATUS";
}

function onMessage(event) {
  const text = ((event && event.message && event.message.text) || "").trim().toLowerCase();
  if (text === "on" || text === "/on" || text === "bật" || text === "bat") {
    setDesiredState("ON");
  } else if (text === "off" || text === "/off" || text === "tắt" || text === "tat") {
    setDesiredState("OFF");
  }
  return buildControlCard();
}

function onCardClick(event) {
  const cmd = extractCommand(event);
  if (cmd === "ON" || cmd === "OFF") {
    setDesiredState(cmd);
  }
  return Object.assign(
    { actionResponse: { type: "UPDATE_MESSAGE" } },
    buildControlCard()
  );
}

function doGet(e) {
  const params = (e && e.parameter) || {};
  if (params.setDesired === "ON" || params.setDesired === "OFF") {
    setDesiredState(params.setDesired);
  }
  let report = getDeviceReport();
  if (params.action === "sync" || params.action === "report" || params.ip) {
    report = setDeviceReport({
      ip: params.ip || "",
      port: params.port || 8080,
      ssid: params.ssid || "",
      running: params.running
    });
  }
  return ContentService
    .createTextOutput(JSON.stringify({
      ok: true,
      desiredState: getDesiredState(),
      report: report
    }))
    .setMimeType(ContentService.MimeType.JSON);
}

function doPost(e) {
  try {
    const body = e && e.postData && e.postData.contents ? JSON.parse(e.postData.contents) : {};
    if (body.desiredState === "ON" || body.desiredState === "OFF") {
      setDesiredState(body.desiredState);
    }
    if (body.type === "report" || body.ip) {
      setDeviceReport(body);
    }
    return ContentService
      .createTextOutput(JSON.stringify({
        ok: true,
        desiredState: getDesiredState(),
        report: getDeviceReport()
      }))
      .setMimeType(ContentService.MimeType.JSON);
  } catch (err) {
    return ContentService
      .createTextOutput(JSON.stringify({ ok: false, error: String(err) }))
      .setMimeType(ContentService.MimeType.JSON);
  }
}
