const BUA='Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36';
async function get(u,o={}){const c=new AbortController();const t=setTimeout(()=>c.abort(),o.timeout||15000);try{const r=await fetch(u,{redirect:'follow',signal:c.signal,headers:Object.assign({'User-Agent':o.ua||BUA,'Accept':'*/*','Accept-Language':'ar,en;q=0.8','Referer':o.ref||''},o.headers||{})});const x=await r.text();clearTimeout(t);return{status:r.status,url:r.url,len:x.length,text:x,ct:r.headers.get('content-type')||''};}catch(e){clearTimeout(t);return{status:0,url:u,len:0,text:'',err:String(e&&e.message||e)};}}
const L=(...a)=>console.log(...a);const uniq=a=>[...new Set(a)];
function snips(t,re,max=12,span=140){const r=new RegExp(re.source,re.flags.includes('g')?re.flags:re.flags+'g');let m,n=0;const out=[];while((m=r.exec(t))&&n<max){const i=m.index;out.push(t.slice(Math.max(0,i-span),i+span).replace(/\s+/g,' '));n++;}return out;}
{
 const r=await get('https://p5.sami-hd.online/b-1/');
 L('== SAMI', r.status, r.len, r.url, r.ct, 'title', (r.text.match(/<title>([^<]*)</)||[])[1]||'');
 L(' iframes:', uniq([...r.text.matchAll(/<iframe[^>]+src=["']([^"']+)["']/gi)].map(x=>x[1])).join(' | ').slice(0,500));
 L(' m3u8:', uniq([...r.text.matchAll(/https?:\/\/[^"'\s<>]+\.m3u8[^"'\s<>]*/gi)].map(x=>x[0])).slice(0,5).join(' | ').slice(0,500));
 for(const s of snips(r.text,/m3u8|hls|source|file:|stream|fetch\(|\.php|api\/|player|watch/i,14,110)) L('  s:',s);
 L(' scripts:', uniq([...r.text.matchAll(/<script[^>]+src=["']([^"']+)["']/gi)].map(x=>x[1])).slice(0,10).join(' | ').slice(0,400));
}
{
 const r=await get('https://www.yallakoora.tv/matches-today/');
 const i=r.text.indexOf('m-4741916');
 L('\n== YKTV card idx', i);
 const chunk=r.text.slice(i-200, i+4500).replace(/\s+/g,' ');
 L(' anchors:', uniq([...chunk.matchAll(/href=["']([^"']+)["']/gi)].map(x=>x[1])).join(' | ').slice(0,600));
 const j=chunk.indexOf('sami-hd'); if(j>=0) L(' around sami:', chunk.slice(Math.max(0,j-500), j+500));
}
{
 const r=await get('https://kora4live.com/today-matches/');
 L('\n== K4L', r.status, r.len, r.url);
 L(' anchors:', uniq([...r.text.matchAll(/<a[^>]+href=["']([^"']+)["']/gi)].map(x=>x[1])).filter(x=>/match|watch|live|stream/i.test(x)).slice(0,15).join(' | ').slice(0,700));
 for(const s of snips(r.text,/data-go|watch|player|iframe|m3u8|serv/i,8,110)) L('  k:',s);
}
L('\nDONE11');
