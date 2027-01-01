// pally probe 6
const UA = 'Mozilla/5.0 (SMART-TV; LINUX; Tizen 5.5) AppleWebKit/537.36 (KHTML, like Gecko) Version/5.5 TV Safari/537.36';
async function grab(url, headers = {}, method = 'GET', body = null) {
  try {
    const r = await fetch(url, { redirect: 'manual', headers, method, body });
    const t = await r.text();
    const h = {}; for (const [k, v] of r.headers) h[k] = v;
    return { status: r.status, loc: r.headers.get('location'), text: t, h };
  } catch (e) { return { status: 0, err: String(e), text: '', h: {} }; }
}
const cut = (s, n = 260) => { s = String(s || ''); return s.length > n ? s.slice(0, n) + ' …[' + s.length + ']' : s; };
function ctx(text, kw, max = 4, w = 160) {
  const out = []; let i = -1;
  while ((i = text.indexOf(kw, i + 1)) !== -1 && out.length < max) out.push(cut(text.slice(Math.max(0, i - w), i + w).replace(/\s+/g, ' '), w * 2));
  return out;
}

(async () => {
  const id = '4741916';
  const PH = 'https://912acsss8af382.siiir.online';
  const KEY = '298a5fb08863d3e7ec37e2ded1df0ee3';

  // 1) /kt query variants
  for (const q of ['?key=' + KEY, '?match=' + id + '&key=' + KEY, '?m=' + id, '?k=' + KEY, '?raw=1', '?app=1']) {
    const r = await grab(PH + '/kt' + q, { 'User-Agent': UA });
    console.log('KTQ', q.slice(0, 50), '->', r.status, cut(r.text, 80));
  }

  // 2) wrapper TV mode
  const w = await grab('https://n2.sirtv.info/hard/2908c7d4425d87350.html?match=' + id, { 'User-Agent': UA });
  const wt = w.text;
  console.log('WRAP len', wt.length);
  // extract the big inline scripts
  const inl = [...wt.matchAll(/<script(?![^>]*\bsrc\b)[^>]*>([\s\S]*?)<\/script>/gi)].map(x => x[1]);
  for (let i = 0; i < inl.length; i++) {
    const s = inl[i];
    console.log('INLINE#' + i, 'len', s.length, 'isTV', s.indexOf('is-tv'), 'player', s.indexOf('player'), 'stream', s.indexOf('stream'), 'hls', s.indexOf('hls'), 'mp4', s.indexOf('.mp4'));
    for (const kw of ['is-tv', 'isTV', 'SmartTV', 'stream', 'hls', '.mp4', 'video']) {
      const c = ctx(s, kw, 2, 140);
      for (const line of c) console.log('   [' + kw + ']', line);
    }
  }
  // styles / css classes for is-tv
  for (const kw of ['is-tv']) {
    for (const line of ctx(wt, kw, 6, 200)) console.log('WRAP is-tv ctx', line);
  }

  // 3) api.korafor.live
  for (const u of ['https://api.korafor.live/', 'https://api.korafor.live/game/' + id, 'https://api.korafor.live/stats/' + id]) {
    const r = await grab(u, { 'User-Agent': UA });
    console.log('KFOR', u, '->', r.status, cut(r.text.replace(/\s+/g, ' '), 300));
  }

  // 4) site JS: ajax actions & server endpoints
  const js = await grab('https://fabor-tv.vip/wp-content/themes/karim-shoot-pro-2025_3_3/public/js/AlbaYallaShoot.js?ver=1.4.3', { 'User-Agent': UA });
  console.log('SITEJS', js.status, js.text.length);
  for (const kw of ['action', 'admin-ajax', 'server', 'iframe', 'kora-live', 'playerv', 'spoof', 'match_id', 'ajax']) {
    for (const line of ctx(js.text, kw, 3, 130)) console.log('  SITEJS[' + kw + ']', line);
  }
  const actions = [...new Set([...js.text.matchAll(/action['"]?\s*[:=]\s*['"]([a-z0-9_]+)['"]/gi)].map(m => m[1]))];
  console.log('SITEJS actions', JSON.stringify(actions));
  // try common asp server ajax
  for (const act of actions.slice(0, 6)) {
    const r = await grab('https://fabor-tv.vip/wp-admin/admin-ajax.php?action=' + act + '&match_id=' + id + '&id=' + id, { 'User-Agent': UA, Referer: 'https://fabor-tv.vip/' });
    console.log('AJAX', act, '->', r.status, cut(r.text.replace(/\s+/g, ' '), 300));
  }
})();
