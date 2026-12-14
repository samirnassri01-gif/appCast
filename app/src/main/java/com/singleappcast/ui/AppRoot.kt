package com.singleappcast.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.singleappcast.R
import com.singleappcast.cast.CastService

private tailrec fun android.content.Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is android.content.ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
fun AppRoot(viewModel: CastViewModel) {
    val context = LocalContext.current
    val projectionManager = remember {
        context.getSystemService(MediaProjectionManager::class.java)
    }

    val captureLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data: Intent? = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            val serviceIntent = CastService.startIntent(context, result.resultCode, data)
            ContextCompat.startForegroundService(context, serviceIntent)
            viewModel.onCaptureGranted()
        } else {
            viewModel.onCaptureDenied()
        }
    }

    // App audio needs RECORD_AUDIO before capture starts, so it is asked for in the
    // same breath as the screen-capture prompt. Refusing it costs the audio, not the
    // cast: the projection prompt goes ahead either way.
    val pendingCapture = remember { mutableStateOf<Intent?>(null) }
    val audioPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        pendingCapture.value?.let { captureLauncher.launch(it) }
        pendingCapture.value = null
    }

    val requestCapture: () -> Unit = {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // Android 14+: the system dialog itself offers "a single app".
            projectionManager.createScreenCaptureIntent(
                MediaProjectionConfig.createConfigForUserChoice()
            )
        } else {
            // Android 13 and older: full screen only. There is no API for choosing
            // a target app before 14, and no API at all for an app to choose it.
            projectionManager.createScreenCaptureIntent()
        }
        val audioGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (audioGranted) {
            captureLauncher.launch(intent)
        } else {
            pendingCapture.value = intent
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val notice by viewModel.notice.collectAsStateWithLifecycle()

    Surface(color = SacBackground, modifier = Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .systemBarsPadding()
        ) {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    when (viewModel.screen) {
                        Screen.Host -> HostScreen(
                            host = viewModel.hostState.collectAsStateWithLifecycle().value,
                            busy = viewModel.busy.collectAsStateWithLifecycle().value,
                            selectedRoom = viewModel.hostRoom,
                            pairingUri = viewModel::hostPairingUri,
                            onToggleServer = viewModel::toggleHostServer,
                            onRetry = viewModel::retryHostServer,
                            onSelectRoom = viewModel::selectHostRoom,
                            onPair = viewModel::pairWithHost,
                            onOpenServers = viewModel::openServers
                        )

                        Screen.Home -> HomeScreen(
                            viewModel = viewModel,
                            host = viewModel.hostState.collectAsStateWithLifecycle().value,
                            onOpenHost = viewModel::openHost,
                            onOpenManual = viewModel::openManual,
                            onSelect = viewModel::selectDevice,
                            onRefresh = viewModel::refreshDevices
                        )

                        Screen.Manual -> ManualScreen(
                            host = viewModel.manualHost,
                            port = viewModel.manualPort,
                            room = viewModel.manualRoom,
                            onHostChange = viewModel::updateManualHost,
                            onPortChange = viewModel::updateManualPort,
                            onRoomChange = viewModel::updateManualRoom,
                            onConnect = viewModel::connectManual,
                            onBack = viewModel::back
                        )

                        Screen.Pairing -> PairingScreen(
                            viewModel = viewModel,
                            pin = viewModel.pin.collectAsStateWithLifecycle().value,
                            pinError = viewModel.pinError.collectAsStateWithLifecycle().value,
                            busy = viewModel.busy.collectAsStateWithLifecycle().value,
                            onPinChange = viewModel::updatePin,
                            onPair = viewModel::submitPin,
                            onScan = viewModel::openScanner,
                            onBack = viewModel::back
                        )

                        Screen.Scanner -> QrScannerScreen(
                            onDecoded = viewModel::onQrScanned,
                            onBack = viewModel::back
                        )

                        Screen.Prep -> PrepScreen(
                            onStart = requestCapture,
                            onBack = viewModel::back
                        )

                        Screen.Cast -> CastScreen(
                            viewModel = viewModel,
                            state = viewModel.cast.collectAsStateWithLifecycle().value,
                            qualityHeight = viewModel.qualityHeight,
                            onStart = requestCapture,
                            onPause = viewModel::pause,
                            onResume = viewModel::resume,
                            onStop = viewModel::stopCasting,
                            onEnd = viewModel::endSession,
                            onQuality = viewModel::setQuality
                        )
                    }
                }
                if (notice != null) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .background(SacSurfaceHigh)
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = notice.orEmpty(),
                            color = SacText,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = viewModel::clearNotice) {
                            Text(stringResource(R.string.action_ok), color = SacAccent)
                        }
                    }
                }
            }
        }
    }

    LaunchedEffect(viewModel.screen) {
        if (viewModel.screen == Screen.Prep) {
            // Ask for notifications once, when a cast is about to start.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                val activity = context.findActivity()
                if (activity != null) {
                    androidx.core.app.ActivityCompat.requestPermissions(
                        activity,
                        arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                        1001
                    )
                }
            }
        }
    }
}
