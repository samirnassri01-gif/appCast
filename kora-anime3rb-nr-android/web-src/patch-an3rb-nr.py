#!/usr/bin/env python3
"""«أنمي 3رب» Android assets.

The app sources are the TV app's (kora-anime3rb-nr-tv/):
  - js/anime3rb.js and js/api.js ship in web-src/*.gz of this folder;
  - js/app.js is the Movizland (kora-movizland-android) app.js, verified by
    sha256 and then turned into this app's by the same edits as the TV copy;
  - player.js / MainActivity.kt are kora-iptv-android's, with the package
    renamed by the workflow, plus the seek bridge added here (same as
    Movizland's patch-moviz.py)."""
import hashlib
import pathlib
import sys

root = pathlib.Path(__file__).resolve().parent.parent  # kora-anime3rb-nr-android

MOVIZ_APP_SHA = '0c2cf5292de9f7d0e2d0065148dfa9271c14ce24800345b5c1a0ceb98c27f51a'


def patch(rel, old, new):
    p = root / rel
    s = p.read_text(encoding='utf-8')
    if new in s:
        return
    n = s.count(old)
    if n != 1:
        sys.exit('patch-an3rb-nr: anchor found %d times in %s' % (n, rel))
    p.write_text(s.replace(old, new, 1), encoding='utf-8')


def patch_app():
    p = root / 'app/src/main/assets/js/app.js'
    s = p.read_text(encoding='utf-8')
    sha = hashlib.sha256(s.encode('utf-8')).hexdigest()
    if sha != MOVIZ_APP_SHA:
        sys.exit('patch-an3rb-nr: app.js sha %s is not the expected Movizland app.js' % sha)

    def rep(old, new):
        nonlocal s
        n = s.count(old)
        if n < 1:
            sys.exit('patch-an3rb-nr: app.js anchor missing: %s' % old[:60])
        s = s.replace(old, new)

    rep("        var pre = err.shows ? 'موفيزلاند: ' : '';",
        "        var pre = err.shows ? 'أنمي 3رب: ' : '';\n        if (err.kind === 'blocked') { return pre + 'الموقع حجب مؤقتا (Cloudflare) — جرب بعد شوية'; }\n        if (err.kind === 'noserver') { return pre + 'ما لقيناش مشغل فهاد الحلقة'; }")
    rep("""    function itemSub(item) {
        var bits = [];
        if (item.kind === 'series') { bits.push('مسلسل'); }""",
        """    function itemSub(item) {
        var bits = [];
        if (item.sub) { bits.push(item.sub); }
        if (item.kind === 'series') { bits.push('أنمي'); }""")
    rep("""        var acc = state.account;
        dbg('open ' + item.name);
        if (acc.shows) {""",
        """        var acc = state.account;
        dbg('open ' + item.name);
        if (item.kind === 'episode') {
            var epRec = { id: item.id, name: (item.name || '') + (item.sub ? ' · ' + item.sub : ''), icon: item.icon || '', season: 0, ep: '' };
            playShowEpisode(epRec, { show: item, list: [epRec], index: 0, returnTo: returnTo || state.screen });
            return;
        }
        if (acc.shows) {""")
    rep("if (els.epTitle) { els.epTitle.textContent = show.name || 'سيرفرات'; }",
        "if (els.epTitle) { els.epTitle.textContent = show.name || 'الحلقات'; }")
    rep("els.epCount.textContent = state.episodes.shown + ' / ' + state.episodes.total + ' سيرفر';",
        "els.epCount.textContent = state.episodes.shown + ' / ' + state.episodes.total + ' حلقة';")
    rep("els.epCount.textContent = state.episodes.total + ' سيرفر';",
        "els.epCount.textContent = state.episodes.total + ' حلقة';")
    rep("els.epList.appendChild(moreRow('more-episodes', 'زيد · باقي ' + (total - state.episodes.shown) + ' سيرفر'));",
        "els.epList.appendChild(moreRow('more-episodes', 'زيد · باقي ' + (total - state.episodes.shown) + ' حلقة'));")
    rep("if (els.playerSub) { els.playerSub.textContent = 'جاري تحضير السيرفرات…'; }",
        "if (els.playerSub) { els.playerSub.textContent = 'جاري تحضير جودات الحلقة…'; }")
    rep("dbg('shows aso ' + ep.id);", "dbg('show ' + ep.id);")
    rep("dbg('aso mirrors ' + res.mirrors.length);", "dbg('sources ' + res.mirrors.length);")
    rep("if (els.playerSub) { els.playerSub.textContent = 'سيرفر الموقع — مشغّل الصفحة'; }",
        "if (els.playerSub) { els.playerSub.textContent = 'مشغّل الموقع'; }")
    rep("if (els.playerSub) { els.playerSub.textContent = 'سيرفر ' + (i + 1) + '/' + mirrors.length + ' · ' + kind; }",
        "if (els.playerSub) { els.playerSub.textContent = 'رابط ' + (i + 1) + '/' + mirrors.length + ' · ' + kind; }")
    rep("""        dbg('auth ' + a.id);
        showOverlay('جاري الدخول…', null);
        Api.auth(a, function (err, info) {""",
        """        dbg('auth ' + a.id);
        showOverlay('جاري الدخول…', null);
        var warmApi = global.ShowsApi;
        if (warmApi && warmApi.setProgress) {
            warmApi.setProgress(function (stage, text) {
                if (!state.overlay.open || state.overlay.retry) { return; }
                if (!els.overlayText) { return; }
                if (stage === 'warm') { els.overlayText.textContent = text || 'جاري فتح الموقع…'; }
                else { els.overlayText.textContent = 'جاري الدخول…'; }
            });
        }
        Api.auth(a, function (err, info) {""")
    rep("""            if (err) {
                showOverlay('ما قدرناش ندخلو للمصدر ' + a.name + ' — ' + errText(err), function () {""",
        """            if (err) {
                dbg('auth error ' + errText(err) + (err.diag ? ' · ' + err.diag : ''));
                showOverlay('ما قدرناش ندخلو للمصدر ' + a.name + ' — ' + errText(err), function () {""")
    rep("                dbg('categories error ' + errText(err));",
        "                dbg('categories error ' + errText(err) + (err && err.diag ? ' · ' + err.diag : ''));")
    rep("""        showAccounts();
    }

    if (document.readyState === 'loading') {""",
        """        showAccounts();
        /* warm the site's Cloudflare clearance in a hidden frame while the
         * source screen is up (anime3rb.js warm-up) */
        if (global.ShowsApi && global.ShowsApi.warmup) {
            try { global.ShowsApi.warmup(function () {}); } catch (ew) { /* ignore */ }
        }
    }

    if (document.readyState === 'loading') {""")
    s = s.replace('موفيزلاند', 'أنمي 3رب')
    p.write_text(s, encoding='utf-8')


patch_app()

# 1. player.js (the Android ladder): Player.seek(), through the shell's seekBy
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

# 2. MainActivity.kt (generated from kora-iptv-android's shell): seekBy bridge
patch(
    'app/src/main/java/com/anime3rb/nr/MainActivity.kt',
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

print('patch-an3rb-nr: ok')
