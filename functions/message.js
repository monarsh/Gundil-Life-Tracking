// Pure helpers, kept apart from firebase-admin so they can be unit tested.

const TITLES = {
  SOS: (a) => `SOS from ${a.fromName || "a circle member"}`,
  ARRIVE: (a) => a.fromName || "Arrival",
  LEAVE: (a) => a.fromName || "Departure",
  LOW_BATTERY: () => "Low battery",
  CHECK_IN: (a) => a.fromName || "Check-in",
  INFO: (a) => a.fromName || "Gundil Life Tracking",
};

/** Builds the FCM data payload for one alert. All values must be strings. */
function buildData(alertId, circleId, alert) {
  const type = TITLES[alert.type] ? alert.type : "INFO";
  const data = {
    alertId: String(alertId),
    circleId: String(circleId),
    type,
    title: TITLES[type](alert),
    body: String(alert.message || ""),
  };
  if (typeof alert.lat === "number" && typeof alert.lng === "number") {
    data.lat = String(alert.lat);
    data.lng = String(alert.lng);
  }
  return data;
}

/** FCM data payload for a chat message. */
function buildChatData(messageId, circleId, circleName, msg) {
  const body = String(msg.text || "");
  return {
    alertId: String(messageId),
    circleId: String(circleId),
    type: "CHAT",
    title: `${msg.fromName || "Someone"} · ${circleName || "Circle"}`,
    body: body.length > 500 ? body.slice(0, 497) + "..." : body,
  };
}

/** Recipients: every circle member except the sender. */
function recipients(memberIds, fromUid) {
  return [...new Set(memberIds || [])].filter((uid) => uid && uid !== fromUid);
}

/** FCM error codes that mean the token is dead and should be removed. */
const DEAD_TOKEN_CODES = new Set([
  "messaging/registration-token-not-registered",
  "messaging/invalid-registration-token",
  "messaging/invalid-argument",
]);

module.exports = { buildData, buildChatData, recipients, DEAD_TOKEN_CODES };
