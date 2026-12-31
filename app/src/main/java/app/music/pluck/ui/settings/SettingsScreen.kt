package app.music.pluck.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Balance
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.DataSaverOn
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Equalizer
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.ManageSearch
import androidx.compose.material.icons.outlined.OndemandVideo
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.YoutubeSearchedFor
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import app.music.pluck.BuildConfig
import app.music.pluck.PluckApplication
import app.music.pluck.R
import app.music.pluck.data.decodeLibrary
import app.music.pluck.data.encodeLibrary
import app.music.pluck.ui.LocalMessenger
import app.music.pluck.ui.components.ListRow
import app.music.pluck.ui.components.SEGMENT_GAP
import app.music.pluck.ui.components.SectionHeader
import app.music.pluck.ui.components.segmentShape
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where Pluck's source code is published. */
private const val SOURCE_URL = "https://github.com/jawsh207/Pluck"

/** Which dialog is open, if any. */
private enum class Dialog { ClearHistory, ClearSearches, ClearCache, Hidden, PlaybackLog, Licenses }

/**
 * The app's settings, opened from the gear in the search bar, as grouped lists like Siphon's and
 * Gallery's: Playback (save data, downloads over Wi-Fi only, radio when the queue ends, even out volume, music videos, the
 * equalizer, clearing the song cache), Library (export it to a file, import one), History (keep
 * it, clear it, clear searches) and About (version, YouTube support version, source code,
 * licences). Each change is saved at once.
 */
@Composable
fun SettingsScreen(app: PluckApplication, onBack: () -> Unit, onEqualizer: () -> Unit) {
    val player = app.playerPrefs
    val scope = rememberCoroutineScope()
    val messenger = LocalMessenger.current
    val uriHandler = LocalUriHandler.current
    var dialog by remember { mutableStateOf<Dialog?>(null) }
    var saveData by remember { mutableStateOf(player.saveData) }
    var radio by remember { mutableStateOf(player.radio) }
    var keepHistory by remember { mutableStateOf(player.keepHistory) }
    val hidden by remember { app.notInterested.all }.collectAsState(initial = emptyList())
    var levelVolume by remember { mutableStateOf(player.levelVolume) }
    var wifiOnly by remember { mutableStateOf(player.wifiOnlyDownloads) }
    fun setWifiOnly(on: Boolean) {
        wifiOnly = on
        player.wifiOnlyDownloads = on
        app.downloads.connectionChoiceChanged()
    }
    fun setRadio(on: Boolean) {
        radio = on
        player.radio = on
        app.checkRadio?.invoke()
    }
    // Heard at once, on the song playing.
    fun setLevel(on: Boolean) {
        levelVolume = on
        player.levelVolume = on
        app.applyLevel?.invoke()
    }
    var showVideos by app.showVideos
    val cacheCleared = stringResource(R.string.settings_cache_cleared)
    val exported = stringResource(R.string.settings_exported)
    val exportFailed = stringResource(R.string.settings_export_failed)
    val importFailed = stringResource(R.string.settings_import_failed)
    val context = LocalContext.current
    // Saving the library to a file the user picks, and reading one back.
    val exportFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = runCatching {
                val text = encodeLibrary(app.library.snapshot())
                // Cleared first ("t"), so saving over a longer file leaves none of it at the end.
                withContext(Dispatchers.IO) { context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray()) } }
            }.isSuccess
            messenger.show(if (ok) exported else exportFailed)
        }
    }
    val importFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        // On the app's own scope, so leaving Settings doesn't stop it.
        app.appScope.launch(Dispatchers.IO) {
            val message = runCatching {
                val snapshot = decodeLibrary(app.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() })!!
                app.getString(R.string.settings_imported, snapshot.liked.size, app.library.restore(snapshot))
            }.getOrDefault(importFailed)
            messenger.show(message)
        }
    }
    val historyCleared = stringResource(R.string.settings_history_cleared)
    val searchesCleared = stringResource(R.string.settings_searches_cleared)

    // "Settings" starts large and shrinks into the bar as the list scrolls up, as in Siphon.
    val collapse = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(collapse.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.settings)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back)) } },
                scrollBehavior = collapse,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { padding ->
        val row = Modifier.padding(horizontal = 16.dp)
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(SEGMENT_GAP),
        ) {
            item(key = "playback") { SectionHeader(stringResource(R.string.settings_playback)) }
            item(key = "save-data") {
                ListRow(
                    Icons.Outlined.DataSaverOn, stringResource(R.string.settings_save_data), segmentShape(0, 7), row,
                    summary = stringResource(R.string.settings_save_data_summary),
                    onClick = { saveData = !saveData; player.saveData = saveData },
                    trailing = { Switch(checked = saveData, onCheckedChange = { saveData = it; player.saveData = it }) },
                )
            }
            item(key = "wifi-only") {
                ListRow(
                    Icons.Outlined.Wifi, stringResource(R.string.settings_wifi_only), segmentShape(1, 7), row,
                    summary = stringResource(R.string.settings_wifi_only_summary),
                    onClick = { setWifiOnly(!wifiOnly) },
                    trailing = { Switch(checked = wifiOnly, onCheckedChange = ::setWifiOnly) },
                )
            }
            item(key = "radio") {
                ListRow(
                    Icons.Outlined.Radio, stringResource(R.string.settings_radio), segmentShape(2, 7), row,
                    summary = stringResource(R.string.settings_radio_summary),
                    onClick = { setRadio(!radio) },
                    trailing = { Switch(checked = radio, onCheckedChange = ::setRadio) },
                )
            }
            item(key = "level") {
                ListRow(
                    Icons.Outlined.GraphicEq, stringResource(R.string.settings_level), segmentShape(3, 7), row,
                    summary = stringResource(R.string.settings_level_summary),
                    onClick = { setLevel(!levelVolume) },
                    trailing = { Switch(checked = levelVolume, onCheckedChange = ::setLevel) },
                )
            }
            item(key = "videos") {
                ListRow(
                    Icons.Outlined.OndemandVideo, stringResource(R.string.settings_videos), segmentShape(4, 7), row,
                    summary = stringResource(R.string.settings_videos_summary),
                    onClick = { showVideos = !showVideos; player.showVideos = showVideos },
                    trailing = { Switch(checked = showVideos, onCheckedChange = { showVideos = it; player.showVideos = it }) },
                )
            }
            item(key = "equalizer") {
                ListRow(
                    Icons.Outlined.Equalizer, stringResource(R.string.equalizer), segmentShape(5, 7), row,
                    summary = stringResource(if (player.equalizerOn) R.string.equalizer_summary_on else R.string.equalizer_summary_off),
                    onClick = onEqualizer,
                )
            }
            item(key = "cache") {
                ListRow(
                    Icons.Outlined.Storage, stringResource(R.string.settings_cache), segmentShape(6, 7), row,
                    summary = stringResource(R.string.settings_cache_summary),
                    onClick = { dialog = Dialog.ClearCache },
                )
            }

            item(key = "library") { SectionHeader(stringResource(R.string.tab_library)) }
            item(key = "export") {
                ListRow(
                    Icons.Outlined.Upload, stringResource(R.string.settings_export), segmentShape(0, 2), row,
                    summary = stringResource(R.string.settings_export_summary),
                    onClick = { exportFile.launch("Pluck library.json") },
                )
            }
            item(key = "import") {
                ListRow(
                    Icons.Outlined.Download, stringResource(R.string.settings_import), segmentShape(1, 2), row,
                    summary = stringResource(R.string.settings_import_summary),
                    onClick = { importFile.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
                )
            }

            item(key = "history") { SectionHeader(stringResource(R.string.settings_history)) }
            item(key = "keep-history") {
                ListRow(
                    Icons.Outlined.History, stringResource(R.string.settings_keep_history), segmentShape(0, 4), row,
                    summary = stringResource(R.string.settings_keep_history_summary),
                    onClick = { keepHistory = !keepHistory; player.keepHistory = keepHistory },
                    trailing = { Switch(checked = keepHistory, onCheckedChange = { keepHistory = it; player.keepHistory = it }) },
                )
            }
            item(key = "clear-history") {
                ListRow(Icons.Outlined.DeleteSweep, stringResource(R.string.history_clear), segmentShape(1, 4), row, onClick = { dialog = Dialog.ClearHistory })
            }
            item(key = "clear-searches") {
                ListRow(Icons.Outlined.YoutubeSearchedFor, stringResource(R.string.settings_clear_searches), segmentShape(2, 4), row, onClick = { dialog = Dialog.ClearSearches })
            }
            item(key = "hidden") {
                ListRow(
                    Icons.Outlined.VisibilityOff, stringResource(R.string.settings_hidden), segmentShape(3, 4), row,
                    summary = if (hidden.isEmpty()) stringResource(R.string.settings_hidden_none) else pluralStringResource(R.plurals.settings_hidden_count, hidden.size, hidden.size),
                    onClick = { dialog = Dialog.Hidden },
                )
            }

            item(key = "about") { SectionHeader(stringResource(R.string.settings_about)) }
            item(key = "version") {
                ListRow(Icons.Outlined.Info, stringResource(R.string.settings_version), segmentShape(0, 5), row, summary = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            }
            item(key = "extractor") {
                ListRow(
                    Icons.Outlined.ManageSearch, stringResource(R.string.settings_youtube_support), segmentShape(1, 5), row,
                    summary = stringResource(R.string.settings_youtube_support_summary, BuildConfig.EXTRACTOR_VERSION),
                )
            }
            item(key = "playback-log") {
                ListRow(
                    Icons.AutoMirrored.Outlined.ReceiptLong, stringResource(R.string.settings_playback_log), segmentShape(2, 5), row,
                    summary = stringResource(R.string.settings_playback_log_summary),
                    onClick = { dialog = Dialog.PlaybackLog },
                )
            }
            item(key = "source") {
                ListRow(
                    Icons.Outlined.Code, stringResource(R.string.settings_source), segmentShape(3, 5), row,
                    summary = SOURCE_URL.removePrefix("https://"),
                    onClick = { runCatching { uriHandler.openUri(SOURCE_URL) } },
                )
            }
            item(key = "licenses") {
                ListRow(
                    Icons.Outlined.Balance, stringResource(R.string.settings_licenses), segmentShape(4, 5), row,
                    summary = stringResource(R.string.settings_licenses_summary),
                    onClick = { dialog = Dialog.Licenses },
                )
            }
        }
    }

    when (dialog) {
        Dialog.ClearHistory -> Confirm(
            title = stringResource(R.string.history_clear),
            body = stringResource(R.string.history_clear_body),
            onConfirm = { scope.launch { app.library.clearHistory(); messenger.show(historyCleared) } },
            onDismiss = { dialog = null },
        )
        Dialog.ClearSearches -> Confirm(
            title = stringResource(R.string.settings_clear_searches),
            body = stringResource(R.string.settings_clear_searches_body),
            onConfirm = { scope.launch { app.library.clearSearches(); messenger.show(searchesCleared) } },
            onDismiss = { dialog = null },
        )
        Dialog.ClearCache -> Confirm(
            title = stringResource(R.string.settings_cache),
            body = stringResource(R.string.settings_cache_body),
            onConfirm = {
                app.appScope.launch {
                    runCatching { app.songCache.keys.toList().forEach { app.songCache.removeResource(it) } }
                    withContext(Dispatchers.Main) { messenger.show(cacheCleared) }
                }
            },
            onDismiss = { dialog = null },
        )
        Dialog.Hidden -> HiddenDialog(hidden, app.notInterested, onDismiss = { dialog = null })
        Dialog.PlaybackLog -> {
            val lines = remember { app.playbackLog.lines() }
            val copied = stringResource(R.string.settings_playback_log_copied)
            val text = lines.joinToString("\n").ifEmpty { stringResource(R.string.settings_playback_log_empty) }
            AlertDialog(
                onDismissRequest = { dialog = null },
                title = { Text(stringResource(R.string.settings_playback_log)) },
                text = {
                    Text(
                        text,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        modifier = Modifier.verticalScroll(rememberScrollState(Int.MAX_VALUE)),
                    )
                },
                confirmButton = {
                    TextButton(
                        enabled = lines.isNotEmpty(),
                        onClick = {
                            val header = "Pluck ${BuildConfig.VERSION_NAME}, YouTube support ${BuildConfig.EXTRACTOR_VERSION}"
                            val clipboard = context.getSystemService(ClipboardManager::class.java)
                            clipboard?.setPrimaryClip(ClipData.newPlainText("Pluck playback log", header + "\n" + lines.joinToString("\n")))
                            messenger.show(copied)
                            dialog = null
                        },
                    ) { Text(stringResource(R.string.copy)) }
                },
                dismissButton = {
                    TextButton(onClick = { app.playbackLog.clear(); dialog = null }, enabled = lines.isNotEmpty()) {
                        Text(stringResource(R.string.settings_playback_log_clear))
                    }
                },
            )
        }
        Dialog.Licenses -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text(stringResource(R.string.settings_licenses)) },
            text = { Text(stringResource(R.string.licenses_body), Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton(onClick = { dialog = null }) { Text(stringResource(R.string.close)) } },
        )
        null -> {}
    }
}

/** A dialog asking to confirm something that can't be undone. */
@Composable
private fun Confirm(title: String, body: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = { TextButton(onClick = { onConfirm(); onDismiss() }) { Text(stringResource(R.string.history_clear_confirm)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
