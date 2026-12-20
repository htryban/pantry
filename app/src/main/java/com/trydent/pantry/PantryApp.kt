package com.trydent.pantry

import android.app.Application
import com.trydent.pantry.data.PantryRepository
import com.trydent.pantry.data.createRepository

class PantryApp : Application() {
    override fun onCreate() {
        super.onCreate()
        instance = this
        repo = createRepository(this)
        com.trydent.pantry.core.importer.RecipeScraper.init(this)
    }

    companion object {
        lateinit var instance: PantryApp
            private set
        lateinit var repo: PantryRepository
            private set
    }
}
