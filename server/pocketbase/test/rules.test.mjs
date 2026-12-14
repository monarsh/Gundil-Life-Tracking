// Access-rule and route tests against a running PocketBase with Gundil migrations and hooks.
// Run: PB_URL=http://127.0.0.1:8090 node --test server/pocketbase/test/
import { test, before } from "node:test"
import assert from "node:assert/strict"
import { createHash } from "node:crypto"

const URL_ = process.env.PB_URL || "http://127.0.0.1:8090"
const run = Date.now().toString(36)

async function api(path, { token, method = "GET", body } = {}) {
  const res = await fetch(URL_ + path, {
    method,
    headers: { "Content-Type": "application/json", ...(token ? { Authorization: token } : {}) },
    body: body === undefined ? undefined : JSON.stringify(body),
  })
  const text = await res.text()
  return { status: res.status, json: text ? JSON.parse(text) : null }
}

async function user(name) {
  const email = `${name}-${run}@example.com`
  const r = await api("/api/collections/users/records", { method: "POST",
    body: { email, password: "secret123", passwordConfirm: "secret123", name } })
  assert.equal(r.status, 200, JSON.stringify(r.json))
  const a = await api("/api/collections/users/auth-with-password", { method: "POST",
    body: { identity: email, password: "secret123" } })
  return { id: a.json.record.id, token: a.json.token, name }
}

const memberId = (c, u) => createHash("sha256").update(`${c}:${u}`).digest("hex").slice(0, 15)
let alice, bob, carol, circle

before(async () => {
  alice = await user("alice"); bob = await user("bob"); carol = await user("carol")
  const r = await api("/api/gundil/circles", { token: alice.token, method: "POST", body: { name: "Family" } })
  assert.equal(r.status, 200, JSON.stringify(r.json))
  circle = r.json
})

test("create circle: owner is first member, member row exists", async () => {
  assert.equal(circle.owner, alice.id)
  assert.deepEqual(circle.members, [alice.id])
  assert.match(circle.inviteCode, /^[A-Z2-9]{6}$/)
  const m = await api(`/api/collections/members/records/${memberId(circle.id, alice.id)}`, { token: alice.token })
  assert.equal(m.status, 200)
  assert.equal(m.json.name, "alice")
})

test("circles cannot be made or changed directly", async () => {
  const c = await api("/api/collections/circles/records", { token: bob.token, method: "POST",
    body: { name: "X", inviteCode: "ZZZZZZ", owner: bob.id, members: [bob.id, alice.id] } })
  assert.notEqual(c.status, 200)
  const u = await api(`/api/collections/circles/records/${circle.id}`, { token: alice.token, method: "PATCH",
    body: { members: [alice.id, carol.id] } })
  assert.notEqual(u.status, 200)
})

test("join with code; wrong code fails; outsider sees nothing", async () => {
  const bad = await api("/api/gundil/join", { token: bob.token, method: "POST", body: { code: "AAAAAA" } })
  assert.equal(bad.status, 404)
  const j = await api("/api/gundil/join", { token: bob.token, method: "POST", body: { code: circle.inviteCode.toLowerCase() } })
  assert.equal(j.status, 200)
  assert.deepEqual(j.json.members.sort(), [alice.id, bob.id].sort())
  const again = await api("/api/gundil/join", { token: bob.token, method: "POST", body: { code: circle.inviteCode } })
  assert.equal(again.json.members.length, 2)
  const list = await api("/api/collections/members/records", { token: carol.token })
  assert.equal(list.json.items.length, 0)
  const view = await api(`/api/collections/circles/records/${circle.id}`, { token: carol.token })
  assert.equal(view.status, 404)
  const anon = await api("/api/collections/members/records")
  assert.equal(anon.json.items.length, 0)
})

test("members update own row only", async () => {
  const own = await api(`/api/collections/members/records/${memberId(circle.id, bob.id)}`, { token: bob.token, method: "PATCH",
    body: { lat: 3.1, lng: 101.6, updatedAt: Date.now(), moving: "DRIVING", trail: [3.1, 101.6] } })
  assert.equal(own.status, 200, JSON.stringify(own.json))
  const other = await api(`/api/collections/members/records/${memberId(circle.id, alice.id)}`, { token: bob.token, method: "PATCH",
    body: { lat: 0 } })
  assert.equal(other.status, 404)
  const move = await api(`/api/collections/members/records/${memberId(circle.id, bob.id)}`, { token: bob.token, method: "PATCH",
    body: { user: alice.id } })
  assert.notEqual(move.status, 200)
  const list = await api(`/api/collections/members/records?filter=${encodeURIComponent(`circle='${circle.id}'`)}`, { token: alice.token })
  assert.equal(list.json.items.length, 2)
})

test("places: members add, edit, delete; outsider cannot", async () => {
  const p = await api("/api/collections/places/records", { token: bob.token, method: "POST",
    body: { circle: circle.id, name: "Home", lat: 3.1, lng: 101.6, radiusM: 150 } })
  assert.equal(p.status, 200)
  const out = await api("/api/collections/places/records", { token: carol.token, method: "POST",
    body: { circle: circle.id, name: "X", lat: 0, lng: 0, radiusM: 100 } })
  assert.notEqual(out.status, 200)
  const e = await api(`/api/collections/places/records/${p.json.id}`, { token: alice.token, method: "PATCH", body: { radiusM: 300 } })
  assert.equal(e.json.radiusM, 300)
  const d = await api(`/api/collections/places/records/${p.json.id}`, { token: carol.token, method: "DELETE" })
  assert.notEqual(d.status, 204)
})

test("alerts, activity: write as self only", async () => {
  const ok = await api("/api/collections/alerts/records", { token: bob.token, method: "POST",
    body: { circle: circle.id, user: bob.id, type: "SOS", message: "help", fromName: "bob", createdAt: Date.now() } })
  assert.equal(ok.status, 200)
  const fake = await api("/api/collections/alerts/records", { token: bob.token, method: "POST",
    body: { circle: circle.id, user: alice.id, type: "SOS", message: "x", createdAt: Date.now() } })
  assert.notEqual(fake.status, 200)
  const act = await api("/api/collections/activity/records", { token: bob.token, method: "POST",
    body: { circle: circle.id, user: bob.id, kind: "DRIVE", endAt: Date.now(), path: Array(600).fill(3.1), speeding: [] } })
  assert.equal(act.status, 200)
  const edit = await api(`/api/collections/alerts/records/${ok.json.id}`, { token: bob.token, method: "PATCH", body: { message: "y" } })
  assert.notEqual(edit.status, 200)
})

test("leave removes membership and member row", async () => {
  const l = await api("/api/gundil/leave", { token: bob.token, method: "POST", body: { circleId: circle.id } })
  assert.equal(l.status, 200)
  const c = await api(`/api/collections/circles/records/${circle.id}`, { token: alice.token })
  assert.deepEqual(c.json.members, [alice.id])
  const m = await api(`/api/collections/members/records/${memberId(circle.id, bob.id)}`, { token: alice.token })
  assert.equal(m.status, 404)
  const read = await api("/api/collections/places/records", { token: bob.token })
  assert.equal(read.json.items.length, 0)
})
