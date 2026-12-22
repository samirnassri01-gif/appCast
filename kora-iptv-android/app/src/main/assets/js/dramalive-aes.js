/* dramalive-aes.js - AES-128-CBC + PKCS7 in plain JavaScript.
 *
 * The Tizen 5.5 WebKit has no window.crypto.subtle, so the Drama Live body
 * cipher (AES-128-CBC, key = ASCII bytes of a 16-char string, random 16-byte
 * IV, PKCS7 padding) is done here by hand. Slow (a few ms per call) and
 * dependency free. Node's crypto is used in the tests to cross-check. */

(function (global) {
    'use strict';

    /* S-box from the GF(2^8) inverse + affine map, so no 256-entry typo. */
    function xtime(x) { return ((x << 1) ^ ((x & 0x80) ? 0x1b : 0)) & 0xff; }
    function mul(a, b) {
        var r = 0;
        for (var i = 0; i < 8; i++) {
            if (b & 1) { r ^= a; }
            a = xtime(a);
            b >>= 1;
        }
        return r & 0xff;
    }
    function rotl8(x, s) { return ((x << s) | (x >> (8 - s))) & 0xff; }
    var SBOX = new Array(256);
    var INV_SBOX = new Array(256);
    (function () {
        for (var x = 0; x < 256; x++) {
            var inv = 0;
            if (x !== 0) {
                /* x^254 in GF(2^8) = inverse of x */
                var p = 1, base = x, e = 254;
                while (e > 0) {
                    if (e & 1) { p = mul(p, base); }
                    base = mul(base, base);
                    e >>= 1;
                }
                inv = p;
            }
            var s = inv ^ rotl8(inv, 1) ^ rotl8(inv, 2) ^ rotl8(inv, 3) ^ rotl8(inv, 4) ^ 0x63;
            SBOX[x] = s & 0xff;
            INV_SBOX[s & 0xff] = x;
        }
    }());

    function expandKey(key) { /* key: Uint8Array(16) -> 11 round keys of 16 bytes */
        var rk = new Array(176);
        for (var i = 0; i < 16; i++) { rk[i] = key[i]; }
        var rcon = 1;
        for (var i2 = 16; i2 < 176; i2 += 4) {
            var t0 = rk[i2 - 4], t1 = rk[i2 - 3], t2 = rk[i2 - 2], t3 = rk[i2 - 1];
            if (i2 % 16 === 0) {
                var tmp = t0;
                t0 = SBOX[t1] ^ rcon; t1 = SBOX[t2]; t2 = SBOX[t3]; t3 = SBOX[tmp];
                rcon = xtime(rcon);
            }
            rk[i2] = rk[i2 - 16] ^ t0;
            rk[i2 + 1] = rk[i2 - 15] ^ t1;
            rk[i2 + 2] = rk[i2 - 14] ^ t2;
            rk[i2 + 3] = rk[i2 - 13] ^ t3;
        }
        return rk;
    }

    function addRoundKey(st, rk, round) {
        var o = round * 16;
        for (var i = 0; i < 16; i++) { st[i] ^= rk[o + i]; }
    }
    function subBytes(st) { for (var i = 0; i < 16; i++) { st[i] = SBOX[st[i]]; } }
    function invSubBytes(st) { for (var i = 0; i < 16; i++) { st[i] = INV_SBOX[st[i]]; } }
    function shiftRows(st) {
        var t;
        /* row 1 shift 1 */
        t = st[1]; st[1] = st[5]; st[5] = st[9]; st[9] = st[13]; st[13] = t;
        /* row 2 shift 2 */
        t = st[2]; st[2] = st[10]; st[10] = t;
        t = st[6]; st[6] = st[14]; st[14] = t;
        /* row 3 shift 3 */
        t = st[15]; st[15] = st[11]; st[11] = st[7]; st[7] = st[3]; st[3] = t;
    }
    function invShiftRows(st) {
        var t;
        t = st[13]; st[13] = st[9]; st[9] = st[5]; st[5] = st[1]; st[1] = t;
        t = st[2]; st[2] = st[10]; st[10] = t;
        t = st[6]; st[6] = st[14]; st[14] = t;
        t = st[3]; st[3] = st[7]; st[7] = st[11]; st[11] = st[15]; st[15] = t;
    }
    function mixColumns(st) {
        for (var c = 0; c < 4; c++) {
            var i = c * 4;
            var a0 = st[i], a1 = st[i + 1], a2 = st[i + 2], a3 = st[i + 3];
            st[i] = mul(a0, 2) ^ mul(a1, 3) ^ a2 ^ a3;
            st[i + 1] = a0 ^ mul(a1, 2) ^ mul(a2, 3) ^ a3;
            st[i + 2] = a0 ^ a1 ^ mul(a2, 2) ^ mul(a3, 3);
            st[i + 3] = mul(a0, 3) ^ a1 ^ a2 ^ mul(a3, 2);
        }
    }
    function invMixColumns(st) {
        for (var c = 0; c < 4; c++) {
            var i = c * 4;
            var a0 = st[i], a1 = st[i + 1], a2 = st[i + 2], a3 = st[i + 3];
            st[i] = mul(a0, 14) ^ mul(a1, 11) ^ mul(a2, 13) ^ mul(a3, 9);
            st[i + 1] = mul(a0, 9) ^ mul(a1, 14) ^ mul(a2, 11) ^ mul(a3, 13);
            st[i + 2] = mul(a0, 13) ^ mul(a1, 9) ^ mul(a2, 14) ^ mul(a3, 11);
            st[i + 3] = mul(a0, 11) ^ mul(a1, 13) ^ mul(a2, 9) ^ mul(a3, 14);
        }
    }

    function encryptBlock(block, rk) {
        var st = new Array(16);
        for (var i = 0; i < 16; i++) { st[i] = block[i]; }
        addRoundKey(st, rk, 0);
        for (var r = 1; r <= 9; r++) {
            subBytes(st); shiftRows(st); mixColumns(st); addRoundKey(st, rk, r);
        }
        subBytes(st); shiftRows(st); addRoundKey(st, rk, 10);
        return st;
    }
    function decryptBlock(block, rk) {
        var st = new Array(16);
        for (var i = 0; i < 16; i++) { st[i] = block[i]; }
        addRoundKey(st, rk, 10);
        for (var r = 9; r >= 1; r--) {
            invShiftRows(st); invSubBytes(st); addRoundKey(st, rk, r); invMixColumns(st);
        }
        invShiftRows(st); invSubBytes(st); addRoundKey(st, rk, 0);
        return st;
    }

    function utf8(str) {
        var out = [];
        for (var i = 0; i < str.length; i++) {
            var c = str.charCodeAt(i);
            if (c < 0x80) { out.push(c); }
            else if (c < 0x800) { out.push(0xc0 | (c >> 6), 0x80 | (c & 0x3f)); }
            else if (c >= 0xd800 && c <= 0xdbff && i + 1 < str.length) {
                var c2 = str.charCodeAt(++i);
                var cp = 0x10000 + ((c - 0xd800) << 10) + (c2 - 0xdc00);
                out.push(0xf0 | (cp >> 18), 0x80 | ((cp >> 12) & 0x3f), 0x80 | ((cp >> 6) & 0x3f), 0x80 | (cp & 0x3f));
            } else { out.push(0xe0 | (c >> 12), 0x80 | ((c >> 6) & 0x3f), 0x80 | (c & 0x3f)); }
        }
        return out;
    }
    function fromUtf8(byteArr) {
        var s = '', i = 0;
        while (i < byteArr.length) {
            var c = byteArr[i++];
            if (c < 0x80) { s += String.fromCharCode(c); }
            else if (c >= 0xf0) {
                var cp = ((c & 0x07) << 18) | ((byteArr[i++] & 0x3f) << 12) | ((byteArr[i++] & 0x3f) << 6) | (byteArr[i++] & 0x3f);
                cp -= 0x10000;
                s += String.fromCharCode(0xd800 + (cp >> 10), 0xdc00 + (cp & 0x3ff));
            } else if (c >= 0xe0) {
                s += String.fromCharCode(((c & 0x0f) << 12) | ((byteArr[i++] & 0x3f) << 6) | (byteArr[i++] & 0x3f));
            } else {
                s += String.fromCharCode(((c & 0x1f) << 6) | (byteArr[i++] & 0x3f));
            }
        }
        return s;
    }

    function asciiKey(k) {
        var out = new Array(16);
        for (var i = 0; i < 16; i++) { out[i] = i < k.length ? k.charCodeAt(i) & 0xff : 0; }
        return out;
    }

    /* CBC encrypt of a byte array, PKCS7 padded. Returns byte array. */
    function cbcEncrypt(plain, keyBytes, iv) {
        var rk = expandKey(keyBytes);
        var pad = 16 - (plain.length % 16);
        var data = plain.slice ? plain.slice() : Array.prototype.slice.call(plain);
        for (var p = 0; p < pad; p++) { data.push(pad); }
        var out = [];
        var prev = iv.slice ? iv.slice() : Array.prototype.slice.call(iv);
        for (var off = 0; off < data.length; off += 16) {
            var blk = new Array(16);
            for (var i = 0; i < 16; i++) { blk[i] = data[off + i] ^ prev[i]; }
            var enc = encryptBlock(blk, rk);
            for (var j = 0; j < 16; j++) { out.push(enc[j]); }
            prev = enc;
        }
        return out;
    }

    /* CBC decrypt of a byte array, PKCS7 unpadded. Returns byte array. */
    function cbcDecrypt(cipher, keyBytes, iv) {
        var rk = expandKey(keyBytes);
        var out = [];
        var prev = iv.slice ? iv.slice() : Array.prototype.slice.call(iv);
        for (var off = 0; off < cipher.length; off += 16) {
            var blk = [];
            for (var i = 0; i < 16; i++) { blk.push(cipher[off + i]); }
            var dec = decryptBlock(blk, rk);
            for (var j = 0; j < 16; j++) { out.push(dec[j] ^ prev[j]); }
            prev = blk;
        }
        var pad = out[out.length - 1];
        if (pad > 0 && pad <= 16) { out = out.slice(0, out.length - pad); }
        return out;
    }

    var AES = {
        SBOX: SBOX, INV_SBOX: INV_SBOX,
        asciiKey: asciiKey,
        encryptBlock: encryptBlock, decryptBlock: decryptBlock,
        expandKey: expandKey,
        cbcEncrypt: cbcEncrypt, cbcDecrypt: cbcDecrypt,
        utf8: utf8, fromUtf8: fromUtf8,
        mul: mul, xtime: xtime
    };

    global.DramaAes = AES;
    if (typeof module !== 'undefined' && module.exports) { module.exports = AES; }
}(typeof window !== 'undefined' ? window : (typeof globalThis !== 'undefined' ? globalThis : this)));
