package com.trydent.pantry.data

import kotlinx.serialization.json.Json

/** JSON settings shared by the file store, the sync engine and backups (SPEC "Sync format"). */
val PantryJson: Json = Json {
    encodeDefaults = true
    ignoreUnknownKeys = true
    explicitNulls = true
}
