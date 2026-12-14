// Helpers for gundil.pb.js (loaded with require).
const ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

module.exports = {
  /** A 6-character invite code not used by another circle. */
  newCode: (app) => {
    for (let i = 0; i < 50; i++) {
      const code = $security.randomStringWithAlphabet(6, ALPHABET)
      try { app.findFirstRecordByData("circles", "inviteCode", code) } catch (_) { return code }
    }
    throw new BadRequestError("Could not make an invite code. Try again.")
  },

  /** Member row id: the app computes the same id, so it can update its row without a lookup. */
  memberId: (circleId, userId) => $security.sha256(circleId + ":" + userId).substring(0, 15),

  /** Makes the caller's member row in the circle if it is missing. */
  ensureMember: (app, circleId, user) => {
    const id = module.exports.memberId(circleId, user.id)
    try { app.findRecordById("members", id); return } catch (_) {}
    const m = new Record(app.findCollectionByNameOrId("members"))
    m.set("id", id)
    m.set("circle", circleId)
    m.set("user", user.id)
    m.set("name", user.getString("name") || user.email().split("@")[0])
    m.set("sharing", true)
    app.save(m)
  },

  circleJson: (c) => ({
    id: c.id,
    name: c.getString("name"),
    inviteCode: c.getString("inviteCode"),
    owner: c.getString("owner"),
    members: c.getStringSlice("members"),
  }),
}
