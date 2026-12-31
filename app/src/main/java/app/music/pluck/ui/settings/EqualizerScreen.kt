package app.music.pluck.ui.settings

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Equalizer
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.music.pluck.PluckApplication
import app.music.pluck.R
import app.music.pluck.ui.components.ListRow
import app.music.pluck.ui.components.PageTopBar
import app.music.pluck.ui.components.segmentShape

/**
 * The equalizer: on or off, the phone's presets as chips, and a slider for each band (lowest
 * first); moving a slider switches to the user's own levels. Changes are heard at once and kept.
 * The phone's own equalizer decides which bands and presets there are; before anything has played
 * since the app started, it says to play something first.
 */
@Composable
fun EqualizerScreen(app: PluckApplication, onBack: () -> Unit) {
    val effects = app.effects
    val prefs = app.playerPrefs
    var on by remember { mutableStateOf(prefs.equalizerOn) }
    var preset by remember { mutableStateOf(prefs.equalizerPreset) }
    val collapse = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(collapse.nestedScrollConnection),
        topBar = { PageTopBar(stringResource(R.string.equalizer), onBack, collapse) },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 24.dp)) {
            item(key = "on") {
                ListRow(
                    Icons.Outlined.Equalizer, stringResource(R.string.equalizer_on), segmentShape(0, 1), Modifier.padding(horizontal = 16.dp),
                    onClick = { on = !on; effects.setEqualizerOn(on) },
                    trailing = { Switch(checked = on, onCheckedChange = { on = it; effects.setEqualizerOn(it) }) },
                )
            }
            if (effects.bandFrequencies.isEmpty()) {
                item(key = "none") {
                    Text(
                        stringResource(R.string.equalizer_play_first),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(24.dp),
                    )
                }
            } else {
                item(key = "presets") {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        effects.presets.forEachIndexed { index, name ->
                            FilterChip(
                                selected = preset == index,
                                enabled = on,
                                onClick = { preset = index; effects.usePreset(index) },
                                label = { Text(name) },
                            )
                        }
                        FilterChip(selected = preset == -1, enabled = on, onClick = { preset = -1; effects.useOwnLevels() }, label = { Text(stringResource(R.string.equalizer_custom)) })
                    }
                }
                itemsIndexed(effects.bandFrequencies, key = { index, _ -> "band:$index" }) { index, hertz ->
                    val level = effects.bandLevels.getOrElse(index) { 0 }
                    Column(Modifier.padding(horizontal = 24.dp, vertical = 4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(frequencyLabel(hertz), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(72.dp))
                            Slider(
                                value = level.toFloat(),
                                onValueChange = { effects.setBand(index, it.toInt()); preset = -1 },
                                valueRange = effects.levelRange.first.toFloat()..effects.levelRange.last.toFloat(),
                                enabled = on,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                "%+.1f dB".format(level / 100f),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.width(64.dp).padding(start = 8.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** A band's centre frequency, written short: "60 Hz", "14 kHz". */
fun frequencyLabel(hertz: Int): String = if (hertz >= 1000) "%.${if (hertz % 1000 == 0) 0 else 1}f kHz".format(hertz / 1000f) else "$hertz Hz"
