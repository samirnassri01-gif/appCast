// pally probe 2: deeper site APIs + anti-embed script, 2027-01-01
const TUA = 'Mozilla/5.0 (SMART-TV; LINUX; Tizen 5.5) AppleWebKit/537.36 (KHTML, like Gecko) Version/5.5 TV Safari/537.36';
const BUA = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36';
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

// A. fabour playerv5 inline anti-embed script (full)
{
  const u = 'https://912acsss8af382.siiir.online/playerv5.php?match=4741916&key=298a5fb08863d3e7ec37e2ded1df0ee3';
  const r = await get(u);
  const scripts = [...r.text.matchAll(/<script[^>]*>([\s\S]*?)<\/script>/g)].map(m => m[1]).filter(s => s.trim());
  log('== PLAYER inline scripts', scripts.length);
  scripts.forEach((s, i) => log('S' + i, 'len', s.length, '::', s.slice(0, 2600).replace(/\s+/g, ' ')));
  // try kt with browser-like referer variations
  for (const ref of ['https://siretv.tv/', 'https://912acsss8af382.siiir.online/', 'https://fabor.kora-live.app/', 'https://www.siiir.online/']) {
    const k = await get('https://912acsss8af382.siiir.online/kt', { ua: TUA, headers: { Referer: ref, Origin: ref.replace(/\/$/, '') } });
    log('KT', ref, '->', k.status, k.text.slice(0, 60));
  }
}

// B. yalla-kora API
{
  const r = await get('https://cdn.kora-api.org/api/v1/matches');
  log('== KORAAPI', r.status, r.len, r.ct, r.text.slice(0, 700).replace(/\s+/g, ' '));
  const h = await get('https://yalla-kora.us/');
  const idx = h.text.indexOf('kora-api.org');
  log('YK page idx', idx, h.text.slice(Math.max(0, idx - 300), idx + 500).replace(/\s+/g, ' '));
  const urls = [...new Set(h.text.match(/https?:\/\/[^"'\s<>]+/g) || [])].filter(x => /kora-api|api\./i.test(x)).slice(0, 8);
  log('YK api urls', urls.join(' '));
}

// C. sites: find match links, api hints in js, probe match page
const SITES = [
  'https://yallakoora.tv', 'https://koralivez.com', 'https://darkoora.com', 'https://xonline.online',
  'https://livefootballscores.live', 'https://yalla-score.com', 'https://yalla-shoot.tv', 'https://kora4live.com',
  'https://kooora.live', 'https://livekoora.com'
];
for (const base of SITES) {
  const h = await get(base);
  const t = h.text || '';
  log('\n== SITE', base, '->', h.url, h.status, h.len);
  // match-like links
  const links = [...new Set([...t.matchAll(/href=["']([^"']+)["']/g)].map(m => m[1]))]
    .filter(x => /match|watch|live|kora|game|fixture/i.test(x) && !/\.(css|js|png|jpg|svg|webp|ico)/i.test(x))
    .slice(0, 14);
  log(' LINKS', links.join(' | ').slice(0, 700));
  // api / ajax hints in inline html
  const hints = [...new Set([...t.matchAll(/["']([^"']*(?:wp-json|admin-ajax\.php|\/api\/|ajax)[^"']*)["']/g)].map(m => m[1]))].slice(0, 8);
  log(' HINTS', hints.join(' | ').slice(0, 500));
  // script srcs
  const js = [...new Set([...t.matchAll(/<script[^>]+src=["']([^"']+)["']/g)].map(m => m[1]))].filter(x => !/googletag|google-analytics|gtag|facebook|cloudflare/i.test(x)).slice(0, 6);
  for (const src of js.slice(0, 4)) {
    if (src.startsWith('data:')) continue;
    const abs = new URL(src, h.url).toString();
    const jr = await get(abs, { timeout: 10000 });
    if (!jr.status) continue;
    const ph = [...new Set([...jr.text.matchAll(/["']([^"']*(?:wp-json|admin-ajax\.php|\/api\/|fetch\(|ajax)[^"']*)["']/g)].map(m => m[1]))].slice(0, 5);
    if (ph.length) log('  JS', abs.slice(-60), '->', ph.join(' | ').slice(0, 400));
  }
  // probe first match-like link
  const mlink = links.find(x => /\/match|\/watch|\/live\//i.test(x)) || links[0];
  if (mlink) {
    const mu = new URL(mlink, h.url).toString();
    const mr = await get(mu);
    const mt = mr.text || '';
    const ifr = [...new Set([...mt.matchAll(/<iframe[^>]+src=["']([^"']+)["']/gi)].map(m => m[1]))].slice(0, 5);
    const m3 = [...new Set([...mt.matchAll(/https?:\/\/[^"'\s<>]+?\.m3u8[^"'\s<>]*/g)].map(m => m[0]))].slice(0, 5);
    const dataAttrs = [...new Set([...mt.matchAll(/data-[a-z-]+=["'][^"']{0,80}["']/gi)].map(m => m[0]))].slice(0, 10);
    const api2 = [...new Set([...mt.matchAll(/["']([^"']*(?:wp-json|admin-ajax\.php|\/api\/)[^"']*)["']/g)].map(m => m[1]))].slice(0, 6);
    const emb = [...new Set([...mt.matchAll(/https?:\/\/[^"'\s<>]*(?:embed|player|stream|cast|\.php)[^"'\s<>]*/g)].map(m => m[0]))].slice(0, 8);
    log('  MATCH', mu.slice(0, 100), mr.status, mr.len, 'ifr', ifr.join(' ').slice(0, 300));
    log('  M3U8', m3.join(' ').slice(0, 300));
    log('  DATA', dataAttrs.join(' ').slice(0, 400));
    log('  API', api2.join(' ').slice(0, 300));
    log('  EMB', emb.join(' ').slice(0, 400));
  }
}
