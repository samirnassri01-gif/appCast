const BUA='Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36';
async function get(u,o={}){const c=new AbortController();const t=setTimeout(()=>c.abort(),o.timeout||20000);try{const r=await fetch(u,{redirect:'follow',signal:c.signal,headers:Object.assign({'User-Agent':o.ua||BUA,'Accept':'*/*','Referer':o.ref||''},o.headers||{})});const x=await r.text();clearTimeout(t);return{status:r.status,url:r.url,len:x.length,text:x};}catch(e){clearTimeout(t);return{status:0,url:u,len:0,text:'',err:String(e&&e.message||e)};}}
const L=(...a)=>console.log(...a);
const host='https://912acsss8af382.siiir.online/';
for(const f of ['b7e2d91f4a8c3065e2sc7d9f1a4b8c3ev33.js','337ea903f50ac981414dfdddg0dssfsfsss459sc142984finalv3v279.js']){
  const j=await get(host+f);
  const t=j.text;
  const oc=(t.match(/\?\./g)||[]).length, nc=(t.match(/\?\?/g)||[]).length;
  L('== JS',f,j.status,j.len,'optChain',oc,'nullish',nc,'m3u8',/m3u8/i.test(t),'fetch(',(t.match(/fetch\(/g)||[]).length);
  let idx=t.indexOf('?.'); if(idx>=0) L('  oc ctx:', t.slice(idx-120, idx+160).replace(/\s+/g,' '));
  idx=t.indexOf('??'); if(idx>=0) L('  nc ctx:', t.slice(idx-120, idx+160).replace(/\s+/g,' '));
  for (const pat of ['XMLHttpRequest','WebSocket','atob(','_0x']) { L('  has', pat, t.indexOf(pat)); }
  const hosts=[...new Set((t.match(/https?:\/\/[a-z0-9.\-]+\.[a-z]{2,}/gi)||[]))].filter(h=>!/w3\.org|googleapis|gstatic|cdn\.radiant|jwplayer|jwpcdn|siiir\.online/i.test(h)).slice(0,20);
  L('  hosts:', hosts.join(' '));
}
{
  const r=await get('https://912acsss8af382.siiir.online/playervv5.php?match=4741916&key=298a5fb08863d3e7ec37e2ded1df0ee3&app=1');
  const t=r.text;
  L('\n== PLAYERVV5', r.status, r.len);
  const inl=[...t.matchAll(/<script\b([^>]*)>([\s\S]*?)<\/script>/gi)].filter(m=>!/src\s*=/i.test(m[1])).map(m=>m[2]);
  inl.forEach((c,i)=>L(' inline',i,'len',c.length,'isTV',/__isTV/.test(c),'bundle',/bundle\s*=/.test(c),'head',c.slice(0,120).replace(/\s+/g,' ')));
  L(' body ids:', [...t.matchAll(/id=["']([^"']+)["']/g)].map(x=>x[1]).slice(0,20).join(','));
}
L('\nDONE12');
