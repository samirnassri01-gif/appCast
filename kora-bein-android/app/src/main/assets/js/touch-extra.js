/* touch-extra.js (Android only) - the player control bar by touch.
 *
 * The page's bar opens on any remote key (touch.js never sends keys). On a
 * phone: a tap on the video opens the bar, a tap on a button runs it. */
(function (global) {
    'use strict';
    var doc = global.document;
    if (!doc || !doc.addEventListener) { return; }

    function ctlFrom(node) {
        while (node && node.nodeType === 1) {
            if (node.getAttribute && node.getAttribute('data-ctl')) { return node; }
            node = node.parentNode;
        }
        return null;
    }

    function onClick(ev) {
        var app = global.KoraApp;
        var t = app && app._test;
        if (!t || !app.state || app.state.screen !== 'player') { return; }
        var ctl = ctlFrom(ev && ev.target);
        if (ctl) {
            t.showControls();
            t.activateControl(ctl.getAttribute('data-ctl'));
            if (ev.preventDefault) { ev.preventDefault(); }
            if (ev.stopPropagation) { ev.stopPropagation(); }
            return;
        }
        t.showControls();
    }

    doc.addEventListener('click', onClick, false);
}(typeof window !== 'undefined' ? window : this));
