// Firestore security rules tests. Run with the emulator:
//   npx firebase-tools emulators:exec --only firestore --project demo-gundil "npm --prefix firebase/rules-test test"
const test = require("node:test");
const fs = require("node:fs");
const path = require("node:path");
const { initializeTestEnvironment, assertFails, assertSucceeds } = require("@firebase/rules-unit-testing");
const {
  doc, getDoc, setDoc, updateDoc, deleteDoc, addDoc, collection, query, where, getDocs, arrayUnion, arrayRemove,
} = require("firebase/firestore");

let env;
const db = (uid) => env.authenticatedContext(uid).firestore();
const anon = () => env.unauthenticatedContext().firestore();

test.before(async () => {
  const [host, port] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8080").split(":");
  env = await initializeTestEnvironment({
    projectId: "demo-gundil",
    firestore: { rules: fs.readFileSync(path.join(__dirname, "..", "firestore.rules"), "utf8"), host, port: Number(port) },
  });
});
test.after(async () => env && env.cleanup());
test.beforeEach(async () => {
  await env.clearFirestore();
  // Seed: circle c1 owned by alice with bob; invite ABC234 -> c1. Carol is outside.
  await env.withSecurityRulesDisabled(async (ctx) => {
    const d = ctx.firestore();
    await setDoc(doc(d, "circles/c1"), { name: "Family", inviteCode: "ABC234", ownerId: "alice", memberIds: ["alice", "bob"] });
    await setDoc(doc(d, "invites/ABC234"), { circleId: "c1", createdBy: "alice" });
    await setDoc(doc(d, "circles/c1/members/bob"), { uid: "bob", name: "Bob", lat: 1, lng: 2 });
    await setDoc(doc(d, "circles/c1/members/bob/history/h1"), { lat: 1, lng: 2, time: 1 });
    await setDoc(doc(d, "users/bob"), { name: "Bob", fcmTokens: ["t1"] });
    await setDoc(doc(d, "circles/c2"), { name: "Other", inviteCode: "XYZ789", ownerId: "carol", memberIds: ["carol"] });
    await setDoc(doc(d, "invites/XYZ789"), { circleId: "c2", createdBy: "carol" });
  });
});

test("signed-out users read nothing", async () => {
  await assertFails(getDoc(doc(anon(), "circles/c1")));
  await assertFails(getDoc(doc(anon(), "invites/ABC234")));
});

test("users doc: owner only", async () => {
  await assertSucceeds(getDoc(doc(db("bob"), "users/bob")));
  await assertFails(getDoc(doc(db("alice"), "users/bob")));
  await assertSucceeds(setDoc(doc(db("bob"), "users/bob"), { fcmTokens: ["t2"] }, { merge: true }));
});

test("circles: members read, outsiders do not", async () => {
  await assertSucceeds(getDoc(doc(db("alice"), "circles/c1")));
  await assertFails(getDoc(doc(db("carol"), "circles/c1")));
  await assertSucceeds(getDocs(query(collection(db("bob"), "circles"), where("memberIds", "array-contains", "bob"))));
  await assertFails(getDocs(collection(db("bob"), "circles")));
});

test("history: circle members only", async () => {
  await assertSucceeds(getDoc(doc(db("alice"), "circles/c1/members/bob/history/h1")));
  await assertFails(getDoc(doc(db("carol"), "circles/c1/members/bob/history/h1")));
  await assertSucceeds(addDoc(collection(db("bob"), "circles/c1/members/bob/history"), { lat: 1, lng: 2, time: 2 }));
  await assertFails(addDoc(collection(db("alice"), "circles/c1/members/bob/history"), { lat: 9, lng: 9, time: 2 }));
});

test("invites: get by code, no listing", async () => {
  await assertSucceeds(getDoc(doc(db("carol"), "invites/ABC234")));
  await assertFails(getDocs(collection(db("carol"), "invites")));
});

test("join with a valid code", async () => {
  await assertSucceeds(updateDoc(doc(db("carol"), "circles/c1"), { memberIds: arrayUnion("carol"), joinCode: "ABC234" }));
  await assertSucceeds(setDoc(doc(db("carol"), "circles/c1/members/carol"), { uid: "carol", name: "Carol" }));
});

test("join fails with a code for another circle or without a code", async () => {
  await assertFails(updateDoc(doc(db("dave"), "circles/c1"), { memberIds: arrayUnion("dave"), joinCode: "XYZ789" }));
  await assertFails(updateDoc(doc(db("dave"), "circles/c1"), { memberIds: arrayUnion("dave") }));
});

test("cannot add someone else or rename while joining", async () => {
  await assertFails(updateDoc(doc(db("dave"), "circles/c1"), { memberIds: arrayUnion("dave", "eve"), joinCode: "ABC234" }));
  await assertFails(updateDoc(doc(db("dave"), "circles/c1"), { memberIds: arrayUnion("dave"), joinCode: "ABC234", name: "Mine" }));
});

test("members cannot remove others; can leave themselves", async () => {
  await assertFails(updateDoc(doc(db("bob"), "circles/c1"), { memberIds: arrayRemove("alice") }));
  await assertSucceeds(deleteDoc(doc(db("bob"), "circles/c1/members/bob")));
  await assertSucceeds(updateDoc(doc(db("bob"), "circles/c1"), { memberIds: arrayRemove("bob") }));
});

test("members write only their own member doc", async () => {
  await assertSucceeds(setDoc(doc(db("alice"), "circles/c1/members/alice"), { uid: "alice", lat: 1, lng: 1 }));
  await assertFails(setDoc(doc(db("alice"), "circles/c1/members/bob"), { lat: 0, lng: 0 }, { merge: true }));
  await assertFails(setDoc(doc(db("carol"), "circles/c1/members/carol"), { uid: "carol" }));
});

test("alerts: members only, sender must be self", async () => {
  await assertSucceeds(addDoc(collection(db("bob"), "circles/c1/alerts"), { type: "SOS", fromUid: "bob", message: "x", createdAt: 1 }));
  await assertFails(addDoc(collection(db("bob"), "circles/c1/alerts"), { type: "SOS", fromUid: "alice", message: "x", createdAt: 1 }));
  await assertFails(addDoc(collection(db("carol"), "circles/c1/alerts"), { type: "SOS", fromUid: "carol", message: "x", createdAt: 1 }));
});

test("create circle and its invite", async () => {
  await assertSucceeds(setDoc(doc(db("dave"), "circles/c3"), { name: "D", inviteCode: "DDD222", ownerId: "dave", memberIds: ["dave"] }));
  await assertSucceeds(setDoc(doc(db("dave"), "invites/DDD222"), { circleId: "c3", createdBy: "dave" }));
  await assertFails(setDoc(doc(db("dave"), "invites/EEE333"), { circleId: "c1", createdBy: "dave" }));
  await assertFails(setDoc(doc(db("dave"), "circles/c4"), { name: "D", ownerId: "dave", memberIds: ["dave", "alice"] }));
});

test("chat: members send as themselves, max 2000 chars", async () => {
  const msg = (from, text) => ({ text, fromUid: from, fromName: "X", createdAt: 1 });
  await assertSucceeds(addDoc(collection(db("bob"), "circles/c1/messages"), msg("bob", "hi")));
  await assertFails(addDoc(collection(db("bob"), "circles/c1/messages"), msg("alice", "fake")));
  await assertFails(addDoc(collection(db("bob"), "circles/c1/messages"), msg("bob", "")));
  await assertFails(addDoc(collection(db("bob"), "circles/c1/messages"), msg("bob", "x".repeat(2001))));
  await assertFails(addDoc(collection(db("carol"), "circles/c1/messages"), msg("carol", "hi")));
  await assertFails(getDocs(collection(db("carol"), "circles/c1/messages")));
});

test("drives: members read, write own only", async () => {
  await assertSucceeds(addDoc(collection(db("bob"), "circles/c1/drives"), { uid: "bob", distanceKm: 5, endAt: 1 }));
  await assertFails(addDoc(collection(db("bob"), "circles/c1/drives"), { uid: "alice", distanceKm: 5, endAt: 1 }));
  await assertSucceeds(getDocs(collection(db("alice"), "circles/c1/drives")));
  await assertFails(getDocs(collection(db("carol"), "circles/c1/drives")));
});

test("activity: members read, write own only, path size capped", async () => {
  const a = (uid, n) => ({ uid, kind: "DRIVE", endAt: 1, path: Array(n).fill(3.1), speeding: [] });
  await assertSucceeds(addDoc(collection(db("bob"), "circles/c1/activity"), a("bob", 600)));
  await assertFails(addDoc(collection(db("bob"), "circles/c1/activity"), a("bob", 602)));
  await assertFails(addDoc(collection(db("bob"), "circles/c1/activity"), a("alice", 10)));
  await assertSucceeds(getDocs(collection(db("alice"), "circles/c1/activity")));
  await assertFails(getDocs(collection(db("carol"), "circles/c1/activity")));
});
