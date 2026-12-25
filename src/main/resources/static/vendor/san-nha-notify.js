/* Thông báo nổi: hỏi /api/notifications/feed định kỳ khi tab đang mở, hiện thông báo mới (kèo, thanh toán, đơn đặt)
   ở góc trên màn hình. Không xin quyền thông báo của trình duyệt, không gọi AI. */
(() => {
 'use strict';
 const meta=document.querySelector('meta[name="sn-notify-feed"]');
 if(!meta||!window.fetch)return;
 const feed=meta.content,base=feed.replace(/\/api\/notifications\/feed$/,''),key='sannha:notify-cursor:'+(meta.dataset.account||'');
 const POLL_MS=15000,SHOW_MS=10000,MAX_SHOWN=3;
 let busy=false,stopped=false,timer=null,memory=null;

 const region=document.createElement('aside');
 region.className='sn-notify-stack';
 region.setAttribute('aria-label','Thông báo mới');
 region.setAttribute('aria-live','polite');
 document.body.append(region);

 function cursor(){try{const v=localStorage.getItem(key);return v!==null&&/^\d+$/.test(v)?Number(v):memory;}catch{return memory;}}
 function save(v){memory=v;try{localStorage.setItem(key,String(v));}catch{}}
 // Chỉ mở link nội bộ của Sân Nhà (bắt đầu bằng một dấu /).
 function href(link){return typeof link==='string'&&/^\/(?!\/)/.test(link)?base+link:base+'/bookings';}

 function paintBadge(unread){
  document.querySelectorAll('a[href$="#notifications"]').forEach(link=>{
   let badge=link.querySelector('.nav-badge');
   if(!unread){badge?.remove();return;}
   if(!badge){badge=document.createElement('span');badge.className='nav-badge';link.append(badge);}
   badge.textContent=String(unread);badge.setAttribute('aria-label',unread+' thông báo chưa đọc');
  });
 }

 function dismiss(card){
  if(!card.isConnected||card.classList.contains('is-leaving'))return;
  card.classList.add('is-leaving');
  setTimeout(()=>card.remove(),220);
 }

 function show(item){
  const card=document.createElement('div');
  card.className='sn-notify';
  const link=document.createElement('a');
  link.className='sn-notify-link';
  link.href=href(item.link);
  link.dataset.notificationRead=base+'/notifications/'+Number(item.id)+'/read';
  const icon=document.createElement('span');icon.className='sn-notify-icon';icon.setAttribute('aria-hidden','true');
  const body=document.createElement('span');body.className='sn-notify-body';
  const title=document.createElement('strong');title.textContent='Thông báo mới';
  const text=document.createElement('span');text.className='sn-notify-text';text.textContent=item.message||'';
  const foot=document.createElement('small');foot.textContent=(item.time?item.time+' · ':'')+'Bấm để xem';
  body.append(title,text,foot);link.append(icon,body);
  const close=document.createElement('button');
  close.type='button';close.className='sn-notify-close';close.setAttribute('aria-label','Đóng thông báo');close.textContent='×';
  close.addEventListener('click',()=>dismiss(card));
  const bar=document.createElement('span');bar.className='sn-notify-timer';bar.setAttribute('aria-hidden','true');
  card.append(link,close,bar);
  region.prepend(card);
  while(region.children.length>MAX_SHOWN)region.lastElementChild.remove();

  // Tự ẩn sau vài giây; rê chuột hoặc focus vào thì dừng đếm để kịp đọc.
  let left=SHOW_MS,started=Date.now(),hide=setTimeout(()=>dismiss(card),left);
  const pause=()=>{clearTimeout(hide);left-=Date.now()-started;card.classList.add('is-paused');};
  const resume=()=>{if(card.matches(':hover,:focus-within'))return;started=Date.now();card.classList.remove('is-paused');hide=setTimeout(()=>dismiss(card),Math.max(left,1500));};
  card.addEventListener('mouseenter',pause);card.addEventListener('focusin',pause);
  card.addEventListener('mouseleave',resume);card.addEventListener('focusout',()=>setTimeout(resume,0));
  card.addEventListener('keydown',e=>{if(e.key==='Escape')dismiss(card);});
  bar.style.animationDuration=SHOW_MS+'ms';
 }

 // Trang có vùng đánh dấu data-live-refresh (vd. mục Cần xử lý của chủ sân) thì tải lại vùng đó khi có thông báo mới.
 async function refreshLive(){
  const zones=[...document.querySelectorAll('[data-live-refresh][id]')].filter(z=>!z.contains(document.activeElement));
  if(!zones.length)return;
  try{
   const response=await fetch(location.pathname+location.search,{credentials:'same-origin',cache:'no-store'});
   if(!response.ok||response.redirected)return;
   const doc=new DOMParser().parseFromString(await response.text(),'text/html');
   zones.forEach(zone=>{const fresh=doc.getElementById(zone.id);if(fresh){fresh.classList.add('is-refreshed');zone.replaceWith(document.importNode(fresh,true));}});
  }catch{/* mạng chập chờn: để lần sau */}
 }

 function stop(){stopped=true;clearInterval(timer);}

 async function poll(){
  if(stopped||busy||document.visibilityState==='hidden')return;
  busy=true;
  const abort=new AbortController(),timeout=setTimeout(()=>abort.abort(),8000);
  try{
   const after=cursor();
   const response=await fetch(feed+'?after='+(after===null?-1:after),{credentials:'same-origin',cache:'no-store',headers:{Accept:'application/json'},signal:abort.signal});
   if(response.status===401||response.status===403||response.redirected){stop();return;}
   if(!response.ok||!(response.headers.get('content-type')||'').includes('json'))return;
   const data=await response.json();
   if(typeof data.latest==="number")save(data.latest);
   paintBadge(Number(data.unread)||0);
   const items=Array.isArray(data.items)?data.items.slice().reverse():[];
   items.forEach(show);
   if(items.length)refreshLive();
  }catch{/* thử lại ở lần hỏi sau */}
  finally{clearTimeout(timeout);busy=false;}
 }

 timer=setInterval(poll,POLL_MS);
 document.addEventListener('visibilitychange',()=>{if(document.visibilityState==='visible')poll();});
 window.addEventListener('focus',poll);
 setTimeout(poll,1200);
})();
