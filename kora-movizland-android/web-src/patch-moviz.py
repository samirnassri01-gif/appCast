#!/usr/bin/env python3
"""25 Dec Movizland updates, applied to the unpacked Android assets:
seek +/-10 s on LEFT/RIGHT, the OK pause hint line, the hud-hint element,
and the Android shell's seek bridge (AndroidPlayer.seekBy)."""
import pathlib
import sys

root = pathlib.Path(__file__).resolve().parent.parent  # kora-movizland-android


def patch(rel, old, new):
    p = root / rel
    s = p.read_text(encoding='utf-8')
    if new in s:
        return
    n = s.count(old)
    if n != 1:
        sys.exit('patch-moviz: anchor found %d times in %s' % (n, rel))
    p.write_text(s.replace(old, new, 1), encoding='utf-8')


# 1. app.js: hud-hint flash line on the player screen
patch(
    'app/src/main/assets/js/app.js',
    '    function showPlayerHint(ms) {',
    '''    function flashHint(text) {
        try {
            var el = document.getElementById('hud-hint');
            if (el) { el.textContent = text; }
        } catch (e) { /* ignore */ }
        showPlayerHint(HINT_MS);
    }

    function showPlayerHint(ms) {''',
)

# 2. app.js: LEFT/RIGHT seek +/-10 s in the player key handler
patch(
    'app/src/main/assets/js/app.js',
    '''                } else if (code === KEY.UP) {
                    zap(-1);
                } else if (code === KEY.DOWN) {
                    zap(1);
                }''',
    '''                } else if (code === KEY.UP) {
                    zap(-1);
                } else if (code === KEY.DOWN) {
                    zap(1);
                } else if (code === KEY.LEFT || code === KEY.REWIND) {
                    Player.seek(-10);
                    flashHint('\u23ea 10 \u062b\u0648\u0627\u0646\u064a');
                } else if (code === KEY.RIGHT || code === KEY.FORWARD) {
                    Player.seek(10);
                    flashHint('\u23e9 10 \u062b\u0648\u0627\u0646\u064a');
                }''',
)

# 3. app.css: the hud-hint line style
patch(
    'app/src/main/assets/css/app.css',
    '.row .ptext .name { text-align: right; }',
    '''.row .ptext .name { text-align: right; }

.hud-hint {
    margin-top: 0.6vmin;
    font-size: 0.75em;
    color: #ffd54a;
    font-weight: 700;
    min-height: 1.2em;
}''',
)

# 4. index.html: the hud-hint element and the new player hint line
patch(
    'app/src/main/assets/index.html',
    '''            <div id="player-sub" class="player-sub"></div>
        </div>''',
    '''            <div id="player-sub" class="player-sub"></div>
            <div id="hud-hint" class="hud-hint"></div>
        </div>''',
)
patch(
    'app/src/main/assets/index.html',
    'OK \u0625\u064a\u0642\u0627\u0641/\u062a\u0634\u063a\u064a\u0644 \u00b7 \u25b2\u25bc \u0627\u0644\u0639\u0631\u0636 \u0627\u0644\u0633\u0627\u0628\u0642/\u0627\u0644\u062a\u0627\u0644\u064a \u00b7 \u0631\u062c\u0648\u0639 \u0644\u0644\u0627\u0626\u062d\u0629',
    'OK \u0625\u064a\u0642\u0627\u0641/\u062a\u0634\u063a\u064a\u0644 \u00b7 \u25c0\u25b6 \u00b110 \u062b\u0648\u0627\u0646\u064a \u00b7 \u25b2\u25bc \u0627\u0644\u0639\u0631\u0636 \u0627\u0644\u0633\u0627\u0628\u0642/\u0627\u0644\u062a\u0627\u0644\u064a \u00b7 \u0631\u062c\u0648\u0639 \u0644\u0644\u0627\u0626\u062d\u0629',
)

# 5. player.js (the Android ladder): Player.seek(), through the shell's seekBy
patch(
    'app/src/main/assets/js/player.js',
    '''        state: function () { return stateText; },
        current: function () { return current; },
        hasAvplay: hasAvplay,''',
    '''        seek: function (deltaSec) {
            if (!current) { return; }
            if (current.tier === 'android' && hasAndroid()) {
                try {
                    if (typeof global.AndroidPlayer.seekBy === 'function') {
                        global.AndroidPlayer.seekBy(Math.round(deltaSec * 1000));
                    }
                } catch (e0) { /* shell gone */ }
                return;
            }
            if (current.tier === 'avplay' && hasAvplay()) {
                try {
                    if (webapis.avplay.getState() !== 'PLAYING' && webapis.avplay.getState() !== 'PAUSED') { return; }
                    var dur = 0, cur = 0;
                    try { dur = webapis.avplay.getDuration(); cur = webapis.avplay.getCurrentTime(); } catch (e1) {}
                    if (!dur || dur <= 0) { return; }
                    var t = cur + deltaSec * 1000;
                    if (t < 0) { t = 0; }
                    if (t > dur - 1000) { t = dur - 1000; }
                    webapis.avplay.seekTo(Math.round(t), function () {}, function () {});
                } catch (e2) { /* ignore */ }
                return;
            }
            if (videoEl) {
                try {
                    var d = videoEl.duration;
                    var nt = (videoEl.currentTime || 0) + deltaSec;
                    if (nt < 0) { nt = 0; }
                    if (d && isFinite(d) && nt > d - 1) { nt = d - 1; }
                    videoEl.currentTime = nt;
                } catch (e3) { /* ignore */ }
            }
        },

        state: function () { return stateText; },
        current: function () { return current; },
        hasAvplay: hasAvplay,''',
)

# 6. MainActivity.kt (generated from kora-iptv-android's shell): seekBy bridge
patch(
    'app/src/main/java/com/movizland/tv/MainActivity.kt',
    '''        @JavascriptInterface
        fun toggle() {
            runOnUiThread {
                val p = exo ?: return@runOnUiThread
                if (p.isPlaying) p.pause() else p.play()
            }
        }''',
    '''        @JavascriptInterface
        fun toggle() {
            runOnUiThread {
                val p = exo ?: return@runOnUiThread
                if (p.isPlaying) p.pause() else p.play()
            }
        }

        /* Seek by deltaMs milliseconds (negative rewinds, positive forwards):
         * the page's LEFT/RIGHT (+/-10 s) keys call this. Clamped to the media. */
        @JavascriptInterface
        fun seekBy(deltaMs: Int) {
            runOnUiThread {
                val p = exo ?: return@runOnUiThread
                val dur = p.duration
                var t = p.currentPosition + deltaMs.toLong()
                if (t < 0L) t = 0L
                if (dur > 0L && t > dur - 1000L) t = dur - 1000L
                if (t < 0L) t = 0L
                p.seekTo(t)
                debugLine.text = "seek " + (if (deltaMs < 0) "-" else "+") + (Math.abs(deltaMs) / 1000) + "s"
            }
        }''',
)

print('patch-moviz: ok')
