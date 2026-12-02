/* Human CUSTOMER <-> OWNER notifications. No AI calls or browser notification permission. */
(() => {
 'use strict';
 const root=document.querySelector('[data-assistant]'),me=Number(root?.dataset.accountId);
 if(!me||!['CUSTOMER','OWNER'].includes(root.dataset.role))return;
 const endpoint=root.dataset.chatEndpoint,key='sannha:message-notices:'+me,lock=key+':lock';
 let stream,stopped=false,working=false,again=false,timer;
 const notices=new Map(),memory={cursor:null};
 const region=document.createElement('aside');region.className='sn-message-notifications';region.setAttribute('aria-label','Tin nhắn mới');region.setAttribute('aria-live','polite');document.body.append(region);
 const channel=typeof BroadcastChannel==='function'?new BroadcastChannel(key):null;
 function cursor(){try{const value=localStorage.getItem(key);return value!==null&&/^\d+$/.test(value)?Number(value):memory.cursor;}catch{return memory.cursor;}}
 function save(value){memory.cursor=value;try{localStorage.setItem(key,String(value));}catch{}channel?.postMessage({changed:true});}
 function paint(unread){
  document.querySelectorAll('[data-chat-unread],[data-unified-unread]').forEach(node=>{node.textContent=unread?String(unread):'';node.hidden=!unread;node.setAttribute('aria-label',unread+' tin nhắn chưa đọc');});
  if(!unread){for(const node of notices.values())node.remove();notices.clear();}
 }
 function stop(){stopped=true;stream?.close();clearInterval(timer);paint(0);channel?.close();document.dispatchEvent(new CustomEvent('sn:messages-session-ended'));}
 async function updates(after){
  const abort=new AbortController(),timeout=setTimeout(()=>abort.abort(),8000);
  try{
   const response=await fetch(endpoint+'/updates'+(after===null?'':'?after='+after),{credentials:'same-origin',cache:'no-store',signal:abort.signal});
   if(response.status===401||response.status===403||response.redirected){stop();throw Error('SESSION_ENDED');}
   if(!response.ok)throw Error('MESSAGE_UPDATES_UNAVAILABLE');return await response.json();
  }finally{clearTimeout(timeout);}
 }
 function reading(conversation){
  const panel=root.querySelector('.sn-chat-panel'),log=root.querySelector('.sn-chat-messages'),r=log.getBoundingClientRect();
  return Number(root.dataset.conversationId)===conversation&&!panel.hidden&&document.visibilityState==='visible'&&r.width>0&&r.height>0&&r.bottom>0&&r.top<innerHeight&&log.scrollHeight-log.scrollTop-log.clientHeight<40;
 }
 function toast(message){
  if(reading(message.conversationId))return;
  let node=notices.get(message.conversationId);
  if(node&&Number(node.dataset.notificationId)>=message.id)return;
  if(!node){
   node=document.createElement('article');node.className='sn-message-notification';node.dataset.messageNotification=message.conversationId;
   const open=document.createElement('button');open.type='button';open.className='sn-message-notification-open';
   open.append(document.createElement('strong'),document.createElement('p'),document.createElement('small'));open.lastChild.textContent='Mở hội thoại';
   open.onclick=()=>{const event=new CustomEvent('sn:open-conversation',{detail:{id:message.conversationId},cancelable:true});if(document.dispatchEvent(event)){node.remove();notices.delete(message.conversationId);}};
   const close=document.createElement('button');close.type='button';close.className='sn-message-notification-close';close.textContent='×';close.setAttribute('aria-label','Ẩn thông báo tin nhắn');close.onclick=()=>{node.remove();notices.delete(message.conversationId);};
   node.append(open,close);region.append(node);notices.set(message.conversationId,node);
   if(notices.size>3){const [id,old]=notices.entries().next().value;old.remove();notices.delete(id);}
  }
  node.dataset.notificationId=message.id;node.querySelector('strong').textContent='Tin nhắn từ '+message.senderName;node.querySelector('p').textContent=message.preview;
 }
 async function refresh(){
  if(stopped||!navigator.onLine)return;
  if(working){again=true;return;}working=true;
  const work=async()=>{
   for(let batch=0;batch<3&&!stopped;batch++){
    const after=cursor(),data=await updates(after);if(stopped)return;paint(data.unread);
    if(after===null){save(data.cursor);break;}
    if(document.visibilityState!=='visible')break;
    for(const message of data.messages)toast(message);
    if(data.cursor!==after)save(data.cursor);
    if(!data.hasMore)break;
    again=true;
   }
  };
  try{
   if(navigator.locks?.request)await navigator.locks.request(lock,work);
   else {
    // Older browsers coordinate the shared high-water mark; hidden tabs never claim notices.
    await new Promise(resolve=>setTimeout(resolve,Math.floor(Math.random()*100)));await work();
   }
  }catch{/* SSE ready/online/periodic reconciliation recovers persisted unread messages. */}
  finally{working=false;if(again&&!stopped){again=false;setTimeout(refresh,250);}}
 }
 function changed(event,type){
  let data={};try{data=JSON.parse(event.data);}catch{}
  if(type==='read'){notices.get(data.conversationId)?.remove();notices.delete(data.conversationId);}
  document.dispatchEvent(new CustomEvent('sn:messages-changed',{detail:{...data,type}}));refresh();
 }
 function connect(){
  if(stopped||stream)return;
  stream=new EventSource(endpoint+'/events');
  for(const type of ['ready','message','read'])stream.addEventListener(type,event=>changed(event,type));
  stream.addEventListener('heartbeat',()=>document.dispatchEvent(new CustomEvent('sn:messages-connected')));
  stream.onerror=()=>{document.dispatchEvent(new CustomEvent('sn:messages-disconnected'));refresh();};
 }
 channel?.addEventListener('message',()=>{refresh();document.dispatchEvent(new CustomEvent('sn:messages-changed',{detail:{type:'other-tab'}}));});
 window.addEventListener('storage',event=>{if(event.key===key)refresh();});
 window.addEventListener('online',refresh);
 document.addEventListener('visibilitychange',()=>{if(!document.hidden)refresh();});
 window.addEventListener('focus',refresh);
 window.addEventListener('pagehide',()=>{stream?.close();stream=null;});
 window.addEventListener('pageshow',()=>{connect();refresh();});
 window.SanNhaMessages={refresh};
 connect();refresh();timer=setInterval(()=>{if(!document.hidden)refresh();},15000);
})();
