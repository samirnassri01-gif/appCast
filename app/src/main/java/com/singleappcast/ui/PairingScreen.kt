package com.singleappcast.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.singleappcast.R

@Composable
fun PairingScreen(
    viewModel: CastViewModel,
    pin: String,
    pinError: String?,
    busy: Boolean,
    onPinChange: (String) -> Unit,
    onPair: () -> Unit,
    onScan: () -> Unit,
    onBack: () -> Unit
) {
    val target = viewModel.selected
    val room = viewModel.roomId

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp)
    ) {
        ScreenHeader(
            title = stringResource(R.string.pair_title),
            subtitle = target?.name ?: target?.host
        )
        Spacer(Modifier.height(12.dp))
        if (room != null) {
            Text(
                text = stringResource(R.string.pair_room, room),
                style = MaterialTheme.typography.bodyMedium,
                color = SacMuted
            )
            Spacer(Modifier.height(18.dp))
        }

        OutlinedTextField(
            value = pin,
            onValueChange = onPinChange,
            label = { Text(stringResource(R.string.pair_pin_label)) },
            singleLine = true,
            isError = pinError != null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            textStyle = MaterialTheme.typography.displaySmall.copy(
                textAlign = TextAlign.Center,
                letterSpacing = 10.sp,
                fontWeight = FontWeight.Bold
            ),
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = SacAccent,
                unfocusedBorderColor = Color(0xFF2C2C3A),
                focusedLabelColor = SacAccent,
                unfocusedLabelColor = SacMuted,
                cursorColor = SacAccent,
                focusedTextColor = SacText,
                unfocusedTextColor = SacText,
                focusedContainerColor = SacSurface,
                unfocusedContainerColor = SacSurface
            )
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.pair_pin_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = SacMuted
        )
        if (pinError != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = pinError,
                style = MaterialTheme.typography.bodyMedium,
                color = SacAccent
            )
        }
        Spacer(Modifier.height(20.dp))
        PrimaryButton(
            text = if (busy) stringResource(R.string.pair_pairing) else stringResource(R.string.pair_connect),
            onClick = onPair,
            enabled = pin.length == 6 && !busy
        )
        Spacer(Modifier.height(10.dp))
        SecondaryButton(text = stringResource(R.string.pair_scan), onClick = onScan)
        Spacer(Modifier.height(6.dp))
        GhostButton(text = stringResource(R.string.pair_back), onClick = onBack)
    }
}
