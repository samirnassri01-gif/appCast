// pally probe 7, 2027-01-01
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
const log = (...a) => console.log(...a);
log('== NOW', new Date().toISOString());

// 1. fabour player page with Tizen UA vs desktop: page + its script
for (const ua of [BUA, TUA]) {
  const tag = ua === TUA ? 'TIZEN' : 'DESK';
  const u = 'https://912acsss8af382.siiir.online/playerv5.php?match=4741916&key=298a5fb08863d3e7ec37e2ded1df0ee3';
  const r = await get(u, { ua });
  const scripts = [...new Set([...r.text.matchAll(/<script[^>]+src=["']([^"']+)["']/g)].map(x => x[1]))];
  log('\n== FABOR PAGE', tag, r.status, r.len, 'scripts', JSON.stringify(scripts));
  for (const s of scripts) {
    if (/final|v3v|bundle|player/i.test(s)) {
      const abs = new URL(s, u).toString();
      const jr = await get(abs, { ua });
      const oc = (jr.text.match(/\?\./g) || []).length;
      log('  SCRIPT', tag, abs.slice(-50), jr.status, jr.len, 'optChainRaw', oc, 'isTV', jr.text.includes('__isTV'), 'kt', jr.text.includes('/kt'));
    }
  }
  const tv = r.text.indexOf('__isTV');
  log('  inline isTV idx', tv, tv >= 0 ? r.text.slice(tv - 150, tv + 150).replace(/\s+/g, ' ') : '');
}

// 2. klv data-go -> watch page chain
{
  const r = await get('https://sporttvlive.net/wp-json/klv/v1/matches?day=yesterday');
  let j; try { j = JSON.parse(r.text); } catch (e) { }
  const html = j ? String(j.rows || '') : '';
  const m = html.match(/data-go=["']?([A-Za-z0-9+/=]+)/);
  log('\n== KLV yesterday go?', m ? 'yes' : 'no', 'len', html.length);
  let target = null;
  if (m) target = Buffer.from(m[1], 'base64').toString('utf8');
  if (!target) {
    const r2 = await get('https://sporttvlive.net/wp-json/klv/v1/matches');
    let j2; try { j2 = JSON.parse(r2.text); } catch (e) { }
    const h2 = j2 ? String(j2.rows || '') : '';
    const m2 = h2.match(/data-go=["']?([A-Za-z0-9+/=]+)/);
    if (m2) target = Buffer.from(m2[1], 'base64').toString('utf8');
    log(' today go?', target ? target.slice(0, 120) : 'no');
  }
  if (target) {
    log(' target', target.slice(0, 160));
    const g = await get(target, { headers: { Referer: 'https://sporttvlive.net/' } });
    log(' GOTO', g.status, g.url.slice(0, 120), g.len, g.ct, 'title', (g.text.match(/<title>([^<]*)/) || [])[1]);
    const t = g.text || '';
    const ifr = [...new Set([...t.matchAll(/<iframe[^>]+src=["']([^"']+)["']/gi)].map(x => x[1]))].slice(0, 5);
    log(' ifr', ifr.join(' | ').slice(0, 300));
    const m3 = [...new Set([...t.matchAll(/https?:\/\/[^"'\s<>]+?\.m3u8[^"'\s<>]*/g)].map(x => x[0]))].slice(0, 3);
    log(' m3u8', m3.join(' '));
    const sc = [...new Set([...t.matchAll(/<script[^>]+src=["']([^"']+)["']/g)].map(x => x[1]))].slice(0, 8);
    log(' js', sc.join(' | ').slice(0, 300));
    log(' body', t.slice(0, 400).replace(/\s+/g, ' '));
  }
}

// 3. yalla-score match page: look for player/watch link
{
  const r = await get('https://yalla-score.com/match/1557552-leeds-vs-everton');
  const t = r.text || '';
  log('\n== YS match', r.status, r.len);
  const links = [...new Set([...t.matchAll(/<a[^>]+href=["']([^"']+)["'][^>]*>([^<]{0,50})/g)].map(m => m[1] + ' [' + m[2].trim().slice(0, 20) + ']'))].filter(x => /watch|live|stream|player|بث|شاهد/i.test(x)).slice(0, 10);
  log(' links', links.join(' | ').slice(0, 500));
  const dg = t.match(/data-(?:go|src|watch|url)=["']([^"']+)["']/g) || [];
  log(' data', dg.slice(0, 10).join(' ').slice(0, 400));
}
