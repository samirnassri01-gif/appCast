// pally probe 5: fabor match page spoof + wrapper page
const UA = 'Mozilla/5.0 (SMART-TV; LINUX; Tizen 5.5) AppleWebKit/537.36 (KHTML, like Gecko) Version/5.5 TV Safari/537.36';
async function grab(url, headers = {}, method = 'GET', body = null) {
  try {
    const r = await fetch(url, { redirect: 'manual', headers, method, body });
    const t = await r.text();
    const h = {}; for (const [k, v] of r.headers) h[k] = v;
    return { status: r.status, loc: r.headers.get('location'), text: t, h };
  } catch (e) { return { status: 0, err: String(e), text: '', h: {} }; }
}
const cut = (s, n = 220) => { s = String(s || ''); return s.length > n ? s.slice(0, n) + ' …[' + s.length + ']' : s; };

(async () => {
  // match page
  const sch = await grab('https://fabor-tv.vip/wp-json/albasportapi/v1/matches?date=20270101', { 'User-Agent': UA });
  const list = JSON.parse(sch.text).matches || [];
  const live = list.find(m => m.event_status === 'live') || list[list.length - 1];
  const pageUrl = live.match_url;
  console.log('PAGE', pageUrl);
  const pg = await grab(pageUrl, { 'User-Agent': UA });
  console.log('PAGE status', pg.status, 'len', pg.text.length);
  const scripts = [...pg.text.matchAll(/<script\b[^>]*\bsrc\s*=\s*["']([^"']+)["'][^>]*>/gi)].map(x => x[1]);
  console.log('PAGE scripts', JSON.stringify(scripts));
  for (const kw of ['spoof', 'data-spoof', 'kora-live', 'playerv', 'watch-btn', 'data-match', 'data-watch', 'ajaxurl', 'admin-ajax', 'albasportapi', 'base64', 'iframe']) {
    const idxs = []; let i = -1; while ((i = pg.text.indexOf(kw, i + 1)) !== -1 && idxs.length < 4) idxs.push(i);
    console.log('PAGE kw', kw, 'hits', idxs.length);
    for (const ix of idxs) console.log('   ', cut(pg.text.slice(Math.max(0, ix - 150), ix + 250).replace(/\s+/g, ' '), 420));
  }
  // data-spoof attributes
  const sp = [...pg.text.matchAll(/data-spoof[^=]*=["']([^"']+)["']/g)].map(x => x[0]);
  console.log('SPOOF ATTRS', JSON.stringify(sp.map(x => cut(x, 200))));
  // inline scripts mentioning spoof
  const inl = [...pg.text.matchAll(/<script(?![^>]*\bsrc\b)[^>]*>([\s\S]*?)<\/script>/gi)].map(x => x[1]).filter(s => /spoof|resolve|watch/i.test(s));
  for (const s of inl.slice(0, 6)) console.log('INLINE', cut(s.replace(/\s+/g, ' '), 1500));

  // test spoof-resolve with guesses
  const base = 'https://fabor-tv.vip/wp-json/albasportapi/v1/spoof-resolve';
  for (const q of ['?match_id=' + live.match_id, '?id=' + live.match_id, '?m=' + live.match_id, '?match=' + live.match_id]) {
    const r = await grab(base + q, { 'User-Agent': UA, Referer: pageUrl, 'X-Requested-With': 'XMLHttpRequest' });
    console.log('SPOOF', q, '->', r.status, cut(r.text.replace(/\s+/g, ' '), 300));
  }

  // wrapper page structure
  const w = await grab('https://n2.sirtv.info/hard/2908c7d4425d87350.html?match=' + live.match_id, { 'User-Agent': UA });
  console.log('WRAP', w.status, w.text.length);
  const wscripts = [...w.text.matchAll(/<script\b[^>]*\bsrc\s*=\s*["']([^"']+)["'][^>]*>/gi)].map(x => x[1]);
  console.log('WRAP scripts', JSON.stringify(wscripts.map(s => cut(s, 160))));
  for (const kw of ['__playerSrc', 'tabsConfig', '/kt', 'playerv5', 'm3u8', 'iframe', 'app=1']) {
    const idxs = []; let i = -1; while ((i = w.text.indexOf(kw, i + 1)) !== -1 && idxs.length < 3) idxs.push(i);
    console.log('WRAP kw', kw, 'hits', idxs.length);
    for (const ix of idxs) console.log('   ', cut(w.text.slice(Math.max(0, ix - 120), ix + 200).replace(/\s+/g, ' '), 320));
  }
  const wInline = [...w.text.matchAll(/<script(?![^>]*\bsrc\b)[^>]*>([\s\S]*?)<\/script>/gi)].map(x => x[1]);
  console.log('WRAP inline count', wInline.length, 'lens', JSON.stringify(wInline.map(s => s.length)));
  for (const s of wInline) if (s.length < 4000) console.log('WINLINE', cut(s.replace(/\s+/g, ' '), 800));

  // alternate player pages
  for (const nm of ['playerv.php', 'playerv2.php', 'playerv3.php', 'playerv4.php', 'playerv6.php', 'player.php', 'playerv5old.php', 'playervv4.php', 'app.php']) {
    const r = await grab('https://912acsss8af382.siiir.online/' + nm + '?match=' + live.match_id + '&key=298a5fb08863d3e7ec37e2ded1df0ee3', { 'User-Agent': UA });
    console.log('ALT', nm, '->', r.status, 'len', r.text.length, 'opt', (r.text.match(/\?\./g) || []).length, cut(r.text.replace(/\s+/g, ' '), 80));
  }
})();
