const test = require("node:test");
const assert = require("node:assert");
const { buildData, buildChatData, recipients } = require("../message");

test("recipients excludes sender and duplicates", () => {
  assert.deepStrictEqual(recipients(["a", "b", "a", "c"], "b"), ["a", "c"]);
  assert.deepStrictEqual(recipients(undefined, "b"), []);
});

test("SOS payload has title, body and location strings", () => {
  const d = buildData("x1", "c1", { type: "SOS", fromName: "Ibu", message: "Ibu needs help!", lat: 3.1, lng: 101.6 });
  assert.strictEqual(d.title, "SOS from Ibu");
  assert.strictEqual(d.body, "Ibu needs help!");
  assert.strictEqual(d.lat, "3.1");
  assert.ok(Object.values(d).every((v) => typeof v === "string"));
});

test("unknown type falls back to INFO", () => {
  const d = buildData("x2", "c1", { type: "WHAT", message: "hi" });
  assert.strictEqual(d.type, "INFO");
  assert.strictEqual(d.lat, undefined);
});

test("check-in title uses sender name", () => {
  assert.strictEqual(buildData("x3", "c1", { type: "CHECK_IN", fromName: "Adik", message: "Adik checked in at School" }).title, "Adik");
});

test("chat payload trims long text", () => {
  const d = buildChatData("m1", "c1", "Family", { fromName: "Ibu", text: "y".repeat(600) });
  assert.strictEqual(d.type, "CHAT");
  assert.strictEqual(d.title, "Ibu · Family");
  assert.strictEqual(d.body.length, 500);
});
