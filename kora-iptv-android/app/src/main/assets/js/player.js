/* player.js - playback ladder for the live channels.
 *
 * The ladder comes in from app.js as an ordered list and each rung is tried
 * until a picture appears:
 *
 *   android - Android only: the shell's native Media3 ExoPlayer takes the URL
 *             through the AndroidPlayer bridge (it plays HLS .m3u8 and MPEG-TS
 *             that the WebView's own <video> cannot). When the shell is there
 *             every rung becomes an ExoPlayer attempt, one per URL: .m3u8
 *             first, then .ts.
 *   avplay  - Samsung's native player (webapis.avplay): M3U8/HLS and MPEG-TS.
 *             Not subject to CORS or WebKit codecs, so it is the first route
 *             on the TV.
 *   html5   - a plain <video> with the same URL, kept for a .ts/mpegts (or a
 *             browser without avplay) when avplay refuses.
 *
 * A rung that never reaches READY/PLAYING in time is declared dead ("stall")
 * and the next rung starts by itself. The state line carries the rung, the
 * format and the state, e.g. "avplay m3u8 playing" or "android m3u8 playing",
 * so one photo of the screen says where playback stopped. The stream address
 * is never printed: it carries the account password. */

(function (global) {
    'use strict';

    var stage = null;
    var onState = function () {};
    var videoEl = null;
    var list = [];
    var at = 0;
    var current = null;
    var stateText = 'idle';
    var failAll = null;
    var watchdog = null;

    var WATCHDOG_MS = (typeof global.__koraWatchdogMs === 'number') ? global.__koraWatchdogMs : 8000;
    /* ExoPlayer on a phone needs longer than avplay on the TV to open a live
     * stream and show the first frame. */
    var ANDROID_WATCHDOG_MS = (typeof global.__koraAndroidWatchdogMs === 'number') ? global.__koraAndroidWatchdogMs : 14000;

    /* The native Android player attempt in flight. The shell calls
     * nativeNote / nativeError back on this object while it plays. */
    var android = { url: '', onFail: null, advanced: true, ready: false };

    function hasAvplay() {
        return typeof webapis !== 'undefined' && webapis && webapis.avplay;
    }

    function hasAndroid() {
        return typeof global.AndroidPlayer !== 'undefined' && global.AndroidPlayer &&
            typeof global.AndroidPlayer.play === 'function';
    }

    function setState(text) {
        stateText = text;
        onState(text, current);
    }

    function pfx(entry) {
        if (!entry) { return '-'; }
        return entry.tier + ' ' + (entry.format || '');
    }

    function stopWatchdog() {
        if (watchdog) {
            clearTimeout(watchdog);
            watchdog = null;
        }
    }

    function armWatchdog(label, isAlive, onStall, ms) {
        stopWatchdog();
        var wait = (typeof ms === 'number') ? ms : WATCHDOG_MS;
        if (!(wait > 0) || typeof setTimeout !== 'function') { return; }
        watchdog = setTimeout(function () {
            watchdog = null;
            if (isAlive()) { return; }
            setState(label + ' stall');
            setTimeout(onStall, 60);
        }, wait);
    }

    /* The TV ladder (avplay / html5) becomes one ExoPlayer attempt per URL,
     * keeping the order and the first copy of each address. */
    function toAndroidLadder(entries) {
        var out = [];
        var seen = {};
        for (var i = 0; i < entries.length; i++) {
            var e = entries[i];
            if (!e || !e.url || seen[e.url]) { continue; }
            seen[e.url] = true;
            var hdrs = {};
            if (e.headers && typeof e.headers === 'object') {
                for (var k in e.headers) {
                    if (Object.prototype.hasOwnProperty.call(e.headers, k)) { hdrs[k] = String(e.headers[k]); }
                }
            }
            if (e.userAgent && !hdrs['User-Agent'] && !hdrs['user-agent']) { hdrs['User-Agent'] = e.userAgent; }
            out.push({ tier: 'android', url: e.url, format: e.format || '', headers: hdrs });
        }
        return out;
    }

    function clearElements() {
        stopWatchdog();
        if (videoEl && videoEl.parentNode) {
            try { videoEl.pause(); } catch (e) { /* not playing */ }
            try { videoEl.removeAttribute('src'); videoEl.load(); } catch (e1) { /* ignore */ }
            videoEl.parentNode.removeChild(videoEl);
        }
        videoEl = null;
        if (stage) {
            while (stage.firstChild) { stage.removeChild(stage.firstChild); }
        }
        if (hasAvplay()) {
            try { webapis.avplay.stop(); } catch (e2) { /* not open */ }
            try { webapis.avplay.close(); } catch (e3) { /* not open */ }
        }
        android.advanced = true;
        android.onFail = null;
        if (hasAndroid()) {
            try { global.AndroidPlayer.stop(); } catch (e4) { /* shell gone */ }
        }
    }

    function next() {
        stopWatchdog();
        at++;
        if (at >= list.length) {
            setState('failed');
            var cb = failAll;
            failAll = null;
            if (cb) { cb(current); }
            return;
        }
        start();
    }

    function start() {
        var entry = list[at];
        if (!entry) { return next(); }
        current = entry;
        clearElements();
        if (entry.tier === 'android') {
            if (!hasAndroid()) { return next(); }
            androidPlay(entry, next);
            return;
        }
        if (entry.tier === 'avplay' && !hasAvplay()) { return next(); }
        if (entry.tier === 'avplay') { avplayPlay(entry, next); return; }
        html5Play(entry, next);
    }

    /* ---------- android (Media3 ExoPlayer in the shell) ---------- */

    function androidPlay(entry, onFail) {
        android = { url: entry.url, onFail: onFail, advanced: false, ready: false };
        setState(pfx(entry) + ' open');
        armWatchdog(pfx(entry), function () { return android.ready || android.advanced; }, function () {
            if (android.ready || android.advanced) { return; }
            android.advanced = true;
            var cb = android.onFail;
            android.onFail = null;
            if (cb) { setTimeout(cb, 60); }
        }, ANDROID_WATCHDOG_MS);

        var answer = '';
        try {
            answer = String(global.AndroidPlayer.play(entry.url, JSON.stringify(entry.headers || {})) || '');
        } catch (e) {
            answer = 'reject';
        }
        if (answer === 'reject') {
            android.advanced = true;
            stopWatchdog();
            setState(pfx(entry) + ' refused');
            setTimeout(onFail, 120);
        }
    }

    /* Called by the Android shell as its player moves on: buffering, ready,
     * playing, ended. Only ready / playing / ended mean the rung is alive. */
    function nativeNote(text) {
        if (!android.url || android.advanced) { return; }
        if (text === 'ready' || text === 'playing' || text === 'ended') {
            android.ready = true;
            stopWatchdog();
        }
        setState(pfx(current) + ' ' + text);
    }

    /* Called by the Android shell when ExoPlayer cannot play the URL: a codec
     * it refuses, an HTTP error, a body that is not video. */
    function nativeError(text) {
        if (!android.url || android.advanced) { return; }
        android.advanced = true;
        stopWatchdog();
        setState(pfx(current) + ' fail' + (text ? ' ' + String(text).substring(0, 48) : ''));
        var cb = android.onFail;
        android.onFail = null;
        if (cb) { setTimeout(cb, 120); }
    }

    /* ---------- avplay ---------- */

    function avplayPlay(entry, onFail) {
        var url = entry.url;
        var p = webapis.avplay;
        var settled = false;
        var alive = false;

        function fail(where, err) {
            if (settled) { return; }
            settled = true;
            alive = true;               /* no stall: this rung answered */
            stopWatchdog();
            setState(pfx(entry) + ' fail ' + where + (err ? ' ' + String(err).substring(0, 40) : ''));
            setTimeout(onFail, 120);
        }

        setState(pfx(entry) + ' open');

        try {
            p.open(url);
        } catch (e) {
            return fail('open', e);
        }

        try {
            if (entry.userAgent && p.setStreamingProperty) {
                p.setStreamingProperty('USER_AGENT', entry.userAgent);
            }
        } catch (eUa) { /* property not supported on this firmware */ }

        try {
            p.setDisplayRect(0, 0, 1920, 1080);
            if (p.setDisplayMethod) { p.setDisplayMethod('PLAYER_DISPLAY_MODE_LETTER_BOX'); }
        } catch (e2) { /* older avplay has no display method setter */ }

        try {
            p.setListener({
                onbufferingstart: function () { setState(pfx(entry) + ' buffering'); },
                onbufferingprogress: function () { /* keep the last state */ },
                onbufferingcomplete: function () { setState(pfx(entry) + ' playing'); },
                oncurrentplaytime: function () { /* live: nothing to show */ },
                onstreamcompleted: function () { setState(pfx(entry) + ' completed'); },
                onerror: function (err) { fail('error', err); },
                onsubtitlechange: function () { /* no subtitles */ },
                ondrmevent: function () { /* no DRM */ },
                onevent: function () { /* avplay event channel */ }
            });
        } catch (e3) { /* listener optional on some firmwares */ }

        setState(pfx(entry) + ' preparing');

        armWatchdog(pfx(entry), function () { return settled || alive; }, function () {
            if (settled || alive) { return; }
            settled = true;
            onFail();
        });

        try {
            p.prepareAsync(function () {
                if (settled) { return; }
                alive = true;
                stopWatchdog();
                setState(pfx(entry) + ' prepared');
                try {
                    p.play();
                    setState(pfx(entry) + ' playing');
                } catch (e4) {
                    fail('play', e4);
                }
            }, function (err) {
                fail('prepare', err);
            });
        } catch (e5) {
            fail('prepare call', e5);
        }
    }

    /* ---------- html5 ---------- */

    function html5Play(entry, onFail) {
        var url = entry.url;
        setState(pfx(entry) + ' loading');
        videoEl = document.createElement('video');
        videoEl.setAttribute('src', url);
        videoEl.setAttribute('playsinline', 'true');
        videoEl.setAttribute('webkit-playsinline', 'true');
        videoEl.setAttribute('autoplay', 'autoplay');
        if (!hasAvplay()) { videoEl.setAttribute('controls', 'controls'); }
        videoEl.style.width = '100%';
        videoEl.style.height = '100%';
        videoEl.style.background = '#000';

        var settled = false;

        function died(why) {
            if (settled) { return; }
            settled = true;
            stopWatchdog();
            setTimeout(onFail, 60, why);
        }

        videoEl.addEventListener('loadeddata', function () {
            if (settled) { return; }
            stopWatchdog();
            setState(pfx(entry) + ' ready');
        }, false);
        videoEl.addEventListener('playing', function () {
            if (settled) { return; }
            stopWatchdog();
            setState(pfx(entry) + ' playing');
        }, false);
        videoEl.addEventListener('error', function () {
            if (!settled) { setState(pfx(entry) + ' error'); }
            died('error');
        }, false);

        armWatchdog(pfx(entry), function () { return settled; }, function () {
            if (settled) { return; }
            settled = true;
            onFail();
        });

        stage.appendChild(videoEl);
        try { videoEl.play(); } catch (e) { /* autoplay policy */ }
    }

    var Player = {
        init: function (stageEl, stateCallback) {
            stage = stageEl;
            onState = stateCallback || function () {};
        },

        /* entries: [{ tier: 'avplay'|'html5', url: '...', format: 'm3u8'|'ts' }]
         * On Android the ladder is turned into native ExoPlayer attempts. */
        play: function (entries, onAllFail) {
            list = entries || [];
            if (hasAndroid()) { list = toAndroidLadder(list); }
            at = 0;
            failAll = onAllFail || null;
            if (!list.length) {
                setState('no source');
                if (failAll) { failAll(null); }
                return;
            }
            start();
        },

        stop: function () {
            list = [];
            at = 0;
            current = null;
            clearElements();
            setState('idle');
        },

        toggle: function () {
            if (!current) { return; }
            if (current.tier === 'android' && hasAndroid()) {
                try { global.AndroidPlayer.toggle(); } catch (e0) { /* shell gone */ }
                return;
            }
            if (current.tier === 'avplay' && hasAvplay()) {
                try {
                    if (webapis.avplay.getState() === 'PLAYING') {
                        webapis.avplay.pause();
                        setState(pfx(current) + ' paused');
                    } else if (webapis.avplay.getState() === 'PAUSED') {
                        webapis.avplay.play();
                        setState(pfx(current) + ' playing');
                    }
                } catch (e) { /* ignore */ }
                return;
            }
            if (videoEl) {
                if (videoEl.paused) {
                    try { videoEl.play(); } catch (e1) { /* ignore */ }
                    setState(pfx(current) + ' playing');
                } else {
                    videoEl.pause();
                    setState(pfx(current) + ' paused');
                }
            }
        },

        state: function () { return stateText; },
        current: function () { return current; },
        hasAvplay: hasAvplay,
        hasAndroid: hasAndroid,
        watchdogMs: WATCHDOG_MS,
        /* the Android shell reports playback here */
        nativeNote: nativeNote,
        nativeError: nativeError
    };

    global.Player = Player;

    if (typeof module !== 'undefined' && module.exports) {
        module.exports = Player;
    }
}(typeof window !== 'undefined' ? window : (typeof globalThis !== 'undefined' ? globalThis : this)));
