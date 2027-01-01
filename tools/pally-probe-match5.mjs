// pally probe 5: decode data-go + player chains, 2027-01-01
const BUA = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36';
async function get(url, opts = {}) {
  const ctl = new AbortController(); const tm = setTimeout(() => ctl.abort(), opts.timeout || 15000);
  try {
    const r = await fetch(url, { redirect: 'follow', signal: ctl.signal, headers: Object.assign({ 'User-Agent': BUA, 'Accept': '*/*', 'Accept-Language': 'ar,en;q=0.8' }, opts.headers || {}) });
    const t = await r.text(); clearTimeout(tm);
    return { status: r.status, url: r.url, len: t.length, text: t, ct: r.headers.get('content-type') || '' };
  } catch (e) { clearTimeout(tm); return { status: 0, url, err: String(e && e.message || e), len: 0, text: '' }; }
}
const log = (...a) => console.log(...a);
const b64 = s => Buffer.from(String(s), 'base64').toString('utf8');
log('== NOW', new Date().toISOString());

// 1. klv API rows: raw snippet + decode
for (const [tag, api, base] of [['KLB', 'https://sporttvlive.net/wp-json/klv/v1/matches', 'https://sporttvlive.net'], ['KOL', 'https://xonline.online/wp-json/kol/v1/matches', 'https://xonline.online'], ['YLV', 'https://livefootballscores.live/wp-json/ylv/v1/matches', 'https://livefootballscores.live']]) {
  const r = await get(api);
  let j; try { j = JSON.parse(r.text); } catch (e) { }
  const html = j ? String(j.rows || j.html || '') : '';
  log('\n== ' + tag, 'htmlLen', html.length);
  const i = html.indexOf('data-go');
  log(' raw@data-go:', html.slice(i, i + 120));
  const m = html.match(/data-go=["']?([A-Za-z0-9+/=]+)/);
  if (m) {
    const u = b64(m[1]);
    log(' decoded:', u.slice(0, 200));
    const g = await get(u, { headers: { Referer: base + '/' } });
    log(' GOTO', g.status, g.url.slice(0, 140), g.len, g.ct);
    const t = g.text || '';
    log('  bodyhead:', t.slice(0, 500).replace(/\s+/g, ' '));
    const ifr = [...new Set([...t.matchAll(/<iframe[^>]+src=["']([^"']+)["']/gi)].map(x => x[1]))].slice(0, 4);
    log('  ifr', ifr.join(' | ').slice(0, 300));
    const m3 = [...new Set([...t.matchAll(/https?:\/\/[^"'\s<>]+?\.m3u8[^"'\s<>]*/g)].map(x => x[0]))].slice(0, 4);
    log('  m3u8', m3.join(' | ').slice(0, 200));
    const js = [...new Set([...t.matchAll(/<script[^>]+src=["']([^"']+)["']/g)].map(x => x[1]))].slice(0, 8);
    log('  js', js.join(' | ').slice(0, 300));
    if (ifr.length) {
      const fu = new URL(ifr[0], g.url).toString();
      const fr = await get(fu, { headers: { Referer: g.url } });
      log('  IFRAME', fu.slice(0, 120), fr.status, fr.len, fr.ct, 'body', fr.text.slice(0, 300).replace(/\s+/g, ' '));
    }
  } else { log(' no data-go found; classes:', (html.match(/class="[^"]+"/g) || []).slice(0, 5).join(' ; ').slice(0, 300)); }
}

// 2. yallakoora.tv match page tab1 content & scripts
{
  const r = await get('https://www.yallakoora.tv/matches/leeds-united-vs-everton-2027-01-01/');
  const t = r.text || '';
  log('\n== YK scripts total', (t.match(/<script/g) || []).length, 'with src', (t.match(/<script[^>]+src=/g) || []).length);
  const i = t.indexOf('id="tab1"');
  if (i >= 0) log(' tab1:', t.slice(i, i + 1800).replace(/\s+/g, ' '));
  for (const kw of ['iframe', 'stream', 'player', 'server', 'embed', 'm3u8', 'watch']) {
    const k = t.toLowerCase().indexOf(kw);
    log(' kw', kw, k, k >= 0 ? t.slice(Math.max(0, k - 100), k + 200).replace(/\s+/g, ' ') : '');
  }
}

// 3. yalla-score fragment + live API
{
  const fr = await get('https://yalla-score.com/fragment/matches/today/120');
  log('\n== YS fragment', fr.status, fr.len, fr.text.slice(0, 300).replace(/\s+/g, ' '));
  const js = await get('https://yalla-score.com/assets/js/app.js?v=1792404283');
  const idx = js.text.indexOf("fetch('/");
  const idx2 = js.text.indexOf('poll');
  log(' appjs poll::', js.text.slice(Math.max(0, idx2 - 300), idx2 + 700).replace(/\s+/g, ' '));
  const urls = [...new Set([...js.text.matchAll(/['"](\/[^'"\s]{2,80})['"]/g)].map(m => m[1]))].slice(0, 25);
  log(' paths', urls.join(' '));
}

// 4. yala-shot-tv match page for a live match from matches-today-1
{
  const r = await get('https://yala-shot-tv.live/matches-today-1/');
  const t = r.text || '';
  const links = [...new Set([...t.matchAll(/href=["']([^"']*\/matches\/[^"']+)["']/g)].map(m => m[1]))].slice(0, 6);
  log('\n== YST links', links.join(' | ').slice(0, 400));
  if (links.length) {
    const mr = await get(links[0]);
    log(' match', links[0], mr.status, mr.len);
    const ifr = [...new Set([...mr.text.matchAll(/<iframe[^>]+src=["']([^"']+)["']/gi)].map(x => x[1]))].slice(0, 5);
    log('  ifr', ifr.join(' | ').slice(0, 300));
    const a2 = [...new Set([...mr.text.matchAll(/href=["'](https?:\/\/[^"']*(?:live|watch|stream)[^"']*)["']/gi)].map(x => x[1]))].filter(u => !/yala-shot|facebook|twitter/.test(u)).slice(0, 6);
    log('  outlinks', a2.join(' | ').slice(0, 400));
    const m3 = [...new Set([...mr.text.matchAll(/https?:\/\/[^"'\s<>]+?\.m3u8[^"'\s<>]*/g)].map(x => x[0]))].slice(0, 4);
    log('  m3u8', m3.join(' | ').slice(0, 200));
  }
}
