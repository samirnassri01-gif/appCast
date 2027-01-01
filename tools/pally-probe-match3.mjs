// pally probe 3: WP JSON matches APIs, match pages, fabour script, 2027-01-01
const BUA = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36';
const TUA = 'Mozilla/5.0 (SMART-TV; LINUX; Tizen 5.5) AppleWebKit/537.36 (KHTML, like Gecko) Version/5.5 TV Safari/537.36';
async function get(url, opts = {}) {
  const ctl = new AbortController(); const tm = setTimeout(() => ctl.abort(), opts.timeout || 15000);
  try {
    const r = await fetch(url, { redirect: 'follow', signal: ctl.signal, headers: Object.assign({ 'User-Agent': opts.ua || BUA, 'Accept': '*/*', 'Accept-Language': 'ar,en;q=0.8' }, opts.headers || {}) });
    const t = await r.text(); clearTimeout(tm);
    return { status: r.status, url: r.url, len: t.length, text: t, ct: r.headers.get('content-type') || '' };
  } catch (e) { clearTimeout(tm); return { status: 0, url, err: (e && e.name === 'AbortError') ? 'timeout' : String(e && e.message || e), len: 0, text: '' }; }
}
const log = (...a) => console.log(...a);
log('== NOW', new Date().toISOString());

// 1. WP JSON endpoints
const APIS = [
  ['https://sporttvlive.net/wp-json/klv/v1/matches', 'https://sporttvlive.net'],
  ['https://xonline.online/wp-json/kol/v1/matches', 'https://xonline.online'],
  ['https://livefootballscores.live/wp-json/ylv/v1/matches', 'https://livefootballscores.live']
];
for (const [api, base] of APIS) {
  for (const q of ['', '?day=today', '?date=2027-01-01']) {
    const r = await get(api + q);
    log('\nAPI', api + q, '->', r.status, r.len, r.ct);
    if (r.status === 200) {
      log(' BODY', r.text.slice(0, 900).replace(/\s+/g, ' '));
      let j = null; try { j = JSON.parse(r.text); } catch (e) {}
      if (j) {
        const keys = Object.keys(j); log(' KEYS', keys.join(',').slice(0, 200));
        const arr = j.matches || j.data || j.items || (Array.isArray(j) ? j : null);
        if (arr && arr.length) {
          log(' N', arr.length, 'ITEM', JSON.stringify(arr[0]).slice(0, 900));
          const live = arr.find(m => /live|1|in/i.test(String(m.status || m.event_status || m.is_live || ''))) || arr[0];
          const mu = live.match_url || live.url || live.link || live.permalink;
          if (mu) {
            const mr = await get(mu.startsWith('http') ? mu : base + mu);
            log(' MATCHPAGE', mu, mr.status, mr.len);
            const ifr = [...new Set([...mr.text.matchAll(/<iframe[^>]+src=["']([^"']+)["']/gi)].map(x => x[1]))].slice(0, 4);
            log('  ifr', ifr.join(' | ').slice(0, 400));
            const emb = [...new Set([...mr.text.matchAll(/https?:\/\/[^"'\s<>]*(?:embed|player|stream|cast|watch|\.php)[^"'\s<>]*/g)].map(x => x[0]))].filter(u => !/facebook|twitter|whatsapp|google|gstatic|fonts/i.test(u)).slice(0, 8);
            log('  emb', emb.join(' | ').slice(0, 500));
            const scripts = [...new Set([...mr.text.matchAll(/<script[^>]+src=["']([^"']+)["']/g)].map(x => x[1]))].slice(0, 8);
            log('  scripts', scripts.join(' | ').slice(0, 400));
            const inline = [...mr.text.matchAll(/<script(?![^>]*src)[^>]*>([\s\S]*?)<\/script>/g)].map(x => x[1]).join('\n');
            const hints = [...new Set([...inline.matchAll(/["']([^"']*(?:api|ajax|player|stream|embed|iframe|server)[^"']*)["']/gi)].map(x => x[1]))].slice(0, 12);
            log('  hints', hints.join(' | ').slice(0, 400));
            if (ifr.length) {
              const fu = new URL(ifr[0], mr.url).toString();
              const fr = await get(fu, { headers: { Referer: mr.url } });
              log('  FOLLOW', fu.slice(0, 120), fr.status, fr.len, 'm3u8', /\.m3u8/i.test(fr.text), 'ifr2', [...new Set([...fr.text.matchAll(/<iframe[^>]+src=["']([^"']+)["']/gi)].map(x => x[1]))].slice(0, 3).join(' ').slice(0, 200));
            }
            break;
          }
        }
      }
    }
    break;
  }
}

// 2. other sites match pages
const pages = [
  ['yallakoora', 'https://www.yallakoora.tv/matches/al-nawaeir-vs-qamislo-sport-2027-01-01/'],
  ['yallakoora-live', 'https://www.yallakoora.tv/matches/leeds-united-vs-everton-2027-01-01/'],
  ['yalla-score', 'https://yalla-score.com/match/1557552-leeds-vs-everton'],
  ['yala-shot-tv', 'https://yala-shot-tv.live/matches/neom-vs/'],
  ['koralivez', 'https://koralivez.com/matches-today/']
];
for (const [name, u] of pages) {
  const r = await get(u);
  log('\n== PAGE', name, u, '->', r.status, r.len);
  const t = r.text || '';
  const ifr = [...new Set([...t.matchAll(/<iframe[^>]+src=["']([^"']+)["']/gi)].map(x => x[1]))].slice(0, 6);
  log(' ifr', ifr.join(' | ').slice(0, 500));
  const emb = [...new Set([...t.matchAll(/https?:\/\/[^"'\s<>]*(?:embed|player|stream|cast|watch|\.php)[^"'\s<>]*/g)].map(x => x[0]))].filter(u2 => !/facebook|twitter|whatsapp|google|gstatic|fonts|youtube|yallakoora\.tv\/wp-content/i.test(u2)).slice(0, 8);
  log(' emb', emb.join(' | ').slice(0, 500));
  const m3 = [...new Set([...t.matchAll(/https?:\/\/[^"'\s<>]+?\.m3u8[^"'\s<>]*/g)].map(x => x[0]))].slice(0, 4);
  log(' m3u8', m3.join(' | ').slice(0, 300));
  const inline = [...t.matchAll(/<script(?![^>]*src)[^>]*>([\s\S]*?)<\/script>/g)].map(x => x[1]).join('\n');
  const hints = [...new Set([...inline.matchAll(/["']([^"']*(?:wp-json|admin-ajax|\/api\/|player|stream|embed|server|watch)[^"']*)["']/gi)].map(x => x[1]))].slice(0, 12);
  log(' hints', hints.join(' | ').slice(0, 500));
  const data = [...new Set([...t.matchAll(/data-[a-z0-9-]+=['"][^'"]{0,60}['"]/gi)].map(x => x[0]))].slice(0, 16);
  log(' data', data.join(' ').slice(0, 500));
  // find server/watch buttons
  const watch = [...new Set([...t.matchAll(/<(?:a|button)[^>]*>[^<]{0,40}(?:شاهد|Watch|بث|server|سيرفر)[^<]{0,40}</gi)].map(x => x[0].replace(/\s+/g, ' ')))].slice(0, 5);
  log(' watch', watch.join(' || ').slice(0, 500));
}

// 3. fabour final script analysis
{
  const js = await get('https://912acsss8af382.siiir.online/337ea903f50ac981414dfdddg0dssfsfsss459sc142984finalv3v279.js');
  log('\n== FABOR JS', js.status, js.len);
  for (const kw of ['__isTV', '/kt', 'md5', 'token', 'brightcove', 'tabsConfig', 'pbc', 'kp-fake', 'wc26']) {
    const idx = js.text.indexOf(kw);
    if (idx >= 0) log(' KW', kw, 'idx', idx, '::', js.text.slice(Math.max(0, idx - 120), idx + 200).replace(/\s+/g, ' '));
    else log(' KW', kw, 'none');
  }
}
