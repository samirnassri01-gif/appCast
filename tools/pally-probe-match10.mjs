const BUA='Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36';
async function get(u){const c=new AbortController();const t=setTimeout(()=>c.abort(),15000);try{const r=await fetch(u,{redirect:'follow',signal:c.signal,headers:{'User-Agent':BUA,'Accept':'*/*','Accept-Language':'ar,en;q=0.8'}});const x=await r.text();clearTimeout(t);return{status:r.status,url:r.url,len:x.length,text:x};}catch(e){clearTimeout(t);return{status:0,url:u,len:0,text:'',err:String(e&&e.message||e)};}}
const L=(...a)=>console.log(...a);const uniq=a=>[...new Set(a)];
function around(t,n,b=800,a=2500){const i=t.indexOf(n);if(i<0)return '';return t.slice(Math.max(0,i-b),i+a).replace(/\s+/g,' ');}
function anchors(t){return uniq([...t.matchAll(/<a[^>]+href=["']([^"']+)["']/gi)].map(x=>x[1]));}
{
 const r=await get('https://www.yallakoora.tv/matches-today/');
 const chunk=around(r.text,'جارية الآن',3000,2500)||around(r.text,'is-live',1500,2500);
 L('\n== YKTV live anchors',anchors(chunk).join(' | ').slice(0,900));
 L('  chunk:',chunk.slice(0,1500));
}
{
 const r=await get('https://yala-shot-tv.live/matches-today-1/');
 const chunk=around(r.text,'نيوم',1500,2500);
 L('\n== YST anchors',anchors(chunk).join(' | ').slice(0,700));
 for(const key of ['video-serv','AlbaServers','AlbaEmbed','data-serv']){const i=r.text.indexOf(key);L('  YST has',key,i,i>=0?r.text.slice(i-100,i+400).replace(/\s+/g,' '):'');}
 const p=await get('https://yala-shot-tv.live/matches/ahly-vs-2/');
 L('== YST other',p.status,p.len,'iframe?',/<iframe/i.test(p.text),'video-serv?',/video-serv/i.test(p.text));
 const j=p.text.indexOf('video-serv');if(j>=0)L('  ',p.text.slice(j-200,j+600).replace(/\s+/g,' '));
}
{
 const r=await get('https://yalla-score.com/matches');
 const chunk=around(r.text,'بين الشوطين',1500,2500)||around(r.text,'data-id="1557552"',300,2000);
 L('\n== YSCORE live anchors',anchors(chunk).join(' | ').slice(0,700));
 L('  chunk:',chunk.slice(0,1200));
}
{
 const r=await get('https://sporttvlive.net/matches-today/');
 const chunk=around(r.text,'id="m-ea603de016"',200,1800);
 L('\n== KLV live row',chunk.slice(0,1400));
}
for(const u of ['https://livehd7.com/','https://www.livehd7.com/','https://kora4live.com/','https://kooora.live/','https://livekoora.com/']){
 const r=await get(u);
 L('\n== CAND',u,r.status,r.len,r.url,'title',(r.text.match(/<title>([^<]*)</)||[])[1]||'');
 L('  links:',anchors(r.text).filter(x=>/match|watch|live|stream/i.test(x)).slice(0,12).join(' | ').slice(0,700));
}
L('\nDONE10');
