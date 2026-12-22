            card.setAttribute('data-action', 'account');
            card.setAttribute('data-id', a.id);
            var head = el('div', 'acc-head');
            head.appendChild(el('span', 'acc-name', a.name));
            if (a.id === Api.DEFAULT_ID) { head.appendChild(el('span', 'badge', 'مقترح')); }
            if (state.account && state.account.id === a.id) { head.appendChild(el('span', 'badge on', 'الحالي')); }
            card.appendChild(head);
            card.appendChild(el('div', 'acc-note', a.note));
            els.accountList.appendChild(card);
            nodes.push(card);
        }
        var want = (state.account && state.account.id) || storageGet(LAST_KEY) || Api.DEFAULT_ID;
        var start = 0;
        for (var k = 0; k < list.length; k++) {
            if (list[k].id === want) { start = k; }
        }
        setZones([{ kind: 'list', els: nodes }], 0, start, 0);
        dbg('accounts ' + list.length);
    }

    function chooseAccount(id) {
        var a = Api.accountById(id);
        if (!a) { return; }
        state.account = a;
        state.favs = loadFavs(a.id);
        storageSet(LAST_KEY, a.id);
        state.channels = [];
        state.channelsCat = null;
        state.chShown = 0;
        state.chTotal = 0;
        state.catsShown = 0;
        state.catsTotal = 0;
        state.catIndex = 0;
        state.search = { query: '', results: [], loading: false };
        showScreen('categories');
        if (els.catAccount) { els.catAccount.textContent = 'KORA IPTV · ' + a.name; }
        clear(els.catList);
        setStatus(els.catStatus, 'جاري الدخول…');
        dbg('auth ' + a.id);
        showOverlay('جاري الدخول…', null);
        Api.auth(a, function (err, info) {
            hideOverlay();
            if (state.account !== a) { return; }
            if (err) {
                setStatus(els.catStatus, 'ما قدرناش ندخلو: ' + errText(err), true);
                showOverlay('ما قدرناش ندخلو للحساب ' + a.name + ' — ' + errText(err), function () {
                    hideOverlay();
                    chooseAccount(a.id);
                });
                return;
            }
            state.auth = info;
            dbg('auth ok ' + a.id + ' · lines ' + (info.maxConnections || '?'));
            loadCategories(false);
        });
    }

    /* ---------- categories ---------- */

    function loadCategories(force) {
        var c = cache();
        if (c.categories && !force) { renderCategories(); return; }
        setStatus(els.catStatus, 'جاري تحميل الأقسام…');
        clear(els.catList);
        dbg('categories loading · ' + state.account.id);
        var acc = state.account;
        Api.getCategories(acc, function (err, list) {
            if (state.account !== acc) { return; }
            if (err) {
                dbg('categories error ' + errText(err));
                if (state.screen === 'categories') {
                    setStatus(els.catStatus, 'ما قدرناش نحمّلو الأقسام — ' + errText(err), true);
                    showOverlay('ما قدرناش نحمّلو الأقسام — ' + errText(err), function () {
                        hideOverlay();
                        loadCategories(true);
                    });
                }
                return;
            }
            c.categories = list;
            if (state.screen === 'categories') { renderCategories(); }
        });
    }

    function removeMoreRow(root) {
        if (!root) { return; }
        var found = root.getElementsByClassName('more');
        var copy = [];
        for (var i = 0; i < found.length; i++) { copy.push(found[i]); }
        for (var j = 0; j < copy.length; j++) {
            if (copy[j].parentNode) { copy[j].parentNode.removeChild(copy[j]); }
        }
    }

    function updateCatsStatus() {
        var total = state.catsTotal;
        if (!total) { return; }
        if (state.catsShown < total) {
            setStatus(els.catStatus, state.catsShown + ' / ' + total + ' قسم');
        } else {
            setStatus(els.catStatus, total + ' قسم');
        }
    }

    function catMoreRow() {
        var row = el('div', 'row more focusable');
        row.setAttribute('data-action', 'more-cats');
        row.appendChild(el('span', 'more-text', 'زيد · باقي ' + (state.catsTotal - state.catsShown) + ' قسم'));
        return row;
    }

    function appendCategoryBatch(count) {
        var list = (cache().categories) || [];
        var total = list.length;
        if (state.catsShown >= total) { return 0; }
        var end = Math.min(total, state.catsShown + (count || CAT_CHUNK));
        removeMoreRow(els.catList);
        var added = 0;
        for (var i = state.catsShown; i < end; i++) {
            var row = el('div', 'row focusable');
            row.setAttribute('data-action', 'category');
            row.setAttribute('data-id', list[i].id);
            row.setAttribute('data-name', list[i].name);
            row.appendChild(el('span', 'name', list[i].name || ('#' + list[i].id)));
            els.catList.appendChild(row);
            added++;
        }
        state.catsShown = end;
        state.catsTotal = total;
        if (state.catsShown < total) { els.catList.appendChild(catMoreRow()); }
        updateCatsStatus();
        return added;
    }

    function moreCategories() {
        var before = state.catsShown;
        var added = appendCategoryBatch(CAT_CHUNK);
        if (!added) { return; }
        setZones(buildZones(), 1, before, 0);
        dbg('categories shown ' + state.catsShown + ' / ' + state.catsTotal);
    }

    function renderCategories() {
        var c = cache();
        var list = c.categories || [];
        clear(els.catList);
        state.catsTotal = list.length;
        state.catsShown = 0;
        var idx = state.catIndex || 0;
        if (list.length) {
            appendCategoryBatch(Math.max(CAT_CHUNK, Math.min(list.length, idx + 2)));
        } else {
            setStatus(els.catStatus, 'ما كايناش أقسام فهاد الحساب', true);
        }
        setZones([
            { kind: 'bar', els: topbarButtons('screen-categories') },
            { kind: 'list', els: rowsIn(els.catList) }
        ], 1, idx, 0);
        dbg('categories ' + list.length + ' · ' + state.account.id + ' · shown ' + state.catsShown);
    }

    /* ---------- channels ---------- */

    function letterOf(name) {
        var s = String(name || '').replace(/^\s*[^|]{0,24}\|\s*/, '');
        s = s.replace(/^\s+/, '');
        return s ? s.charAt(0).toUpperCase() : '•';
    }

    /* ---------- lazy logos ---------- */

    /* Channel logos load a few at a time from a queue instead of all at once
     * when a list lands: the rows and the remote stay responsive while the
     * pictures come in. A focused row jumps the queue; a broken logo hides
     * and leaves the letter circle. */
    var logoQueue = [];
    var logoTimer = null;

    function logoVisible(img) {
        var n = img.parentNode;
        while (n) {
            if (n === els.chList || n === els.favList || n === els.searchResults) { return true; }
            n = n.parentNode;
        }
        return false;
    }

    function pumpLogos() {
        if (logoTimer || !logoQueue.length) { return; }
        logoTimer = setTimeout(function () {
            logoTimer = null;
            var batch = logoQueue.splice(0, 4);
            for (var i = 0; i < batch.length; i++) {
                var img = batch[i];
                var src = img.getAttribute('data-src');
                if (src && logoVisible(img)) {
                    img.setAttribute('data-src', '');
                    try { img.src = src; } catch (e) { /* ignore */ }
                }
            }
            if (logoQueue.length) { pumpLogos(); }
        }, 40);
    }

    function loadRowLogo(node) {
        if (!node || !node.getElementsByTagName) { return; }
        var imgs = node.getElementsByTagName('img');
        for (var i = 0; i < imgs.length; i++) {
            var img = imgs[i];
            var src = img.getAttribute && img.getAttribute('data-src');
            if (src) {
                img.setAttribute('data-src', '');
                try { img.src = src; } catch (e) { /* ignore */ }
            }
        }
    }

    function channelRow(ch, idx, listName) {
        var row = el('div', 'row focusable');
        row.setAttribute('data-action', 'channel');
        row.setAttribute('data-index', String(idx));
        row.setAttribute('data-list', listName);

        var on = isFav(ch.id);
        row.appendChild(el('span', on ? 'star on' : 'star', on ? '★' : '☆'));

        var logo = el('span', 'logo');
        logo.appendChild(el('span', 'logo-ph', letterOf(ch.name)));
        if (ch.icon) {
            var img = document.createElement('img');
            img.className = 'logo-img';
            img.setAttribute('alt', '');
            img.setAttribute('loading', 'lazy');
            img.setAttribute('data-src', ch.icon);
            img.onerror = function () { img.style.display = 'none'; };
            logo.appendChild(img);
            logoQueue.push(img);
            pumpLogos();
        }
        row.appendChild(logo);

        row.appendChild(el('span', 'name', ch.name || ('#' + ch.id)));
        return row;
    }

    function openCategory(id, name) {
        showScreen('channels');
        state.channelsCat = { id: id, name: name };
        state.channels = [];
        state.chShown = 0;
        state.chTotal = 0;
        if (els.chTitle) { els.chTitle.textContent = name || 'قنوات'; }
        if (els.chCount) { els.chCount.textContent = '…'; }
        clear(els.chList);
        setStatus(els.chStatus, 'جاري تحميل القنوات…');
        dbg('category ' + name);
        var c = cache();
        if (Object.prototype.hasOwnProperty.call(c.catStreams, id)) {
            state.channels = c.catStreams[id];
            renderChannels(0);
            return;
        }
        var acc = state.account;
        Api.getStreams(acc, id, function (err, list) {
            if (state.account !== acc) { return; }
            if (!state.channelsCat || state.channelsCat.id !== id) { return; }
            if (err) {
                if (state.screen === 'channels') {
                    setStatus(els.chStatus, 'ما قدرناش نحمّلو القنوات — ' + errText(err), true);
                }
                dbg('streams error ' + errText(err));
                return;
            }
            c.catStreams[id] = list;
            if (state.screen === 'channels') {
                state.channels = list;
                renderChannels(0);
            }
        });
    }

    function updateChannelsHeader() {
        if (!els.chCount) { return; }
        if (state.chShown < state.chTotal) {
            els.chCount.textContent = state.chShown + ' / ' + state.chTotal + ' قناة';
        } else {
            els.chCount.textContent = state.chTotal + ' قناة';
        }
    }

    function channelMoreRow() {
        var row = el('div', 'row more focusable');
        row.setAttribute('data-action', 'more-channels');
        row.appendChild(el('span', 'more-text', 'زيد · باقي ' + (state.chTotal - state.chShown) + ' قناة'));
        return row;
    }

    /* Adds the next batch of channel rows to the bottom of the list and
     * keeps the «زيد» row (with the rest of the count) after them. */
    function appendChannelBatch(count) {
        var list = state.channels || [];
        var total = list.length;
        if (state.chShown >= total) { return 0; }
        var end = Math.min(total, state.chShown + (count || CHUNK));
        removeMoreRow(els.chList);
        var added = 0;
        for (var i = state.chShown; i < end; i++) {
            els.chList.appendChild(channelRow(list[i], i, 'ch'));
            added++;
        }
        state.chShown = end;
        state.chTotal = total;
        if (state.chShown < total) { els.chList.appendChild(channelMoreRow()); }
        updateChannelsHeader();
        return added;
    }

    function moreChannels() {
        var before = state.chShown;
        var added = appendChannelBatch(CHUNK);
        if (!added) { return; }
        setZones(buildZones(), 1, before, 0);
        dbg('channels shown ' + state.chShown + ' / ' + state.chTotal);
    }

    /* Called when the ring moves down a list: near the end of the rows in
     * the DOM, the next batch is appended and the ring stays where it is. */
    function growListIfNeeded() {
        var z = focus.zones[focus.zi];
        var keep = (z && z.kind === 'list') ? z.els[focus.i] : null;
        if (state.screen === 'channels') {
            if (state.chShown < state.chTotal && focus.i >= state.chShown - GROW_MARGIN) {
                appendChannelBatch(CHUNK);
                syncZones(keep);
            }
        } else if (state.screen === 'categories') {
            if (state.catsShown < state.catsTotal && focus.i >= state.catsShown - GROW_MARGIN) {
                appendCategoryBatch(CAT_CHUNK);
                syncZones(keep);
            }
        }
    }

    function renderChannels(startIndex) {
        var list = state.channels || [];
        clear(els.chList);
        state.chTotal = list.length;
        state.chShown = 0;
        var idx = (typeof startIndex === 'number' && startIndex > 0) ? startIndex : 0;
        if (list.length) {
            appendChannelBatch(Math.max(CHUNK, Math.min(list.length, idx + 2)));
        } else {
            updateChannelsHeader();
        }
        setStatus(els.chStatus, list.length ? '' : 'هاد القسم خاوي');
        setZones([
            { kind: 'bar', els: topbarButtons('screen-channels') },
            { kind: 'list', els: rowsIn(els.chList) }
        ], 1, idx, 0);
        dbg('channels ' + list.length + ' · ' + (state.channelsCat ? state.channelsCat.name : '') + ' · shown ' + state.chShown);
    }

    /* ---------- favourites ---------- */

    function openFavourites() {
        showScreen('fav');
        renderFavourites(0);
    }

    function renderFavourites(startIndex) {
        var favs = [];
        for (var k in state.favs) {
            if (Object.prototype.hasOwnProperty.call(state.favs, k)) { favs.push(state.favs[k]); }
        }
        favs.sort(function (a, b) {
            var an = String(a.name || '').toLowerCase();
            var bn = String(b.name || '').toLowerCase();
            if (an < bn) { return -1; }
            if (an > bn) { return 1; }
            return 0;
        });
        state.favList = favs;
        clear(els.favList);
        var nodes = [];
        for (var i = 0; i < favs.length; i++) {
            var row = channelRow(favs[i], i, 'fav');
            els.favList.appendChild(row);
            nodes.push(row);
        }
        if (els.favCount) { els.favCount.textContent = favs.length + ' قناة'; }
        setStatus(els.favStatus, favs.length ? '' : 'ما كايناش قنوات فالمفضلة — من لائحة القنوات ورّك ▶ على القناة باش تزيد واحدة');
        setZones([
            { kind: 'bar', els: topbarButtons('screen-fav') },
            { kind: 'list', els: nodes }
        ], 1, startIndex || 0, 0);
        dbg('fav ' + favs.length);
    }

    function channelAt(node) {
        var listName = node.getAttribute('data-list');
        var idx = parseInt(node.getAttribute('data-index'), 10);
        if (isNaN(idx)) { idx = 0; }
        if (listName === 'fav') { return { list: state.favList, index: idx }; }
        if (listName === 'sr') { return { list: state.search.results, index: idx }; }
        return { list: state.channels, index: idx };
    }

    function toggleFavRow(node) {
        var at = channelAt(node);
        if (!at) { return; }
        var ch = at.list[at.index];
        if (!ch) { return; }
        if (state.screen === 'fav') {
            delete state.favs[String(ch.id)];
            saveFavs();
            renderFavourites(0);
            dbg('fav removed ' + ch.name);
            return;
        }
        var id = String(ch.id);
        var added;
        if (state.favs[id]) {
            delete state.favs[id];
            added = false;
        } else {
            state.favs[id] = { id: id, name: ch.name || '', icon: ch.icon || '', cat: ch.cat || '' };
            if (ch.raw) { state.favs[id].raw = ch.raw; }
            added = true;
        }
        saveFavs();
        var star = node.getElementsByClassName('star')[0];
        if (star) {
            star.textContent = added ? '★' : '☆';
            star.className = added ? 'star on' : 'star';
        }
        dbg('fav ' + (added ? 'added ' : 'removed ') + ch.name);
    }

    /* ---------- search ---------- */

    function buildKeyboard() {
        var kb = els.kb;
        if (!kb) { return; }
        clear(kb);
        for (var r = 0; r < KB_ROWS.length; r++) {
            var rowEl = el('div', 'kb-row');
            for (var c = 0; c < KB_ROWS[r].length; c++) {
                var ch = KB_ROWS[r][c];
                var b = el('button', 'key focusable', ch);
                b.setAttribute('data-action', 'key');
                b.setAttribute('data-key', ch);
                rowEl.appendChild(b);
            }
            kb.appendChild(rowEl);
        }
        var act = el('div', 'kb-row');
        var sp = el('button', 'key wide focusable', 'مسافة');
        sp.setAttribute('data-action', 'key');
        sp.setAttribute('data-key', ' ');
        var del = el('button', 'key wide focusable', '⌫ مسح');
        del.setAttribute('data-action', 'key');
        del.setAttribute('data-key', 'del');
        var go = el('button', 'key wide primary focusable', 'بحث');
        go.setAttribute('data-action', 'search-run');
        act.appendChild(sp);
        act.appendChild(del);
        act.appendChild(go);
        kb.appendChild(act);
    }

    function ensureAllStreams() {
        var c = cache();
        if (c.all) { state.search.loading = false; return; }
        if (c.allState === 'loading') { state.search.loading = true; return; }
        if (c.allState === 'failed') { return; }
        c.allState = 'loading';
        state.search.loading = true;
        dbg('all streams loading · ' + state.account.id);
        var acc = state.account;
        Api.getAllStreams(acc, function (err, list) {
            if (state.account !== acc) { return; }
            state.search.loading = false;
            if (err) {
                c.allState = 'failed';
                dbg('all streams error ' + errText(err));
                if (state.screen === 'search') { updateSearchResults(); syncZones(); }
                return;
            }
            c.all = list;
            c.allState = 'ready';
            dbg('all streams ' + list.length);
