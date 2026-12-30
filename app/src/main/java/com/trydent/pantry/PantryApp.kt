package com.trydent.pantry

import android.app.Application
import com.trydent.pantry.core.importer.RecipeScraper
import com.trydent.pantry.data.FileRepository
import com.trydent.pantry.data.PantryRepository
import com.trydent.pantry.data.createRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class PantryApp : Application() {
    override fun onCreate() {
        super.onCreate()
        instance = this
        com.trydent.pantry.update.Updater.init(this)
        RecipeScraper.init(this)
        repo = createRepository(this)
        // URLs queued by the web app (which can't fetch other sites) are imported here on sync.
        (repo as? FileRepository)?.pendingImportHandler = { queued ->
            val imported = withContext(Dispatchers.IO) { RecipeScraper.fetch(queued.sourceUrl) }
            val r = imported.recipe.copy(
                id = queued.id,
                createdAt = queued.createdAt.takeIf { it > 0 } ?: imported.recipe.createdAt,
                categoryIds = queued.categoryIds,
                pendingImport = false,
            )
            (repo as FileRepository).importRecipes(listOf(Triple(r, imported.photoJpeg, imported.categoryNames)))
        }
    }

    companion object {
        lateinit var instance: PantryApp
            private set
        lateinit var repo: PantryRepository
            private set
    }
}
