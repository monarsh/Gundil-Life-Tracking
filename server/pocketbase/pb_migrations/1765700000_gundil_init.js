/// <reference path="../pb_data/types.d.ts" />
// Gundil Life Tracking: collections and access rules.
// Circle membership changes only through the routes in pb_hooks/gundil.pb.js.
migrate((app) => {
  const users = app.findCollectionByNameOrId("users")

  const auth = '@request.auth.id != ""'
  const inCircle = auth + ' && circle.members.id ?= @request.auth.id'
  const mine = 'user = @request.auth.id'
  const keepCircle = '@request.body.circle:isset = false && @request.body.user:isset = false'

  const circles = new Collection({
    type: "base",
    name: "circles",
    listRule: auth + ' && members.id ?= @request.auth.id',
    viewRule: auth + ' && members.id ?= @request.auth.id',
    createRule: null,
    updateRule: null,
    deleteRule: auth + ' && owner = @request.auth.id',
    fields: [
      { name: "name", type: "text", required: true, max: 60 },
      { name: "inviteCode", type: "text", required: true, max: 12 },
      { name: "owner", type: "relation", collectionId: users.id, maxSelect: 1, required: true },
      { name: "members", type: "relation", collectionId: users.id, maxSelect: 999 },
    ],
    indexes: ["CREATE UNIQUE INDEX idx_circles_code ON circles (inviteCode)"],
  })
  app.save(circles)

  const circleField = { name: "circle", type: "relation", collectionId: circles.id, maxSelect: 1, required: true, cascadeDelete: true }
  const userField = { name: "user", type: "relation", collectionId: users.id, maxSelect: 1, required: true, cascadeDelete: true }
  const num = (name) => ({ name, type: "number" })
  const text = (name, max) => ({ name, type: "text", max: max || 200 })

  // Own per-circle row: last location and status. Id = first 15 hex of sha256(circleId + ":" + userId).
  app.save(new Collection({
    type: "base",
    name: "members",
    listRule: inCircle,
    viewRule: inCircle,
    createRule: inCircle + ' && ' + mine,
    updateRule: inCircle + ' && ' + mine + ' && ' + keepCircle,
    deleteRule: mine,
    fields: [
      circleField, userField, text("name", 100),
      num("lat"), num("lng"), num("accuracy"), num("speedMps"), num("battery"),
      { name: "charging", type: "bool" }, { name: "sharing", type: "bool" },
      num("updatedAt"), text("moving", 20),
      { name: "trail", type: "json", maxSize: 16384 },
    ],
    indexes: ["CREATE UNIQUE INDEX idx_members_circle_user ON members (circle, user)"],
  }))

  app.save(new Collection({
    type: "base",
    name: "places",
    listRule: inCircle, viewRule: inCircle, createRule: inCircle,
    updateRule: inCircle + ' && @request.body.circle:isset = false',
    deleteRule: inCircle,
    fields: [circleField, text("name", 100), num("lat"), num("lng"), num("radiusM")],
    indexes: ["CREATE INDEX idx_places_circle ON places (circle)"],
  }))

  // Written once, read by the circle. Authors can delete their own.
  const log = (name, fields, sortField) => app.save(new Collection({
    type: "base",
    name,
    listRule: inCircle, viewRule: inCircle,
    createRule: inCircle + ' && ' + mine,
    updateRule: null,
    deleteRule: mine,
    fields: [circleField, userField, ...fields],
    indexes: ["CREATE INDEX idx_" + name + "_circle ON " + name + " (circle, " + sortField + ")"],
  }))

  log("alerts", [text("type", 20), text("message", 500), text("fromName", 100), num("createdAt"),
    num("lat"), num("lng"), { name: "hasLocation", type: "bool" }, text("placeId", 50)], "createdAt")
  log("messages", [text("text", 2000), text("fromName", 100), num("createdAt")], "createdAt")
  log("drives", [text("name", 100), num("startAt"), num("endAt"), num("distanceKm"), num("maxKmh")], "endAt")
  log("activity", [text("name", 100), text("kind", 10), num("startAt"), num("endAt"), num("lat"), num("lng"),
    text("placeName", 100), num("distanceM"), num("maxKmh"),
    { name: "path", type: "json", maxSize: 65536 }, { name: "speeding", type: "json", maxSize: 16384 }], "endAt")
  log("history", [num("lat"), num("lng"), num("time")], "time")
}, (app) => {
  for (const name of ["history", "activity", "drives", "messages", "alerts", "places", "members", "circles"]) {
    try { app.delete(app.findCollectionByNameOrId(name)) } catch (_) {}
  }
})
