package com.trydent.pantry.ui.settings

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.trydent.pantry.BuildConfig
import com.trydent.pantry.PantryApp
import com.trydent.pantry.core.food.UnitSystem
import com.trydent.pantry.data.SyncState
import com.trydent.pantry.ui.common.Prefs
import com.trydent.pantry.ui.common.IconTile
import com.trydent.pantry.ui.common.LocalDockOnTop
import com.trydent.pantry.ui.common.Scaffold
import com.trydent.pantry.sync.SignInStatus
import com.trydent.pantry.ui.common.fileRepo
import com.trydent.pantry.ui.imports.rememberPaprikaImport
import com.trydent.pantry.ui.theme.Accent
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

private fun Context.activity(): Activity? = when (this) { is Activity -> this; is ContextWrapper -> baseContext.activity(); else -> null }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onCategories: () -> Unit, onAiSettings: () -> Unit = {}, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val repo = PantryApp.repo
    val prefs = remember { Prefs(ctx.applicationContext) }
    val unit by prefs.unitSystem.collectAsState(UnitSystem.ORIGINAL)
    val fr = fileRepo
    val email by fr.account.collectAsState()
    val autoBackup by fr.autoBackup().collectAsState(true)
    val signInStatus by fr.signInHelper.status.collectAsState()
    var confirmSignOut by remember { mutableStateOf(false) }
    val sync by repo.syncState.collectAsState()
    val paprika = rememberPaprikaImport()
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri: Uri? ->
        if (uri != null) scope.launch {
            busy = true
            message = ctx.contentResolver.openOutputStream(uri)?.use { out -> runCatching { fr.exportBackup(out) }.fold({ "Backup saved" }, { "Backup failed: ${it.message}" }) } ?: "Could not open the file"
            busy = false
        }
    }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) scope.launch {
            busy = true
            message = ctx.contentResolver.openInputStream(uri)?.use { inp -> runCatching { fr.restoreBackup(inp) }.fold({ "Restored $it recipe${if (it == 1) "" else "s"}" }, { "Restore failed: ${it.message}" }) } ?: "Could not open the file"
            busy = false
        }
    }

    Scaffold(modifier) { pad ->
    val dir = androidx.compose.ui.platform.LocalLayoutDirection.current
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
    Column(Modifier.widthIn(max = 640.dp).fillMaxSize().verticalScroll(rememberScrollState())
        .padding(top = pad.calculateTopPadding(), start = pad.calculateStartPadding(dir), end = pad.calculateEndPadding(dir))
        .padding(bottom = pad.calculateBottomPadding() + 24.dp)) {
        Text("Settings", style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.padding(start = 20.dp, top = if (LocalDockOnTop.current) 4.dp else 12.dp, bottom = 8.dp))
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())

        Section("Account & sync")
        if (email == null) {
            ListItem(
                headlineContent = { Text("Sign in with Google") },
                supportingContent = { Text("Sync recipes across your devices using your own Drive. No extra cost.") },
                leadingContent = { IconTile(Icons.Default.AccountCircle, Accent.Blue) },
                modifier = Modifier.clickable { fr.signInHelper.signIn() },
            )
        } else {
            ListItem(
                headlineContent = { Text(email!!) },
                supportingContent = { Text(when (val s = sync) {
                    is SyncState.Synced -> "Last synced " + DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(s.at))
                    SyncState.Syncing -> "Syncing..."
                    is SyncState.Error -> "Sync error: ${s.message}. Tap Sync now to retry."
                    else -> "Not synced yet"
                }) },
                leadingContent = { IconTile(Icons.Default.AccountCircle, Accent.Blue) },
            )
            ListItem(headlineContent = { Text("Sync now") }, leadingContent = { IconTile(Icons.Default.Sync, Accent.Green) },
                modifier = Modifier.clickable { repo.requestSync() },
                supportingContent = { if (sync is SyncState.Error) Text("Retry") })
            ListItem(headlineContent = { Text("Sign out") }, leadingContent = { IconTile(Icons.AutoMirrored.Filled.Logout, Accent.Red) },
                modifier = Modifier.clickable { confirmSignOut = true })
        }

        Section("Appearance")
        val mode by prefs.themeMode.collectAsState("system")
        val wall by prefs.wallpaperColors.collectAsState(false)
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            Text("Theme", style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(8.dp))
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                val opts = listOf("system" to "System", "light" to "Light", "dark" to "Dark")
                opts.forEachIndexed { i, (m, l) ->
                    SegmentedButton(mode == m, { scope.launch { prefs.setThemeMode(m) } }, SegmentedButtonDefaults.itemShape(i, opts.size)) { Text(l) }
                }
            }
        }
        if (android.os.Build.VERSION.SDK_INT >= 31) ListItem(
            headlineContent = { Text("Use wallpaper colors") },
            supportingContent = { Text("Otherwise Pantry uses the green and copper of its icon") },
            leadingContent = { IconTile(Icons.Default.Palette, Accent.Purple) },
            trailingContent = { Switch(wall, { scope.launch { prefs.setWallpaperColors(it) } }) },
        )

        Section("Recipes")
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            Text("Default units", style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(8.dp))
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                val opts = listOf(UnitSystem.ORIGINAL to "Original", UnitSystem.US to "US", UnitSystem.METRIC to "Metric")
                opts.forEachIndexed { i, (s, l) ->
                    SegmentedButton(unit == s, { scope.launch { prefs.setUnitSystem(s) } }, SegmentedButtonDefaults.itemShape(i, opts.size)) { Text(l) }
                }
            }
        }
        ListItem(headlineContent = { Text("Manage categories") }, leadingContent = { IconTile(Icons.AutoMirrored.Filled.Label, Accent.Teal) },
            modifier = Modifier.clickable(onClick = onCategories))
        ListItem(headlineContent = { Text("Import from Paprika") }, supportingContent = { Text("Choose a .paprikarecipes export file") },
            leadingContent = { IconTile(Icons.Default.Restaurant, Accent.Orange) }, modifier = Modifier.clickable { paprika.start() })

        Section("Pantry")
        ListItem(headlineContent = { Text("AI assistant (optional)") },
            supportingContent = { Text("Recipe ideas and smarter receipt scanning with your own API key") },
            leadingContent = { IconTile(Icons.Default.AutoAwesome, Accent.Purple) }, modifier = Modifier.clickable(onClick = onAiSettings))

        Section("Gemini (rooted phones only)")
        KeepSection()

        Section("Backup")
        ListItem(headlineContent = { Text("Export now") }, supportingContent = { Text("Save all recipes to a zip file") },
            leadingContent = { IconTile(Icons.Default.Upload, Accent.Blue) },
            modifier = Modifier.clickable { export.launch("pantry-${java.time.LocalDate.now()}.zip") })
        ListItem(headlineContent = { Text("Restore from backup") }, leadingContent = { IconTile(Icons.Default.Download, Accent.Teal) },
            modifier = Modifier.clickable { restore.launch(arrayOf("application/zip", "application/octet-stream")) })
        ListItem(
            headlineContent = { Text("Automatic daily backup") },
            supportingContent = { Text("Daily to Documents/Pantry Backups (last 14 kept)") },
            leadingContent = { IconTile(Icons.Default.Backup, Accent.Green) },
            trailingContent = { Switch(autoBackup, { scope.launch { fr.setAutoBackup(it) } }) },
        )

        Section("About")
        ListItem(headlineContent = { Text("Pantry") }, supportingContent = { Text("Version ${BuildConfig.VERSION_NAME} - GNU GPLv3") },
            leadingContent = { IconTile(Icons.Default.Info, Accent.Green) })
        ListItem(headlineContent = { Text("Source code") }, supportingContent = { Text("github.com/htryban/pantry") },
            leadingContent = { IconTile(Icons.Default.Code, Accent.Slate) },
            modifier = Modifier.clickable {
                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/htryban/pantry")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            })
    }
    }
    }
    if (confirmSignOut) AlertDialog(
        onDismissRequest = { confirmSignOut = false }, title = { Text("Sign out?") },
        text = { Text("Your recipes stay on this phone, but they will stop syncing.") },
        confirmButton = { TextButton(onClick = { confirmSignOut = false; scope.launch { fr.signOut() } }) { Text("Sign out") } },
        dismissButton = { TextButton(onClick = { confirmSignOut = false }) { Text("Cancel") } })
    when (val st = signInStatus) {
        is SignInStatus.ChooseProvider -> AlertDialog(
            onDismissRequest = { fr.signInHelper.clearStatus() }, title = { Text("Sign in with Google via") },
            text = {
                Column {
                    ListItem(headlineContent = { Text("Google Play services") }, modifier = Modifier.clickable { fr.signInHelper.signInWithPlayServices() })
                    st.providers.forEach { p ->
                        ListItem(headlineContent = { Text(p.label) }, modifier = Modifier.clickable { fr.signInHelper.signInWithMicrog(p) })
                    }
                }
            },
            confirmButton = {}, dismissButton = { TextButton(onClick = { fr.signInHelper.clearStatus() }) { Text("Cancel") } })
        is SignInStatus.Error -> AlertDialog(
            onDismissRequest = { fr.signInHelper.clearStatus() }, title = { Text("Sign-in failed") }, text = { Text(st.message) },
            confirmButton = { TextButton(onClick = { fr.signInHelper.clearStatus() }) { Text("OK") } })
        SignInStatus.Working -> LinearProgressIndicator(Modifier.fillMaxWidth())
        else -> {}
    }
    message?.let {
        AlertDialog(onDismissRequest = { message = null }, text = { Text(it) }, confirmButton = { TextButton(onClick = { message = null }) { Text("OK") } })
    }
}

@Composable
private fun Section(title: String) {
    Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 20.dp, top = 20.dp, bottom = 4.dp))
}
