// pally probe 6, 2027-01-01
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
const b64d = s => Buffer.from(String(s).replace(/[^A-Za-z0-9+/=]/g, ''), 'base64').toString('binary');
function decodeTabs(html) {
  const m = html.match(/var\s+_0x\s*=\s*["']([^"']+)["']/);
  const k = html.match(/var\s+k\s*=\s*["']([^"']+)["']/);
  if (!m || !k) return null;
  try { const raw = b64d(m[1]); let out = ''; for (let i = 0; i < raw.length; i++) out += String.fromCharCode(raw.charCodeAt(i) ^ k[1].charCodeAt(i % k[1].length)); return JSON.parse(out); } catch (e) { return { err: String(e) }; }
}
log('== NOW', new Date().toISOString());

// A. fabour full tabsConfig + pool probes
{
  const ps = await get('https://912acsss8af382.siiir.online/playerv5.php?match=4741916&key=298a5fb08863d3e7ec37e2ded1df0ee3');
  const tabs = decodeTabs(ps.text);
  log('== FABOR tabs keys', tabs ? Object.keys(tabs).join(',') : 'none');
  log(' JSON', JSON.stringify(tabs).slice(0, 4000));
  if (tabs && tabs.random_pools) {
    for (const k of Object.keys(tabs.random_pools)) {
      for (const u of tabs.random_pools[k].slice(0, 3)) {
        const r = await get(u, { ua: TUA });
        log(' POOL', k, u.slice(0, 90), '->', r.status, r.len, r.ct, 'm3u8', /#EXTM3U/.test(r.text), r.text.slice(0, 90).replace(/\s+/g, ' '));
      }
    }
  }
  if (tabs && tabs.cfPools) {
    for (const k of Object.keys(tabs.cfPools).slice(0, 2)) {
      for (const u of tabs.cfPools[k].slice(0, 2)) {
        const r = await get(u, { ua: TUA });
        log(' CFP', k, u.slice(0, 90), '->', r.status, r.len, r.ct, 'm3u8', /#EXTM3U/.test(r.text));
      }
    }
  }
  // signed flow with allowed referer
  const kt = await get('https://912acsss8af382.siiir.online/kt', { ua: TUA, headers: { Referer: 'https://912acsss8af382.siiir.online/' } });
  let j = null; try { j = JSON.parse(kt.text); } catch (e) {}
  log(' KT', kt.status, j ? ('sid len ' + String(j.sid).length) : kt.text.slice(0, 80));
  if (j && tabs && tabs.tabs && tabs.tabs[0]) {
    const crypto = await import('node:crypto');
    const mapTabPath = p => { p = String(p || '').replace(/^\/+/, ''); if (!p.startsWith('kooora/')) p = 'kooora/' + p; const r = p.slice(7); const map = [['tw/', '_hlv'], ['am/', '_hlv'], ['tvv/', '_tvv'], ['ttd/', '_ttd'], ['mx/', '_mux'], ['nmx/', '_nmx'], ['adx/', '_adx'], ['bg/', '_bg'], ['kc/', '_kc'], ['sc/', '_sc'], ['loco/', '_loco'], ['lc/', '_loco']]; for (const [pre, suf] of map) if (r.startsWith(pre)) return 'kooora/' + r.slice(pre.length) + suf; if (r.startsWith('cf/')) return 'kooora/' + r.slice(3); return 'kooora/' + r; };
    const path = mapTabPath(tabs.tabs[0].path);
    const ts = Math.floor(Date.now() / 1000);
    const nonce = 'Ab12' + (ts % 100000).toString(36);
    const token = crypto.createHash('md5').update(path + j.sid + j.key).digest('hex');
    const u = 'https://912acsss8af382.siiir.online/' + path + '?ts=' + ts + '&nonce=' + nonce + '&token=' + token + '&sid=' + j.sid;
    const pl = await get(u, { ua: TUA, headers: { Referer: 'https://912acsss8af382.siiir.online/' } });
    log(' SIGNED PLAYLIST', pl.status, pl.len, pl.ct, 'm3u8', /#EXTM3U/.test(pl.text), pl.text.slice(0, 200).replace(/\s+/g, ' '));
    const pl2 = await get(u, { ua: TUA });
    log(' SIGNED PLAYLIST noraferer', pl2.status, pl2.len, 'm3u8', /#EXTM3U/.test(pl2.text));
  }
}

// B. klv one row raw
{
  const r = await get('https://sporttvlive.net/wp-json/klv/v1/matches');
  let j; try { j = JSON.parse(r.text); } catch (e) { }
  const html = j ? String(j.rows || '') : '';
  const i = html.indexOf('id="m-');
  log('\n== KLV first row', html.slice(i, i + 1600).replace(/\s+/g, ' '));
  const go = html.match(/data-go=[^ >]*/);
  log(' go attr', go ? go[0].slice(0, 120) : 'none');
  const href = html.match(/href=["']([^"']+)["']/);
  log(' first href', href ? href[1] : 'none');
  // theme app.js data-go handler
  const js = await get('https://sporttvlive.net/wp-content/themes/koora-live-bw/assets/js/app.js?ver=1.0.0.1798047795');
  const gi = js.text.indexOf('data-go');
  const gh = js.text.indexOf('KLV_API');
  log(' appjs len', js.len, 'data-go idx', gi, 'KLV_API idx', gh);
  if (gh >= 0) log(' api ctx::', js.text.slice(gh - 200, gh + 500).replace(/\s+/g, ' '));
  if (gi >= 0) log(' go ctx::', js.text.slice(gi - 200, gi + 500).replace(/\s+/g, ' '));
  const all = js.text.match(/data-[a-z]+/g) || [];
  log(' data attrs', [...new Set(all)].join(','));
}

// C. yalla-score api
{
  for (const u of ['https://yalla-score.com/api/scores', 'https://yalla-score.com/api/scores?day=today']) {
    const r = await get(u);
    log('\n== YS', u, r.status, r.len, r.ct, r.text.slice(0, 300).replace(/\s+/g, ' '));
  }
}

// D. socertv today matches
{
  const r = await get('https://socertv.com/today-matches/');
  log('\n== SOCERTV', r.status, r.url, r.len, (r.text.match(/<title>([^<]*)/) || [])[1]);
  const m3 = [...new Set([...r.text.matchAll(/https?:\/\/[^"'\s<>]+?\.m3u8[^"'\s<>]*/g)].map(x => x[0]))].slice(0, 3);
  log(' m3u8', m3.join(' '));
  const ifr = [...new Set([...r.text.matchAll(/<iframe[^>]+src=["']([^"']+)["']/gi)].map(x => x[1]))].slice(0, 3);
  log(' ifr', ifr.join(' ').slice(0, 200));
}
