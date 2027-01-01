// pally probe: fabour chain + candidate live football sites, 2027-01-01
import crypto from 'node:crypto';
const TUA = 'Mozilla/5.0 (SMART-TV; LINUX; Tizen 5.5) AppleWebKit/537.36 (KHTML, like Gecko) Version/5.5 TV Safari/537.36';
const BUA = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36';
async function get(url, opts = {}) {
  const t0 = Date.now();
  const ctl = new AbortController();
  const tm = setTimeout(() => ctl.abort(), opts.timeout || 15000);
  try {
    const r = await fetch(url, { redirect: 'follow', signal: ctl.signal, headers: Object.assign({ 'User-Agent': opts.ua || BUA, 'Accept': '*/*', 'Accept-Language': 'ar,en;q=0.8' }, opts.headers || {}) });
    const buf = Buffer.from(await r.arrayBuffer());
    clearTimeout(tm);
    return { status: r.status, url: r.url, ct: r.headers.get('content-type') || '', len: buf.length, text: buf.toString('utf8'), ms: Date.now() - t0, headers: r.headers };
  } catch (e) {
    clearTimeout(tm);
    return { status: 0, url, err: (e && e.name === 'AbortError') ? 'timeout' : String(e && e.message || e), len: 0, text: '', ms: Date.now() - t0 };
  }
}
function b64d(s) { return Buffer.from(String(s).replace(/[^A-Za-z0-9+/=]/g, ''), 'base64').toString('binary'); }
function decodeTabs(html) {
  const m = html.match(/var\s+_0x\s*=\s*["']([^"']+)["']/);
  const k = html.match(/var\s+k\s*=\s*["']([^"']+)["']/);
  if (!m || !k) return null;
  try {
    const raw = b64d(m[1]); let out = '';
    for (let i = 0; i < raw.length; i++) out += String.fromCharCode(raw.charCodeAt(i) ^ k[1].charCodeAt(i % k[1].length));
    return JSON.parse(out);
  } catch (e) { return { err: String(e) }; }
}
function mapTabPath(p) {
  p = String(p || ''); if (p[0] === '/') p = p.slice(1);
  if (!p.startsWith('kooora/')) p = 'kooora/' + p;
  const r = p.slice(7);
  const map = [['tw/', '_hlv'], ['am/', '_hlv'], ['tvv/', '_tvv'], ['ttd/', '_ttd'], ['mx/', '_mux'], ['nmx/', '_nmx'], ['adx/', '_adx'], ['bg/', '_bg'], ['kc/', '_kc'], ['sc/', '_sc'], ['loco/', '_loco'], ['lc/', '_loco']];
  for (const [pre, suf] of map) if (r.startsWith(pre)) return 'kooora/' + r.slice(pre.length) + suf;
  if (r.startsWith('cf/')) return 'kooora/' + r.slice(3);
  return 'kooora/' + r;
}
function md5(s) { return crypto.createHash('md5').update(s).digest('hex'); }
const now = () => Math.floor(Date.now() / 1000);
function log(...a) { console.log(...a); }

log('== NOW', new Date().toISOString());

// ---------- A. fabor full token chain ----------
const MID = '4741916';
{
  const r1 = await get('https://fabor.kora-live.app/?m=' + MID + '&p=87350');
  const host = (r1.text.match(/PLAYER_HOST\s*=\s*['"]([^'"]+)['"]/) || [])[1] || 'n2.sirtv.info';
  const appPlayer = (r1.text.match(/APP_PLAYER\s*=\s*['"]([^'"]*)['"]/) || [])[1] || '';
  log('RED', r1.status, 'host', host, 'appPlayer', appPlayer.slice(0, 90));
  // anti-embed inline script in redirect page?
  const anti = /ancestorOrigins/.test(r1.text);
  log('RED antiEmbedCheck', anti);
  const r2 = await get('https://' + host + '/hard/2908c7d4425d87350.html?match=' + MID, { headers: { Referer: 'https://fabor.kora-live.app/' } });
  const ps = (r2.text.match(/__playerSrc\s*=\s*'([^']+)'\s*\+\s*encodeURIComponent\(m\)\s*\+\s*'([^']*)'/) || []);
  const src = ps.length ? ps[1] + encodeURIComponent(MID) + ps[2].replace(/&amp;/g, '&') : '';
  log('WRAP', r2.status, r2.len, 'src', src.slice(0, 110));
  const r3 = await get(src, { headers: { Referer: 'https://' + host + '/' } });
  log('PLAYERPAGE', r3.status, r3.len, 'antiEmbed', /ancestorOrigins/.test(r3.text), 'title', (r3.text.match(/<title>([^<]*)/) || [])[1]);
  // print the anti-embed inline part
  const ai = r3.text.indexOf('ancestorOrigins');
  if (ai >= 0) log('ANTI|', r3.text.slice(Math.max(0, ai - 260), ai + 320).replace(/\s+/g, ' '));
  const tabs = decodeTabs(r3.text);
  if (!tabs || tabs.err) { log('TABS decode failed', tabs && tabs.err); }
  else {
    log('TABS', JSON.stringify(tabs.tabs), 'domains', tabs.activeDomains && tabs.activeDomains.length);
    const doms = tabs.activeDomains || [];
    for (let di = 0; di < Math.min(doms.length, 1); di++) {
      const dom = doms[di].replace(/\/+$/, '');
      const kt = await get(dom + '/kt', { ua: TUA });
      log('KT(no-ref)', kt.status, kt.len, kt.text.slice(0, 160).replace(/\s+/g, ' '));
      let j = null; try { j = JSON.parse(kt.text); } catch (e) {}
      if (j && j.sid && j.key) {
        const tabsPath = tabs.tabs[0].path;
        const path = mapTabPath(tabsPath);
        const ts = now();
        const nonce = 'Ab12' + (ts % 100000).toString(36);
        const token = md5(path + j.sid + j.key);
        const u = dom + '/' + path + '?ts=' + ts + '&nonce=' + nonce + '&token=' + token + '&sid=' + j.sid;
        const pl = await get(u, { ua: TUA });
        log('PLAYLIST', pl.status, pl.len, pl.ct, 'm3u8', /#EXTM3U/.test(pl.text), 'first:', pl.text.slice(0, 160).replace(/\s+/g, ' '));
        if (/#EXTM3U/.test(pl.text)) {
          const lines = pl.text.split(/\r?\n/).map(s => s.trim()).filter(Boolean);
          const varUrl = lines.find(l => l[0] !== '#');
          if (varUrl) {
            const abs = new URL(varUrl, u).toString();
            const vp = await get(abs, { ua: TUA });
            log('VARIANT', vp.status, vp.len, 'm3u8', /#EXTM3U/.test(vp.text), 'lines', vp.text.split(/\r?\n/).slice(0, 6).join(' | ').slice(0, 300));
            const seg = vp.text.split(/\r?\n/).map(s => s.trim()).find(l => l && l[0] !== '#');
            if (seg) {
              const segUrl = new URL(seg, abs).toString();
              const sr = await get(segUrl, { ua: TUA, headers: { Range: 'bytes=0-500' } });
              log('SEGMENT', sr.status, sr.len, sr.ct, 'headHex', Buffer.from(sr.text.slice(0, 8)).toString('hex'));
            }
          }
        }
      }
    }
  }
}

// ---------- B. candidate sites ----------
const SITES = [
  'https://fabor-tv.vip', 'https://siir-tv.vip', 'https://fabor-tv.to',
  'https://yallakoora.tv', 'https://yalla-kooora.net', 'https://yalla-score.com',
  'https://yalla-kora.eu', 'https://koralivez.com', 'https://darkoora.com',
  'https://xonline.online', 'https://livefootballscores.live', 'https://sportlivetv.online',
  'https://yallashoot.pro', 'https://yalla-shoot.io', 'https://yalla-shoot.tv',
  'https://kora4live.com', 'https://kora4live.net', 'https://kora4live.tv',
  'https://livekoora.tv', 'https://livekoora.com', 'https://koraonline.tv',
  'https://beinmatch.tv', 'https://beinmatch.com', 'https://hesgoal.tv',
  'https://sportlemon.tv', 'https://totalsportek.com', 'https://cricfree.live',
  'https://sportsurge.net', 'https://streameast.app', 'https://viprow.nu',
  'https://kora-live.tv', 'https://koralive.tv', 'https://yallalive.tv',
  'https://koora365.com', 'https://kora-star.com', 'https://kooora.live',
  'https://matchkora.com', 'https://kora-live.com', 'https://yalla-shoot.com'
];
for (const url of SITES) {
  const r = await get(url, { timeout: 12000 });
  if (!r.status) { log('SITE', url, 'ERR', r.err); continue; }
  const t = r.text || '';
  const title = ((t.match(/<title[^>]*>([^<]*)/i) || [])[1] || '').trim().replace(/\s+/g, ' ').slice(0, 60);
  const cf = /Just a moment|cf-browser-verification|challenge-platform|cf_chl/i.test(t);
  const iframes = (t.match(/<iframe/g) || []).length;
  const m3 = (t.match(/\.m3u8/g) || []).length;
  const apis = [...new Set((t.match(/https?:\/\/[^"'\s<>]+(?:\/wp-json\/[^"'\s<>]*|\/api\/[^"'\s<>]*)/g) || []))].slice(0, 3);
  const scripts = [...new Set((t.match(/<script[^>]+src=["']([^"']+)["']/g) || []).map(s => (s.match(/src=["']([^"']+)/) || [])[1]))].slice(0, 4);
  log('SITE', url, '->', r.status, 'final', r.url.replace(/^https?:\/\//, '').slice(0, 60), 'len', r.len, 'cf', cf, 'title[' + title + ']', 'ifr', iframes, 'm3u8', m3, 'api', apis.join(' '), 'js', scripts.join(' '));
}

// ---------- C. WordPress rest probes for candidates ----------
const WPS = ['https://yallakoora.tv', 'https://darkoora.com', 'https://xonline.online', 'https://koralivez.com', 'https://livefootballscores.live', 'https://sportlivetv.online', 'https://yalla-kooora.net', 'https://yalla-score.com', 'https://yalla-kora.eu'];
for (const b of WPS) {
  const r = await get(b + '/wp-json/', { timeout: 10000 });
  let ns = '';
  try { const j = JSON.parse(r.text); ns = Object.keys(j.namespaces || {}).join(',').slice(0, 180); } catch (e) {}
  log('WP', b, r.status, r.len, ns);
}
