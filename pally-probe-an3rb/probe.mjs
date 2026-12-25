const UA='Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36';
const SITE='https://anime3rb.com';
const br=(s,n=1000)=>{s=String(s||'');return s.length>n?JSON.stringify(s.slice(0,n))+'...['+s.length+']':JSON.stringify(s);};
async function get(url, headers={}){
  const t0=Date.now();
  try{
    const r=await fetch(url,{headers:Object.assign({'User-Agent':UA,'Accept':'text/html,application/xhtml+xml,application/json;q=0.9,*/*;q=0.8','Accept-Language':'ar,en;q=0.8'},headers),redirect:'follow',signal:AbortSignal.timeout(30000)});
    const text=await r.text();
    const h={}; for(const k of ['server','content-type','cf-mitigated','cf-ray','cache-control','access-control-allow-origin','content-length','x-frame-options']){if(r.headers.get(k))h[k]=r.headers.get(k);}
    return {url:r.url,status:r.status,headers:h,text,ms:Date.now()-t0};
  }catch(e){return {url,status:0,error:e.message,ms:Date.now()-t0};}
}
function isChallenge(t){return /Just a moment|cf-challenge|__cf_chl|Attention Required|challenge-platform/i.test(t||'');}
function links(html, base=SITE){
  const out=new Set();
  const re=/href=["']([^"'#]+)["']/gi; let m;
  while((m=re.exec(html||''))!==null){ out.add(m[1]); }
  return [...out];
}
async function main(){
  console.log('=== HOME ===');
  const home=await get(SITE+'/');
  console.log('home', home.status, home.ms+'ms', home.error||'', 'len', (home.text||'').length, 'challenge', isChallenge(home.text), 'hdrs', JSON.stringify(home.headers));
  if(home.text){
    console.log('title', br((/<title>([\s\S]*?)<\/title>/i.exec(home.text)||[])[1],200));
    const cls=(home.text.match(/class=["']([^"']+)["']/gi)||[]).slice(0,60);
    console.log('classes sample', br(cls.join(' | '),1200));
    console.log('scripts', br((home.text.match(/<script[^>]*src=["'][^"']+["']/gi)||[]).slice(0,30).join(' '),1500));
    console.log('api refs', br([...new Set((home.text.match(/["']\/[a-z0-9_\-]+\/[a-z0-9_\-]+[^"']*/gi)||[]).filter(x=>/api|wp-json|ajax|livewire|json/.test(x)))].slice(0,30).join(' '),800));
    const ls=links(home.text);
    const paths={}; for(const l of ls){ let p=l.replace(/^https?:\/\/[^/]+/,''); const seg=p.split('/').filter(Boolean); const key='/'+(seg[0]||''); paths[key]=(paths[key]||0)+1; }
    console.log('home link groups', br(paths,800));
    console.log('non title/episode links', br(ls.filter(l=>!/\/titles\/|\/episode\/|\/download\//.test(l)).slice(0,60).join(' '),1500));
    console.log('img hosts', br([...new Set((home.text.match(/https?:\/\/[^"'\s)]+\.(?:jpg|jpeg|png|webp)/gi)||[]).map(u=>u.split('/')[2]))].join(' '),500));
  }

  console.log('=== ENDPOINT PROBES ===');
  for(const u of ['/wp-json/wp/v2/posts?per_page=2','/api','/api/anime','/api/anim','/robots.txt','/sitemap.xml','/search?q=naruto']){
    const r=await get(SITE+u);
    console.log(u, r.status, r.ms+'ms', r.error||'', 'len', (r.text||'').length, 'ct', r.headers&&r.headers['content-type'], 'challenge', isChallenge(r.text), br(r.text,220));
  }

  console.log('=== SERIES PAGE one-piece ===');
  const ser=await get(SITE+'/titles/one-piece');
  console.log('series', ser.status, ser.error||'', 'len', (ser.text||'').length, 'challenge', isChallenge(ser.text));
  const S=ser.text||'';
  if(S){
    console.log('h1', br((/<h1[\s\S]*?<\/h1>/i.exec(S)||[])[0],400));
    const epHrefs=[...new Set((S.match(/\/episode\/one-piece\/\d+/g)||[]))];
    console.log('ep links', epHrefs.length, br(epHrefs.slice(0,3).join(' ')+' ... '+epHrefs.slice(-2).join(' '),300));
    console.log('has pagination link', /page=2|المزيد/.test(S));
    console.log('classes series', br((S.match(/class=["'][^"']*(?:episode|ep-|item|card|row|grid|list)[^"']*["']/gi)||[]).slice(0,40).join(' '),1200));
    console.log('genres/links', br(links(S).filter(l=>!/\/episode\/one-piece|\/titles\//.test(l)).slice(0,50).join(' '),1200));
    const related=(S.match(/\/titles\/[^"'?#]+/g)||[]); console.log('related titles', br([...new Set(related)].slice(0,30).join(' '),800));
  }

  console.log('=== EPISODE PAGE one-piece/1180 ===');
  const ep=await get(SITE+'/episode/one-piece/1180');
  console.log('episode', ep.status, ep.error||'', 'len', (ep.text||'').length, 'challenge', isChallenge(ep.text));
  const E=ep.text||'';
  if(E){
    const frames=(E.match(/<iframe\b[^>]*>/gi)||[]); console.log('iframes', br(frames.join('\n'),800));
    const vid=[...new Set(E.match(/https?:\\?\/\\?\/video\.vid3rb\.com\/[^\s"'<>\\]+/gi)||[])]; console.log('vid3rb', br(vid.slice(0,10).join(' '),800));
    console.log('video_sources?', /video_sources/.test(E));
    console.log('player fields', br((E.match(/(?:currentVideoUrl|video_url|player_url|stream_url|embed_url)\s*[:=]\s*["'][^"']+["']/gi)||[]).slice(0,5).join(' '),500));
    const dls=(E.match(/href=["'][^"']*download[^"']*["']/gi)||[]); console.log('downloads', dls.length, br(dls.slice(0,6).join(' '),900));
    const m3u=[...new Set(E.match(/[^\s"']+\.(?:m3u8|mp4)[^\s"']*/gi)||[])]; console.log('media in html', br(m3u.slice(0,8).join(' '),600));
    const servers=[...new Set(E.match(/data-(?:src|url|embed|server|player)=["'][^"']+["']/gi)||[])]; console.log('data attrs', br(servers.slice(0,20).join(' '),900));
    console.log('scripts', br((E.match(/<script[^>]*>[\s\S]{0,120}?<\/script>/gi)||[]).slice(-8).join('\n'),1200));
  }
  let playerUrl='';
  if(E){ const m=/https?:\/\/video\.vid3rb\.com\/player\/[^\s"'<>]+/i.exec(E.replace(/&amp;/g,'&')); if(m) playerUrl=m[0]; }
  console.log('playerUrl', playerUrl);
  if(!playerUrl && frames && frames.length){ const m=/src=["']([^"']+)["']/i.exec(frames[frames.length-1]); if(m) playerUrl=m[1].replace(/&amp;/g,'&'); }

  if(playerUrl){
    console.log('=== PLAYER PAGE ===');
    const p=await get(playerUrl,{Referer:SITE+'/', Origin:SITE});
    console.log('player', p.status, p.error||'', 'len', (p.text||'').length, 'hdrs', JSON.stringify(p.headers));
    const P=p.text||'';
    const m=/video_sources\s*[:=]\s*(\[[\s\S]*?\])/i.exec(P);
    console.log('sources raw', br(m?m[1]:'',1200));
    const urls=[...new Set(P.match(/https?:\\?\/\\?\/video\.vid3rb\.com\/(?:video|hls)\/[^\s"'<>\\]+/gi)||[])].map(u=>u.replace(/\\\//g,'/'));
    console.log('source urls', urls.length, br(urls.join('\n'),1500));
    if(urls.length){
      const first=urls[0];
      const h=await fetch(first,{method:'HEAD',headers:{'User-Agent':UA,Referer:playerUrl},signal:AbortSignal.timeout(20000)}).then(r=>({status:r.status,ct:r.headers.get('content-type'),len:r.headers.get('content-length')})).catch(e=>({err:e.message}));
      console.log('HEAD first source', JSON.stringify(h));
      const g=await fetch(first,{headers:{'User-Agent':UA,Referer:playerUrl,Range:'bytes=0-1'},signal:AbortSignal.timeout(20000)}).then(async r=>({status:r.status,ct:r.headers.get('content-type'),cr:r.headers.get('content-range'),len:r.headers.get('content-length')})).catch(e=>({err:e.message}));
      console.log('GET range first source', JSON.stringify(g));
      const noRef=await fetch(first,{method:'HEAD',headers:{'User-Agent':UA},signal:AbortSignal.timeout(20000)}).then(r=>({status:r.status,ct:r.headers.get('content-type')})).catch(e=>({err:e.message}));
      console.log('HEAD no referer', JSON.stringify(noRef));
    }
  }
}
main().catch(e=>{console.error('FATAL',e);process.exit(1);});
