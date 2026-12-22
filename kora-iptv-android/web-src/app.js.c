            if (state.screen === 'search') { updateSearchResults(); syncZones(); }
        });
    }

    function searchPool() {
        var c = cache();
        if (c.all) { return c.all; }
        var out = [];
        var seen = {};
        for (var id in c.catStreams) {
            if (!Object.prototype.hasOwnProperty.call(c.catStreams, id)) { continue; }
            var arr = c.catStreams[id];
            for (var i = 0; i < arr.length; i++) {
                if (!seen[arr[i].id]) {
                    seen[arr[i].id] = 1;
                    out.push(arr[i]);
                }
            }
        }
        return out;
    }

    function updateSearchResults() {
        var q = state.search.query || '';
        clear(els.searchResults);
        state.search.results = [];
        var c = cache();
        var loading = (c.allState === 'loading');
        state.search.loading = loading;
        if (!q.replace(/\s+/g, '')) {
            setStatus(els.searchStatus, loading ? 'جاري تحميل قائمة القنوات…' : '');
            return;
        }
        if (state.account && state.account.drama) {
            if (state.search.timer) { clearTimeout(state.search.timer); }
            var seq = (state.search.seq || 0) + 1;
            state.search.seq = seq;
            state.search.loading = true;
            setStatus(els.searchStatus, 'جاري البحث…');
            state.search.timer = setTimeout(function () {
                var D = global.DramaApi;
                if (!D) { return; }
                D.search(q, function (err, list) {
                    if (state.search.seq !== seq || state.screen !== 'search') { return; }
                    state.search.loading = false;
                    if (err) { setStatus(els.searchStatus, 'ما قدرناش نقلبو — ' + errText(err), true); return; }
                    state.search.results = list;
                    clear(els.searchResults);
                    for (var di = 0; di < list.length; di++) {
                        els.searchResults.appendChild(channelRow(list[di], di, 'sr'));
                    }
                    setStatus(els.searchStatus, list.length + ' نتيجة');
                    dbg('search "' + q + '" · ' + list.length);
                    syncZones();
                });
            }, 350);
            return;
        }
        var res = Api.filterStreams(searchPool(), q, SEARCH_LIMIT);
        state.search.results = res;
        for (var i = 0; i < res.length; i++) {
            els.searchResults.appendChild(channelRow(res[i], i, 'sr'));
        }
        var msg = res.length + ' نتيجة';
        if (res.length >= SEARCH_LIMIT) { msg += ' (أول ' + SEARCH_LIMIT + ')'; }
        if (loading) { msg += ' · جاري تحميل الباقي…'; }
        if (c.allState === 'failed') { msg += ' · غير القنوات اللي تحملو'; }
        setStatus(els.searchStatus, msg);
        dbg('search "' + q + '" · ' + res.length);
    }

    function pressKey(ch) {
        var q = state.search.query || '';
        if (ch === 'del') { q = q.substring(0, q.length - 1); }
        else if (ch === 'clear') { q = ''; }
        else if (ch) { q += ch; }
        state.search.query = q;
        if (els.searchEcho) { els.searchEcho.textContent = q; }
        updateSearchResults();
        syncZones();
    }

    function clearSearch() {
        state.search.query = '';
        if (els.searchEcho) { els.searchEcho.textContent = ''; }
        updateSearchResults();
        syncZones();
        dbg('search cleared');
    }

    function hidePhoneKeyboard() {
        try {
            if (global.AndroidPlayer && global.AndroidPlayer.showKeyboard) {
                global.AndroidPlayer.showKeyboard(false);
            }
        } catch (e) { /* not the Android shell */ }
    }

    /* The Android shell's real text field in the search screen. */
    function setSearchQuery(q) {
        state.search.query = String(q || '');
        if (els.searchEcho) { els.searchEcho.textContent = state.search.query; }
        updateSearchResults();
        syncZones();
    }

    function openSearch() {
        showScreen('search');
        state.search.query = '';
        state.search.results = [];
        if (els.searchEcho) { els.searchEcho.textContent = ''; }
        var inp = document.getElementById('search-input');
        if (inp) { inp.value = ''; }
        clear(els.searchResults);
        var c = cache();
        state.search.loading = (c.allState === 'loading');
        setStatus(els.searchStatus, state.search.loading ? 'جاري تحميل قائمة القنوات…' : '');
        setZones([
            { kind: 'bar', els: topbarButtons('screen-search') },
            { kind: 'grid', rows: kbRows() },
            { kind: 'list', els: [] }
        ], 1, 0, 0);
        dbg('search · ' + state.account.id);
        ensureAllStreams();
    }

    function runSearchNow() {
        updateSearchResults();
        var zones = buildZones();
        if (zones.length > 2 && zones[2].els.length) {
            setZones(zones, 2, 0, 0);
        } else {
            if (!state.search.query.replace(/\s+/g, '')) {
                setStatus(els.searchStatus, 'كتب شي كلمة فالكلافي');
            } else if (!state.search.results.length) {
                setStatus(els.searchStatus, state.search.loading ? 'جاري تحميل قائمة القنوات…' : 'ما لقيناش نتائج');
            }
            syncZones();
        }
        dbg('search run "' + (state.search.query || '') + '" · ' + state.search.results.length);
    }

    /* ---------- player ---------- */

    function onPlayerState(text) {
        if (state.screen === 'player' && els.playerSub) {
            els.playerSub.textContent = text;
        }
        dbg('player ' + text);
    }

    function playerFailed() {
        if (state.screen === 'player' && els.playerSub) {
            els.playerSub.textContent = 'ما قدرناش نشغلو هاد القناة — إلا كان الحساب عامر بدّل الحساب، ولا جرب قناة أخرى. رجوع كيرجعك.';
        }
    }


    function findDramaRaw(id) {
        var c = cache();
        var buckets = [];
        if (c && c.catStreams) {
            for (var k in c.catStreams) {
                if (Object.prototype.hasOwnProperty.call(c.catStreams, k)) { buckets.push(c.catStreams[k]); }
            }
        }
        if (c && c.all) { buckets.push(c.all); }
        buckets.push(state.channels || []);
        buckets.push(state.search.results || []);
        buckets.push(state.favList || []);
        for (var bi = 0; bi < buckets.length; bi++) {
            var arr = buckets[bi] || [];
            for (var i = 0; i < arr.length; i++) {
                if (arr[i] && String(arr[i].id) === String(id) && arr[i].raw) { return arr[i].raw; }
            }
        }
        if (state.favs && state.favs[String(id)] && state.favs[String(id)].raw) { return state.favs[String(id)].raw; }
        return null;
    }

    function startChannelPlayback(ch) {
        if (state.account && state.account.drama) {
            var D = global.DramaApi;
            if (!D) { playerFailed(); return; }
            var raw = ch.raw || findDramaRaw(ch.id);
            if (!raw) { playerFailed(); return; }
            if (els.playerSub) { els.playerSub.textContent = 'جاري تحضير الرابط…'; }
            dbg('drama resolve ' + (ch.name || ch.id));
            D.resolve(raw, function (err, res) {
                if (state.screen !== 'player') { return; }
                if (err || !res || !res.url) { playerFailed(); return; }
                if (els.playerSub) { els.playerSub.textContent = 'Drama Live'; }
                var fmt = /\.ts(\?|$)/i.test(res.url) ? 'ts' : 'm3u8';
                var entries = [
                    { tier: 'avplay', url: res.url, format: fmt, userAgent: res.userAgent || '', headers: res.headers || {} },
                    { tier: 'html5', url: res.url, format: fmt, headers: res.headers || {} }
                ];
                Player.play(entries, playerFailed);
            });
            return;
        }
        Player.play(Api.playLadder(state.account, ch.id), playerFailed);
    }

    function playChannel(ch, list, index, returnTo) {
        if (!ch) { return; }
        state.player.list = list || [ch];
        state.player.index = (typeof index === 'number' && index >= 0) ? index : 0;
        state.player.returnTo = returnTo || 'categories';
        showScreen('player');
        if (els.playerTitle) { els.playerTitle.textContent = ch.name || ('#' + ch.id); }
        if (els.playerSub) { els.playerSub.textContent = ''; }
        dbg('play ' + (ch.name || ch.id));
        startChannelPlayback(ch);
    }

    function zap(delta) {
        var list = state.player.list;
        if (!list || !list.length) { return; }
        var n = list.length;
        var idx = ((state.player.index + delta) % n + n) % n;
        state.player.index = idx;
        var ch = list[idx];
        if (!ch) { return; }
        if (els.playerTitle) { els.playerTitle.textContent = ch.name || ('#' + ch.id); }
        if (els.playerSub) { els.playerSub.textContent = ''; }
        dbg('zap ' + (ch.name || ch.id));
        startChannelPlayback(ch);
    }

    function leavePlayer() {
        Player.stop();
        var to = state.player.returnTo || 'categories';
        var idx = state.player.index;
        if (to === 'channels') {
            showScreen('channels');
            renderChannels(idx);
        } else if (to === 'fav') {
            showScreen('fav');
            renderFavourites(idx);
        } else if (to === 'search') {
            showScreen('search');
            updateSearchResults();
            var zones = buildZones();
            var zi = (zones.length > 2 && zones[2].els.length) ? 2 : 1;
            setZones(zones, zi, 0, 0);
        } else {
            showScreen('categories');
            renderCategories();
        }
    }

    /* ---------- actions & back ---------- */

    function activate() {
        syncZones();
        if (state.overlay.open) {
            if (state.overlay.retry) { retryOverlay(); }
            return;
        }
        var z = focus.zones[focus.zi];
        var node = focusNode(z);
        if (!node) { return; }
        var action = node.getAttribute('data-action');
        switch (action) {
        case 'account':
            return chooseAccount(node.getAttribute('data-id'));
        case 'more-channels':
            return moreChannels();
        case 'more-cats':
            return moreCategories();
        case 'category':
            if (focus.zi === 1) { state.catIndex = focus.i; }
            return openCategory(node.getAttribute('data-id'), node.getAttribute('data-name'));
        case 'channel': {
            var at = channelAt(node);
            if (at && at.list[at.index]) {
                return playChannel(at.list[at.index], at.list, at.index, state.screen);
            }
            return;
        }
        case 'open-search':
            return openSearch();
        case 'open-fav':
            return openFavourites();
        case 'open-accounts':
            return showAccounts();
        case 'back':
            return goBack();
        case 'search-run':
            return runSearchNow();
        case 'search-clear':
            return clearSearch();
        case 'key':
            return pressKey(node.getAttribute('data-key'));
        default:
            return;
        }
    }

    function onRightKey() {
        if (state.screen === 'channels' || state.screen === 'fav' || state.screen === 'search') {
            var z = focus.zones[focus.zi];
            if (z && z.kind === 'list') {
                var node = focusNode(z);
                if (node && node.getAttribute('data-action') === 'channel') { toggleFavRow(node); }
            }
        }
    }

    function goBack() {
        hidePhoneKeyboard();
        if (state.overlay.open) { cancelOverlay(); return; }
        switch (state.screen) {
        case 'player':
            leavePlayer();
            return;
        case 'channels':
        case 'fav':
        case 'search':
            showScreen('categories');
            if (cache().categories) { renderCategories(); } else { loadCategories(false); }
            return;
        case 'categories':
            showAccounts();
            return;
        case 'accounts':
            exitApp();
            return;
        default:
            return;
        }
    }

    function exitApp() {
        try {
            if (typeof tizen !== 'undefined' && tizen.application) {
                tizen.application.getCurrentApplication().exit();
                return;
            }
        } catch (e) { /* not a TV */ }
        try {
            if (global.AndroidPlayer && global.AndroidPlayer.exitApp) {
                global.AndroidPlayer.exitApp();
                return;
            }
        } catch (e2) { /* not the Android shell */ }
        dbg('exit');
    }

    /* ---------- keys ---------- */

    function onKeyDown(event) {
        try {
            onKeyDownInner(event);
        } catch (e) {
            fatal(e);
        }
    }

    function onKeyDownInner(event) {
        var code = event.keyCode;

        if (state.overlay.open) {
            if (code === KEY.ENTER) {
                if (state.overlay.retry) { retryOverlay(); }
            } else if (code === KEY.BACK || code === KEY.BACK2) {
                cancelOverlay();
            }
            if (event.preventDefault) { event.preventDefault(); }
            return;
        }

        if (state.screen === 'player') {
            if (code === KEY.ENTER || code === KEY.PLAY || code === KEY.PAUSE || code === KEY.MEDIA_PLAY_PAUSE) {
                Player.toggle();
            } else if (code === KEY.UP) {
                zap(-1);
            } else if (code === KEY.DOWN) {
                zap(1);
            } else if (code === KEY.BACK || code === KEY.BACK2 || code === KEY.STOP) {
                leavePlayer();
            }
            if (event.preventDefault) { event.preventDefault(); }
            return;
        }

        if (state.screen === 'search') {
            if (code >= 48 && code <= 57) {
                pressKey(String.fromCharCode(code));
                if (event.preventDefault) { event.preventDefault(); }
                return;
            }
            if (code >= 65 && code <= 90) {
                pressKey(String.fromCharCode(code).toLowerCase());
                if (event.preventDefault) { event.preventDefault(); }
                return;
            }
            if (code === 32) {
                pressKey(' ');
                if (event.preventDefault) { event.preventDefault(); }
                return;
            }
            if (code === 8) {
                pressKey('del');
                if (event.preventDefault) { event.preventDefault(); }
                return;
            }
        }

        syncZones();
        switch (code) {
        case KEY.LEFT:
            moveFocus('left');
            break;
        case KEY.RIGHT:
            onRightKey();
            moveFocus('right');
            break;
        case KEY.UP:
            moveFocus('up');
            break;
        case KEY.DOWN:
            moveFocus('down');
            break;
        case KEY.ENTER:
            activate();
            break;
        case KEY.BACK:
        case KEY.BACK2:
            goBack();
            break;
        default:
            return;
        }
        if (event.preventDefault) { event.preventDefault(); }
    }

    function registerTvKeys() {
        if (typeof tizen === 'undefined' || !tizen.tvinputdevice) { return; }
        var keys = ['MediaPlayPause', 'MediaPlay', 'MediaPause', 'MediaStop', 'MediaRewind', 'MediaFastForward'];
        for (var i = 0; i < keys.length; i++) {
            try { tizen.tvinputdevice.registerKey(keys[i]); } catch (e) { /* already registered */ }
        }
    }

    /* ---------- boot ---------- */

    function boot() {
        els = {
            dbg: $('dbg'),
            accountList: $('account-list'),
            catAccount: $('cat-account'),
            catStatus: $('cat-status'),
            catList: $('cat-list'),
            chTitle: $('ch-title'),
            chCount: $('ch-count'),
            chStatus: $('ch-status'),
            chList: $('ch-list'),
            favCount: $('fav-count'),
            favStatus: $('fav-status'),
            favList: $('fav-list'),
            searchEcho: $('search-echo'),
            kb: $('kb'),
            searchStatus: $('search-status'),
            searchResults: $('search-results'),
            playerStage: $('player-stage'),
            playerTitle: $('player-title'),
            playerSub: $('player-sub'),
            overlay: $('overlay'),
            overlayText: $('overlay-text'),
            overlayBtn: $('overlay-btn')
        };
        buildKeyboard();
        registerTvKeys();
        Player.init(els.playerStage, onPlayerState);
        document.addEventListener('keydown', onKeyDown, false);
        try {
            if (global.addEventListener) {
                global.addEventListener('error', function (ev) {
                    var msg = (ev && ev.message) ? ev.message : (ev && ev.error ? ev.error : 'خطأ');
                    fatal(msg);
                }, false);
                global.addEventListener('unhandledrejection', function (ev) {
                    var r = ev && ev.reason;
                    fatal(r && r.message ? r.message : r);
                }, false);
            }
        } catch (e1) { /* no window events here */ }
        showAccounts();
    }

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', boot, false);
    } else {
        boot();
    }

    global.KoraApp = {
        state: state,
        activateAccount: chooseAccount,
        openCategory: openCategory,
        openSearch: openSearch,
        openFavourites: openFavourites,
        showAccounts: showAccounts,
        moreChannels: moreChannels,
        moreCategories: moreCategories,
        goBack: goBack,
        setSearchQuery: setSearchQuery,
        /* the Android shell's touch layer drives the same focus + activate */
        _test: {
            focus: focus,
            buildZones: buildZones,
            paintFocus: paintFocus,
            syncZones: syncZones,
            activate: activate,
            toggleFavRow: toggleFavRow,
            pressKey: pressKey,
            runSearchNow: runSearchNow,
            setZones: setZones,
            fatal: fatal
        }
    };
}(typeof window !== 'undefined' ? window : (typeof globalThis !== 'undefined' ? globalThis : this)));
