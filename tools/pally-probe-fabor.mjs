// pally probe 4
const UA = 'Mozilla/5.0 (SMART-TV; LINUX; Tizen 5.5) AppleWebKit/537.36 (KHTML, like Gecko) Version/5.5 TV Safari/537.36';
import crypto from 'node:crypto';

async function grab(url, headers = {}, method = 'GET') {
  try {
    const r = await fetch(url, { redirect: 'manual', headers, method });
    const t = await r.text();
    const h = {}; for (const [k, v] of r.headers) h[k] = v;
    return { status: r.status, loc: r.headers.get('location'), text: t, h };
  } catch (e) { return { status: 0, err: String(e), text: '', h: {} }; }
}
const md5 = (s) => crypto.createHash('md5').update(s).digest('hex');
const cut = (s, n = 220) => { s = String(s || ''); return s.length > n ? s.slice(0, n) + ' …[' + s.length + ']' : s; };

(async () => {
  const id = '4741916';
  const PH = 'https://912acsss8af382.siiir.online';
  const pv = PH + '/playerv5.php?match=' + id + '&key=298a5fb08863d3e7ec37e2ded1df0ee3';
  const p = await grab(pv, { 'User-Agent': UA });
  const mm = p.text.match(/var\s+_0x\s*=\s*["']([^"']+)["']/);
  const kk = p.text.match(/var\s+k\s*=\s*["']([^"']+)["']/);
  const raw = Buffer.from(mm[1], 'base64').toString('latin1');
  let dec = ''; for (let i = 0; i < raw.length; i++) dec += String.fromCharCode(raw.charCodeAt(i) ^ kk[1].charCodeAt(i % kk[1].length));
  const cfg = JSON.parse(dec);
  const tabs = (cfg.tabs || []).map(t => t.path);
  const mapPath = (tabPath) => {
    let path = String(tabPath).replace(/^\//, ''); if (!path.startsWith('kooora/')) path = 'kooora/' + path;
    const r0 = path.slice(7);
    const mapR = [[/^tw\//, '_hlv'], [/^am\//, '_hlv'], [/^tvv\//, '_tvv'], [/^ttd\//, '_ttd'], [/^mx\//, '_mux'], [/^nmx\//, '_nmx'], [/^adx\//, '_adx'], [/^bg\//, '_bg'], [/^kc\//, '_kc'], [/^sc\//, '_sc'], [/^loco\//, '_loco'], [/^lc\//, '_loco']];
    for (const [re, suf] of mapR) { if (re.test(r0)) return 'kooora/' + r0.replace(re, '') + suf; }
    if (r0.startsWith('cf/')) return 'kooora/' + r0.slice(3);
    return path;
  };

  // 1) /kt on cfDomains
  for (const d of (cfg.cfDomains || [])) {
    for (const [label, hdr] of [['bare', { 'User-Agent': UA }], ['origin-siiir', { 'User-Agent': UA, Origin: PH }]]) {
      const r = await grab(String(d).replace(/\/+$/, '') + '/kt', hdr);
      let j = null; try { j = JSON.parse(r.text); } catch (e) {}
      console.log('KT-CF', d, label, r.status, j && j.sid ? 'OK' : cut(r.text, 100));
    }
  }

  // 2) valid token via Referer on active domain; then playlist with token but NO referer
  for (const tab of tabs) {
    const mpath = mapPath(tab);
    for (const dom of (cfg.activeDomains || [])) {
      const dd = String(dom).replace(/\/+$/, '');
      const kt = await grab(dd + '/kt', { 'User-Agent': UA, Referer: PH + '/' });
      let j = null; try { j = JSON.parse(kt.text); } catch (e) {}
      if (!j || !j.sid) { console.log('KT fail', dd, kt.status, cut(kt.text, 80)); continue; }
      const ts = Math.floor(Date.now() / 1000);
      const nonce = 'Ab12' + (ts % 100000).toString(36);
      const token = md5(mpath + j.sid + j.key);
      const u = dd + '/' + mpath + '?ts=' + ts + '&nonce=' + nonce + '&token=' + token + '&sid=' + j.sid;
      const bare = await grab(u, { 'User-Agent': UA });
      const withRef = await grab(u, { 'User-Agent': UA, Referer: PH + '/' });
      console.log('PL bare', dd, mpath, '->', bare.status, 'm3u', bare.text.includes('#EXTM3U'), cut(bare.text.replace(/\s+/g, ' '), 90));
      console.log('PL ref ', dd, mpath, '->', withRef.status, 'm3u', withRef.text.includes('#EXTM3U'), cut(withRef.text.replace(/\s+/g, ' '), 90));
      if (withRef.status === 200 && withRef.text.includes('#EXTM3U')) {
        const vs = withRef.text.split(/\r?\n/).filter(l => l && l.charAt(0) !== '#');
        console.log('  variants', vs.length, cut(vs[0], 180));
        if (vs[0]) {
          const vu = vs[0].startsWith('http') ? vs[0] : (dd + (vs[0].startsWith('/') ? '' : '/') + vs[0]);
          const vrBare = await grab(vu, { 'User-Agent': UA });
          console.log('  VARIANT bare', vrBare.status, 'm3u', vrBare.text.includes('#EXTM3U'), cut(vrBare.text.replace(/\s+/g, ' '), 120));
          const segs = vrBare.text.split(/\r?\n/).filter(l => l && l.charAt(0) !== '#');
          if (segs[0]) {
            let su = segs[0]; if (!/^https?:/i.test(su)) su = new URL(su, vu).href;
            const sr = await fetch(su, { headers: { 'User-Agent': UA, Range: 'bytes=0-99' } }).then(async r => ({ status: r.status, ct: r.headers.get('content-type'), n: (await r.arrayBuffer()).byteLength })).catch(e => ({ err: String(e).slice(0, 80) }));
            console.log('  SEGMENT bare', cut(su, 100), JSON.stringify(sr));
          }
        }
      }
      break;
    }
    break;
  }

  // 3) /kt POST?
  const ktPost = await grab(PH + '/kt', { 'User-Agent': UA, 'Content-Type': 'application/x-www-form-urlencoded' }, 'POST');
  console.log('KT POST', ktPost.status, cut(ktPost.text, 100));
  // /kt with referer spoof variants
  for (const ref of ['https://n2.sirtv.info/', 'https://siiir.online/', 'https://www.siiir.online/', 'http://912acsss8af382.siiir.online/']) {
    const r = await grab(PH + '/kt', { 'User-Agent': UA, Referer: ref });
    console.log('KT ref', ref, '->', r.status);
  }

  // 4) player JS string table
  const pj = await grab(PH + '/337ea903f50ac981414dfdddg0dssfsfsss459sc142984finalv3v279.js', { 'User-Agent': UA });
  const s = pj.text;
  // find big string arrays
  const arrs = [...s.matchAll(/\[((?:'(?:[^'\\]|\\.)*'|"(?:[^"\\]|\\.)*")(?:\s*,\s*(?:'(?:[^'\\]|\\.)*'|"(?:[^"\\]|\\.)*"))+)\]/g)];
  let all = [];
  for (const a of arrs) {
    const items = [...a[1].matchAll(/'((?:[^'\\]|\\.)*)'|"((?:[^"\\]|\\.)*)"/g)].map(m => (m[1] !== undefined ? m[1] : m[2]));
    if (items.length > 50) all = all.concat(items);
  }
  console.log('STRARRAY total', all.length);
  const interesting = all.filter(x => /\/|kt|token|sid|referer|refer|domain|pool|cdn|hls|m3u|origin/i.test(x));
  console.log('STRARRAY interesting', JSON.stringify(interesting).slice(0, 4000));
  // fetch / kt references in raw file
  for (const kw of ['/kt', 'kt?', "'kt'", '"kt"', 'referer', 'Referer', 'origin'] ) {
    const idxs = []; let i = -1; while ((i = s.indexOf(kw, i + 1)) !== -1 && idxs.length < 4) idxs.push(i);
    console.log('RAW kw', kw, 'hits', idxs.length);
    for (const ix of idxs) console.log('   ', cut(s.slice(Math.max(0, ix - 100), ix + 120).replace(/\s+/g, ' '), 220));
  }
})();
