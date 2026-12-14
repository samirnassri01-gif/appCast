package com.singleappcast.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.singleappcast.R
import com.singleappcast.discovery.ReceiverTarget
import com.singleappcast.discovery.TargetKind
import com.singleappcast.host.HostState

@Composable
fun HomeScreen(
    viewModel: CastViewModel,
    host: HostState,
    onOpenHost: () -> Unit,
    onOpenManual: () -> Unit,
    onSelect: (ReceiverTarget) -> Unit,
    onRefresh: () -> Unit
) {
    val devices by viewModel.devices.collectAsStateWithLifecycle()
    val searching by viewModel.searching.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 16.dp)
    ) {
        ScreenHeader(
            title = stringResource(R.string.home_title),
            subtitle = stringResource(R.string.home_subtitle)
        )
        Spacer(Modifier.height(20.dp))

        // The phone's own server, always one tap away, above the TV list.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(SacSurface, RoundedCornerShape(14.dp))
                .clickable(onClick = onOpenHost)
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.host_this_phone),
                    style = MaterialTheme.typography.titleMedium,
                    color = SacText,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(10.dp))
                StatusPill(
                    text = stringResource(
                        if (host.running) R.string.host_running else R.string.host_stopped
                    ),
                    color = if (host.running) SacGood else SacMuted
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = if (host.address != null && host.running) {
                    "${host.address}:${host.port}"
                } else {
                    stringResource(R.string.host_no_address)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = SacMuted
            )
        }

        Spacer(Modifier.height(20.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionLabel(stringResource(R.string.home_devices))
            Spacer(Modifier.weight(1f))
            if (searching) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = SacAccent
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.home_searching),
                    style = MaterialTheme.typography.bodyMedium,
                    color = SacMuted
                )
            }
        }
        Spacer(Modifier.height(10.dp))

        Box(modifier = Modifier.weight(1f)) {
            if (devices.isEmpty()) {
                Text(
                    text = stringResource(R.string.home_none),
                    style = MaterialTheme.typography.bodyMedium,
                    color = SacMuted,
                    modifier = Modifier.padding(top = 20.dp)
                )
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(devices, key = { it.id }) { target ->
                        DeviceRow(target = target, onClick = { onSelect(target) })
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        RowSpace {
            Box(Modifier.weight(1f)) {
                SecondaryButton(
                    text = stringResource(R.string.home_refresh),
                    onClick = onRefresh
                )
            }
            Box(Modifier.weight(1f)) {
                SecondaryButton(
                    text = stringResource(R.string.home_manual),
                    onClick = onOpenManual
                )
            }
        }
    }
}

@Composable
private fun DeviceRow(target: ReceiverTarget, onClick: () -> Unit) {
    val isCast = target.kind == TargetKind.GOOGLECAST
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(SacSurface, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = target.name ?: target.host,
                style = MaterialTheme.typography.titleMedium,
                color = if (isCast) SacMuted else SacText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(10.dp))
            when {
                isCast -> StatusPill(stringResource(R.string.home_chromecast_note), SacWarn)
                target.roomId != null -> StatusPill(stringResource(R.string.status_idle), SacGood)
                else -> StatusPill(stringResource(R.string.status_connecting), SacMuted)
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = buildString {
                append("${target.host}:${target.port}")
                append(" · ")
                append(target.origin)
                target.roomId?.let { append(" · $it") }
            },
            style = MaterialTheme.typography.bodyMedium,
            color = SacMuted
        )
        if (isCast) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.home_chromecast_action),
                style = MaterialTheme.typography.bodyMedium,
                color = SacWarn
            )
        }
    }
}
