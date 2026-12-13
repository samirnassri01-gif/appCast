package com.singleappcast

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.singleappcast.ui.AppRoot
import com.singleappcast.ui.CastViewModel
import com.singleappcast.ui.SacBackground
import com.singleappcast.ui.SingleAppCastTheme

class MainActivity : ComponentActivity() {

    private val viewModel: CastViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SingleAppCastTheme {
                Surface(color = SacBackground, modifier = Modifier.fillMaxSize()) {
                    AppRoot(viewModel)
                }
            }
        }
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    /** singleappcast://pair?host=..&port=..&room=..&pin=.. from the TV's QR. */
    private fun handleIntent(intent: Intent?) {
        val data = intent?.data ?: return
        if (!data.scheme.equals("singleappcast", ignoreCase = true)) return
        if (!data.host.equals("pair", ignoreCase = true)) return
        viewModel.onQrScanned(data.toString())
    }
}
