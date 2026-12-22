package com.kora.iptv

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.TextView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import org.json.JSONObject

/**
 * Kora IPTV for Android.
 *
 * One fullscreen WebView runs the app's own page from the APK's assets
 * (index.html, css/, js/): the same accounts, Xtream + Drama Live calls,
 * screens and focus handling as the Tizen build. Playback leaves the WebView
 * through the AndroidPlayer bridge and runs in a Media3 ExoPlayer PlayerView
 * on top of it, because Android WebView cannot play HLS (.m3u8) or MPEG-TS
 * live streams on its own. The page's player.js reports progress and errors
 * back (nativeNote / nativeError), so a failed rung falls through to the next
 * URL (.m3u8 then .ts) exactly like the TV ladder.
 *
 * Every origin is reached straight from the page: the Xtream panels are plain
 * HTTP (usesCleartextTraffic), Drama Live is https/http, and file:// pages get
 * universal access so their XHR is not held back by CORS.
 */
class MainActivity : Activity() {

    private lateinit var root: FrameLayout
    private lateinit var web: WebView
    private lateinit var playerView: PlayerView
    private lateinit var debugLine: TextView
    private var exo: ExoPlayer? = null

    companion object {
        private const val START_URL = "file:///android_asset/index.html"
        private const val BRIDGE = "AndroidPlayer"

        /* A normal desktop Chrome identity: some IPTV panels and the Drama
         * API answer browsers more reliably than a WebView UA. */
        private const val UA_DESKTOP =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

        /* Headers HttpURLConnection refuses to let an app set. */
        private val BLOCKED_HEADERS = setOf(
            "host", "connection", "keep-alive", "proxy-connection",
            "content-length", "transfer-encoding", "upgrade", "te", "trailer"
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        buildUi()
        ensurePlayer()
        immersive()
        web.loadUrl(START_URL)
    }

    @Suppress("SetJavaScriptEnabled", "DEPRECATION")
    private fun buildUi() {
        root = FrameLayout(this)

        web = WebView(this)
        web.setBackgroundColor(Color.BLACK)
        web.isFocusable = true
        web.isFocusableInTouchMode = true
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = true
            allowContentAccess = true
            // The page is loaded from a file origin and reads the Xtream panels
            // and Drama Live with XHR; neither sends CORS headers.
            allowFileAccessFromFileURLs = true
            allowUniversalAccessFromFileURLs = true
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            mediaPlaybackRequiresUserGesture = false
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            cacheMode = WebSettings.LOAD_DEFAULT
            userAgentString = UA_DESKTOP
        }
        web.webViewClient = WebViewClient()
        web.webChromeClient = WebChromeClient()
        web.addJavascriptInterface(Bridge(), BRIDGE)
        root.addView(
            web,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        playerView = layoutInflater.inflate(R.layout.player_view, root, false) as PlayerView
        playerView.useController = false
        playerView.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
        playerView.setShutterBackgroundColor(Color.BLACK)
        playerView.keepScreenOn = true
        playerView.visibility = View.GONE
        // A phone has no OK key on the video: a tap there pauses it or plays it on.
        playerView.setOnClickListener {
            exo?.let { p ->
                val note: String
                when {
                    p.isPlaying -> {
                        p.pause()
                        note = "paused"
                    }
                    p.playbackState == Player.STATE_ENDED -> {
                        p.seekTo(0L)
                        p.play()
                        note = "playing"
                    }
                    else -> {
                        p.play()
                        note = "playing"
                    }
                }
                debugLine.text = "tap $note"
            }
        }
        root.addView(
            playerView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        debugLine = TextView(this)
        debugLine.setTextColor(Color.rgb(0x79, 0xff, 0xb0))
        debugLine.setBackgroundColor(Color.argb(190, 0, 0, 0))
        debugLine.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        debugLine.typeface = android.graphics.Typeface.MONOSPACE
        debugLine.setPadding(dp(6), dp(2), dp(6), dp(2))
        debugLine.maxLines = 3
        debugLine.ellipsize = TextUtils.TruncateAt.END
        debugLine.textDirection = View.TEXT_DIRECTION_LTR
        debugLine.textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        debugLine.visibility = View.GONE
        root.addView(
            debugLine,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            )
        )

        setContentView(root)
    }

    /* ---------- the bridge the page calls ---------- */

    private inner class Bridge {

        /** Returns "ok" when the shell takes the URL, "reject" when it will not. */
        @JavascriptInterface
        fun play(url: String?, headersJson: String?): String {
            if (url.isNullOrBlank() || !url.startsWith("http")) return "reject"
            val headers = parseHeaders(headersJson)
            runOnUiThread { startNative(url, headers) }
            return "ok"
        }

        @JavascriptInterface
        fun stop() {
            runOnUiThread { stopNative() }
        }

        @JavascriptInterface
        fun toggle() {
            runOnUiThread {
                val p = exo ?: return@runOnUiThread
                if (p.isPlaying) p.pause() else p.play()
            }
        }

        /** The page's own state line, shown over the video as well. */
        @JavascriptInterface
        fun debug(text: String?) {
            runOnUiThread {
                val line = text ?: ""
                if (playerView.visibility == View.VISIBLE) {
                    debugLine.text = line
                    debugLine.visibility = if (line.isEmpty()) View.GONE else View.VISIBLE
                }
            }
        }

        @JavascriptInterface
        fun exitApp() {
            runOnUiThread { finish() }
        }

        /** 'phone' or 'tv': the page types with a real field on one and its
         *  on-screen keypad on the other. */
        @JavascriptInterface
        fun device(): String = "phone"

        @JavascriptInterface
        fun showKeyboard(on: Boolean) {
            runOnUiThread {
                val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                if (on) {
                    imm.showSoftInput(web, InputMethodManager.SHOW_IMPLICIT)
                } else {
                    imm.hideSoftInputFromWindow(web.windowToken, 0)
                }
            }
        }
    }

    private fun parseHeaders(json: String?): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        if (json.isNullOrBlank()) return out
        try {
            val obj = JSONObject(json)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = obj.optString(k, "")
                if (k.isBlank() || v.isBlank()) continue
                val lower = k.lowercase()
                if (lower in BLOCKED_HEADERS) continue
                if (k.contains('\n') || k.contains('\r') || v.contains('\n') || v.contains('\r')) continue
                out[k] = v
            }
        } catch (e: Exception) {
            // bad JSON: play with the default headers only
        }
        return out
    }

    /* ---------- ExoPlayer ---------- */

    private fun ensurePlayer(): ExoPlayer {
        exo?.let { return it }

        val player = ExoPlayer.Builder(this).build()
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                when (state) {
                    Player.STATE_BUFFERING -> nativeNote("buffering")
                    Player.STATE_READY -> nativeNote(if (player.playWhenReady) "playing" else "ready")
                    Player.STATE_ENDED -> nativeNote("ended")
                    else -> Unit
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) nativeNote("playing")
            }

            override fun onPlayerError(error: PlaybackException) {
                hideVideo()
                val code = error.errorCodeName.replace("ERROR_CODE_", "")
                val cause = error.cause?.message
                nativeError(if (cause.isNullOrBlank()) code else code + ": " + cause)
            }
        })
        playerView.player = player
        exo = player
        return player
    }

    private fun startNative(url: String, headers: Map<String, String>) {
        val player = ensurePlayer()
        var ua = UA_DESKTOP
        val extra = LinkedHashMap<String, String>()
        for ((k, v) in headers) {
            if (k.equals("User-Agent", ignoreCase = true)) {
                if (v.isNotBlank()) ua = v
            } else {
                extra[k] = v
            }
        }
        try {
            val http = DefaultHttpDataSource.Factory()
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(15000)
                .setReadTimeoutMs(20000)
                .setUserAgent(ua)
            if (extra.isNotEmpty()) http.setDefaultRequestProperties(extra)
            val factory = DefaultMediaSourceFactory(http)
            player.setMediaSource(factory.createMediaSource(MediaItem.fromUri(url)))
            playerView.visibility = View.VISIBLE
            debugLine.text = "android open"
            debugLine.visibility = View.VISIBLE
            player.prepare()
            player.playWhenReady = true
        } catch (e: Exception) {
            hideVideo()
            nativeError("open")
        }
    }

    private fun stopNative() {
        exo?.let { player ->
            try {
                player.stop()
            } catch (e: Exception) {
                // already stopped
            }
            try {
                player.clearMediaItems()
            } catch (e: Exception) {
                // nothing loaded
            }
        }
        hideVideo()
    }

    private fun hideVideo() {
        playerView.visibility = View.GONE
        debugLine.visibility = View.GONE
    }

    /* ---------- talking to the page ---------- */

    private fun js(code: String) {
        runOnUiThread {
            try {
                web.evaluateJavascript(code, null)
            } catch (e: Exception) {
                // the page is not there yet
            }
        }
    }

    private fun nativeNote(state: String) {
        debugLine.text = "android $state"
        js("window.Player && window.Player.nativeNote(${jsString(state)})")
    }

    private fun nativeError(code: String) {
        val short = if (code.length > 80) code.substring(0, 80) else code
        js("window.Player && window.Player.nativeError(${jsString(short)})")
    }

    private fun jsString(value: String): String {
        val out = StringBuilder("\"")
        for (ch in value) {
            when (ch) {
                '"' -> out.append("\\\"")
                '\\' -> out.append("\\\\")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                else -> if (ch.code < 0x20) out.append(' ') else out.append(ch)
            }
        }
        return out.append('"').toString()
    }

    /* ---------- keys ---------- */

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) goBack()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    /**
     * One screen up per back; on the accounts screen the shell closes the app.
     */
    private fun goBack() {
        try {
            web.evaluateJavascript(
                "(function(){try{if(window.KoraApp&&KoraApp.goBack){KoraApp.goBack();" +
                    "return (KoraApp.state&&KoraApp.state.screen==='accounts')?'exit':'ok';}}" +
                    "catch(e){}return 'exit';})()"
            ) { result ->
                if (result == null || result == "null" || result.contains("exit")) finish()
            }
        } catch (e: Exception) {
            finish()
        }
    }

    /* ---------- window ---------- */

    @Suppress("DEPRECATION")
    private fun immersive() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.let { controller ->
                controller.hide(WindowInsets.Type.systemBars())
                controller.systemBarsBehavior =
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            window.decorView.systemUiVisibility =
                View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) immersive()
    }

    override fun onDestroy() {
        try {
            exo?.release()
        } catch (e: Exception) {
            // already gone
        }
        exo = null
        try {
            web.destroy()
        } catch (e: Exception) {
            // already gone
        }
        super.onDestroy()
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density + 0.5f).toInt()
}
