package com.singleappcast.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.singleappcast.R
import com.singleappcast.host.HostRoomSummary
import com.singleappcast.host.HostState

/**
 * The default screen: this phone is the signalling server.
 *
 * The TV is pointed at the address shown here once, opens the app, and the room
 * it creates appears below with its PIN and a QR that encodes the same address,
 * room and PIN. No computer is involved anywhere in the path.
 */
@Composable
fun HostScreen(
    host: HostState,
    busy: Boolean,
    selectedRoom: String?,
    pairingUri: (String, String) -> String,
    onToggleServer: () -> Unit,
    onRetry: () -> Unit,
    onSelectRoom: (String?) -> Unit,
    onPair: (String) -> Unit,
    onOpenServers: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp)
    ) {
        ScreenHeader(
            title = stringResource(R.string.host_title),
            subtitle = stringResource(R.string.host_subtitle)
        )
        Spacer(Modifier.height(20.dp))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(SacSurface, RoundedCornerShape(14.dp))
                .padding(16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusPill(
                    text = stringResource(
                        if (host.running) R.string.host_running else R.string.host_stopped
                    ),
                    color = if (host.running) SacGood else SacMuted
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = ":${host.port}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SacMuted
                )
            }
            Spacer(Modifier.height(14.dp))
            Text(
                text = if (host.running) (host.address ?: stringResource(R.string.host_no_address))
                else stringResource(R.string.host_stopped),
                style = MaterialTheme.typography.displaySmall,
                color = if (host.running && host.address != null) SacText else SacMuted
            )
            if (host.error == "port_busy") {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = stringResource(R.string.host_port_busy),
                    style = MaterialTheme.typography.bodyMedium,
                    color = SacWarn
                )
                Spacer(Modifier.height(8.dp))
                SecondaryButton(text = stringResource(R.string.host_retry), onClick = onRetry)
            } else {
                Spacer(Modifier.height(14.dp))
                SecondaryButton(
                    text = stringResource(
                        if (host.running) R.string.host_stop else R.string.host_start
                    ),
                    onClick = onToggleServer
                )
            }
        }

        Spacer(Modifier.height(24.dp))
        SectionLabel(stringResource(R.string.host_waiting))
        Spacer(Modifier.height(10.dp))

        if (host.rooms.isEmpty()) {
            Text(
                text = stringResource(R.string.host_none),
                style = MaterialTheme.typography.bodyMedium,
                color = SacMuted
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for (room in host.rooms) {
                    RoomCard(
                        room = room,
                        expanded = selectedRoom == room.roomId,
                        busy = busy,
                        pairingUri = pairingUri,
                        onSelect = {
                            onSelectRoom(if (selectedRoom == room.roomId) null else room.roomId)
                        },
                        onPair = { onPair(room.roomId) }
                    )
                }
            }
        }

        Spacer(Modifier.height(24.dp))
        SecondaryButton(text = stringResource(R.string.host_other), onClick = onOpenServers)
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun RoomCard(
    room: HostRoomSummary,
    expanded: Boolean,
    busy: Boolean,
    pairingUri: (String, String) -> String,
    onSelect: () -> Unit,
    onPair: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(SacSurfaceHigh, RoundedCornerShape(14.dp))
            .clickable(onClick = onSelect)
            .padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = room.deviceName,
                style = MaterialTheme.typography.titleMedium,
                color = SacText,
                modifier = Modifier.weight(1f)
            )
            StatusPill(
                text = stringResource(
                    if (room.hasReceiver) R.string.status_idle else R.string.status_connecting
                ),
                color = if (room.hasReceiver) SacGood else SacMuted
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.pair_room, room.roomId) +
                "  ·  " + stringResource(R.string.host_pin, room.pin),
            style = MaterialTheme.typography.bodyMedium,
            color = SacMuted
        )

        if (expanded) {
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                QrImage(text = pairingUri(room.roomId, room.pin))
                Spacer(Modifier.width(16.dp))
                Column {
                    Text(
                        text = room.pin,
                        style = MaterialTheme.typography.displaySmall.copy(letterSpacing = 8.sp),
                        color = SacText
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.host_qr_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = SacMuted
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            PrimaryButton(
                text = stringResource(
                    if (busy) R.string.pair_pairing else R.string.host_pair
                ),
                onClick = onPair,
                enabled = !busy
            )
        }
    }
}

/**
 * The QR the TV's pairing URI would carry: `singleappcast://pair?host=&port=
 * &room=&pin=`. Drawn from ZXing's encoder, the same library that decodes the
 * TV's code in the scanner.
 */
@Composable
private fun QrImage(text: String, size: Int = 168) {
    val bitmap = remember(text) {
        runCatching {
            val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size)
            val width = matrix.width
            val height = matrix.height
            val pixels = IntArray(width * height)
            for (y in 0 until height) {
                for (x in 0 until width) {
                    pixels[y * width + x] =
                        if (matrix.get(x, y)) android.graphics.Color.BLACK
                        else android.graphics.Color.WHITE
                }
            }
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
                setPixels(pixels, 0, width, 0, 0, width, height)
            }
        }.getOrNull()
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = null,
            modifier = Modifier.size(size.dp)
        )
    } else {
        Text(
            text = "",
            textAlign = TextAlign.Center,
            modifier = Modifier.size(size.dp)
        )
    }
}
