const { onDocumentCreated } = require("firebase-functions/v2/firestore");
const { setGlobalOptions, logger } = require("firebase-functions/v2");
const { initializeApp } = require("firebase-admin/app");
const { getFirestore, FieldValue } = require("firebase-admin/firestore");
const { getMessaging } = require("firebase-admin/messaging");
const { buildData, recipients, DEAD_TOKEN_CODES } = require("./message");

initializeApp();
// Keep the function in the same region as Firestore (change if you chose another).
setGlobalOptions({ region: process.env.FUNCTION_REGION || "asia-southeast1", maxInstances: 10 });

/**
 * Sends a push notification to every other circle member when an alert
 * (SOS, arrive, leave, low battery) is written to circles/{circleId}/alerts.
 */
exports.onAlertCreated = onDocumentCreated("circles/{circleId}/alerts/{alertId}", async (event) => {
  const alert = event.data && event.data.data();
  if (!alert) return;
  const { circleId, alertId } = event.params;
  const db = getFirestore();

  const circle = await db.collection("circles").doc(circleId).get();
  const uids = recipients(circle.get("memberIds"), alert.fromUid);
  if (uids.length === 0) return;

  const users = await db.getAll(...uids.map((u) => db.collection("users").doc(u)));
  const owners = new Map(); // token -> uid
  users.forEach((u) => (u.get("fcmTokens") || []).forEach((t) => owners.set(t, u.id)));
  const tokens = [...owners.keys()];
  if (tokens.length === 0) return;

  const sos = alert.type === "SOS";
  const data = buildData(alertId, circleId, alert);
  const dead = [];

  for (let i = 0; i < tokens.length; i += 500) {
    const batch = tokens.slice(i, i + 500);
    const res = await getMessaging().sendEachForMulticast({
      tokens: batch,
      data,
      android: { priority: "high", ttl: sos ? 3600 * 1000 : 6 * 3600 * 1000 },
    });
    res.responses.forEach((r, j) => {
      if (!r.success && r.error && DEAD_TOKEN_CODES.has(r.error.code)) dead.push(batch[j]);
    });
    logger.info(`alert ${alertId}: sent ${res.successCount}/${batch.length}`);
  }

  await Promise.all(
    dead.map((t) =>
      db.collection("users").doc(owners.get(t)).update({ fcmTokens: FieldValue.arrayRemove(t) })
    )
  );
});
