package com.trydent.pantry.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.trydent.pantry.sync.keep.KeepAnswer
import com.trydent.pantry.sync.keep.KeepStatus
import com.trydent.pantry.sync.keep.KeepSync
import com.trydent.pantry.ui.common.IconTile
import com.trydent.pantry.ui.common.fileRepo
import com.trydent.pantry.ui.theme.Accent
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

private const val NOTE = "\u201C${KeepSync.TITLE}\u201D"

/** Settings: the Gemini tie-in, a two-way sync of the grocery list with a Google Keep note. Rooted phones only. */
@Composable
fun KeepSection() {
    val keep = fileRepo.keep
    val scope = rememberCoroutineScope()
    val on by keep.enabled.collectAsState(false)
    val status by keep.status.collectAsState()
    var help by remember { mutableStateOf(false) }

    ListItem(
        headlineContent = { Text("Sync groceries with Google Keep") },
        supportingContent = {
            Text(if (!on) "Rooted phones only. Ask Gemini to add something to your grocery list and it shows up here."
            else describe(status))
        },
        leadingContent = { IconTile(Icons.Default.Checklist, Accent.Orange) },
        trailingContent = { Switch(on, { scope.launch { keep.setEnabled(it) } }) },
        modifier = if (on) Modifier.clickable { scope.launch { keep.refresh() } } else Modifier,
    )
    ListItem(
        headlineContent = { Text("How to set up Gemini") },
        leadingContent = { IconTile(Icons.AutoMirrored.Filled.HelpOutline, Accent.Slate) },
        modifier = Modifier.clickable { help = true },
    )
    if (help) AlertDialog(
        onDismissRequest = { help = false },
        title = { Text("Gemini and your grocery list") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("This works only on a rooted phone with LSPosed. Gemini can't add to Pantry directly, but it can add to Google Keep, so Pantry keeps its grocery list and one Keep list the same.")
                Text("1. In Google Keep, have a list (with checkboxes) titled $NOTE. Pantry never creates it, and without it nothing syncs.")
                Text("2. Install Pantry Keep Bridge from Pantry's GitHub page. In LSPosed, switch it on for Google Keep, then force stop Keep.")
                Text("3. In the Gemini app, connect Google Workspace so it can use Keep.")
                Text("4. Switch on the sync here.")
                Text("5. Set Google Keep's battery use to Unrestricted (Android's settings, Apps, Google Keep). Otherwise Android may hold back new items until you open Pantry or Keep.")
                Text("Then say \u201CAdd milk to my grocery list\u201D. If Gemini picks another list or app, say \u201Cin Google Keep\u201D.")
                Text("Items you add, check off or remove in Pantry change in Keep too. Pantry never deletes anything in Keep: what you remove here is checked off there. Lines already checked in Keep are not brought over.")
            }
        },
        confirmButton = { TextButton(onClick = { help = false }) { Text("OK") } },
    )
}

private fun describe(status: KeepStatus): String = when (status) {
    KeepStatus.Off, KeepStatus.Working -> "Syncing..."
    is KeepStatus.Synced -> if (status.behind) "Google Keep couldn't fetch the latest changes from Google. Tap to try again, or open Keep once." else "Synced with $NOTE at " + DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(status.at))
    is KeepStatus.Problem -> when (status.answer) {
        KeepAnswer.NoBridge -> "Google Keep didn't answer. Check that Pantry Keep Bridge is on for Google Keep in LSPosed, force stop Keep, then tap here."
        KeepAnswer.NoNote -> "No list titled $NOTE in Google Keep. Create it there (not archived), then tap here."
        KeepAnswer.NotAList -> "Your Keep note $NOTE has no checkboxes. Turn them on in Keep, then tap here."
        KeepAnswer.Unsupported -> "This version of Google Keep needs a newer Pantry Keep Bridge. Items still come in from Keep if possible."
        else -> "The last sync didn't finish. Tap to try again."
    }
}
