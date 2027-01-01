// pally probe 3
const UA = 'Mozilla/5.0 (SMART-TV; LINUX; Tizen 5.5) AppleWebKit/537.36 (KHTML, like Gecko) Version/5.5 TV Safari/537.36';
import crypto from 'node:crypto';

async function grab(url, headers = {}) {
  try {
    const r = await fetch(url, { redirect: 'manual', headers });
    const t = await r.text();
    const h = {}; for (const [k, v] of r.headers) h[k] = v;
    return { status: r.status, loc: r.headers.get('location'), text: t, h };
  } catch (e) { return { status: 0, err: String(e), text: '', h: {} }; }
}
const md5 = (s) => crypto.createHash('md5').update(s).digest('hex');
const cut = (s, n = 240) => { s = String(s || ''); return s.length > n ? s.slice(0, n) + ' …[' + s.length + ']' : s; };

(async () => {
  const id = '4741916';
  const PH = 'https://912acsss8af382.siiir.online';
  const pv = PH + '/playerv5.php?match=' + id + '&key=298a5fb08863d3e7ec37e2ded1df0ee3';
  const p = await grab(pv, { 'User-Agent': UA });
  console.log('PV', p.status, p.text.length);

  // decode tabs
  const mm = p.text.match(/var\s+_0x\s*=\s*["']([^"']+)["']/);
  const kk = p.text.match(/var\s+k\s*=\s*["']([^"']+)["']/);
  let cfg = null;
  if (mm && kk) {
    const raw = Buffer.from(mm[1], 'base64').toString('latin1');
    let dec = ''; for (let i = 0; i < raw.length; i++) dec += String.fromCharCode(raw.charCodeAt(i) ^ kk[1].charCodeAt(i % kk[1].length));
    cfg = JSON.parse(dec);
  }
  const tabs = (cfg.tabs || []).map(t => t.path);
  console.log('TABS', JSON.stringify(tabs));
  const mapPath = (tabPath) => {
    let path = String(tabPath).replace(/^\//, ''); if (!path.startsWith('kooora/')) path = 'kooora/' + path;
    const r0 = path.slice(7);
    const mapR = [[/^tw\//, '_hlv'], [/^am\//, '_hlv'], [/^tvv\//, '_tvv'], [/^ttd\//, '_ttd'], [/^mx\//, '_mux'], [/^nmx\//, '_nmx'], [/^adx\//, '_adx'], [/^bg\//, '_bg'], [/^kc\//, '_kc'], [/^sc\//, '_sc'], [/^loco\//, '_loco'], [/^lc\//, '_loco']];
    for (const [re, suf] of mapR) { if (re.test(r0)) return 'kooora/' + r0.replace(re, '') + suf; }
    if (r0.startsWith('cf/')) return 'kooora/' + r0.slice(3);
    return path;
  };

  // /kt on player host with app-like headers (no referer, Origin null)
  for (const [label, hdr] of [
    ['bare', { 'User-Agent': UA }],
    ['origin-null', { 'User-Agent': UA, Origin: 'null' }],
    ['xrw', { 'User-Agent': UA, 'X-Requested-With': 'XMLHttpRequest' }],
    ['accept-json', { 'User-Agent': UA, Accept: 'application/json' }]
  ]) {
    const r = await grab(PH + '/kt', hdr);
    let j = null; try { j = JSON.parse(r.text); } catch (e) {}
    console.log('KT-PHOST', label, r.status, j ? ('sid ' + String(j.sid).slice(0, 6) + ' ttl ' + j.ttl) : cut(r.text, 160), 'aca', r.h['access-control-allow-origin'] || '');
  }

  // /kt on active domains with each header combo incl. Origin siiir? already known 403; test whether token endpoint on player host suffices
  for (const tab of tabs) {
    const mpath = mapPath(tab);
    console.log('--- TAB', tab, '->', mpath);
    for (const ktHost of [PH, 'https://65ddcb63cafd3.livekooravip.com']) {
      const kt = await grab(ktHost + '/kt', { 'User-Agent': UA });
      let j = null; try { j = JSON.parse(kt.text); } catch (e) {}
      console.log(' KT', ktHost, kt.status, j && j.sid ? 'OK' : cut(kt.text, 80));
      if (!j || !j.sid) continue;
      const ts = Math.floor(Date.now() / 1000);
      const nonce = 'Zq7k' + (ts % 100000).toString(36);
      const token = md5(mpath + j.sid + j.key);
      for (const dom of (cfg.activeDomains || [])) {
        const dd = String(dom).replace(/\/+$/, '');
        const u = dd + '/' + mpath + '?ts=' + ts + '&nonce=' + nonce + '&token=' + token + '&sid=' + j.sid;
        const pl = await grab(u, { 'User-Agent': UA });
        console.log('  PL', dd, 'ktFrom', ktHost.slice(0, 30), '->', pl.status, 'len', pl.text.length, 'm3u', pl.text.includes('#EXTM3U'), cut(pl.text.replace(/\s+/g, ' | '), 200));
        if (pl.status === 200 && pl.text.includes('#EXTM3U')) {
          const lines = pl.text.split(/\r?\n/).filter(Boolean);
          const vs = lines.filter(l => l && l.charAt(0) !== '#');
          console.log('   variants', vs.length, cut(vs[0], 160));
          if (vs[0]) {
            const vu = vs[0].startsWith('http') ? vs[0] : (dd + (vs[0].startsWith('/') ? '' : '/') + vs[0]);
            const vr = await grab(vu, { 'User-Agent': UA });
            console.log('   VARIANT', vr.status, vr.text.length, 'm3u', vr.text.includes('#EXTM3U'), cut(vr.text.replace(/\s+/g, ' | '), 200));
            const seg = vr.text.split(/\r?\n/).filter(l => l && l.charAt(0) !== '#' && !l.startsWith('#EXT'))[0];
            if (seg) {
              let su = seg;
              if (!/^https?:/i.test(su)) su = new URL(su, vu).href;
              const sr = await fetch(su, { headers: { 'User-Agent': UA, Range: 'bytes=0-99' } }).then(async r => ({ status: r.status, ct: r.headers.get('content-type'), len: (await r.arrayBuffer()).byteLength })).catch(e => ({ err: String(e) }));
              console.log('   SEGMENT', cut(su, 120), JSON.stringify(sr));
            }
          }
        }
      }
    }
  }

  // anti-embed endpoint
  for (const hq of ['example.com', 'appassets.androidplatform.net', 'file', 'localhost', ''] ) {
    const r = await grab(PH + '/pbc?h=' + encodeURIComponent(hq) + '&m=' + id, { 'User-Agent': UA });
    console.log('PBC h=' + hq, '->', r.status, cut(r.text, 120));
  }
  for (const path of ['/pbg.js?2', '/kp-fake.html', '/wc26-blocked.html']) {
    const r = await grab(PH + path, { 'User-Agent': UA });
    console.log('GET', path, '->', r.status, 'len', r.text.length, cut(r.text.replace(/\s+/g, ' '), 300));
  }

  // pools
  const poolList = [];
  const rp = cfg.random_pools || {};
  for (const k in rp) for (const u of rp[k]) poolList.push(['rp.' + k, u]);
  const cp = cfg.cfPools || {};
  for (const k in cp) for (const u of cp[k]) poolList.push(['cf.' + k, u]);
  for (const [k, u] of poolList) {
    const r = await grab(u, { 'User-Agent': UA });
    console.log('POOL', k, cut(u, 80), '->', r.status, r.err || '', 'ct', r.h['content-type'] || '', 'len', r.text.length, cut(r.text.replace(/\s+/g, ' | '), 150));
  }
  for (const u of (cfg.random_links || [])) {
    const r = await grab(u, { 'User-Agent': UA });
    console.log('RLINK', cut(u, 120), '->', r.status, 'len', r.text.length, cut(r.text.replace(/\s+/g, ' | '), 120));
  }
  // cfDomains with mapped path? try direct
  for (const d of (cfg.cfDomains || [])) {
    const r = await grab(String(d).replace(/\/+$/, '') + '/', { 'User-Agent': UA });
    console.log('CFDOM', d, '->', r.status, 'len', r.text.length, cut(r.text.replace(/\s+/g, ' '), 100));
  }

  // player js string scan
  const pj = await grab(PH + '/337ea903f50ac981414dfdddg0dssfsfsss459sc142984finalv3v279.js', { 'User-Agent': UA });
  const s = pj.text;
  for (const kw of ['__isTV', 'pbc', 'pbg', 'wc26', 'kp-fake', 'token', 'nonce', '\bsid\b', 'activeDomains', 'random_pools', 'cfPools', 'mxFallback', 'm3u8', 'hls', 'XMLHttpRequest', 'fetch(']) {
    const re = new RegExp(kw, 'g');
    const ms = [...s.matchAll(re)];
    console.log('PJS kw', kw, 'count', ms.length);
    for (const m of ms.slice(0, 3)) console.log('   ctx', cut(s.slice(Math.max(0, m.index - 80), m.index + 100).replace(/\s+/g, ' '), 200));
  }
  // short path-like string literals
  const lits = new Set();
  for (const m of s.matchAll(/["'](\/[a-z0-9_.-]{1,24})["']/g)) lits.add(m[1]);
  console.log('PJS paths', JSON.stringify([...lits]));
})();
