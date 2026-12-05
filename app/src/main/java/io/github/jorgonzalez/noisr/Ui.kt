package io.github.jorgonzalez.noisr

import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.VolumeDown
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay

const val REPO_URL = "https://github.com/jorgonzalez/noisr"

private val Accent = Color(0xFFA99BFF)
private val Background = Color(0xFF0F0E17)

private val colors = darkColorScheme(
    primary = Accent,
    onPrimary = Background,
    secondaryContainer = Color(0xFF3A3360),
    onSecondaryContainer = Color(0xFFE6E0FF),
    background = Background,
    surface = Background,
    surfaceVariant = Color(0xFF1C1A29),
    surfaceContainerHigh = Color(0xFF1C1A29),
    onSurface = Color(0xFFE8E6F0),
    onSurfaceVariant = Color(0xFFA9A6B8),
    outline = Color(0xFF4A4660),
)

@Composable
fun NoisrApp() {
    MaterialTheme(colorScheme = colors) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            MainScreen()
        }
    }
}

@Composable
private fun MainScreen() {
    val context = LocalContext.current
    val state by Player.state.collectAsStateWithLifecycle()
    Column(
        Modifier
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        Text(
            stringResource(R.string.app_name),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 12.dp, bottom = 12.dp),
        )
        Sounds.all.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(bottom = 10.dp)) {
                row.forEach { sound ->
                    SoundCard(
                        sound,
                        selected = sound.id == state.soundId,
                        playing = state.playing && sound.id == state.soundId,
                        onClick = { Player.tapSound(context, sound.id) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        PlayRow(state)
        VolumeRow(state.volume) { Player.setVolume(context, it) }
        SleepRow(state)
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.fade_in))
                Text(
                    stringResource(R.string.fade_in_detail),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(state.fadeIn, onCheckedChange = { Player.setFadeIn(context, it) })
        }
        Spacer(Modifier.height(16.dp))
        Footer()
    }
}

@Composable
private fun SoundCard(sound: Sound, selected: Boolean, playing: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    Card(
        onClick = onClick,
        modifier = modifier.heightIn(min = 92.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) scheme.secondaryContainer else scheme.surfaceVariant,
        ),
        border = if (playing) BorderStroke(2.dp, scheme.primary) else null,
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    sound.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                if (sound.headphones) {
                    Icon(
                        Icons.Outlined.Headphones,
                        contentDescription = stringResource(R.string.headphones),
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Text(
                sound.description,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun PlayRow(state: PlayerState) {
    val context = LocalContext.current
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
        FilledIconButton(
            onClick = { Player.togglePlay(context) },
            modifier = Modifier.size(64.dp),
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.primary),
        ) {
            Icon(
                if (state.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = stringResource(if (state.playing) R.string.pause else R.string.play),
                modifier = Modifier.size(36.dp),
            )
        }
        Spacer(Modifier.width(16.dp))
        Column {
            Text(Sounds.byId(state.soundId).name, style = MaterialTheme.typography.titleLarge)
            if (Sounds.byId(state.soundId).headphones) {
                Text(
                    stringResource(R.string.use_headphones),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun VolumeRow(volume: Float, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.VolumeDown, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Slider(
            value = volume,
            onValueChange = onChange,
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
        )
        Icon(Icons.Outlined.VolumeUp, contentDescription = stringResource(R.string.volume), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SleepRow(state: PlayerState) {
    val context = LocalContext.current
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(state.sleepAt) {
        while (state.sleepAt != null) {
            now = SystemClock.elapsedRealtime()
            delay(1000)
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
        Icon(Icons.Outlined.Bedtime, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.sleep_timer), modifier = Modifier.weight(1f))
        val left = state.sleepAt?.let { ((it - now) / 1000).coerceAtLeast(0) }
        if (left != null) {
            Text(
                stringResource(R.string.stops_in, "%d:%02d".format(left / 60, left % 60)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Player.SLEEP_CHOICES.forEach { minutes ->
            FilterChip(
                selected = state.sleepMinutes == minutes,
                onClick = { Player.setSleep(context, minutes) },
                label = { Text(if (minutes == 0) stringResource(R.string.off) else "${minutes}m") },
            )
        }
    }
}

@Composable
private fun Footer() {
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            "noisr ${BuildConfig.VERSION_NAME} · build ${BuildConfig.VERSION_CODE} (${BuildConfig.GIT_COMMIT})",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(REPO_URL)))
        }) {
            Text(stringResource(R.string.source_code), style = MaterialTheme.typography.bodySmall)
        }
    }
}
