package com.trydent.pantry

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.trydent.pantry.ui.nav.PantryRoot
import com.trydent.pantry.ui.theme.PantryTheme

/** UI agent owns this file and ui/. */
class MainActivity : ComponentActivity() {
    private var sharedText by mutableStateOf<String?>(null)
    private var openedFile by mutableStateOf<android.net.Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        (PantryApp.repo as com.trydent.pantry.data.FileRepository).signInHelper.attach(this)
        if (savedInstanceState == null) readShare(intent)
        setContent {
            val prefs = remember { com.trydent.pantry.ui.common.Prefs(applicationContext) }
            val mode by prefs.themeMode.collectAsState("system")
            val wall by prefs.wallpaperColors.collectAsState(false)
            val dark = when (mode) { "dark" -> true; "light" -> false; else -> isSystemInDarkTheme() }
            PantryTheme(dark = dark, wallpaperColors = wall) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    PantryRoot(sharedText, { sharedText = null }, openedFile, { openedFile = null })
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // Fetch what was added through Keep or Gemini while Pantry was closed.
        (PantryApp.repo as com.trydent.pantry.data.FileRepository).keep.opened()
    }

    override fun onResume() {
        super.onResume()
        com.trydent.pantry.update.Updater.onResume()
        com.trydent.pantry.update.Updater.checkIfDue()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readShare(intent)
    }

    private fun readShare(i: Intent?) {
        if (i?.action == Intent.ACTION_VIEW) i.data?.let { openedFile = it }
        if (i?.action == Intent.ACTION_SEND && i.type?.startsWith("text/") == true) {
            i.getStringExtra(Intent.EXTRA_TEXT)?.takeIf { it.isNotBlank() }?.let { sharedText = it }
        }
    }
}
