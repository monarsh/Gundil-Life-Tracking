/// <reference path="../pb_data/types.d.ts" />
// Passwords: at least 6 characters (PocketBase default is 8), for app accounts and dashboard admins.
migrate((app) => {
  for (const name of ["users", "_superusers"]) {
    const c = app.findCollectionByNameOrId(name)
    c.fields.getByName("password").min = 6
    app.save(c)
  }
}, (app) => {
  for (const name of ["users", "_superusers"]) {
    const c = app.findCollectionByNameOrId(name)
    c.fields.getByName("password").min = 8
    app.save(c)
  }
})
