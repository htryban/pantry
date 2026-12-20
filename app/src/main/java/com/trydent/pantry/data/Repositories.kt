package com.trydent.pantry.data

import android.content.Context

/** The app-wide repository: the file-backed, Drive-synced store (a process-wide singleton). */
fun createRepository(context: Context): PantryRepository = FileRepository.get(context)
