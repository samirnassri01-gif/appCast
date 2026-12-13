package com.singleappcast.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.singleappcast.R

@Composable
fun ManualScreen(
    host: String,
    port: String,
    room: String,
    onHostChange: (String) -> Unit,
    onPortChange: (String) -> Unit,
    onRoomChange: (String) -> Unit,
    onConnect: () -> Unit,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp)
    ) {
        ScreenHeader(title = stringResource(R.string.manual_title))
        Spacer(Modifier.height(20.dp))
        SacField(
            value = host,
            onValueChange = onHostChange,
            label = stringResource(R.string.manual_host),
            keyboardType = KeyboardType.Uri
        )
        Spacer(Modifier.height(12.dp))
        SacField(
            value = port,
            onValueChange = onPortChange,
            label = stringResource(R.string.manual_port),
            keyboardType = KeyboardType.Number
        )
        Spacer(Modifier.height(12.dp))
        SacField(
            value = room,
            onValueChange = onRoomChange,
            label = stringResource(R.string.manual_room)
        )
        Spacer(Modifier.height(24.dp))
        PrimaryButton(text = stringResource(R.string.manual_connect), onClick = onConnect)
        Spacer(Modifier.height(8.dp))
        GhostButton(text = stringResource(R.string.manual_cancel), onClick = onBack)
    }
}
