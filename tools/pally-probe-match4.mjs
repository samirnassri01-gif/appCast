// pally probe 4: follow data-go + watch pages, 2027-01-01
const BUA = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36';
async function get(url, opts = {}) {
  const ctl = new AbortController(); const tm = setTimeout(() => ctl.abort(), opts.timeout || 15000);
  try {
    const r = await fetch(url, { redirect: 'follow', signal: ctl.signal, headers: Object.assign({ 'User-Agent': BUA, 'Accept': '*/*', 'Accept-Language': 'ar,en;q=0.8' }, opts.headers || {}) });
    const t = await r.text(); clearTimeout(tm);
    return { status: r.status, url: r.url, len: t.length, text: t, ct: r.headers.get('content-type') || '' };
  } catch (e) { clearTimeout(tm); return { status: 0, url, err: (e && e.name === 'AbortError') ? 'timeout' : String(e && e.message || e), len: 0, text: '' }; }
}
const log = (...a) => console.log(...a);
const b64 = s => Buffer.from(String(s), 'base64').toString('utf8');
log('== NOW', new Date().toISOString());

// 1. data-go decode from each API
const APIS = [
  ['KLB', 'https://sporttvlive.net/wp-json/klv/v1/matches', 'https://sporttvlive.net'],
  ['KOL', 'https://xonline.online/wp-json/kol/v1/matches', 'https://xonline.online'],
  ['YLV', 'https://livefootballscores.live/wp-json/ylv/v1/matches', 'https://livefootballscores.live']
];
for (const [tag, api, base] of APIS) {
  const r = await get(api);
  let j = null; try { j = JSON.parse(r.text); } catch (e) {}
  const html = j ? (j.rows || j.html || '') : '';
  const gos = [...html.matchAll(/data-go=["']([^"']+)["']/g)].map(m => m[1]);
  const ids = [...html.matchAll(/id=["']m-([a-z0-9]+)["']/g)].map(m => m[1]);
  log('\n== ' + tag, 'rows', gos.length, 'ids', ids.slice(0, 5).join(','));
  if (gos.length) {
    const u = b64(gos[0]);
    log(' go0 ->', u.slice(0, 160));
    const g1 = await get(u, { headers: { Referer: base + '/' } });
    log(' GO PAGE', g1.status, g1.url.slice(0, 120), g1.len, g1.ct);
    const t = g1.text || '';
    const ifr = [...new Set([...t.matchAll(/<iframe[^>]+src=["']([^"']+)["']/gi)].map(x => x[1]))].slice(0, 5);
    log('  ifr', ifr.join(' | ').slice(0, 400));
    const m3 = [...new Set([...t.matchAll(/https?:\/\/[^"'\s<>]+?\.m3u8[^"'\s<>]*/g)].map(x => x[0]))].slice(0, 4);
    log('  m3u8', m3.join(' | ').slice(0, 300));
    const scripts = [...new Set([...t.matchAll(/<script[^>]+src=["']([^"']+)["']/g)].map(x => x[1]))].filter(s => !/google|gtag|jquery/i.test(s)).slice(0, 6);
    log('  scripts', scripts.join(' | ').slice(0, 400));
    const emb = [...new Set([...t.matchAll(/https?:\/\/[^"'\s<>]*(?:embed|player|stream|cast|watch|\.php|live)[^"'\s<>]*/g)].map(x => x[0]))].filter(q => !/facebook|twitter|whatsapp|google|gstatic|fonts|jquery|youtube\.com/i.test(q)).slice(0, 8);
    log('  emb', emb.join(' | ').slice(0, 500));
    // follow first iframe
    if (ifr.length) {
      const fu = new URL(ifr[0], g1.url).toString();
      const fr = await get(fu, { headers: { Referer: g1.url } });
      log('  FOLLOW', fu.slice(0, 130), fr.status, fr.len, fr.ct);
      log('   body', fr.text.slice(0, 400).replace(/\s+/g, ' '));
      const ifr2 = [...new Set([...fr.text.matchAll(/<iframe[^>]+src=["']([^"']+)["']/gi)].map(x => x[1]))].slice(0, 4);
      log('   ifr2', ifr2.join(' | ').slice(0, 300));
      const m32 = [...new Set([...fr.text.matchAll(/https?:\/\/[^"'\s<>]+?\.m3u8[^"'\s<>]*/g)].map(x => x[0]))].slice(0, 4);
      log('   m3u8', m32.join(' | ').slice(0, 300));
    }
  }
}

// 2. yallakoora.tv match page: find player-related scripts/inline
{
  const u = 'https://www.yallakoora.tv/matches/leeds-united-vs-everton-2027-01-01/';
  const r = await get(u);
  const t = r.text || '';
  log('\n== YK match page', r.status, r.len);
  const sc = [...new Set([...t.matchAll(/<script[^>]+src=["']([^"']+)["']/g)].map(x => x[1]))].filter(s => !s.startsWith('data:'));
  log(' scripts', sc.join(' | ').slice(0, 500));
  for (const s of sc.slice(0, 8)) {
    if (/soccer|theme|player|match|app|live/i.test(s)) {
      const abs = new URL(s, r.url).toString();
      const jr = await get(abs);
      if (!jr.status) continue;
      const hits = ['iframe', 'player', 'stream', 'watch', 'server', 'm3u8', 'wp-json', 'admin-ajax'];
      const found = hits.filter(h => jr.text.includes(h));
      log(' JS', abs.slice(-70), jr.status, jr.len, 'hits', found.join(','));
      for (const h of ['iframe', 'wp-json', 'admin-ajax', 'player']) {
        const i = jr.text.indexOf(h);
        if (i >= 0) log('   ', h, '::', jr.text.slice(Math.max(0, i - 150), i + 250).replace(/\s+/g, ' '));
      }
    }
  }
  // look for tab2 content in page
  const tabIdx = t.indexOf('tab2');
  if (tabIdx >= 0) log(' TAB2 ::', t.slice(tabIdx - 200, tabIdx + 700).replace(/\s+/g, ' '));
}

// 3. yalla-score match page: JS endpoints
{
  const r = await get('https://yalla-score.com/match/1557552-leeds-vs-everton');
  const js = await get('https://yalla-score.com/assets/js/app.js?v=1792404283');
  log('\n== YS app.js', js.status, js.len);
  const urls = [...new Set([...js.text.matchAll(/["'`]([^"'`]*(?:\/api\/|fetch\(|\/match|\/live|\.json)[^"'`]*)["'`]/g)].map(m => m[1]))].slice(0, 20);
  log(' urls', urls.join(' | ').slice(0, 700));
  const i = js.text.indexOf('fetch(');
  if (i >= 0) log(' fetch ::', js.text.slice(i - 100, i + 500).replace(/\s+/g, ' '));
}

// 4. koralivez match links
{
  const r = await get('https://koralivez.com/matches-today/');
  const t = r.text || '';
  log('\n== KORALIVEZ');
  const links = [...new Set([...t.matchAll(/href=["']([^"']*match[^"']*)["']/g)].map(m => m[1]))].slice(0, 10);
  log(' links', links.join(' | ').slice(0, 500));
  const i = t.indexOf('data-id');
  if (i >= 0) log(' around', t.slice(i - 300, i + 400).replace(/\s+/g, ' '));
}
