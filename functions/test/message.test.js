const test = require("node:test");
const assert = require("node:assert");
const { buildData, recipients } = require("../message");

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
