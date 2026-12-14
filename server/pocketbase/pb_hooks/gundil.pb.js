/// <reference path="../pb_data/types.d.ts" />
// Gundil Life Tracking server routes. Each handler runs in its own JS VM, so helpers come
// from require() of gundil.js (same folder).

// Create a circle: the caller becomes owner and first member.
routerAdd("POST", "/api/gundil/circles", (e) => {
  const g = require(`${__hooks}/gundil.js`)
  const name = String(e.requestInfo().body.name || "").trim().slice(0, 60)
  if (!name) throw new BadRequestError("Enter a circle name.")
  let circle
  $app.runInTransaction((tx) => {
    circle = new Record(tx.findCollectionByNameOrId("circles"))
    circle.set("name", name)
    circle.set("inviteCode", g.newCode(tx))
    circle.set("owner", e.auth.id)
    circle.set("members", [e.auth.id])
    tx.save(circle)
    g.ensureMember(tx, circle.id, e.auth)
  })
  return e.json(200, g.circleJson(circle))
}, $apis.requireAuth("users"))

// Join a circle with its invite code.
routerAdd("POST", "/api/gundil/join", (e) => {
  const g = require(`${__hooks}/gundil.js`)
  const code = String(e.requestInfo().body.code || "").toUpperCase().replace(/[^A-Z0-9]/g, "")
  let circle
  try { circle = $app.findFirstRecordByData("circles", "inviteCode", code) } catch (_) {
    throw new NotFoundError("No circle found for code " + code)
  }
  $app.runInTransaction((tx) => {
    const c = tx.findRecordById("circles", circle.id)
    if (c.getStringSlice("members").indexOf(e.auth.id) < 0) { c.set("members+", e.auth.id); tx.save(c) }
    g.ensureMember(tx, c.id, e.auth)
    circle = c
  })
  return e.json(200, g.circleJson(circle))
}, $apis.requireAuth("users"))

// Leave a circle: removes the member row and the membership.
routerAdd("POST", "/api/gundil/leave", (e) => {
  const id = String(e.requestInfo().body.circleId || "")
  $app.runInTransaction((tx) => {
    let c
    try { c = tx.findRecordById("circles", id) } catch (_) { return }
    for (const m of tx.findRecordsByFilter("members", "circle = {:c} && user = {:u}", "", 10, 0, { c: id, u: e.auth.id })) {
      tx.delete(m)
    }
    c.set("members-", e.auth.id)
    tx.save(c)
  })
  return e.json(200, { ok: true })
}, $apis.requireAuth("users"))

// Daily clean-up: the app shows 24 h of history, 7 days of drives and activity.
cronAdd("gundil-cleanup", "17 3 * * *", () => {
  const day = 86400000
  const now = Date.now()
  const del = (sql, t) => $app.db().newQuery(sql).bind({ t: t }).execute()
  del("DELETE FROM history WHERE time < {:t}", now - 2 * day)
  del("DELETE FROM activity WHERE endAt < {:t}", now - 8 * day)
  del("DELETE FROM drives WHERE endAt < {:t}", now - 8 * day)
  del("DELETE FROM alerts WHERE createdAt < {:t}", now - 30 * day)
})
