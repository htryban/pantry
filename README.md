<img src="web/icons/icon-512.png" width="128" alt="Pantry icon">

# Pantry

A recipe manager for Android, with a companion web app. Save recipes from any website, scale them,
and cook step by step. Recipes sync through your own Google Drive for free: there is no Pantry
server and no account to create.

## Features

- **Import from any website:** paste a link or share a page from your browser, or share a recipe as plain text. Pantry reads the
  recipe (schema.org data, the common recipe plugins, or the page's own lists) and skips the
  story above it. Sites that block apps are loaded in a built-in browser instead.
- **Import from Paprika:** open a `.paprikarecipes` export, or pick it in Settings. Photos,
  categories and ratings come along.
- **Scaling and units:** change servings or pick ½×, 2×, 3×. Amounts are tidied (6 tsp → 2 tbsp,
  ⅓ cup) and can be shown as written, in US units or in metric.
- **Amounts in the steps:** "Add the flour" shows "(⅓ cup)" when that step uses all of it.
  Quantities written inside steps scale too. Long-press a step to choose its ingredients yourself.
- **Ingredient checklist** and **grocery list:** check off what you have and send the rest to a
  grocery list, merged across recipes and grouped by aisle.
- **Pantry:** keep track of what you have (in stock, low, out, with an optional amount). Recipes show
  which ingredients you already have, "Add missing to grocery list" adds only the rest, and
  "What can I make?" lists the recipes you can cook now or are one or two items away from.
  Checked-off groceries move to the pantry in one tap.
- **Forgiving matching:** "Avocados" in your pantry covers "1 ripe avocado, thinly sliced". Cut and prep words,
  plurals, accents, common synonyms (scallion and green onion, stock and broth), "butter or margarine" and small
  typos ("avacado") are handled, while garlic powder still isn't garlic and beets aren't beef.
- **Gemini grocery list (rooted phones only):** say "add milk to my grocery list" to Gemini and it lands in Pantry.
  See [below](#gemini-and-google-keep-rooted-phones-only).
- **Receipt scanning:** photograph a grocery receipt; the text is read on the phone and you tick
  what to add to the pantry. Item barcodes are looked up in Open Food Facts to get proper product
  names. Only the barcode numbers are sent, items the receipt marks as non-food are skipped, and
  you can switch it off on the scan screen.
- **Barcode scanning:** Pantry tab, camera button, "Scan barcodes". Point the camera at one package after
  another; the phone buzzes for each barcode, with nothing to tap in between. Tap Done at the end to check the
  list, fix anything, and add the lot in one tap. Names come from Open Food Facts (only the barcode number is
  sent), or from names you typed before.
  Scanning the same item again counts one more, and amounts are added to what you already have. Store-printed
  labels (meat, deli, produce) are never looked up. Needs the camera permission, which taking photos for
  recipes, receipts and food also asks for.
- **Add from a photo:** Pantry tab, camera button, "Photo of food". Take or choose up to five photos of a pile
  of groceries or of an open fridge, freezer or shelf, and the AI assistant lists the food it can see. You tick
  what to add and fix names before anything reaches the pantry. Needs the optional AI assistant: the photos
  (with location data removed) go to the provider you chose, only when you tap "Find food".
- **Optional AI assistant:** bring your own key for Claude, OpenAI or Gemini, or point it at your own
  OpenAI-compatible server (Ollama, LM Studio, llama.cpp...). Ask for ideas like "Italian, quick,
  for 4" and get dishes you can make now, ones that need a short shopping trip, and ones with
  swaps; it can also tidy up scanned receipts. Off by default; keys stay on the device.
- **Cook mode:** one step per page, swipe through, screen stays on. Times in steps start timers
  that keep running in the background and ring when done.
- **Categories:** meal types (Breakfast, Dinner, Dessert…) and cuisines, as many per recipe as you like.
- **Photos:** keep the website's picture, take one or choose one.
- **Sync:** sign in with Google. Recipes and photos are kept in Pantry's own hidden folder in your
  Google Drive (the `drive.appdata` scope: Pantry can't see your other files). Sync runs at start,
  a few seconds after each change and every few hours.
- **Backups:** a daily zip in `Documents/Pantry Backups` (last 14 kept), plus export and restore.
- **In-app updates:** Pantry looks at this repo's GitHub Releases when you open it (at most every 6 hours; you can
  turn it off, and pre-releases are opt-in). A newer version shows as a pill on the Recipes screen: tap it for the
  release notes, then "Update" downloads the APK, checks it against what GitHub published and the installed app's
  signing key, and hands it to Android's installer. Android asks once to allow Pantry to install apps.
- **Web app:** <https://htryban.github.io/pantry/> reads and edits the same recipes in any browser.
  Links added there are imported by the phone on its next sync (browsers can't read other sites).

### Getting an API key

In the app: Settings, AI assistant, pick a provider, paste the key, tap "Test connection". Keys are stored encrypted on the device.

- **Gemini (free tier):** open [Google AI Studio](https://aistudio.google.com/apikey), sign in, tap "Create API key" (accept the terms; let it create a project if asked), copy the key. The free tier works without billing, with rate limits; on it Google may use prompts to improve its products. Turn on billing in AI Studio to stop that. If you use Gemini 3.5 or 3.1 Flash-Lite and it is overloaded or slow, Pantry asks the other one of the two.
- **Claude:** [platform.claude.com/settings/keys](https://platform.claude.com/settings/keys). Needs a Claude Console account with API credits, separate from a claude.ai subscription (Max/Team plans may include monthly API credits claimable on claude.ai).
- **OpenAI:** [platform.openai.com/api-keys](https://platform.openai.com/api-keys). Needs prepaid API credits, separate from ChatGPT Plus.
- **Custom server:** any OpenAI-compatible endpoint (Ollama, llama.cpp server, LM Studio, vLLM, a Hermes model on your own server). Enter a base URL such as `http://myserver:11434/v1` (Ollama) and a model name; the key is optional.

## Install

Download the APK from [Releases](https://github.com/htryban/pantry/releases) and open it.
Android 8.0 or later.

## Gemini and Google Keep (rooted phones only)

Gemini can't add to Pantry directly, but it can add to a Google Keep list. On a rooted phone with LSPosed, Pantry
can keep its grocery list and one Keep list the same, both ways. It is off by default, and without root
nothing about Pantry changes.

1. In Google Keep, have a list (with checkboxes) titled **Grocery List**, in any mix of upper and lower case. Pantry
   never creates it: without that list, nothing syncs.
2. Install **Pantry Keep Bridge**, a small LSPosed module, from [Releases](https://github.com/htryban/pantry/releases)
   (source in [keep-bridge/](keep-bridge/)). In LSPosed, switch it on for Google Keep, then force stop Keep.
3. In the Gemini app, connect Google Workspace so Gemini can use Keep.
4. In Pantry: Settings, "Sync groceries with Google Keep".
5. Recommended: in Android's settings, set Google Keep's battery use to Unrestricted. Android gives apps you rarely
   open very little background time, so without this, new items may wait until you open Pantry or Keep.

Then tell Gemini "add milk to my grocery list". If it picks another list or app, add "in Google Keep".

| You do this | This happens |
| --- | --- |
| Add an item in Keep, by hand or through Gemini | It is added to Pantry |
| Add an item in Pantry | It is added to the Keep list, or unchecked there if you bought it before |
| Check or uncheck an item on either side | The other side follows |
| Remove an item in Pantry, or clear the checked ones | It is checked off in Keep. Pantry never deletes anything in Keep |
| Delete a line in Keep | It is removed from Pantry's grocery list |
| Change an amount in Pantry | Keep gets a new line, and the old one is checked off |

Lines that are already checked in Keep are not brought over. If an item changed on both sides, Keep wins.
Pantry syncs when it opens, right after a change in Pantry, within seconds of Keep receiving a change, and
otherwise about once an hour. To fetch right away, pull down on the grocery list or tap its refresh button: Keep then
gets the latest from Google first. The same refresh also syncs with your other Pantry devices. How it works is in [keep-bridge/README.md](keep-bridge/README.md).

## Building

Standard Gradle Android project (AGP 9.5, Kotlin 2.5, Compose). `./gradlew assembleDebug`.
For Google sign-in, register an Android OAuth client for your package name and signing key in a
Google Cloud project with the Drive API enabled and the `drive.appdata` scope on its consent
screen. The web app needs a Web client in the **same** project: see [web/README.md](web/README.md).

## Data sources

Product data from [Open Food Facts](https://world.openfoodfacts.org), available under the Open
Database License (ODbL). Receipt scanning and barcode scanning look products up there by barcode number;
names you type for barcodes it doesn't know are remembered on the device only.

## License

Copyright (C) 2026 Henry Tryban

Pantry is free software: you can redistribute it and/or modify it under the terms of the
[GNU General Public License, version 3](LICENSE). Anyone who shares this app or a version of it
must share its full source under the same license.

**Additional permission under GNU GPL version 3 section 7:** if you modify this program, or any
covered work, by linking or combining it with Google Play services (or a modified version of that
library), containing parts covered by the terms of the Android Software Development Kit License,
the licensors of this program grant you additional permission to convey the resulting work.

### Name and icon

The license covers the code, not the Pantry name or its icon. Use them only to refer to this app
or in unmodified builds of it. If you publish a modified version, give it a different name, icon
and application ID so it isn't mistaken for this app.
