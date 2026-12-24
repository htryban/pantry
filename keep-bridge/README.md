# Pantry Keep Bridge

A small LSPosed module for rooted phones. It lets [Pantry](../README.md) read and edit one Google Keep list, the one
titled "Grocery List", so that what you ask Gemini to add to your grocery list shows up in Pantry.
Setup and the sync rules are in [Pantry's README](../README.md#gemini-and-google-keep-rooted-phones-only).

Google offers no way for an app to reach a personal Keep account, so the module runs inside the Keep app itself. It
does nothing until Pantry asks, has no screen, no permissions and no network access of its own.

## How it works

- **Asking:** Pantry sends a broadcast to Keep's widget receiver, which starts Keep if needed. The module answers it
  there and leaves every other broadcast alone. It only answers the app with Pantry's package name, as
  reported by Android itself (the broadcast's shared identity, or before Android 14 the maker of its `PendingIntent`).
- **Reading:** Keep stores a note as a list of edit commands. `ChangeLog` replays them from Keep's local
  database, opened read-only. A command it doesn't know stops the sync instead of giving a wrong list.
- **Editing:** lines are added and ticked by Keep's own code, the same code its "add to list" screen and its
  widget use, so Keep uploads and merges the edit like any other. The module never writes to Keep's database and has
  no way to delete a line.
- **Keep updates:** Keep's internal names change with every version, so `KeepEditor` finds the code by the shape of
  its methods. If a new version of Keep no longer fits, Pantry says so in Settings. Written against Keep 5.26.501.
- **Noticing changes:** while Keep is running, the module tells Pantry when the list changed.
- **Fetching:** Android gives rarely opened apps hardly any background time or network, so Keep may know about a new
  line but not get to fetch it. A sync requested by the app on screen is exempt, so Pantry asks Android to sync Keep's
  account when it opens and when you refresh. The module only asks itself if Pantry can't see that account.

Only that one list (its lines, title, ids and the name of the account it is in) is passed on, and only to Pantry on the same phone.
If Pantry is signed in to Google, its grocery list also syncs to your own Drive, as it always does.

The module is a separate app because tools that hide root often hide LSPosed modules from Google Play services,
which would break Pantry's Google sign-in.

## Building

`./build.sh` needs JDK 17+, aapt2, d8, zipalign, apksigner and a signing key (see the variables at the top);
`./test.sh` tests the note reader. `app/libxposed-api` is the [libxposed API](https://github.com/libxposed/api) (API 102),
under its own [license](app/libxposed-api/LICENSE).

## License

GNU GPLv3, like Pantry. See [LICENSE](../LICENSE).
