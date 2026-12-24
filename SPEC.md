# Pantry — spec (com.trydent.pantry)

A recipe manager to replace Paprika 4 on the user's phone, with **free sync through the user's own Google
Drive** (hidden `appDataFolder`, scope `https://www.googleapis.com/auth/drive.appdata`) and a companion
**web app** (static, GitHub Pages) that reads/writes the same Drive data. No server of our own, ever.

Phone: Motorola razr fold 2026 (outer 1080x2520 / 411dp wide, inner 2232x2484 / 850dp wide, density 420),
Android 16. Material 3 (expressive) Compose. Must look good folded and unfolded.

## Features (v1)

1. **Recipe list** — grid/list of saved recipes with photo, name, rating; search (name, ingredients, source);
   filter chips by category; sort (recent, name, rating). Favorites.
2. **Categories** — two kinds shown separately: *Cuisine* (Italian, Mexican…) and *Meal* (Breakfast, Lunch,
   Dinner, Dessert, Snack…), plus *Other*. User can add/rename/delete/reorder. A recipe can be in many.
   Seed defaults on first run: Meal = Breakfast, Lunch, Dinner, Dessert, Snack, Side; Cuisine = none.
3. **Import from URL** — paste URL or share from Chrome (share sheet, `ACTION_SEND text/plain`). Scrape:
   schema.org `Recipe` JSON-LD (incl. `@graph`, arrays, HowToSection/HowToStep), microdata, then plugin
   fallbacks (WP Recipe Maker `.wprm-*`, Tasty Recipes `.tasty-recipes-*`, Mediavine Create `.mv-create-*`),
   then a generic heuristic (lists under "Ingredients"/"Directions"/"Instructions" headings). Pulls name,
   description, ingredients, steps, yield, times, image, author/site name, nutrition. Show a review screen
   before saving. Picture: the page's image unless the user picks/takes one.
4. **Photo** — take a photo (camera intent) or pick from gallery (Photo Picker), or keep the page image.
5. **Recipe detail** — condensed view: photo header, meta (servings, times, source link), ingredients and
   directions. On wide screens ingredients and directions side by side.
6. **Scaling** — servings stepper based on the recipe's parsed servings (and ½× / 2× / 3× chips). Scales
   ingredient amounts (and quantities written inside steps), tidying units (3 tsp → 1 tbsp, fractions like ⅓).
   **Unit system** toggle: Original / US / Metric, converting properly.
7. **Ingredient checklist** — tap ingredients to check off what you have/added (per recipe, persisted locally,
   with "clear checks"). Unchecked → "Add to grocery list".
8. **Amounts in steps** — next to an ingredient mentioned in a step, show the (scaled) amount, e.g.
   "Add the flour" → "Add the flour (⅓ cup)" when the step clearly uses all of it. Rendered as a subtle
   chip/inline tinted text. User can long-press a step to edit which ingredients it links (`Recipe.stepLinks`).
9. **Cook mode** — full-screen, one step per page, swipe between steps (HorizontalPager), big text, step N of M,
   the ingredients used in that step listed with amounts on the page, keep screen on. Times in steps
   (DurationFinder) become tap-to-start **timers**; timers keep running in the background with a notification
   and alarm sound when done (foreground service, `SCHEDULE_EXACT_ALARM` not needed if FGS counts down).
10. **Grocery list** — items merged across recipes (core.food Grocery.merge), grouped by aisle, check off,
    clear checked, add manual items. Synced.
11. **Import from Paprika** — Paprika export file `.paprikarecipes` (zip; each entry a gzipped JSON
    `.paprikarecipe` with name, ingredients, directions, notes, servings, prep_time, cook_time, total_time,
    source, source_url, image_url, photo_data (base64 JPEG), categories [names], rating, nutritional_info,
    description, difficulty). Opened via SAF picker in Settings or "Open with" on the file.
12. **Sync** — Google sign-in (Play services Authorization API, plus microG route like Trydent Files; see
    ~/phone/trydent-files/app/src/main/java/com/trydent/files/core/cloud/drive/DriveAuth.kt + MicrogAuth.kt).
    Auto sync on launch, after edits (debounced 5 s) and periodically (WorkManager, 6 h, network).
    Works offline; sync later.
13. **Backup** — Settings: export all (zip of the sync-format files) to a chosen folder / share; automatic daily
    backup to `/sdcard/Documents/Pantry Backups/pantry-YYYY-MM-DD.zip` (keep last 14) which the user's
    Trydent Files backup plan copies to the NAS. Restore from a backup zip.

## Sync format (contract shared with web/)

Files in Drive `appDataFolder` (flat, no folders):

| Drive file name | Content |
|---|---|
| `recipe-<id>.json` | one `Recipe` (model/Model.kt) as JSON |
| `photo-<id>-<hash8>.jpg` | JPEG for `Recipe.photo` (name changes when the picture changes; old one deleted) |
| `categories.json` | `CategoryList` |
| `grocery.json` | `GroceryList` |
| `pantry.json` | `PantryList` (merged item-by-item like grocery) |

- JSON: kotlinx.serialization defaults (`encodeDefaults = true`, `ignoreUnknownKeys = true`), UTF-8.
  Unknown fields must survive a round trip where practical (web keeps them by spreading objects).
- Merge rule: per object, **newer `updatedAt` wins**; tombstones (`deleted: true`) are kept 90 days then purged.
  `categories.json` / `grocery.json` merge item-by-item by id with the same rule, then write back.
- Each client records Drive `modifiedTime`/`version` per file to pull only changes (`files.list` with
  `spaces=appDataFolder`, `fields=files(id,name,modifiedTime,version,appProperties)`), or the Changes API.
- Drive appDataFolder is per OAuth **project**: the Android client and the web client must be in the same
  Google Cloud project (the user's existing one from Trydent Files).
- Local Android storage mirrors this: `filesDir/store/recipe-<id>.json`, `filesDir/store/photos/…`,
  `categories.json`, `grocery.json`, plus `sync-state.json` (Drive ids/versions, dirty set).

## Architecture / ownership

```
model/            Model.kt — shared data model (lead owns; additive changes only, tell the lead)
data/             PantryRepository (interface, lead) + file store + Repositories.kt factory   [data agent]
sync/             Drive auth (Play + microG), Drive REST client, sync engine, WorkManager, backup zip [data agent]
core/food/        pure Kotlin food engine: parse, units, scale, format, step mentions, timers, grocery [core agent]
core/importer/    URL scraper, Paprika import, URL finder                                       [importer agent]
ui/ + MainActivity, manifest entries for UI   all Compose screens, cook mode, timer service        [ui agent]
web/              static web app (later)                                                        [web agent]
fixtures/         shared test vectors (food-vectors.json) used by Kotlin tests and web tests     [core agent]
```

Agents must **only edit files in their own area**. If you need something from another area, code against the
declared API (FoodApi.kt, ImporterApi.kt, PantryRepository.kt) and note the need in your final report.
AndroidManifest.xml and app/build.gradle.kts / gradle/libs.versions.toml: add what you need, keep the edit
minimal and list it in your report (the lead merges these by hand).

## Build & test rules (building on the phone itself!)

- Each agent works in its own copy: `/root/phone/pantry-work/<area>/` (already created). Never touch
  `/root/phone/pantry` (the lead merges into it).
- Builds MUST hold the shared lock and must not leave daemons running (low memory; lmkd kills apps):
  `cd <your copy> && flock /tmp/pantry-build.lock /opt/gradle-9.9.3/bin/gradle --no-daemon -q <task>`
  Tasks: `testDebugUnitTest` (JVM tests), `assembleDebug`. Don't run more than one build at a time.
  After building, make sure no Gradle/Kotlin JVM of yours is left: `pkill -f 'GradleDaemon|KotlinCompileDaemon'`
  is NOT allowed (other agents) — use --no-daemon and it exits by itself.
- Kotlin 2.5, AGP 9.5.3, Compose BOM 2026.12.00, compileSdk 37.2, minSdk 26, targetSdk 36. Libraries already
  in the catalog: OkHttp 4.12, Jsoup, kotlinx.serialization, coroutines, Coil 3, WorkManager, Play services auth,
  Navigation 3, DataStore, telephoto. Prefer these; ask before adding new libraries (trusted, high-rep only).
- Do not install on the phone or run `android ...` commands unless your task says so; the lead installs and
  tests on device. (If allowed: `pm install --user 0` only.)
- No git commits; the lead commits.

## Pantry feature (v2, 2026-12-20)

User decisions: per item "have/low/out" by default with an optional quantity; AI is optional bring-your-own-key
(Claude, OpenAI, Gemini, or a custom OpenAI-compatible server such as a local Hermes/Ollama box on the LAN or
Tailscale); keys stay on the device (Android Keystore-encrypted), never synced; Android first, web later (the
web keeps `pantry.json` intact on round trips). With no key everything except AI suggestions and AI receipt
cleanup still works.

- Pantry tab (4th dock tab): items grouped by location, status toggle, optional quantity, search, quick add
  with autocomplete from ingredient names in the user's recipes, staples (salt, pepper, water, oil, ...).
- Recipe detail: each ingredient marked have/low/missing against the pantry (core.food.PantryMatch);
  "Add missing to grocery list" adds only the missing ones (scaled amounts).
- Recipe list: "Can make" filter / missing-count badge.
- Grocery: "Move checked to pantry" after shopping.
- Receipt scan: on-device OCR (ML Kit text recognition, offline) -> rule-based line parser -> review screen
  (user ticks what to add). With an AI key, the receipt photo/OCR text is cleaned up by the model instead.
- Ask (AI): natural-language request + servings -> suggestions in three groups: make now (all in pantry),
  short shopping trip (1-3 missing), with swaps (substitutions from the pantry). Saved recipes are ranked
  locally first and sent along; the model may also invent "toss-together" recipes, which can be saved.

Code areas: core/food/PantryMatch.kt (pure), data + sync for pantry.json, ui/pantry/, core/ai/ (provider
clients, prompts, key store), core/receipt/ (OCR text -> items parser).

## Gemini tie-in through Google Keep (2026-12-23, rooted phones only)

User decisions: no Google developer preview (Connected Apps / AppFunctions) for now. Instead a two-way sync of the
grocery list with the Keep list titled "Grocery List", only if the user already has one; opt-in, documented as the
Gemini tie-in for rooted users.

- `keep-bridge/`: LSPosed module inside Keep (separate app, so root-hiding tools don't hide Pantry itself from Google
  Play services). Reads the note from Keep's database, edits it through Keep's own code. See its README.
- `sync/keep/KeepPlan.kt` (pure, tested): compares both lists with the links of the last sync. `KeepClient` = the
  broadcast protocol, `KeepSync` = when to sync, the switch, `files/keep-links.json` (device-only).
- Never deletes in Keep; ticks a line only for a recorded deletion (tombstone), so lost app data can't empty the list.
- Imported items get the id `keep-<line id>`, so two devices importing the same line make one item.
- Fetching (`KeepClient.fetch`): Keep usually sits in Android's RARE standby bucket, where its own sync jobs run out of
  quota and wait for hours. Only a `requestSync` from the app on screen is exempt, so it must come from Pantry, not from
  the bridge, and never on plain reads.
