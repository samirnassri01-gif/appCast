/* dramalive.js - Drama Live (the app the owner uses with FG code 232425).
 *
 * The server is a private JSON API, not Xtream: every call is POST
 * <base><endpoint> with a body that is  base64(AES-128-CBC(JSON)) + ":" +
 * base64(random IV)  (key = ASCII "43fc9b1a3f854049", PKCS7 padding), and
 * the answer is sealed the same way.  Learned from the web client
 * (web.dramalive.cc, 22 Dec 2026) and confirmed live: getSettings (gs)
 * answers result 0 with the owner's code.
 *
 * Endpoints used here:
 *   gs    settings        -> settings.serverSettingsModel (.live_url .redirect_url ...)
 *   glt   topics          {type: tv|radio}        -> live_topics[]
 *   glbt  topic channels  {type: tv|radio, topic: topic id} -> live[]
 *   glbi  channels by ids {id: [channel id, ...]} -> live[]
 *   gp    player setup    {url, headers, source, iframe} (redirect host)
 *   sl    search          {word}                  -> live[]
 *   glbr  resolve redirect{id,url,agent}          -> data (live model)
 *   glasbi all streams    {id}                    -> live
 *   glbdr double redirect {id,url,agent,raw_data} -> data
 *
 * A channel (live model): id_live, name, url, img_url, type, agent,
 * name_topic, backup, id_topic.  agent tells how to turn url into a
 * playable stream: "advanced" (url is JSON with url+headers), "redirect"
 * (ask glbr), "all_streams_redirect" (ask glasbi), "double_redirect"
 * (glbdr), otherwise the url is played directly (agent may be a UA string).
 *
 * XHR only (no fetch on the TV WebKit); config.xml's <access origin="*">
 * lets the widget call the host without CORS. */

(function (global) {
    'use strict';

    var AES = global.DramaAes;
    var CODE = '232425';
    var KEY = '43fc9b1a3f854049';           /* ASCII bytes -> AES-128 key */
    /* Settings (gs) answers on the main host; the web client hardcodes
     * main.fastconnections.online. The old APK failovers stay as backups. */
    var MAIN_HOSTS = [
        'https://main.fastconnections.online/api/live/livedrama/v13.0.0/',
        'http://main.fastapiconnect.shop/api/live/livedrama/v13.0.0/',
        'http://main.eastgoessouth.online/api/live/livedrama/v13.0.0/'
    ];
    var BASE = MAIN_HOSTS[0];
    /* live host seen in the web app's own network log (22 Dec 18:30):
     * glt/glbi/glbt/sl go to li.highperformanceconnect.shop over https. */
    var LIVE_HOSTS = [
        'https://li.highperformanceconnect.shop/api/live/livedrama/v13.0.0/'
    ];
    var VERSION = '13.0.3';

    var settingsCache = null;                /* serverSettingsModel */
    var settingsHost = null;                 /* main host that answered gs */
    var deviceId = null;

    /* ---------- small helpers ---------- */

    function randomBytes(n) {
        var out = new Array(n);
        try {
            if (global.crypto && global.crypto.getRandomValues) {
                var a = new Uint8Array(n);
                global.crypto.getRandomValues(a);
                for (var i = 0; i < n; i++) { out[i] = a[i]; }
                return out;
            }
        } catch (e) { /* fall through */ }
        for (var j = 0; j < n; j++) { out[j] = Math.floor(Math.random() * 256); }
        return out;
    }

    var B64C = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/';
    function b64encode(bytes) {
        var out = '', i;
        for (i = 0; i + 2 < bytes.length; i += 3) {
            var n = (bytes[i] << 16) | (bytes[i + 1] << 8) | bytes[i + 2];
            out += B64C.charAt((n >> 18) & 63) + B64C.charAt((n >> 12) & 63) +
                   B64C.charAt((n >> 6) & 63) + B64C.charAt(n & 63);
        }
        var rem = bytes.length - i;
        if (rem === 1) {
            var n1 = bytes[i] << 16;
            out += B64C.charAt((n1 >> 18) & 63) + B64C.charAt((n1 >> 12) & 63) + '==';
        } else if (rem === 2) {
            var n2 = (bytes[i] << 16) | (bytes[i + 1] << 8);
            out += B64C.charAt((n2 >> 18) & 63) + B64C.charAt((n2 >> 12) & 63) +
                   B64C.charAt((n2 >> 6) & 63) + '=';
        }
        return out;
    }
    function b64decode(str) {
        var s = String(str || '').replace(/[^A-Za-z0-9+/=]/g, '');
        var out = [], i, b;
        for (i = 0; i < s.length; i += 4) {
            var c0 = B64C.indexOf(s.charAt(i));
            var c1 = B64C.indexOf(s.charAt(i + 1));
            var c2 = B64C.indexOf(s.charAt(i + 2));
            var c3 = B64C.indexOf(s.charAt(i + 3));
            b = (c0 << 18) | (c1 << 12) | ((c2 < 0 ? 0 : c2) << 6) | (c3 < 0 ? 0 : c3);
            out.push((b >> 16) & 255);
            if (c2 >= 0) { out.push((b >> 8) & 255); }
            if (c3 >= 0) { out.push(b & 255); }
        }
        return out;
    }

    var keyBytes = AES.asciiKey(KEY);

    function seal(obj) {
        var iv = randomBytes(16);
        var pt = AES.utf8(JSON.stringify(obj));
        var ct = AES.cbcEncrypt(pt, keyBytes, iv);
        return b64encode(ct) + ':' + b64encode(iv);
    }
    function unseal(text) {
        var t = String(text || '').replace(/^\s+|\s+$/g, '');
        /* some responses are plain JSON */
        try { return JSON.parse(t); } catch (e0) { /* sealed */ }
        var p = t.split(':');
        if (p.length < 2) { throw new Error('bad response'); }
        var ct = b64decode(p[0]);
        var iv = b64decode(p[1]);
        var pt = AES.cbcDecrypt(ct, keyBytes, iv);
        return JSON.parse(AES.fromUtf8(pt));
    }

    function getDeviceId() {
        if (deviceId) { return deviceId; }
        try {
            if (global.localStorage) {
                deviceId = global.localStorage.getItem('kora.drama.dev');
                if (deviceId) { return deviceId; }
            }
        } catch (e) { /* ignore */ }
        deviceId = 'kora-tv-' + Math.floor(Math.random() * 0x7fffffff).toString(16) + '-' + Date.now().toString(16);
        try { if (global.localStorage) { global.localStorage.setItem('kora.drama.dev', deviceId); } } catch (e2) { /* ignore */ }
        return deviceId;
    }

    function baseBody() {
        return {
            user_id: '',
            device_id: getDeviceId(),
            device_api: 33,
            version_name: VERSION,
            language: 'ar',
            timezone: 'Africa/Casablanca',
            device_type: 'pc',
            os_platform: 'Web',
            os: 'Web',
            KEY_ACTIVATED_TYPE: CODE,
            store: 'web',
            isStoreVersion: true,
            isPremium: false,
            isCoupon_active: false,
            hideAds: false,
            appCount: '{}',
            mainServer: (settingsCache && settingsCache.server_url) || settingsHost || BASE
        };
    }

    function normUrl(u) {
        if (!u) { return u; }
        return (u.slice(-1) === '/') ? u : (u + '/');
    }

    /* ---------- transport ---------- */

    function oneLine(t) {
        var s = String(t || '').replace(/\s+/g, ' ').replace(/^\s+|\s+$/g, '');
        if (!s) { return 'فارغ'; }
        return s.length > 48 ? (s.substring(0, 48) + '…') : s;
    }

    function msgText(m) {
        if (!m) { return ''; }
        if (typeof m === 'string') { return m; }
        if (typeof m === 'object') {
            var v = m.ar || m.en;
            if (!v) {
                for (var k in m) {
                    if (Object.prototype.hasOwnProperty.call(m, k) && typeof m[k] === 'string') { v = m[k]; break; }
                }
            }
            return v ? String(v) : '';
        }
        return String(m);
    }

    function postTo(url, fields, cb, timeoutMs) {
        var body = baseBody();
        if (fields) {
            for (var k in fields) {
                if (Object.prototype.hasOwnProperty.call(fields, k)) { body[k] = fields[k]; }
            }
        }
        var sealed;
        try { sealed = seal(body); } catch (e) { cb({ kind: 'parse', snippet: 'seal' }); return; }

        var done = false;
        var xhr = new XMLHttpRequest();
        function finish(err, data) {
            if (done) { return; }
            done = true;
            try { xhr.onreadystatechange = null; xhr.onerror = null; xhr.ontimeout = null; } catch (e1) { /* ignore */ }
            cb(err, data);
        }
        try {
            xhr.open('POST', url, true);
            xhr.timeout = timeoutMs || 25000;
            xhr.onreadystatechange = function () {
                if (xhr.readyState !== 4) { return; }
                var status = 0;
                try { status = xhr.status; } catch (e2) { status = 0; }
                if (status >= 200 && status < 300) {
                    var txt = xhr.responseText || '';
                    var obj;
                    try { obj = unseal(txt); } catch (e3) {
                        finish({ kind: 'parse', status: status, len: txt.length, snippet: oneLine(txt) }, null);
                        return;
                    }
                    if (!obj || typeof obj !== 'object') { finish({ kind: 'parse', status: status, snippet: 'shape' }, null); return; }
                    finish(null, obj);
                } else {
                    finish({ kind: 'http', status: status }, null);
                }
            };
            xhr.onerror = function () { finish({ kind: 'network' }, null); };
            xhr.ontimeout = function () { finish({ kind: 'timeout' }, null); };
            xhr.send(sealed);
        } catch (e4) {
            finish({ kind: 'network' }, null);
        }
    }

    /* settings (gs): main.fastconnections.online first, old APK main hosts
     * after it. Never throws the code away silently: a non-zero result comes
     * back as a status error with the server's message. */
    function settings(cb) {
        if (settingsCache) { cb(null, settingsCache); return; }
        var i = 0;
        var lastErr = null;
        function attempt() {
            if (i >= MAIN_HOSTS.length) { cb(lastErr || { kind: 'network' }); return; }
            var base = MAIN_HOSTS[i++];
            postTo(base + 'gs', {}, function (err, obj) {
                if (err) { lastErr = err; attempt(); return; }
                if (!obj || (String(obj.result) !== '0' && !obj.settings)) {
                    lastErr = { kind: 'status', message: msgText(obj && obj.message) || ('result ' + String(obj && obj.result)) };
                    attempt();
                    return;
                }
                var st = obj.settings || obj.data || {};
                var ss = st.serverSettingsModel || {};
                if (!ss.live_url) { ss.live_url = base; }
                settingsCache = ss;
                settingsHost = base;
                cb(null, ss);
            }, 12000);
        }
        attempt();
    }

    function liveBase(cb) {
        settings(function (err, ss) {
            if (err) { return cb(err); }
            cb(null, normUrl(ss.live_url || settingsHost || BASE));
        });
    }
    function redirectBase(cb) {
        settings(function (err, ss) {
            if (err) { return cb(err); }
            cb(null, normUrl(ss.redirect_url || ''));
        });
    }

    /* glt / glbt / glbi / sl / glasbi go to live_url on the web client
     * (settings.live_url - NOT smart_search_url, which serves the shows
     * search "ss"). server_url and the main host stay as fallbacks when the
     * live host doesn't answer with a sealed body at all. A sealed answer
     * with result != 0 is returned as is (no second host tried). */
    function callLive(path, fields, parse, cb, emptyOnResult1, timeoutMs) {
        settings(function (err, ss) {
            if (err) { return cb(err); }
            var bases = [];
            function add(u) {
                if (!u) { return; }
                var n = normUrl(String(u));
                for (var j = 0; j < bases.length; j++) { if (bases[j] === n) { return; } }
                bases.push(n);
            }
            add(LIVE_HOSTS[0]);
            add(ss.live_url);
            add(ss.server_url);
            add(settingsHost || BASE);
            var i = 0;
            var lastErr = null;
            function attempt() {
                if (i >= bases.length) { cb(lastErr || { kind: 'parse' }); return; }
                var base = bases[i++];
                postTo(base + path, fields, function (e2, obj) {
                    if (e2) {
                        lastErr = e2;
                        lastErr.url = base + path;
                        attempt();
                        return;
                    }
                    if (!obj || typeof obj !== 'object') { lastErr = { kind: 'parse' }; attempt(); return; }
                    if (String(obj.result) !== '0') {
                        if (emptyOnResult1 && String(obj.result) === '1') { cb(null, []); return; }
                        cb({ kind: 'status', message: msgText(obj.message) || ('result ' + String(obj.result)) });
                        return;
                    }
                    var out;
                    try { out = parse(obj); } catch (e3) { out = null; }
                    if (out === null || out === undefined) { lastErr = { kind: 'parse', snippet: 'shape' }; attempt(); return; }
                    cb(null, out);
                }, timeoutMs || 25000);
            }
            attempt();
        });
    }

    /* ---------- data ---------- */

    function normTopic(t) {
        if (!t) { return null; }
        return {
            id: String(t.id_topic || t.id || ''),
            name: String(t.name_topic || t.name || ''),
            icon: String(t.img_url_topic || '')
        };
    }
    function normLive(m) {
        if (!m) { return null; }
        return {
            id: String(m.id_live || m.id || ''),
            name: String(m.name || ''),
            icon: String(m.img_url || ''),
            cat: String(m.id_topic || ''),
            raw: m
        };
    }

    function mapTopics(obj) {
        var arr = obj.live_topics || (obj.data && obj.data.live_topics) || [];
        if (!arr || typeof arr.length !== 'number') { return null; }
        var out = [];
        for (var i = 0; i < arr.length; i++) {
            var t = normTopic(arr[i]);
            if (t && t.id) { out.push(t); }
        }
        return out;
    }

    function mapLive(obj) {
        var arr = obj.live || (obj.data && obj.data.live) || [];
        if (!arr || typeof arr.length !== 'number') { return null; }
        var out = [];
        for (var i = 0; i < arr.length; i++) {
            var l = normLive(arr[i]);
            if (l && l.id) { out.push(l); }
        }
        return out;
    }

    function topics(type, cb) {
        callLive('glt', { type: type || 'tv' }, mapTopics, cb, true);
    }

    /* Category channels: the web client posts glbt with {type: "tv"|"radio",
     * topic: <topic id>} and reads live[]. glbi is only for a list of
     * channel ids ({id: [ ... ]}); posting it a plain topic id answered
     * HTTP 200 with an empty body. glbt first, glbi with the id as a one-item
     * list as fallback. */
    function channels(topicId, cb, type) {
        var id = String(topicId);
        var kind = (type === 'radio') ? 'radio' : 'tv';
        /* a big topic (1300+ channels) answers a heavy sealed body: 45 s */
        callLive('glbt', { type: kind, topic: id }, mapLive, function (err, list) {
            if (!err) { cb(null, list); return; }
            callLive('glbi', { id: [id] }, mapLive, cb, true, 45000);
        }, true, 45000);
    }

    function search(word, cb) {
        callLive('sl', { word: String(word) }, mapLive, cb, true);
    }

    /* ---------- stream resolution ---------- */

    function tryParseJson(s) {
        if (typeof s !== 'string') { return null; }
        var t = s.replace(/^\s+|\s+$/g, '');
        if (t.charAt(0) !== '{' && t.charAt(0) !== '[') { return null; }
        try { return JSON.parse(t); } catch (e) { return null; }
    }

    function headersFromJson(j) {
        var out = {};
        if (j && j.headers && typeof j.headers === 'object') {
            for (var k in j.headers) {
                if (Object.prototype.hasOwnProperty.call(j.headers, k)) { out[k] = String(j.headers[k]); }
            }
        }
        return out;
    }

    function uaOf(headers) {
        for (var k in headers) {
            if (Object.prototype.hasOwnProperty.call(headers, k) && k.toLowerCase() === 'user-agent') { return headers[k]; }
        }
        return '';
    }

    function looksLikeUrl(s) { return typeof s === 'string' && /^https?:\/\//i.test(s.replace(/^\s+/, '')); }
    function looksLikeUA(s) { return typeof s === 'string' && /Mozilla|Dalvik|AppleWebKit|Chrome|Opera|Safari/i.test(s); }

    /* backup field: "url -- advanced -;- url -- double_redirect -;- {json}" */
    function backupCandidates(backup) {
        var out = [];
        if (!backup || typeof backup !== 'string') { return out; }
        var parts = backup.split(/-;-\s*/);
        for (var i = 0; i < parts.length; i++) {
            var part = parts[i].replace(/^\s+|\s+$/g, '');
            if (!part) { continue; }
            var j = tryParseJson(part);
            if (j && j.url) {
                out.push({ url: String(j.url), agent: String(j.agent || ''), headers: headersFromJson(j) });
                continue;
            }
            var mm = part.split(/\s+--\s+/);
            var u = mm[0] ? mm[0].replace(/^\s+|\s+$/g, '') : '';
            var ag = mm.length > 1 ? mm[1].replace(/^\s+|\s+$/g, '') : '';
            if (looksLikeUrl(u)) { out.push({ url: u, agent: ag, headers: {} }); }
        }
        return out;
    }

    /* resolve(channelRaw, cb) -> cb(err, {url, userAgent, headers})
     * depth guards against a redirect loop. The agent decides the route
     * before the url is looked at: Drama Live's all_streams_redirect
     * channels carry url "1" (the real stream comes from glasbi). */
    function resolve(item, cb, depth) {
        var d = depth || 0;
        if (!item || d > 4) { return cb({ kind: 'parse' }); }
        var url = item.url ? String(item.url) : '';
        var agent = item.agent ? String(item.agent) : '';
        var id = String(item.id_live || item.id || '');

        /* advanced: url is a JSON blob with url + headers */
        var j = tryParseJson(url);
        if (j && j.url) {
            return finishStream({ url: String(j.url), agent: agent, headers: headersFromJson(j) }, cb);
        }

        function plain() {
            if (!looksLikeUrl(url)) { return false; }
            var hdrs = {};
            if (looksLikeUA(agent)) { hdrs['User-Agent'] = agent; }
            finishStream({ url: url, agent: agent, headers: hdrs }, cb);
            return true;
        }
        function fallback() {
            if (plain()) { return; }
            var bk = backupCandidates(item.backup || '');
            if (bk.length) { return resolve(bk[0], cb, d + 1); }
            cb({ kind: 'parse' });
        }

        if (agent === 'all_streams_redirect') {
            return liveBase(function (err, lb) {
                if (err || !lb) { return fallback(); }
                postTo(lb + 'glasbi', { id: id }, function (e2, obj) {
                    var nxt = null;
                    if (!e2 && obj && String(obj.result) === '0') {
                        var lv = obj.live;
                        if (typeof lv === 'string') { lv = tryParseJson(lv); }
                        /* the live answer is one map {id_live, url, agent, ...};
                         * an array is accepted too */
                        if (lv && typeof lv.length === 'number') { lv = lv[0]; }
                        if (lv && lv.url) { nxt = lv; }
                    }
                    if (nxt) { return resolve(nxt, cb, d + 1); }
                    fallback();
                });
            });
        }
        if (agent === 'redirect') {
            return redirectBase(function (err, rb) {
                if (err || !rb) { return fallback(); }
                postTo(rb + 'glbr', { id: id, url: url, agent: agent }, function (e2, obj) {
                    if (!e2 && obj && String(obj.result) === '1') { return fallback(); }
                    if (!e2 && obj && String(obj.result) === '0' && obj.data) {
                        var nxt = obj.data;
                        if (typeof nxt === 'string') { nxt = tryParseJson(nxt); }
                        if (nxt && typeof nxt === 'object') { return resolve(nxt, cb, d + 1); }
                    }
                    fallback();
                });
            });
        }
        if (agent === 'double_redirect') {
            return redirectBase(function (err, rb) {
                if (err || !rb) { return fallback(); }
                postTo(rb + 'glbdr', { id: id, url: url, agent: agent, raw_data: url }, function (e2, obj) {
                    if (!e2 && obj && String(obj.result) === '0' && obj.data) {
                        var nxt = obj.data;
                        if (typeof nxt === 'string') { nxt = tryParseJson(nxt); }
                        if (nxt && typeof nxt === 'object') { return resolve(nxt, cb, d + 1); }
                    }
                    fallback();
                });
            });
        }
        if (plain()) { return; }
        fallback();
    }

    function finishStream(res, cb) {
        if (!res || !res.url) { return cb({ kind: 'parse' }); }
        cb(null, {
            url: res.url,
            userAgent: res.headers ? uaOf(res.headers) : (looksLikeUA(res.agent) ? res.agent : ''),
            headers: res.headers || {}
        });
    }

    var DramaApi = {
        CODE: CODE,
        BASE: BASE,
        settings: settings,
        topics: topics,
        channels: channels,
        search: search,
        resolve: resolve,
        /* exposed for tests */
        _seal: seal,
        _unseal: unseal,
        _b64encode: b64encode,
        _b64decode: b64decode,
        resetSettings: function () { settingsCache = null; settingsHost = null; }
    };
    global.DramaApi = DramaApi;
    if (typeof module !== 'undefined' && module.exports) { module.exports = DramaApi; }
}(typeof window !== 'undefined' ? window : (typeof globalThis !== 'undefined' ? globalThis : this)));
