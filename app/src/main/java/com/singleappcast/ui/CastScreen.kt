package com.singleappcast.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.singleappcast.R
import com.singleappcast.cast.AudioStatus
import com.singleappcast.cast.CastUiState
import com.singleappcast.cast.SessionState
import com.singleappcast.cast.StreamMode

@Composable
fun PrepScreen(onStart: () -> Unit, onBack: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp)
    ) {
        ScreenHeader(title = stringResource(R.string.prep_title))
        Spacer(Modifier.height(18.dp))
        Text(
            text = stringResource(R.string.prep_body),
            style = MaterialTheme.typography.bodyMedium,
            color = SacText
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.prep_older),
            style = MaterialTheme.typography.bodyMedium,
            color = SacMuted
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.prep_audio),
            style = MaterialTheme.typography.bodyMedium,
            color = SacMuted
        )
        Spacer(Modifier.height(28.dp))
        PrimaryButton(text = stringResource(R.string.prep_start), onClick = onStart)
        Spacer(Modifier.height(8.dp))
        GhostButton(text = stringResource(R.string.prep_cancel), onClick = onBack)
    }
}

@Composable
fun CastScreen(
    viewModel: CastViewModel,
    state: CastUiState,
    qualityHeight: Int,
    onStart: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
    onEnd: () -> Unit,
    onQuality: (Int) -> Unit
) {
    val receiver = state.receiverName ?: viewModel.selected?.name ?: viewModel.selected?.host ?: ""

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp)
    ) {
        Text(
            text = stringResource(R.string.cast_title),
            style = MaterialTheme.typography.displaySmall,
            color = SacText
        )
        if (receiver.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.cast_to, receiver),
                style = MaterialTheme.typography.bodyMedium,
                color = SacMuted
            )
        }
        Spacer(Modifier.height(16.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            val (label, color) = statusOf(state.session)
            StatusPill(label, color)
            Spacer(Modifier.weight(1f))
            StatusPill(
                text = if (state.mode == StreamMode.FALLBACK) {
                    stringResource(R.string.cast_mode_fallback)
                } else {
                    stringResource(R.string.cast_mode_webrtc)
                },
                color = if (state.mode == StreamMode.FALLBACK) SacWarn else SacGood
            )
        }

        Spacer(Modifier.height(20.dp))
        StatsGrid(state)

        Spacer(Modifier.height(16.dp))
        SectionLabel(stringResource(R.string.cast_quality))
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            QualityChip(
                label = stringResource(R.string.cast_q720),
                selected = qualityHeight <= 720,
                onClick = { onQuality(720) },
                modifier = Modifier.weight(1f)
            )
            QualityChip(
                label = stringResource(R.string.cast_q1080),
                selected = qualityHeight >= 1080,
                onClick = { onQuality(1080) },
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(Modifier.height(16.dp))
        AudioLine(state)

        if (state.selfTest.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = state.selfTest,
                style = MaterialTheme.typography.labelSmall,
                color = SacMuted
            )
        }

        if (state.fallbackLive.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = state.fallbackLive,
                style = MaterialTheme.typography.labelSmall,
                color = SacMuted
            )
        }

        if (state.mode == StreamMode.FALLBACK) {
            Spacer(Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.cast_fallback_note),
                style = MaterialTheme.typography.bodyMedium,
                color = SacWarn
            )
        }

        state.error?.let { code ->
            Spacer(Modifier.height(12.dp))
            Text(
                text = errorText(code),
                style = MaterialTheme.typography.bodyMedium,
                color = SacAccent
            )
        }

        Spacer(Modifier.height(28.dp))
        when (state.session) {
            SessionState.STREAMING -> {
                RowSpace {
                    Box(Modifier.weight(1f)) {
                        SecondaryButton(text = stringResource(R.string.cast_pause), onClick = onPause)
                    }
                    Box(Modifier.weight(1f)) {
                        PrimaryButton(text = stringResource(R.string.cast_stop), onClick = onStop)
                    }
                }
            }

            SessionState.PAUSED -> {
                RowSpace {
                    Box(Modifier.weight(1f)) {
                        PrimaryButton(text = stringResource(R.string.cast_resume), onClick = onResume)
                    }
                    Box(Modifier.weight(1f)) {
                        SecondaryButton(text = stringResource(R.string.cast_stop), onClick = onStop)
                    }
                }
            }

            SessionState.CONNECTING, SessionState.RECONNECTING -> {
                PrimaryButton(
                    text = stringResource(R.string.status_connecting),
                    onClick = {},
                    enabled = false
                )
                Spacer(Modifier.height(10.dp))
                SecondaryButton(text = stringResource(R.string.cast_stop), onClick = onStop)
            }

            else -> {
                PrimaryButton(text = stringResource(R.string.cast_start), onClick = onStart)
                Spacer(Modifier.height(10.dp))
                SecondaryButton(text = stringResource(R.string.cast_stop), onClick = onStop)
            }
        }
        Spacer(Modifier.height(10.dp))
        GhostButton(text = stringResource(R.string.pair_back), onClick = onEnd)
    }
}

@Composable
private fun StatsGrid(state: CastUiState) {
    val stats = state.stats
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        StatTile(
            label = stringResource(R.string.stats_bitrate),
            value = if (stats == null) "—" else "${stats.bitrateKbps} kbps",
            modifier = Modifier.weight(1f)
        )
        StatTile(
            label = stringResource(R.string.stats_resolution),
            value = if (stats == null || stats.width == 0) "—" else "${stats.width}×${stats.height}",
            modifier = Modifier.weight(1f)
        )
        StatTile(
            label = stringResource(R.string.stats_fps),
            value = if (stats == null) "—" else "${stats.fps} fps",
            modifier = Modifier.weight(1f)
        )
    }
    Spacer(Modifier.height(10.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        StatTile(
            label = stringResource(R.string.stats_loss),
            value = if (stats == null) "—" else "${stats.lossPercent}%",
            modifier = Modifier.weight(1f)
        )
        StatTile(
            label = stringResource(R.string.stats_rtt),
            value = if (stats == null) "—" else "${stats.rttMs} ms",
            modifier = Modifier.weight(1f)
        )
        StatTile(
            label = stringResource(R.string.stats_quality),
            value = if (stats == null) "—" else if (stats.fps >= 24) "good" else "low",
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun AudioLine(state: CastUiState) {
    val (label, color) = when (state.audio) {
        AudioStatus.ON -> stringResource(R.string.cast_audio_on) to SacGood
        AudioStatus.BLOCKED -> stringResource(R.string.cast_audio_blocked) to SacWarn
        AudioStatus.SILENT -> stringResource(R.string.cast_audio_silent) to SacMuted
        AudioStatus.OFF -> stringResource(R.string.cast_audio_off) to SacMuted
    }
    Text(text = label, style = MaterialTheme.typography.bodyMedium, color = color)
}

@Composable
private fun QualityChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height(44.dp)
            .background(
                if (selected) SacAccent.copy(alpha = 0.16f) else SacSurface,
                RoundedCornerShape(12.dp)
            )
            .border(
                1.dp,
                if (selected) SacAccent else Color(0xFF2C2C3A),
                RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) SacText else SacMuted,
            style = MaterialTheme.typography.titleMedium
        )
    }
}

@Composable
private fun statusOf(state: SessionState): Pair<String, Color> = when (state) {
    SessionState.IDLE -> stringResource(R.string.status_idle) to SacMuted
    SessionState.CONNECTING -> stringResource(R.string.status_connecting) to SacWarn
    SessionState.CONNECTED -> stringResource(R.string.status_idle) to SacGood
    SessionState.STREAMING -> stringResource(R.string.status_streaming) to SacGood
    SessionState.PAUSED -> stringResource(R.string.status_paused) to SacWarn
    SessionState.RECONNECTING -> stringResource(R.string.status_reconnecting) to SacWarn
    SessionState.ERROR -> stringResource(R.string.status_error) to SacAccent
}

@Composable
private fun errorText(code: String): String = when {
    code.startsWith("fallback_failed") -> code
    code.contains("token") || code == "session_expired" -> stringResource(R.string.error_token)
    code == "peer_left" -> stringResource(R.string.error_peer)
    code == "capture_stopped" || code == "capture_refused" -> stringResource(R.string.cast_ended)
    else -> stringResource(R.string.error_generic)
}
