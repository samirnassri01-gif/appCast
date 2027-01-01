// pally probe 2: fabor player page internals + signed flow
const UA = 'Mozilla/5.0 (SMART-TV; LINUX; Tizen 5.5) AppleWebKit/537.36 (KHTML, like Gecko) Version/5.5 TV Safari/537.36';
import crypto from 'node:crypto';

async function grab(url, headers = {}) {
  try {
    const r = await fetch(url, { redirect: 'manual', headers });
    const t = await r.text();
    const h = {}; for (const [k, v] of r.headers) h[k] = v;
    return { status: r.status, loc: r.headers.get('location'), text: t, h };
  } catch (e) { return { status: 0, err: String(e), text: '' }; }
}
const md5 = (s) => crypto.createHash('md5').update(s).digest('hex');
const cut = (s, n = 300) => { s = String(s || ''); return s.length > n ? s.slice(0, n) + ' …[' + s.length + ']' : s; };

(async () => {
  const id = '4741916';
  const pv = 'https://912acsss8af382.siiir.online/playerv5.php?match=' + id + '&key=298a5fb08863d3e7ec37e2ded1df0ee3';
  const p = await grab(pv, { 'User-Agent': UA, Referer: 'https://n2.sirtv.info/' });
  console.log('PV status', p.status, 'len', p.text.length);
  const inl = [...p.text.matchAll(/<script(?![^>]*\bsrc\b)[^>]*>([\s\S]*?)<\/script>/gi)].map(x => x[1]);
  inl.forEach((s, i) => {
    console.log('--- INLINE ' + i + ' len ' + s.length + ' ---');
    console.log(s);
  });
  console.log('--- END INLINE ---');

  // player js checks
  const pj = await grab('https://912acsss8af382.siiir.online/337ea903f50ac981414dfdddg0dssfsfsss459sc142984finalv3v279.js', { 'User-Agent': UA });
  const pjt = pj.text;
  console.log('PJS', pj.status, pjt.length,
    'refInPjs', /document\.referrer|ancestorOrigins/.test(pjt),
    'embedGuard', /window\.top|self!==top|top!==self|parent!==self/.test(pjt),
    'bc', /brightcove|bcove|gccdn|akamai|live\.fastly|jwp|jwplayer/i.test(pjt),
    'kt', /\/kt\b/.test(pjt));
  // print any lines containing referrer/ancestor/top
  for (const kw of ['document.referrer', 'ancestorOrigins', 'window.top', 'top.location']) {
    let idx = pjt.indexOf(kw);
    if (idx >= 0) console.log('PJS kw', kw, 'at', idx, cut(pjt.slice(Math.max(0, idx - 120), idx + 160), 300));
  }

  // tabs decoded
  const mm = p.text.match(/var\s+_0x\s*=\s*["']([^"']+)["']/);
  const kk = p.text.match(/var\s+k\s*=\s*["']([^"']+)["']/);
  let cfg = null;
  if (mm && kk) {
    const raw = Buffer.from(mm[1], 'base64').toString('latin1');
    let dec = ''; for (let i = 0; i < raw.length; i++) dec += String.fromCharCode(raw.charCodeAt(i) ^ kk[1].charCodeAt(i % kk[1].length));
    try { cfg = JSON.parse(dec); console.log('CFG', JSON.stringify(cfg)); } catch (e) { console.log('CFG parse fail', dec.slice(0, 400)); }
  }

  // /kt variants
  const dom = 'https://65ddcb63cafd3.livekooravip.com';
  for (const [label, hdr] of [
    ['none', {}],
    ['origin-null', { Origin: 'null' }],
    ['origin-siiir', { Origin: 'https://912acsss8af382.siiir.online' }],
    ['ref-wrap', { Referer: 'https://n2.sirtv.info/' }],
    ['ref-fabor', { Referer: 'https://fabor.kora-live.app/' }],
    ['ua-tizen', { 'User-Agent': UA }]
  ]) {
    const r = await grab(dom + '/kt', Object.assign({ 'User-Agent': UA }, hdr));
    console.log('KT dom', label, '->', r.status, cut(r.text, 240), r.err || '');
  }

  // signed playlist from first tab
  if (cfg && cfg.tabs && cfg.tabs.length) {
    const tab = cfg.tabs[0];
    let path = String(tab.path).replace(/^\//, '');
    if (!path.startsWith('kooora/')) path = 'kooora/' + path;
    let r0 = path.slice(7);
    const mapR = [[/^tw\//, '_hlv'], [/^am\//, '_hlv'], [/^tvv\//, '_tvv'], [/^ttd\//, '_ttd'], [/^mx\//, '_mux'], [/^nmx\//, '_nmx'], [/^adx\//, '_adx'], [/^bg\//, '_bg'], [/^kc\//, '_kc'], [/^sc\//, '_sc'], [/^loco\//, '_loco'], [/^lc\//, '_loco']];
    let mpath = path;
    for (const [re, suf] of mapR) { if (re.test(r0)) { mpath = 'kooora/' + r0.replace(re, '') + suf; break; } }
    console.log('TAB0', JSON.stringify(tab), '-> path', mpath);
    for (const d of (cfg.activeDomains || [dom])) {
      const dd = String(d).replace(/\/+$/, '');
      const kt = await grab(dd + '/kt', { 'User-Agent': UA });
      let j = null; try { j = JSON.parse(kt.text); } catch (e) {}
      console.log('KT', dd, kt.status, j ? ('sid ' + String(j.sid).slice(0, 8) + ' key ' + String(j.key).slice(0, 8)) : cut(kt.text, 120));
      if (j && j.sid && j.key) {
        const ts = Math.floor(Date.now() / 1000);
        const nonce = 'Ab12' + (ts % 100000).toString(36);
        const token = md5(mpath + j.sid + j.key);
        for (const [label, hdr] of [
          ['none', {}],
          ['origin-null', { Origin: 'null' }],
          ['ref-wrap', { Referer: 'https://n2.sirtv.info/' }],
          ['ref-siiir', { Referer: 'https://912acsss8af382.siiir.online/' }]
        ]) {
          const u = dd + '/' + mpath + '?ts=' + ts + '&nonce=' + nonce + '&token=' + token + '&sid=' + j.sid;
          const pl = await grab(u, Object.assign({ 'User-Agent': UA }, hdr));
          console.log('PLAYLIST', dd, label, '->', pl.status, 'ct', pl.h['content-type'] || '', 'len', pl.text.length, 'EXTM3U', pl.text.includes('#EXTM3U'), cut(pl.text.replace(/\s+/g, ' | '), 220));
          if (pl.status === 200 && pl.text.includes('#EXTM3U')) {
            const lines = pl.text.split(/\r?\n/).filter(Boolean);
            const v = lines.find(l => l.indexOf('#') !== 0);
            console.log('  first variant', cut(v, 200));
            if (v) {
              const vu = v.startsWith('http') ? v : (dd + (v.startsWith('/') ? '' : '/') + v);
              const vr = await grab(vu, Object.assign({ 'User-Agent': UA }, hdr));
              console.log('  VARIANT', label, vr.status, vr.text.length, 'EXTM3U', vr.text.includes('#EXTM3U'), cut(vr.text.replace(/\s+/g, ' | '), 200));
            }
            break;
          }
        }
      }
    }
  }

  // pool urls
  if (cfg) {
    const pools = [];
    const rp = cfg.random_pools || {};
    for (const k in rp) for (const u of rp[k]) pools.push([k, u]);
    const cp = cfg.cfPools || {};
    for (const k in cp) for (const u of cp[k]) pools.push([k, u]);
    for (const [k, u] of pools) {
      const r = await grab(u, { 'User-Agent': UA, Origin: 'null' });
      console.log('POOL', k, cut(u, 90), '->', r.status, 'ct', r.h['content-type'] || '', 'len', r.text.length, cut(r.text.replace(/\s+/g, ' | '), 160));
    }
    for (const u of (cfg.random_links || [])) console.log('RLINK', cut(u, 160));
  }

  // try playerv5 page loaded as iframe-like: with Sec-Fetch-Dest iframe
  const p2 = await grab(pv, { 'User-Agent': UA, 'Sec-Fetch-Dest': 'iframe', 'Sec-Fetch-Mode': 'navigate', 'Sec-Fetch-Site': 'cross-site' });
  console.log('PV-as-iframe', p2.status, p2.text.length, 'guard', /ancestorOrigins|document\.referrer/.test(p2.text));
  console.log('PV headers', JSON.stringify(p2.h));
})();
