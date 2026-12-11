const { onDocumentCreated } = require("firebase-functions/v2/firestore");
const { setGlobalOptions, logger } = require("firebase-functions/v2");
const { initializeApp } = require("firebase-admin/app");
const { getFirestore, FieldValue } = require("firebase-admin/firestore");
const { getMessaging } = require("firebase-admin/messaging");
const { buildData, buildChatData, recipients, DEAD_TOKEN_CODES } = require("./message");

initializeApp();
// Keep the function in the same region as Firestore (change if you chose another).
setGlobalOptions({ region: process.env.FUNCTION_REGION || "asia-southeast1", maxInstances: 10 });

/** Sends a data message to every member of a circle except the sender. Removes dead tokens. */
async function sendToCircle(circleId, fromUid, data, urgent) {
  const db = getFirestore();
  const circle = await db.collection("circles").doc(circleId).get();
  const uids = recipients(circle.get("memberIds"), fromUid);
  if (uids.length === 0) return;

  const users = await db.getAll(...uids.map((u) => db.collection("users").doc(u)));
  const owners = new Map(); // token -> uid
  users.forEach((u) => (u.get("fcmTokens") || []).forEach((t) => owners.set(t, u.id)));
  const tokens = [...owners.keys()];
  if (tokens.length === 0) return;

  const dead = [];
  for (let i = 0; i < tokens.length; i += 500) {
    const batch = tokens.slice(i, i + 500);
    const res = await getMessaging().sendEachForMulticast({
      tokens: batch,
      data,
      android: { priority: "high", ttl: urgent ? 3600 * 1000 : 6 * 3600 * 1000 },
    });
    res.responses.forEach((r, j) => {
      if (!r.success && r.error && DEAD_TOKEN_CODES.has(r.error.code)) dead.push(batch[j]);
    });
    logger.info(`${data.type} ${data.alertId}: sent ${res.successCount}/${batch.length}`);
  }
  await Promise.all(
    dead.map((t) => db.collection("users").doc(owners.get(t)).update({ fcmTokens: FieldValue.arrayRemove(t) }))
  );
}

/** Push for alerts: SOS, arrive, leave, low battery, check-in. */
exports.onAlertCreated = onDocumentCreated("circles/{circleId}/alerts/{alertId}", async (event) => {
  const alert = event.data && event.data.data();
  if (!alert) return;
  const { circleId, alertId } = event.params;
  await sendToCircle(circleId, alert.fromUid, buildData(alertId, circleId, alert), alert.type === "SOS");
});

/** Push for circle chat messages. */
exports.onMessageCreated = onDocumentCreated("circles/{circleId}/messages/{messageId}", async (event) => {
  const msg = event.data && event.data.data();
  if (!msg) return;
  const { circleId, messageId } = event.params;
  const circle = await getFirestore().collection("circles").doc(circleId).get();
  await sendToCircle(circleId, msg.fromUid, buildChatData(messageId, circleId, circle.get("name"), msg), false);
});
