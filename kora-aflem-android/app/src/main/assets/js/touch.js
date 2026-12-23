/* touch.js - a phone has no D-pad.
 *
 * The page was written for a Samsung remote: the arrows move a focus ring and
 * Enter activates whatever the ring is on. A finger never sends a key, so a
 * tap becomes exactly what Enter does on the element under the finger: the
 * ring moves to it, then the page's own activate() runs (the same activation
 * the remote uses).
 *
 * On the Android shell the search screen also gets a real text field above
 * the on-screen keypad, so the phone's own keyboard types the query; the
 * keypad stays for a TV-like build without a soft keyboard. */

(function (global) {
    'use strict';

    var doc = global.document;
    if (!doc || !doc.addEventListener) { return; }

    function hasBridge() {
        return typeof global.AndroidPlayer !== 'undefined' && global.AndroidPlayer;
    }

    function closestAction(node) {
        while (node && node.nodeType === 1) {
            if (node.id === 'overlay-btn') { return node; }
            if (node.getAttribute && node.getAttribute('data-action')) { return node; }
            node = node.parentNode;
        }
        return null;
    }

    function closestStar(node) {
        while (node && node.nodeType === 1) {
            if (node.className && String(node.className).indexOf('star') !== -1) { return node; }
            node = node.parentNode;
        }
        return null;
    }

    /* Put the app's focus ring on the node, then let activate() do the work. */
    function placeFocus(node, t) {
        var zones = t.buildZones();
        t.focus.zones = zones;
        for (var zi = 0; zi < zones.length; zi++) {
            var z = zones[zi];
            if (!z) { continue; }
            if (z.kind === 'grid') {
                for (var r = 0; r < z.rows.length; r++) {
                    for (var c = 0; c < z.rows[r].length; c++) {
                        if (z.rows[r][c] === node) {
                            t.focus.zi = zi; t.focus.i = r; t.focus.j = c;
                            return true;
                        }
                    }
                }
            } else {
                var arr = z.els || [];
                for (var k = 0; k < arr.length; k++) {
                    if (arr[k] === node) {
                        t.focus.zi = zi;
                        if (z.kind === 'list') { t.focus.i = k; t.focus.j = 0; }
                        else { t.focus.i = 0; t.focus.j = k; }
                        return true;
                    }
                }
            }
        }
        return false;
    }

    function onTap(event) {
        var node = closestAction(event && event.target);
        if (!node) { return; }
        var app = global.AflemApp;
        var t = app && app._test;
        if (!t) { return; }

        /* the loading/error overlay's retry button */
        if (node.id === 'overlay-btn') {
            if (app.state.overlay && app.state.overlay.open) {
                t.activate();
                event.preventDefault();
            }
            return;
        }

        /* tapping the star on a row toggles its favourite */
        if (node.getAttribute('data-action') === 'item' || node.getAttribute('data-action') === 'episode' || node.getAttribute('data-action') === 'fav') {
            var star = closestStar(event.target);
            if (star) {
                t.toggleFavRow(node);
                event.preventDefault();
                return;
            }
        }

        if (app.state.overlay && app.state.overlay.open) { return; }

        if (!placeFocus(node, t)) { return; }
        t.paintFocus();
        t.activate();
        if (event.preventDefault) { event.preventDefault(); }
    }

    /* ---------- the phone's own keyboard for search ---------- */

    function installSearchInput() {
        if (!hasBridge() || !global.AndroidPlayer.device) { return; }
        var phone = false;
        try { phone = global.AndroidPlayer.device() === 'phone'; } catch (e) { phone = false; }
        if (!phone) { return; }
        var kb = doc.getElementById('kb');
        var screen = doc.getElementById('screen-search');
        if (!kb || !screen || doc.getElementById('search-input')) { return; }

        var inp = doc.createElement('input');
        inp.id = 'search-input';
        inp.setAttribute('type', 'search');
        inp.setAttribute('placeholder', 'كتب اسم الفيلم ولا المسلسل…');
        inp.setAttribute('autocomplete', 'off');
        inp.setAttribute('autocorrect', 'off');
        inp.setAttribute('autocapitalize', 'off');
        inp.setAttribute('spellcheck', 'false');
        inp.setAttribute('enterkeyhint', 'search');
        inp.setAttribute('dir', 'rtl');
        inp.style.cssText = 'display:block;width:100%;margin:0 0 1.2vmin 0;' +
            'padding:1.4vmin 2vmin;font-size:2.6vmin;border-radius:1vmin;' +
            'border:0.3vmin solid #2e3440;background:#1a1d24;color:#f2f4f8;' +
            'font-family:inherit;outline:none;';
        screen.insertBefore(inp, kb);

        /* the soft keyboard takes half a phone screen: hide the TV keypad */
        kb.style.display = 'none';

        inp.addEventListener('input', function () {
            if (global.AflemApp && global.AflemApp.setSearchQuery) {
                global.AflemApp.setSearchQuery(inp.value);
            }
        });
        inp.addEventListener('focus', function () {
            try { global.AndroidPlayer.showKeyboard(true); } catch (e1) { /* no shell call */ }
        });
        inp.addEventListener('blur', function () {
            try { global.AndroidPlayer.showKeyboard(false); } catch (e2) { /* no shell call */ }
        });
        global.__aflemSearchInput = inp;
    }

    function install() {
        installSearchInput();
        doc.addEventListener('click', onTap, false);
    }

    if (doc.readyState === 'loading') {
        doc.addEventListener('DOMContentLoaded', install, false);
    } else {
        install();
    }
}(typeof window !== 'undefined' ? window : this));
