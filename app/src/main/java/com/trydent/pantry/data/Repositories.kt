package com.trydent.pantry.data

import android.content.Context

/** The app-wide repository factory. Data agent: return the real file-backed, Drive-synced store. */
fun createRepository(context: Context): PantryRepository = InMemoryRepository()
