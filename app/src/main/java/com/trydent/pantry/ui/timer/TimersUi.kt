package com.trydent.pantry.ui.timer

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AlarmOn
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.trydent.pantry.ui.common.formatDuration
import kotlinx.coroutines.delay

/** Starts a timer (label, seconds); provided by [ProvideTimers] so any screen can call it. */
val LocalStartTimer = staticCompositionLocalOf<(String, Int) -> Unit> { { _, _ -> } }

@Composable
fun ProvideTimers(content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    var pending by remember { mutableStateOf<Pair<String, Int>?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        pending?.let { (l, s) -> TimerController.start(ctx, l, s) }
        pending = null
    }
    val start: (String, Int) -> Unit = remember {
        { label, secs ->
            val needs = Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            if (needs) {
                pending = label to secs
                permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else TimerController.start(ctx, label, secs)
        }
    }
    CompositionLocalProvider(LocalStartTimer provides start, content = content)
}

/** Floating pill shown over every screen while timers exist; tap for the list. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimersPill(modifier: Modifier = Modifier) {
    val timers by TimerController.timers.collectAsState()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var open by remember { mutableStateOf(false) }
    LaunchedEffect(timers.isNotEmpty()) {
        while (timers.isNotEmpty()) { now = System.currentTimeMillis(); delay(500) }
    }
    val ringing = timers.any { it.ringing }
    val next = timers.filter { !it.ringing }.minByOrNull { it.endAt }
    Box(modifier.statusBarsPadding().padding(top = 4.dp), contentAlignment = Alignment.TopCenter) {
        AnimatedVisibility(
            visible = timers.isNotEmpty(),
            enter = fadeIn() + slideInVertically { -it },
            exit = fadeOut() + slideOutVertically { -it },
        ) {
            Surface(
                onClick = { open = true },
                shape = CircleShape,
                color = if (ringing) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primaryContainer,
                contentColor = if (ringing) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimaryContainer,
                shadowElevation = 6.dp,
                modifier = Modifier.semantics { contentDescription = "Timers" },
            ) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (ringing) Icons.Default.AlarmOn else Icons.Default.Timer, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    val text = when {
                        ringing -> "Timer done"
                        next != null -> formatDuration(next.remainingMs(now) / 1000) +
                            if (timers.size > 1) "  +${timers.size - 1}" else ""
                        else -> ""
                    }
                    Text(text, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
    if (open && timers.isNotEmpty()) {
        ModalBottomSheet(onDismissRequest = { open = false }) {
            LazyColumn(Modifier.padding(bottom = 24.dp)) {
                item { Text("Timers", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) }
                items(timers, key = { it.id }) { t ->
                    val rem = t.remainingMs(now)
                    ListItem(
                        headlineContent = { Text(t.label) },
                        supportingContent = { LinearProgressIndicator(progress = { if (t.totalMs > 0) 1f - rem / t.totalMs.toFloat() else 1f }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) },
                        leadingContent = { Icon(if (t.ringing) Icons.Default.AlarmOn else Icons.Default.Timer, null) },
                        trailingContent = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(if (t.ringing) "Done" else formatDuration(rem / 1000), style = MaterialTheme.typography.titleMedium)
                                if (t.ringing) TextButton(onClick = { TimerController.addMinute(t.id) }) { Text("+1 min") }
                                IconButton(onClick = { TimerController.remove(t.id) }) {
                                    Icon(Icons.Default.Close, if (t.ringing) "Stop" else "Cancel timer")
                                }
                            }
                        },
                    )
                }
            }
        }
    }
}
