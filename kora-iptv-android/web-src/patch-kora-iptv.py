# -*- coding: utf-8 -*-
# 23 Dec changes (fabor TV + Alwan 2 error hint, 17:56 fabor embed) and the
# 28 Dec fabor app-player fix applied to the Android assets unpacked from
# web-src. Fails the build when an anchor is not found.
import io, sys

def load(p): return io.open(p, encoding='utf-8').read()
def save(p, s): io.open(p, 'w', encoding='utf-8').write(s)
def rep(s, old, new, name):
    n = s.count(old)
    if n != 1:
        print('PATCH ANCHOR MISS', name, n)
        sys.exit(1)
    return s.replace(old, new)

FABOR_BRANCH = """        try { if (global.FaborApi && global.FaborApi.hideEmbed) { global.FaborApi.hideEmbed(); } } catch (eEmb) {}
        if (state.account && state.account.fabor) {
            var F = global.FaborApi;
            if (!F) { playerFailed(); return; }
            if (els.playerSub) { els.playerSub.textContent = 'جاري تحضير البث…'; }
            dbg('fabor resolve ' + (ch.name || ch.id));
            F.resolve(ch.id, function (err, res) {
                if (state.screen !== 'player') { return; }
                if (err && err.kind === 'soon') {
                    dbg(String(err.message || ''));
                    if (els.playerSub) { els.playerSub.textContent = String(err.message || ''); }
                    showPlayerHint(0);
                    return;
                }
                if (err || !res || (!res.url && !res.embed)) {
                    fatal((err && err.message) ? String(err.message) : 'فابور: ما لقيناش رابط البث');
                    return;
                }
                if (res.embed) {
                    dbg('fabor embed');
                    if (els.playerSub) { els.playerSub.textContent = 'فابور TV'; }
                    F.showEmbed(res.embed);
                    return;
                }
                var fmt = /\\.ts(\\?|$)/i.test(res.url) ? 'ts' : 'm3u8';
                dbg('fabor play ' + fmt);
                if (els.playerSub) { els.playerSub.textContent = 'فابور TV'; }
                Player.play([
                    { tier: 'avplay', url: res.url, format: fmt, userAgent: res.userAgent || '', headers: res.headers || {} },
                    { tier: 'html5', url: res.url, format: fmt, headers: res.headers || {} }
                ], playerFailed);
            }, ch.raw ? { status: ch.raw.status, time: ch.raw.time } : null);
            return;
        }
"""

DRAMA_ERR = """                    if (err || !res || !res.url) {
                        if (err && err.kind === 'playlist') {
                            fatal('دراما: ' + (err.message || 'ما لقيناش البث'));
                        } else {
                            playerFailed();
                        }
                        return;
                    }
"""

FABOR_ACCOUNT = """        {
            id: 'fabor', name: 'فابور TV', fabor: true,
            server: 'fabor', serverLabel: 'فابور تيفي · سير تيفي (نفس الموقع)',
            user: '', pass: '',
            lines: 0, exp: '',
            note: 'مباريات اليوم من فابور تيفي / سير تيفي · مباشر + لم تبدأ + انتهت · القائمة والبث كيتجددو مع كل فتحة (بلا حساب)'
        },
"""

AUTH_B = """        if (account.fabor) {
            cb(null, { status: 'Active', exp: '', maxConnections: '', activeCons: '', formats: ['m3u8'] });
            return;
        }
"""
CAT_B = """        if (account.fabor) {
            var F = global.FaborApi;
            if (!F) { return cb({ kind: 'network' }); }
            F.categories(function (err, list) {
                if (err) { return cb(err); }
                cb(null, list || []);
            });
            return;
        }
"""
STR_B = """        if (account.fabor) {
            var F2 = global.FaborApi;
            if (!F2) { return cb({ kind: 'network' }); }
            F2.streams(categoryId, function (err, list) {
                if (err) { return cb(err); }
                cb(null, list || []);
            });
            return;
        }
"""
ALL_B = """        if (account.fabor) {
            var F3 = global.FaborApi;
            if (!F3) { return cb({ kind: 'network' }); }
            F3.all(function (err, list) { if (err) { return cb(err); } cb(null, list || []); });
            return;
        }
"""

# ---- app.js ----
p = 'app/src/main/assets/js/app.js'
s = load(p)
s = rep(s, "        }\n        return pre + 'خطأ';\n    }\n\n    /* ---------- storage & per-account data ---------- */",
        "        }\n        if (err.message) { return pre + String(err.message); }\n        return pre + 'خطأ';\n    }\n\n    /* ---------- storage & per-account data ---------- */", 'errtext')
s = rep(s, "    function startChannelPlayback(ch) {\n        if (state.account && state.account.drama) {",
        "    function startChannelPlayback(ch) {\n" + FABOR_BRANCH + "        if (state.account && state.account.drama) {", 'fabor-branch')
s = rep(s, "    function leavePlayerUi() {\n        hidePlayerHint();\n        bodyClass('playing', false);\n    }",
        "    function leavePlayerUi() {\n        try { if (global.FaborApi && global.FaborApi.hideEmbed) { global.FaborApi.hideEmbed(); } } catch (eEmb2) {}\n        hidePlayerHint();\n        bodyClass('playing', false);\n    }", 'leave-embed')
s = rep(s, "                D.resolve(raw, function (err, res) {\n                    if (state.screen !== 'player') { return; }\n                    if (err || !res || !res.url) { playerFailed(); return; }\n",
        "                D.resolve(raw, function (err, res) {\n                    if (state.screen !== 'player') { return; }\n" + DRAMA_ERR, 'drama-err')
save(p, s)

# ---- api.js ----
p = 'app/src/main/assets/js/api.js'
s = load(p)
s = rep(s, "    var ACCOUNTS = [\n        {\n            id: 'drama',", "    var ACCOUNTS = [\n" + FABOR_ACCOUNT + "        {\n            id: 'drama',", 'fabor-account')
s = rep(s, "    function auth(account, cb) {\n        if (account.drama) {", "    function auth(account, cb) {\n" + AUTH_B + "        if (account.drama) {", 'auth-branch')
s = rep(s, "    function getCategories(account, cb) {\n        if (account.drama) {", "    function getCategories(account, cb) {\n" + CAT_B + "        if (account.drama) {", 'cat-branch')
s = rep(s, "    function getStreams(account, categoryId, cb) {\n        if (account.drama) {", "    function getStreams(account, categoryId, cb) {\n" + STR_B + "        if (account.drama) {", 'str-branch')
s = rep(s, "    function getAllStreams(account, cb) {\n        if (account.drama) { cb(null, []); return; }", "    function getAllStreams(account, cb) {\n" + ALL_B + "        if (account.drama) { cb(null, []); return; }", 'all-branch')
save(p, s)

# ---- index.html ----
p = 'app/src/main/assets/index.html'
s = load(p)
s = rep(s, '<div class="topbar-sub">Xtream + دراما · 10 مصادر</div>', '<div class="topbar-sub">Xtream + دراما + فابور · 11 مصدر</div>', 'subtitle')
s = rep(s, '<script src="js/dramalive.js"></script>\n<script src="js/api.js"></script>', '<script src="js/dramalive.js"></script>\n<script src="js/fabor.js"></script>\n<script src="js/api.js"></script>', 'fabor-script')
save(p, s)
print('patched ok')
