// pally probe: fabor chain 2027-01-01
const UA = 'Mozilla/5.0 (SMART-TV; LINUX; Tizen 5.5) AppleWebKit/537.36 (KHTML, like Gecko) Version/5.5 TV Safari/537.36';
const TIZEN = UA;
const sleep = (ms) => new Promise(r => setTimeout(r, ms));

async function grab(url, headers = {}, method = 'GET') {
  try {
    const r = await fetch(url, { redirect: 'manual', headers, method });
    const t = await r.text();
    const h = {};
    for (const [k, v] of r.headers) h[k] = v;
    return { status: r.status, loc: r.headers.get('location'), text: t, h };
  } catch (e) { return { status: 0, err: String(e), text: '' }; }
}

function cut(s, n = 600) { s = String(s || ''); return s.length > n ? s.slice(0, n) + ' …[' + s.length + ']' : s; }

(async () => {
  console.log('== NOW', new Date().toISOString());

  // 1) schedule hosts
  for (const host of ['https://fabor-tv.vip', 'https://sirtv.vip', 'https://fabor.tv', 'https://fabor-tv.to']) {
    const u = host + '/wp-json/albasportapi/v1/matches?date=20270101';
    const r = await grab(u, { 'User-Agent': UA });
    let count = 'n/a', ids = '';
    try { const j = JSON.parse(r.text); count = j.count; ids = (j.matches || []).map(m => m.match_id + ':' + m.event_status + ':' + m.event_time).join(' '); } catch (e) {}
    console.log('SCHED', host, 'status', r.status, 'len', r.text.length, 'count', count, ids, r.err || '', r.loc ? ('loc ' + r.loc) : '');
  }

  let targets = [];
  try {
    const r = await grab('https://fabor-tv.vip/wp-json/albasportapi/v1/matches?date=20270101', { 'User-Agent': UA });
    const j = JSON.parse(r.text);
    targets = (j.matches || []).map(m => ({ id: String(m.match_id), status: m.event_status, time: m.event_time }));
  } catch (e) { console.log('sched parse fail', e); }
  console.log('TARGETS', JSON.stringify(targets));
  // pick live one, else last
  const live = targets.find(t => t.status === 'live') || targets[targets.length - 1];
  const ids = [live.id];
  for (const t of targets) if (t.id !== live.id && ids.length < 2) ids.push(t.id);

  for (const id of ids) {
    console.log('\n===== MATCH', id);
    for (const red of ['https://fabor.kora-live.app/?m=' + id + '&p=87350', 'https://korat.kora-live.app/?m=' + id + '&p=87350']) {
      const r = await grab(red, { 'User-Agent': UA });
      console.log('REDIRECT', red, '->', r.status, 'len', r.text.length, r.err || '', r.loc ? ('loc ' + r.loc) : '');
      const lines = (r.text || '').split(/\n/).filter(l => /PLAYER_HOST|APP_PLAYER|playerv|kora-live|__player|location/i.test(l));
      for (const l of lines.slice(0, 12)) console.log('  R|', cut(l.trim(), 300));
      const ph = (r.text || '').match(/PLAYER_HOST\s*=\s*['"]([^'"]+)['"]/);
      const ap = (r.text || '').match(/APP_PLAYER\s*=\s*['"]([^'"]*)['"]/);
      const host = ph ? ph[1] : 'n2.sirtv.info';
      const appPlayer = ap ? ap[1].replace(/&amp;/g, '&') : '';
      console.log('  parsed host=', host, ' appPlayer=', cut(appPlayer, 200));
      if (red.indexOf('fabor.kora-live.app') === -1) continue;

      const wrap = 'https://' + host + '/hard/2908c7d4425d87350.html?match=' + id;
      const w = await grab(wrap, { 'User-Agent': UA, Referer: 'https://fabor.kora-live.app/' });
      console.log('WRAPPER', wrap, '->', w.status, 'len', w.text.length, w.err || '');
      for (const l of (w.text || '').split(/\n/).filter(l => /__playerSrc|playerv|key=|match=/.test(l)).slice(0, 10)) console.log('  W|', cut(l.trim(), 300));

      let pv = '';
      const m = (w.text || '').match(/__playerSrc\s*=\s*'([^']+)'\s*\+\s*encodeURIComponent\(m\)\s*\+\s*'([^']*)'/);
      if (m) pv = m[1] + encodeURIComponent(id) + m[2].replace(/&amp;/g, '&');
      if (!pv) { const f = (w.text || '').match(/https?:\/\/[^'"\s<>]+playerv5\.php[^'"\s<>]*/); if (f) pv = f[0]; }
      console.log('  playerSrc=', cut(pv, 300));

      const pvVariants = [];
      if (pv) pvVariants.push(pv);
      if (appPlayer) pvVariants.push(appPlayer.replace(/\{m\}/g, id));
      pvVariants.push('https://912acsss8af382.siiir.online/playervv5.php?match=' + id + '&key=298a5fb08863d3e7ec37e2ded1df0ee3&app=1');

      for (const u of pvVariants) {
        const p = await grab(u, { 'User-Agent': UA, Referer: wrap });
        console.log('PLAYERPAGE', u, '->', p.status, 'len', p.text.length, 'xfo=' + (p.h['x-frame-options'] || ''), 'csp=' + cut(p.h['content-security-policy'] || '', 80), p.err || '');
        console.log('  endedStub=', /match has ended|match ended/i.test(p.text), ' has_0x=', /var\s+_0x\s*=/.test(p.text), ' hasK=', /var\s+k\s*=/.test(p.text), ' has-tabsConfig=', /tabsConfig|activeDomains/.test(p.text));
        console.log('  title=', cut((p.text.match(/<title[^>]*>([^<]*)<\/title>/i) || [])[1] || '', 120));
        const scripts = [...p.text.matchAll(/<script\b[^>]*\bsrc\s*=\s*["']([^"']+)["'][^>]*>\s*<\/script>/gi)].map(x => x[1]);
        console.log('  scripts=', JSON.stringify(scripts.map(s => cut(s, 140))));
        if (p.text.length < 4000) console.log('  BODY:', cut(p.text.replace(/\s+/g, ' '), 1200));
        // inline script summary
        const inline = [...p.text.matchAll(/<script(?![^>]*\bsrc\b)[^>]*>([\s\S]*?)<\/script>/gi)].map(x => x[1]).join('\n');
        console.log('  inlineLen=', inline.length, ' inlineHas_0x=', inline.indexOf('_0x') >= 0, ' snippet=', cut(inline.replace(/\s+/g, ' '), 400));
        // decode _0x if present
        if (inline.indexOf('_0x') >= 0 || /var\s+_0x\s*=/.test(p.text)) {
          const mm = p.text.match(/var\s+_0x\s*=\s*["']([^"']+)["']/);
          const kk = p.text.match(/var\s+k\s*=\s*["']([^"']+)["']/);
          if (mm && kk) {
            try {
              const raw = Buffer.from(mm[1], 'base64').toString('latin1');
              let dec = ''; for (let i = 0; i < raw.length; i++) dec += String.fromCharCode(raw.charCodeAt(i) ^ kk[1].charCodeAt(i % kk[1].length));
              console.log('  TABS_DECODED:', cut(dec, 1500));
            } catch (e) { console.log('  decode fail', e.message); }
          }
        }
        // fetch scripts on same host
        for (const s of scripts.slice(0, 8)) {
          let abs = s;
          if (s.startsWith('//')) abs = 'https:' + s;
          else if (s.startsWith('/')) abs = new URL(u).origin + s;
          else if (!/^https?:/i.test(s)) abs = new URL(s, u).href;
          const sameHost = new URL(abs).host === new URL(u).host;
          const sr = await grab(abs, { 'User-Agent': UA, Referer: u });
          const opts = (sr.text.match(/\?\./g) || []).length;
          let optAt = [];
          let idx = -1; while ((idx = sr.text.indexOf('?.', idx + 1)) !== -1 && optAt.length < 5) optAt.push(cut(sr.text.slice(Math.max(0, idx - 40), idx + 40).replace(/\s+/g, ' '), 100));
          console.log('  SCRIPT', cut(abs, 160), 'sameHost', sameHost, '->', sr.status, 'len', sr.text.length, 'optionalChainCount', opts, sr.err || '');
          for (const o of optAt) console.log('     OC|', o);
        }
        // /kt test on domains in decoded config
      }
    }
  }

  // /kt with referer on siiir player host
  for (const dom of ['https://912acsss8af382.siiir.online']) {
    for (const ref of ['https://fabor.kora-live.app/', 'https://912acsss8af382.siiir.online/', '']) {
      const r = await grab(dom + '/kt', { 'User-Agent': UA, Referer: ref, Origin: 'https://912acsss8af382.siiir.online' });
      console.log('KT', dom, 'ref=', ref || '(none)', '->', r.status, cut(r.text, 200), r.err || '');
    }
  }
})();
