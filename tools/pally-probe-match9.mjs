const BUA = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36';
async function get(url, opts = {}) {
  const ctl = new AbortController(); const tm = setTimeout(() => ctl.abort(), opts.timeout || 15000);
  try {
    const r = await fetch(url, { redirect: 'follow', signal: ctl.signal, headers: Object.assign({ 'User-Agent': opts.ua || BUA, 'Accept': '*/*', 'Accept-Language': 'ar,en;q=0.8', 'Referer': opts.ref || '' }, opts.headers || {}) });
    const t = await r.text(); clearTimeout(tm);
    return { status: r.status, url: r.url, len: t.length, text: t, ct: r.headers.get('content-type') || '' };
  } catch (e) { clearTimeout(tm); return { status: 0, url, err: String(e && e.message || e), len: 0, text: '' }; }
}
const L = (...a) => console.log(...a);
const uniq = a => [...new Set(a)];
function snips(t, re, max=10, span=140) {
  const r = new RegExp(re.source, re.flags.includes('g')?re.flags:re.flags+'g'); let m, n=0; const out=[];
  while ((m = r.exec(t)) && n < max) { const i = m.index; out.push(t.slice(Math.max(0,i-span), i+span).replace(/\s+/g,' ')); n++; }
  return out;
}
function b64(s){ try { return Buffer.from(String(s).replace(/[^A-Za-z0-9+/=]/g,''),'base64').toString('utf8'); } catch(e){ return ''; } }

for (const [n,u] of [['KLV-TODAY','https://sporttvlive.net/matches-today/'],['KOL-TODAY','https://xonline.online/matches-today/'],['YLV-TODAY','https://livefootballscores.live/matches-today/']]) {
  const r = await get(u);
  const dg = [...r.text.matchAll(/data-go=["']([^"']*)["']/gi)].map(x=>x[1]).filter(Boolean);
  L('== ' + n, r.status, r.len, 'data-go count', dg.length, dg.slice(0,3).map(x=>b64(x)).join(' | ').slice(0,300));
}

// YKTV: list links + live match page raw
{
  const r = await get('https://www.yallakoora.tv/matches-today/');
  const links = uniq([...r.text.matchAll(/href=["'](https?:\/\/www\.yallakoora\.tv\/matches\/[^"']+)["']/gi)].map(x=>x[1]));
  L('\n== YKTV links', links.length, links.slice(0,4).join(' | '));
  const leeds = links.find(x=>/leeds|everton|ldz/i.test(x)) || links.find(x=>/millwall|wolves/i.test(x)) || links[0];
  const p = await get(leeds);
  L('== YKTV page', leeds, p.status, p.len);
  L('  iframes:', uniq([...p.text.matchAll(/<iframe[^>]+src=["']([^"']+)["']/gi)].map(x=>x[1])).join(' | ').slice(0,400));
  for (const s of snips(p.text, /korastar|iframe|m3u8|\.php\?|player|embed|stream|watch|data-[a-z]+=["'][^"']*https?:/i, 12, 120)) L('  y:', s);
  const srcs = uniq([...p.text.matchAll(/<script[^>]+src=["']([^"']+)["']/gi)].map(x=>x[1])).filter(x=>!/gtag|googletag|ads|jquery/i.test(x));
  L('  scripts:', srcs.join(' | ').slice(0,400));
}

// YSCORE match page raw
{
  const p = await get('https://yalla-score.com/match/1557552-leeds-vs-everton');
  L('\n== YSCORE page', p.status, p.len);
  L('  iframes:', uniq([...p.text.matchAll(/<iframe[^>]+src=["']([^"']+)["']/gi)].map(x=>x[1])).join(' | ').slice(0,400));
  for (const s of snips(p.text, /iframe|m3u8|watch|stream|embed|player|livehd|yalla-shoot|data-go/i, 12, 120)) L('  ys:', s);
}

// YST match page raw
{
  const p = await get('https://yala-shot-tv.live/matches/neom-vs/');
  L('\n== YST page', p.status, p.len);
  L('  iframes:', uniq([...p.text.matchAll(/<iframe[^>]+src=["']([^"']+)["']/gi)].map(x=>x[1])).join(' | ').slice(0,400));
  for (const s of snips(p.text, /iframe|m3u8|watch|stream|embed|player|livehd|server|data-go/i, 14, 120)) L('  t:', s);
}

// FABOR: redirect page + player scripts
{
  const r = await get('https://fabor.kora-live.app/?m=4741916&p=87350');
  L('\n== FABOR REDIR', r.status, r.len, r.url);
  for (const s of snips(r.text, /PLAYER_HOST|APP_PLAYER|location\.replace|playervv/i, 6, 180)) L('  r:', s);
  const u = 'https://912acsss8af382.siiir.online/playervv5.php?match=4741916&key=298a5fb08863d3e7ec37e2ded1df0ee3&app=1';
  const pr = await get(u);
  const host = 'https://912acsss8af382.siiir.online/';
  for (const f of ['b7e2d91f4a8c3065e2sc7d9f1a4b8c3ev33.js','337ea903f50ac981414dfdddg0dssfsfsss459sc142984finalv3v279.js']) {
    const j = await get(host + f, { ref: u });
    L('== FABOR JS', f, j.status, j.len);
    for (const s of snips(j.text, /m3u8|playervv|\.php\?|fetch\(|XMLHttpRequest|\.ajax|source|hlsUrl|streamUrl|\/api\//i, 20, 90)) L('  j:', s);
    if (f.includes('ev33')) L('  head:', j.text.slice(0,400).replace(/\s+/g,' '));
  }
}
L('\nDONE9');
