package com.trydent.pantry.ui.ai

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.trydent.pantry.core.ai.*
import com.trydent.pantry.ui.common.Scaffold
import com.trydent.pantry.ui.common.centerPad
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Friendly one-liner for a failed AI request. */
fun friendlyAiError(f: AiResult.Failure): String = when (f) {
    AiResult.NotConfigured -> "The AI assistant isn't set up yet."
    is AiResult.Auth -> "The server rejected the key. Check it in AI assistant settings."
    is AiResult.RateLimited -> "Rate limited or out of quota. Wait a bit and try again."
    is AiResult.Network -> "Couldn't reach the server. Check your connection or the server address. ${f.message}".trim()
    is AiResult.BadResponse -> "The model's reply couldn't be used. Trying again, or another model, often helps. ${f.message}".trim()
    is AiResult.Refused -> "The model declined this request. ${f.message}".trim()
}

private data class KeyHelp(val label: String, val url: String)

private fun keyHelp(p: AiProvider) = when (p) {
    AiProvider.CLAUDE -> KeyHelp("console.anthropic.com", "https://console.anthropic.com/settings/keys")
    AiProvider.OPENAI -> KeyHelp("platform.openai.com/api-keys", "https://platform.openai.com/api-keys")
    AiProvider.GEMINI -> KeyHelp("aistudio.google.com/apikey", "https://aistudio.google.com/apikey")
    AiProvider.CUSTOM -> null
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AiSettingsScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { AiConfigStore(ctx.applicationContext) }
    val snackbar = remember { SnackbarHostState() }

    var ready by remember { mutableStateOf(false) }
    var provider by remember { mutableStateOf<AiProvider?>(null) }
    var apiKey by remember { mutableStateOf("") }
    var baseUrl by remember { mutableStateOf("") }
    var model by remember { mutableStateOf("") }
    var format by remember { mutableStateOf(ResponseFormatMode.SCHEMA) }
    var showKey by remember { mutableStateOf(false) }
    var models by remember { mutableStateOf<List<AiModel>>(emptyList()) }
    var modelMenu by remember { mutableStateOf(false) }
    var modelsLoading by remember { mutableStateOf(false) }
    var modelsError by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }
    var testMsg by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var confirmClear by remember { mutableStateOf(false) }

    suspend fun loadFields(p: AiProvider) {
        val c = store.configFor(p)
        apiKey = c.apiKey; baseUrl = c.baseUrl; model = c.model; format = c.customFormat
        models = emptyList(); modelsError = null; testMsg = null
    }
    LaunchedEffect(Unit) {
        provider = store.current().provider
        provider?.let { loadFields(it) }
        ready = true
    }
    // Persist edits shortly after typing stops (keys are encrypted, so don't write on every keystroke).
    LaunchedEffect(ready, provider, apiKey) { val p = provider; if (ready && p != null) { delay(500); store.setApiKey(p, apiKey) } }
    LaunchedEffect(ready, provider, baseUrl) { val p = provider; if (ready && p != null) { delay(500); store.setBaseUrl(p, baseUrl) } }
    LaunchedEffect(ready, provider, model) { val p = provider; if (ready && p != null) { delay(500); store.setModel(p, model) } }

    fun current() = AiConfig(provider, model.trim(), baseUrl.trim(), apiKey.trim(), format)

    fun loadModels() {
        val c = current()
        scope.launch {
            modelsLoading = true; modelsError = null
            Ai.listModels(c).fold(
                { list -> models = list; modelsError = if (list.isEmpty()) "The server returned no models." else null; modelMenu = list.isNotEmpty() },
                { e -> modelsError = (e as? AiException)?.failure?.let(::friendlyAiError) ?: (e.message ?: "Couldn't load models") },
            )
            modelsLoading = false
        }
    }

    fun openUrl(url: String) {
        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(title = { Text("AI assistant (optional)") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } })
        },
    ) { pad ->
        BoxWithConstraints(Modifier.padding(pad).fillMaxSize()) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding()
                    .padding(horizontal = 16.dp + centerPad(maxWidth - 32.dp, 720.dp)).padding(top = 8.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text("Optional. Uses your own API key; nothing is sent anywhere unless you set this up.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

                Text("Provider", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(provider == null, {
                        provider = null; scope.launch { store.setProvider(null) }
                    }, label = { Text("Off") })
                    listOf(
                        AiProvider.CLAUDE to "Claude", AiProvider.OPENAI to "OpenAI",
                        AiProvider.GEMINI to "Gemini", AiProvider.CUSTOM to "Custom server",
                    ).forEach { (p, l) ->
                        FilterChip(provider == p, {
                            provider = p
                            scope.launch { store.setProvider(p); loadFields(p) }
                        }, label = { Text(l) })
                    }
                }

                val p = provider
                if (p == null) {
                    Text("The AI assistant is off. Pantry, recipe matching and receipt scanning still work without it.",
                        style = MaterialTheme.typography.bodyMedium)
                } else {
                    if (p == AiProvider.CUSTOM) {
                        OutlinedTextField(baseUrl, { baseUrl = it }, Modifier.fillMaxWidth(), singleLine = true,
                            label = { Text("Server URL") },
                            supportingText = { Text("http://192.168.1.10:11434/v1 or http://raft:8080/v1") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                    }
                    OutlinedTextField(
                        apiKey, { apiKey = it }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text(if (p == AiProvider.CUSTOM) "API key (optional)" else "API key") },
                        visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                        trailingIcon = {
                            IconButton(onClick = { showKey = !showKey }) {
                                Icon(if (showKey) Icons.Default.VisibilityOff else Icons.Default.Visibility, if (showKey) "Hide key" else "Show key")
                            }
                        },
                    )
                    keyHelp(p)?.let { h ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Get a key at", style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = { openUrl(h.url) }) { Text(h.label) }
                        }
                    }

                    if (p == AiProvider.CUSTOM) {
                        Text("JSON mode", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                            val opts = listOf(ResponseFormatMode.SCHEMA to "Schema", ResponseFormatMode.JSON_OBJECT to "JSON object", ResponseFormatMode.NONE to "None")
                            opts.forEachIndexed { i, (m, l) ->
                                SegmentedButton(format == m, { format = m; scope.launch { store.setCustomFormat(m) } },
                                    SegmentedButtonDefaults.itemShape(i, opts.size)) { Text(l) }
                            }
                        }
                        Text(when (format) {
                            ResponseFormatMode.SCHEMA -> "Asks the server to follow a JSON schema (OpenAI-style). Falls back automatically if the server refuses."
                            ResponseFormatMode.JSON_OBJECT -> "Asks for any valid JSON object. Use this if your server rejects schemas."
                            ResponseFormatMode.NONE -> "Sends no format request; the prompt alone asks for JSON. Use this for servers that reject both."
                        }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }

                    Text("Model", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    Box {
                        OutlinedTextField(
                            model, { model = it }, Modifier.fillMaxWidth(), singleLine = true,
                            label = { Text("Model") },
                            placeholder = { Text(current().effectiveModel.ifBlank { "Load the list or type a model name" }) },
                            supportingText = {
                                Text(modelsError ?: if (model.isBlank() && current().effectiveModel.isNotBlank()) "Using the default: ${current().effectiveModel}"
                                else "Tap the refresh icon to list what your key can use.")
                            },
                            isError = modelsError != null,
                            trailingIcon = {
                                if (modelsLoading) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                                else Row {
                                    IconButton(onClick = ::loadModels, enabled = current().let { it.apiKey.isNotBlank() || (p == AiProvider.CUSTOM && it.baseUrl.isNotBlank()) }) {
                                        Icon(Icons.Default.Refresh, "Load models")
                                    }
                                    if (models.isNotEmpty()) IconButton(onClick = { modelMenu = true }) { Icon(Icons.Default.ArrowDropDown, "Choose model") }
                                }
                            },
                        )
                        DropdownMenu(modelMenu, { modelMenu = false }, Modifier.heightIn(max = 360.dp)) {
                            models.forEach { m ->
                                DropdownMenuItem(text = { Text(m.label) }, onClick = { model = m.id; modelMenu = false },
                                    leadingIcon = { if (m.id == model) Icon(Icons.Default.Check, null) })
                            }
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = {
                            scope.launch {
                                // Make sure what's on screen is what gets tested and stored.
                                store.setApiKey(p, apiKey); store.setBaseUrl(p, baseUrl); store.setModel(p, model)
                                testing = true; testMsg = null
                                val r = Ai.test(current())
                                testMsg = when (r) {
                                    is AiResult.Success -> true to "Connected. The assistant is ready."
                                    is AiResult.Failure -> false to friendlyAiError(r)
                                }
                                testing = false
                            }
                        }, enabled = !testing && current().isConfigured) {
                            if (testing) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text("Test connection")
                        }
                        if (!current().isConfigured) Text(
                            if (p == AiProvider.CUSTOM) "Enter a server URL and model." else "Enter an API key.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    testMsg?.let { (ok, msg) ->
                        Text(msg, color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium)
                    }
                }

                HorizontalDivider()
                Text("What gets sent", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                Text("Your request, the names of your pantry items, and the names and ingredients of up to 40 matching saved recipes. " +
                    "For receipts, the photo or its text. Keys stay on this device, encrypted, and are never synced or backed up.",
                    style = MaterialTheme.typography.bodyMedium)

                OutlinedButton(onClick = { confirmClear = true }) {
                    Icon(Icons.Default.Delete, null); Spacer(Modifier.width(8.dp)); Text("Remove all AI keys")
                }
            }
        }
    }

    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false }, title = { Text("Remove all AI keys?") },
        text = { Text("This deletes every stored key and AI setting on this device and turns the assistant off.") },
        confirmButton = {
            TextButton(onClick = {
                confirmClear = false
                scope.launch {
                    store.clearAll()
                    provider = null; apiKey = ""; baseUrl = ""; model = ""; models = emptyList(); testMsg = null
                    snackbar.showSnackbar("AI keys removed")
                }
            }) { Text("Remove") }
        },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
    )
}
