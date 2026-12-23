# Pantry web

A static, buildless companion to the Pantry Android app. Plain HTML, CSS and native ES modules: no npm packages,
no bundler. It reads and writes the same recipes as the phone through the hidden **appDataFolder** of the signed-in
user's own Google Drive (scope `drive.appdata`), so there is no server and no storage to run.

Hosted on GitHub Pages at <https://htryban.github.io/pantry/>. All URLs in the app are relative, so it works from any
sub-path.

## What it does

- Recipe list with search, category chips (Meal / Cuisine / Other), sort and favorites.
- Recipe detail: servings stepper, ½x/1x/2x/3x, Original/US/Metric, ingredient checklist (kept on this device only),
  directions with inline step amounts and scaled step text, clickable timers (sound plus a notification if you allow it).
- Cook mode: full screen, one step per page, swipe / arrow keys / buttons, screen kept awake (Wake Lock API).
- Editor (all fields, categories, photo upload downscaled to 1600 px JPEG), category manager, grocery list by aisle.
- "Add from URL" queues the page (`pendingImport`); the browser cannot read other sites (CORS), so the Android app
  imports it on its next sync. "Type it in" creates a recipe by hand.
- Works offline from an IndexedDB cache and syncs when it can: on load, 5 s after an edit, when the window gets focus,
  and with the sync button.

## One-time Google setup (OAuth **Web** client)

The Android app and the web app must use the **same Google Cloud project**, because the appDataFolder belongs to the
project (not to the user). Use the project that already has your Android OAuth client.

1. Google Cloud console, the same project, **APIs & Services, Library**: make sure **Google Drive API** is enabled.
2. **OAuth consent screen**: the `.../auth/drive.appdata` scope must be listed (it is non-sensitive). If the app is in
   "Testing", add your Google account under Test users.
3. **Credentials, Create credentials, OAuth client ID, Application type: Web application.**
   - **Authorized JavaScript origins** (origins only, no path, no trailing slash):
     - `https://htryban.github.io`
     - `http://localhost:8080` (for local testing)
   - No redirect URIs are needed (the token client uses a popup).
4. Copy the client ID (`1234-abc.apps.googleusercontent.com`) into `config.js`:

   ```js
   export const GOOGLE_CLIENT_ID = "1234-abc.apps.googleusercontent.com";
   ```

   A client ID is not a secret; it is safe to commit.
5. Open the app, go to Settings, **Sign in with Google**. Use the same account as on the phone.

If Google's page stays blank after picking the account, the site was probably opened inside another app (an in-app browser
window), where the sign-in pop-up can't report back. Open it in the full browser instead.

Until `GOOGLE_CLIENT_ID` is set the app shows a setup message and works offline only.

## Test locally

```sh
cd web
python3 -m http.server 8080
# open http://localhost:8080/
```

Tests (Node 20, no dependencies; they cover the food engine, merge rules, the sync engine against a fake Drive, and a
smoke test of every view against a tiny fake DOM):

```sh
cd web
node --test test/          # or: npm test
```

`test/food.test.mjs` runs every case in the shared `../fixtures/food-vectors.json`. Set `FOOD_VECTORS=/path/to/food-vectors.json`
to point it at a different copy.

## Layout

```
index.html, config.js, manifest.webmanifest, sw.js
css/app.css
icons/                 PNG icons (python3 ../tools/make-icons.py regenerates them from docs/icon.png)
js/food.js             port of the Kotlin food engine (core/food/*.kt); same function names and order
js/merge.js            pure merge rules (port of sync/Merge.kt)
js/store.js            IndexedDB cache + in-memory state (port of data/LocalStore.kt)
js/drive.js, auth.js   Drive REST v3 client, Google Identity Services token client
js/sync.js             pull -> merge -> push (port of sync/SyncEngine.kt)
js/view.js             scaled recipe view model (port of ui/common/StepRender.kt)
js/views/*.js          list, detail, cook mode, editor, categories, grocery, settings
test/                  node tests
```

## Sync format

See `SPEC.md` ("Sync format"): `recipe-<id>.json`, `photo-<id>-<hash8>.jpg` (hash8 = first 8 hex characters of the
SHA-256 of the JPEG bytes), `categories.json`, `grocery.json`; newer `updatedAt` wins per object; tombstones are kept
90 days. Unknown JSON fields are preserved because edits spread the original object.

## Notes

- Silent token refresh (`prompt: ''`) can be blocked by the browser when it is not triggered by a click; the app then
  shows a "Sign in again" banner. Everything stays usable offline in the meantime.
- Recipe photos coming from the source page (`imageUrl`) are shown straight from the origin site when no photo was
  saved.
