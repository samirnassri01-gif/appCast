const BUA = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36';
const TUA = 'Mozilla/5.0 (SMART-TV; LINUX; Tizen 5.5) AppleWebKit/537.36 (KHTML, like Gecko) Version/5.5 TV Safari/537.36';
async function get(url, opts = {}) {
  const ctl = new AbortController(); const tm = setTimeout(() => ctl.abort(), opts.timeout || 15000);
  try {
    const r = await fetch(url, { redirect: 'follow', signal: ctl.signal, headers: Object.assign({ 'User-Agent': opts.ua || BUA, 'Accept': '*/*', 'Accept-Language': 'ar,en;q=0.8' }, opts.headers || {}) });
    const t = await r.text(); clearTimeout(tm);
    return { status: r.status, url: r.url, len: t.length, text: t, ct: r.headers.get('content-type') || '' };
  } catch (e) { clearTimeout(tm); return { status: 0, url, err: String(e && e.message || e), len: 0, text: '' }; }
}
const L = (...a) => console.log(...a);
const uniq = a => [...new Set(a)];
function snip(t, re, max=8, span=110) {
  const out = []; let m; let n=0; const r = new RegExp(re.source, re.flags.includes('g')?re.flags:re.flags+'g');
  while ((m = r.exec(t)) && n < max) {
    const i = m.index;
    out.push(t.slice(Math.max(0,i-span), i+span).replace(/\s+/g,' '));
    n++;
  }
  return out;
}
const sites = [
  ['FABOR', 'https://fabor-tv.vip/'],
  ['KLV', 'https://sporttvlive.net/'],
  ['KOL', 'https://xonline.online/'],
  ['YLV', 'https://livefootballscores.live/'],
  ['YKTV', 'https://www.yallakoora.tv/matches-today/'],
  ['YSCORE', 'https://yalla-score.com/matches'],
  ['YST', 'https://yala-shot-tv.live/matches-today-1/']
];
for (const [name, url] of sites) {
  const r = await get(url);
  const t = r.text || '';
  L('\n===== ' + name, r.status, r.len, r.url);
  const srcs = uniq([...t.matchAll(/<script[^>]+src=["']([^"']+)["']/gi)].map(x => x[1])).slice(0, 12);
  L(' scripts:', srcs.join(' | ').slice(0, 600));
  const links = uniq([...t.matchAll(/href=["']([^"']+)["']/gi)].map(x => x[1])).filter(x => /watch|player|match|live|stream|go/i.test(x)).slice(0, 20);
  L(' links:', links.join(' | ').slice(0, 900));
  const dg = t.match(/data-(?:go|src|watch|url|match|id)=["'][^"']{0,200}["']/gi) || [];
  L(' dataAttrs:', dg.slice(0, 10).join(' ').slice(0, 700));
  const inl = snip(t, /watch|player|embed|m3u8|data-go|goUrl|streamUrl|window\.location|location\.href/i, 10, 130);
  for (const s of inl) L('  inline:', s);
  const base = new URL(r.url || url);
  let sc = 0;
  for (const s of srcs) {
    if (sc >= 6) break;
    let abs; try { abs = new URL(s, base.href).href; } catch(e){ continue; }
    if (new URL(abs).host !== base.host) continue;
    if (/jquery|bootstrap|lucide|fontawesome|tailwind|gtag|analytics|rmp-hlsjs/i.test(abs)) continue;
    sc++;
    const jr = await get(abs);
    L('  JS', abs.replace(base.origin,''), jr.status, jr.len);
    const hits = snip(jr.text, /m3u8|playervv|watch|embed|data-go|\/go\/|stream|\.php\?|\/api\//i, 12, 90);
    for (const h of hits) L('    js:', h);
  }
}
{
  const u = 'https://912acsss8af382.siiir.online/playervv5.php?match=4741916&key=298a5fb08863d3e7ec37e2ded1df0ee3&app=1';
  const r = await get(u);
  L('\n===== FABOR PLAYER', r.status, r.len, r.url);
  for (const s of snip(r.text, /m3u8|ky|stream|fetch|ajax|\.php|json|src=|__isTV/, 14, 140)) L('  f:', s);
  const srcs = uniq([...r.text.matchAll(/<script[^>]+src=["']([^"']+)["']/gi)].map(x => x[1]));
  L(' scripts:', srcs.join(' | ').slice(0, 500));
  for (const s of srcs) {
    let abs; try { abs = new URL(s, r.url).href; } catch(e){continue;}
    if (/rmp-hlsjs|disable-devtools/i.test(abs)) continue;
    const jr = await get(abs);
    L('  JS', abs.slice(-60), jr.status, jr.len);
    for (const h of snip(jr.text, /m3u8|playervv|\.php\?|fetch\(|XMLHttpRequest|\.ajax|streamUrl|source=|hlsUrl/i, 16, 100)) L('    p:', h);
  }
}
for (const u of ['https://sporttvlive.net/wp-json/klv/v1/matches?day=tomorrow','https://sporttvlive.net/', 'https://sporttvlive.net/?p=live']) {
  const r = await get(u);
  L('\n===== KLV EXTRA', u, r.status, r.len);
  for (const s of snip(r.text, /data-go|watch\.php|\/watch\/|\/go\/|player|embed/i, 8, 120)) L('  k:', s);
}
L('\nDONE');
