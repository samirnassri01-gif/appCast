/* api.js - Xtream Codes client for the IPTV servers the owner gave.
 *
 * Everything network-facing lives here: the account table (each account
 * carries its own server), the URL builders, JSON parsing and the list
 * helpers (category order, channel search). No DOM.
 *
 * Stream URL pattern on both panels (read live on 22 Dec 2026):
 *   <server>/live/<user>/<pass>/<stream_id>.m3u8   (HLS)
 *   <server>/live/<user>/<pass>/<stream_id>.ts     (MPEG-TS)
 * player_api.php answers get_live_categories / get_live_streams.
 *
 * 9 accounts, all Active (checked live 22 Dec 2026), grouped by server:
 *   yukma.org:80 (8)      allen2026 (default, 2 lines, exp 2027-02-22),
 *                         bear2 (1, 2027-02-15), daud (2, 2027-02-14),
 *                         332211 (4, 2027-02-05), bigred2026 (5, 2027-02-02),
 *                         katrina2 (1, 2027-01-18), jojo2 (1, 2027-01-13),
 *                         miracle2026 (1, 2027-01-12)
 *   rahmmax.org:2052 (1)  MAX TV PRO (1, 2027-01-12) â Arabic sports/movies
 *
 * allen2026 is the default the owner recommended (latest expiry). The panel
 * returns no AR | categories for it, bigred2026, daud, jojo2 and katrina2;
 * 332211, bear2, miracle2026 and MAX TV PRO carry the Arabic/Morocco pack. */

(function (global) {
    'use strict';

    var ACCOUNTS = [
        {
            id: 'drama', name: 'Ø¯Ø±Ø§§ Drama Live', drama: true,
            server: 'drama', serverLabel: 'Drama Live Â· FG 232425',
            user: '232425', pass: '',
            lines: 0, exp: '',
            note: 'ÙÙÙØ§Øª ÙØ¯Ø±Ø§Ù Drama Live Â· ÙÙØ¯ FG 232425 Â· Ø¨Ø« Ø­Ù Ù Ø³ÙØ±ÙØ±ÙÙn        {
            id: 'allen2026', name: 'allen2026',
            server: 'http://yukma.org:80', serverLabel: 'yukma.org:80',
            user: 'allen2026', pass: 'allen2026',
            lines: 2, exp: '2027-02-22',
            note: '2 Ø¬ÙØ§Ø² Â· Ø­ØªÙ 2027-02-22 Â· Ø¨ÙØ§ Ø£ÙØ³Ø§ÙØ±Ø¨ÙØ© (Ø£ÙØ±ÙÙÙØ©/ÙÙØ¯ÙØ©/Ø¨Ø±ÙØ·Ø§ÙÙØ©/ÙØ§ØªÙÙÙØ©)'
        },
        {
            id: 'bear2', name: 'bear2',
            server: 'http://yukma.org:80', serverLabel: 'yukma.org:80',
            user: 'bear2', pass: 'bear2',
            lines: 1, exp: '2027-02-15',
            note: 'Ø¬ÙØ§Ø² ÙØ§Ø­Ø¯ Â· Ø­ØªÙ 2027-02-15 Â· ÙÙÙØ§ Ø§ÙÙÙÙØ§Øª Ø§ÙØ¹Ø±Ø¨ÙØ© ÙØ§ÙÙØ±Ø¨ÙØ©'
        },
        {
            id: 'daud', name: 'daud',
            server: 'http://yukma.org:80', serverLabel: 'yukma.org:80',
            user: 'daud', pass: 'daud',
            lines: 2, exp: '2027-02-14',
            note: '2 Ø¬ÙØ§Ø² Â· Ø­ØªÙ 2027-02-14 Â· Ø¨ÙØ§ Ø£ÙØ³Ø§ÙØ±Ø¨ÙØ©'
        },
        {
            id: '332211', name: '332211',
            server: 'http://yukma.org:80', serverLabel: 'yukma.org:80',
            user: '332211', pass: '332211',
            lines: 4, exp: '2027-02-05',
            note: '4 Ø£Ø¬ÙØ²Ø© Â· Ø­ØªÙ 2027-02-05 Â· ÙÙÙØ§ Ø§ÙÙÙÙØ§Øª Ø§ÙØ¹Ø±Ø¨ÙØ© ÙØ§ÙÙØ±Ø¨ÙØ©'
        },
        {
            id: 'bigred2026', name: 'bigred2026',
            server: 'http://yukma.org:80', serverLabel: 'yukma.org:80',
            user: 'bigred2026', pass: 'bigred2026',
            lines: 5, exp: '2027-02-02',
            note: '5 أجهزة · حتى 2027-02-02 · بلا أقسام عربية'
        },
        {
            id: 'katrina2', name: 'katrina2',
            server: 'http://yukma.org:80', serverLabel: 'yukma.org:80',
            user: 'katrina2', pass: 'katrina2',
            lines: 1, exp: '2027-01-18',
            note: 'جهاز واحد · حتى 2027-01-18 · بلا أقسام عربية'
        },
        {
            id: 'jojo2', name: 'jojo2',
            server: 'http://yukma.org:80', serverLabel: 'yukma.org:80',
            user: 'jojo2', pass: 'jojo2',
            lines: 1, exp: '2027-01-13',
            note: 'جهاز واحد · حتى 2027-01-13 · بلا أقسام عربية'
        },
        {
            id: 'miracle2026', name: 'miracle2026',
            server: 'http://yukma.org:80', serverLabel: 'yukma.org:80',
            user: 'miracle2026', pass: 'miracle2026',
            lines: 1, exp: '2027-01-12',
            note: 'جهاز واحد · حتى 2027-01-12 · فيها القنوات العربية والمغربية'
        },
        {
            id: 'max', name: 'MAX TV PRO',
            server: 'http://rahmmax.org:2052', serverLabel: 'rahmmax.org:2052',
            user: '22400103024712', pass: '84529037687385',
            lines: 1, exp: '2027-01-12',
            note: 'جهاز واحد · حتى 2027-01-12 · باقة عربية ورياضية (beIN، OSN، MBC…)'
        }
    ];
    var DEFAULT_ID = 'allen2026';

    function accountById(id) {
        for (var i = 0; i < ACCOUNTS.length; i++) {
            if (ACCOUNTS[i].id === id) { return ACCOUNTS[i]; }
        }
        return null;
    }

    function defaultAccount() {
        return accountById(DEFAULT_ID) || ACCOUNTS[0];
    }

    function apiUrl(account, action, extra) {
        var u = account.server + '/player_api.php?username=' + encodeURIComponent(account.user) +
            '&password=' + encodeURIComponent(account.pass);
        if (action) { u += '&action=' + encodeURIComponent(action); }
        if (extra) {
            for (var k in extra) {
                if (Object.prototype.hasOwnProperty.call(extra, k) &&
                    extra[k] !== undefined && extra[k] !== null) {
                    u += '&' + encodeURIComponent(k) + '=' + encodeURIComponent(extra[k]);
                }
            }
        }
        return u;
    }

    function streamUrl(account, streamId, ext) {
        return account.server + '/live/' + encodeURIComponent(account.user) + '/' +
            encodeURIComponent(account.pass) + '/' + encodeURIComponent(streamId) +
            '.' + (ext || 'm3u8');
    }

    function parseJson(text) {
        if (typeof text !== 'string' || !text) { return null; }
        try { return JSON.parse(text); } catch (e) { return null; }
    }

    function normalizeCategory(c) {
        if (!c) { return null; }
        return { id: String(c.category_id), name: String(c.category_name || '') };
    }

    function normalizeStream(s) {
        if (!s) { return null; }
        return {
            id: String(s.stream_id),
            name: String(s.name || ''),
            icon: String(s.stream_icon || ''),
            cat: String(s.category_id || '')
        };
    }

    function normalizeList(raw, fn) {
        if (!raw || typeof raw.length !== 'number') { return []; }
        var out = [];
        for (var i = 0; i < raw.length; i++) {
            var n = fn(raw[i]);
            if (n) { out.push(n); }
        }
        return out;
    }

    /* Morocco first, then the rest of the AR | block, then LIVE |, then
     * everything else in the panel's own order. The rahmmax panel names its
     * categories in Arabic and already lists sports first, so rank 3 keeps
     * its order intact there. */
    function categoryRank(name) {
        var n = String(name || '');
        if (/(MOROCCO|MARROCO)/i.test(n)) { return 0; }
        if (/^\s*AR\s*\|/i.test(n)) { return 1; }
        if (/^\s*LIVE\s*\|/i.test(n)) { return 2; }
        return 3;
    }

    function sortCategories(list) {
        var arr = [];
        for (var i = 0; i < list.length; i++) {
            arr.push({ c: list[i], i: i, r: categoryRank(list[i].name) });
        }
        arr.sort(function (a, b) {
            if (a.r !== b.r) { return a.r - b.r; }
            return a.i - b.i;
        });
        var out = [];
        for (var j = 0; j < arr.length; j++) { out.push(arr[j].c); }
        return out;
    }

    /* Lower-case and drop the accents so "beIN" meets "bein", "Caná" meets
     * "cana". The old Tizen WebKit has no String.normalize, so the common
     * Latin range is mapped by hand. */
    function fold(text) {
        var s = String(text || '').toLowerCase();
        s = s.replace(/[\u00e0-\u00e5]/g, 'a')
             .replace(/[\u00e8-\u00eb]/g, 'e')
             .replace(/[\u00ec-\u00ef]/g, 'i')
             .replace(/[\u00f2-\u00f6]/g, 'o')
             .replace(/[\u00f9-\u00fc]/g, 'u')
             .replace(/[\u00e7]/g, 'c')
             .replace(/[\u00f1]/g, 'n')
             .replace(/[\u0107\u010d]/g, 'c')
             .replace(/[\u0159]/g, 'r')
             .replace(/[\u0161]/g, 's')
             .replace(/[\u017e]/g, 'z')
             .replace(/[\u00fd\u00ff]/g, 'y');
        return s;
    }

    function tokenize(q) {
        var parts = fold(q).replace(/\s+/g, ' ').replace(/^\s+|\s+$/g, '').split(' ');
        var out = [];
        for (var i = 0; i < parts.length; i++) {
            if (parts[i]) { out.push(parts[i]); }
        }
        return out;
    }

    /* Every token must appear somewhere in the channel name, in any order:
     * "bein 1" finds "beIN SPORTS 1 FHD". limit caps the result count. */
    function filterStreams(list, query, limit) {
        var tokens = tokenize(query);
        var out = [];
        if (!tokens.length || !list) { return out; }
        for (var i = 0; i < list.length; i++) {
            var s = list[i];
            if (!s) { continue; }
            var name = fold(s.name);
            var ok = true;
            for (var t = 0; t < tokens.length; t++) {
                if (name.indexOf(tokens[t]) === -1) { ok = false; break; }
            }
            if (ok) {
                out.push(s);
                if (limit && out.length >= limit) { break; }
            }
        }
        return out;
    }

    /* Plain XHR (no fetch on the TV's WebKit). cb(err, bodyText) once. */
    function request(url, timeoutMs, cb) {
        var done = false;
        var xhr = new XMLHttpRequest();

        function finish(err, text) {
            if (done) { return; }
            done = true;
            try {
                xhr.onreadystatechange = null;
                xhr.onerror = null;
                xhr.ontimeout = null;
            } catch (e) { /* ignore */ }
            cb(err, text);
        }

        try {
            xhr.open('GET', url, true);
            xhr.timeout = timeoutMs || 20000;
            xhr.onreadystatechange = function () {
                if (xhr.readyState !== 4) { return; }
                var status = 0;
                try { status = xhr.status; } catch (e1) { status = 0; }
                if (status >= 200 && status < 300) {
                    finish(null, xhr.responseText || '');
                } else {
                    finish({ kind: 'http', status: status }, '');
                }
            };
            xhr.onerror = function () { finish({ kind: 'network' }, ''); };
            xhr.ontimeout = function () { finish({ kind: 'timeout' }, ''); };
            xhr.send();
        } catch (e) {
            finish({ kind: 'network' }, '');
        }
    }

    /* Marks a Drama Live error so the screen can show its reason with
     * the Drama prefix. */
    function dramaErr(err) {
        if (!err) { return err; }
        var e = {};
        for (var k in err) {
            if (Object.prototype.hasOwnProperty.call(err, k)) { e[k] = err[k]; }
        }
        e.drama = true;
        return e;
    }

    /* Checks the credentials and returns the account info line the panel
     * sends: status, expiry, max connections, active connections, formats. */
    function auth(account, cb) {
        if (account.drama) {
            var D = global.DramaApi;
            if (!D) { return cb({ kind: 'network', drama: true }); }
            D.settings(function (err) {
                if (err) { return cb(dramaErr(err)); }
                cb(null, { status: 'Active', exp: '', maxConnections: '', activeCons: '', formats: ['m3u8'] });
            });
            return;
        }
        request(apiUrl(account), 15000, function (err, text) {
            if (err) { return cb(err); }
            var data = parseJson(text);
            if (!data || !data.user_info) { return cb({ kind: 'parse' }); }
            var u = data.user_info;
            if (String(u.auth) === '0' || u.auth === 0 || u.auth === false) {
                return cb({ kind: 'auth', message: u.message || '' });
            }
            if (u.status && String(u.status).toLowerCase() !== 'active') {
                return cb({ kind: 'status', message: String(u.status) });
            }
            cb(null, {
                status: String(u.status || ''),
                exp: String(u.exp_date || ''),
                maxConnections: u.max_connections || '',
                activeCons: u.active_cons || '',
                formats: u.allowed_output_formats || []
            });
        });
    }

    function getCategories(account, cb) {
        if (account.drama) {
            var D = global.DramaApi;
            if (!D) { return cb({ kind: 'network', drama: true }); }
            D.topics('tv', function (err, list) {
                if (err) { return cb(dramaErr(err)); }
                var out = [];
                for (var i = 0; i < list.length; i++) { out.push({ id: String(list[i].id), name: String(list[i].name || '') }); }
                cb(null, out);
            });
            return;
        }
        request(apiUrl(account, 'get_live_categories'), 20000, function (err, text) {
            if (err) { return cb(err); }
            var data = parseJson(text);
            if (!data || typeof data.length !== 'number') { return cb({ kind: 'parse' }); }
            cb(null, sortCategories(normalizeList(data, normalizeCategory)));
        });
    }

    function getStreams(account, categoryId, cb) {
        if (account.drama) {
            var D = global.DramaApi;
            if (!D) { return cb({ kind: 'network', drama: true }); }
            D.channels(categoryId, function (err, list) {
                if (err) { return cb(dramaErr(err)); }
                var out = [];
                for (var i = 0; i < list.length; i++) {
                    out.push({ id: String(list[i].id), name: String(list[i].name || ''), icon: String(list[i].icon || ''), cat: String(categoryId), raw: list[i].raw });
                }
                cb(null, out);
            });
            return;
        }
        request(apiUrl(account, 'get_live_streams', { category_id: categoryId }), 25000, function (err, text) {
            if (err) { return cb(err); }
            var data = parseJson(text);
            if (!data || typeof data.length !== 'number') { return cb({ kind: 'parse' }); }
            cb(null, normalizeList(data, normalizeStream));
        });
    }

    function getAllStreams(account, cb) {
        if (account.drama) { cb(null, []); return; }
        request(apiUrl(account, 'get_live_streams'), 45000, function (err, text) {
            if (err) { return cb(err); }
            var data = parseJson(text);
            if (!data || typeof data.length !== 'number') { return cb({ kind: 'parse' }); }
            cb(null, normalizeList(data, normalizeStream));
        });
    }

    /* Playback ladder for one channel, in order:
     *   avplay m3u8 -> avplay ts -> html5 ts -> html5 m3u8
     * The .m3u8 of a channel can answer a panel error (a missing playlist
     * file) where .ts streams, so avplay gets both before HTML5 does. */
    function playLadder(account, streamId) {
        return [
            { tier: 'avplay', url: streamUrl(account, streamId, 'm3u8'), format: 'm3u8' },
            { tier: 'avplay', url: streamUrl(account, streamId, 'ts'), format: 'ts' },
            { tier: 'html5', url: streamUrl(account, streamId, 'ts'), format: 'ts' },
            { tier: 'html5', url: streamUrl(account, streamId, 'm3u8'), format: 'm3u8' }
        ];
    }

    var KoraApi = {
        ACCOUNTS: ACCOUNTS,
        DEFAULT_ID: DEFAULT_ID,
        accountById: accountById,
        defaultAccount: defaultAccount,
        apiUrl: apiUrl,
        streamUrl: streamUrl,
        parseJson: parseJson,
        normalizeCategory: normalizeCategory,
        normalizeStream: normalizeStream,
        normalizeList: normalizeList,
        categoryRank: categoryRank,
        sortCategories: sortCategories,
        tokenize: tokenize,
        filterStreams: filterStreams,
        request: request,
        auth: auth,
        getCategories: getCategories,
        getStreams: getStreams,
        getAllStreams: getAllStreams,
        playLadder: playLadder
    };

    global.KoraApi = KoraApi;

    if (typeof module !== 'undefined' && module.exports) {
        module.exports = KoraApi;
    }
}(typeof window !== 'undefined' ? window : (typeof globalThis !== 'undefined' ? globalThis : this)));
