/* Separate AI assistance and private customer-owner conversations. */
(() => {
 'use strict';
 const root=document.querySelector('[data-assistant]');if(!root)return;
 const launch=root.querySelector('.sn-chat-launch'),panel=root.querySelector('.sn-chat-panel'),form=root.querySelector('form'),input=form.querySelector('textarea'),send=form.querySelector('button'),log=root.querySelector('[role=log]'),status=root.querySelector('.sn-chat-status'),peer=root.querySelector('.sn-chat-peer'),reset=root.querySelector('.sn-chat-reset'),older=root.querySelector('.sn-chat-older'),suggestions=root.querySelector('.sn-chat-suggestions');
 const aiEndpoint=root.dataset.endpoint,chatEndpoint=root.dataset.chatEndpoint,role=root.dataset.role||'',me=Number(root.dataset.accountId)||0,home=(root.dataset.home||'/').replace(/\/$/,'');
 let selected=0,mode='ai',busy=false,latest=0,earliest=0,epoch=0,syncing=false,syncAgain=false,askAiNext=false,listKind='',readThrough=0;
 const nodes=new Map(),outbox=new Map();
 let pendingNatural=null,flowLoadVersion=-1;
 // Kèo giao lưu group chat: mode 'match', polled (no websocket); only customers take part in matches.
 const matchBase=home+'/api/matches/',teamBase=home+'/api/teams/';let matchId=0,matchLatest=0,matchSyncing=false,groupBase=matchBase;
 // The court page the customer is viewing gives the AI its "sân này"; the backend re-checks the court is public.
 const pageCourtId=()=>{const path=location.pathname.slice(home.length),match=/^\/courts\/(\d{1,18})\/?$/.exec(path);return match?Number(match[1]):null;};
 const csrf=()=>{const token=document.querySelector('meta[name=_csrf]')?.content,header=document.querySelector('meta[name=_csrf_header]')?.content;return token&&header?{[header]:token}:{};};
 async function api(base,path,options={}){
  const abort=new AbortController(),timer=setTimeout(()=>abort.abort(),60000);
  try{const response=await fetch(base+path,{...options,credentials:'same-origin',signal:abort.signal,headers:{'Content-Type':'application/json',...csrf(),...options.headers}});
   const data=await response.json().catch(()=>({}));
   if(response.status===401||response.redirected){const error=Error(data.message||'Vui lòng đăng nhập tài khoản khách hàng để tiếp tục. Nếu phiên đã mất, tìm lại sân để kiểm tra lịch mới nhất.');error.data={...data,authRequired:true};throw error;}
   if(response.status===403)throw Error(data.message||'Bạn cần xác thực email, cập nhật số điện thoại và có đúng quyền. Nếu phiên hết hạn, hãy tải lại trang.');
   if(!response.ok){const error=Error(data.message||'Không kết nối được. Vui lòng thử lại.');error.data=data;throw error;}return data;
  }catch(error){if(error.name==='AbortError')throw Error('Phản hồi hơi lâu. Vui lòng thử lại.');if(error.message==='Failed to fetch')throw Error('Mất kết nối. Bạn có thể thử gửi lại.');throw error;}
  finally{clearTimeout(timer);}
 }
 function controls(){root.dataset.conversationId=String(selected);root.classList.toggle('sn-ai-booking-active',mode==='ai'&&!!log.querySelector('.sn-ai-answer'));root.querySelector('[data-chat-ai]').setAttribute('aria-pressed',String(mode==='ai'));root.querySelector('[data-chat-owners]').setAttribute('aria-pressed',String(mode==='picker'&&role==='CUSTOMER'));root.querySelector('[data-chat-inbox]').setAttribute('aria-pressed',String(mode==='conversation'||mode==='match'));input.disabled=busy||mode==='picker';send.disabled=input.disabled;reset.disabled=busy;root.querySelectorAll('.sn-chat-tools button,.sn-chat-suggestions button,[data-guided-start],.sn-ai-retry').forEach(button=>button.disabled=busy);log.querySelectorAll('.sn-flow-step input,.sn-flow-step select,.sn-flow-step button,.sn-flow-actions button').forEach(el=>el.disabled=busy||el.closest('[data-inactive="true"]')!==null);}
 function label(text){status.textContent=text;}
 function plain(text,kind='bot',links=[]){
  const node=document.createElement('div');node.className='sn-chat-bubble sn-chat-'+kind;const p=document.createElement('p');p.textContent=text;node.append(p);appendLinks(node,links);log.append(node);log.scrollTop=log.scrollHeight;return node;
 }
 function appendLinks(node,links){for(const link of (Array.isArray(links)?links:[]).slice(0,5)){
  if(typeof link.url!=='string')continue;
  // Backend-built Google Maps directions only; opened outside the app without referrer.
  if(/^https:\/\/www\.google\.com\/maps\/dir\/\?api=1&destination=[\w%.+*\-]+$/.test(link.url)){const a=document.createElement('a');a.textContent=link.label;a.href=link.url;a.target='_blank';a.rel='noopener noreferrer';node.append(a);continue;}
  if(!/^\/(?:courts\/\d+(?:\?date=\d{4}-\d{2}-\d{2})?(?:#(?:reviews|review-\d+|court-policies|court-location))?|matches(?:\/\d+)?|bookings(?:\/\d+)?|policies\/booking|)$/.test(link.url))continue;
  const a=document.createElement('a');a.textContent=link.label;a.href=home+link.url;node.append(a);
 }}
 const money=value=>new Intl.NumberFormat('vi-VN',{style:'currency',currency:'VND',maximumFractionDigits:0}).format(Number(value));
 const localTime=value=>new Intl.DateTimeFormat('vi-VN',{timeZone:'Asia/Ho_Chi_Minh',hour:'2-digit',minute:'2-digit',day:'2-digit',month:'2-digit'}).format(new Date(value));
 function detail(node,tag,text,className){const el=document.createElement(tag);el.textContent=text;if(className)el.className=className;node.append(el);return el;}
 function bookingLink(node,url,text){if(!/^\/bookings\/\d+$/.test(url||''))return;const a=detail(node,'a',text);a.href=home+url;}
 function usage(data){if(!data?.usage)return;const u=data.usage,el=root.querySelector('[data-assistant-usage]');el.dataset.aiCalls=String(u.aiCalls);el.textContent=`AI: ${u.aiCalls} lượt yêu cầu · ${u.failed} lỗi · ${u.replayedRequests} yêu cầu lặp đã chặn`+(u.cooldownUntil?' · Đang chờ, không tự gọi lại.':'');}
 async function loadFlow(){const version=epoch;if(flowLoadVersion===version)return;flowLoadVersion=version;try{const data=await api(aiEndpoint,'/flow');if(mode==='ai'&&version===epoch&&!busy){renderAssistant(data)?.setAttribute('data-flow-greeting','');controls();}}catch(error){if(version===epoch)label(error.message);}}
 async function backendFlow(payload,button){payload.requestId||=crypto.randomUUID();await assistantAction('/flow',payload,button);}
 function renderStep(node,step){
  const card=document.createElement('section');card.className='sn-flow-step';card.dataset.field=step.field;detail(card,'h3',`Bước ${step.number}/5 · ${step.title}`);
  const wizard=document.createElement('form');wizard.className='sn-flow-form';const id='sn-flow-'+crypto.randomUUID();let valueInput;const checked=[];
  if(step.type==='select'){const label=detail(wizard,'label',step.title);label.htmlFor=id;valueInput=document.createElement('select');valueInput.id=id;valueInput.required=true;const empty=detail(valueInput,'option','Chọn…');empty.value='';for(const choice of step.choices){const option=detail(valueInput,'option',choice.label);option.value=choice.value;}wizard.append(valueInput);}
  else if(step.type==='hours'){
   const group=document.createElement('fieldset');detail(group,'legend','Mỗi ô là một giờ; chọn đủ các giờ muốn chơi.');
   for(const choice of step.choices){const label=document.createElement('label');const box=document.createElement('input');box.type='checkbox';box.value=choice.value;box.dataset.flowHour=choice.value;checked.push(box);label.append(box,document.createTextNode(choice.label));group.append(label);}wizard.append(group);
  }else{const label=detail(wizard,'label',step.type==='budget'?'Tổng ngân sách (VND)':'Ngày chơi');label.htmlFor=id;valueInput=document.createElement('input');valueInput.id=id;valueInput.type=step.type==='date'?'date':'number';valueInput.required=true;valueInput.min=step.min;valueInput.max=step.max;if(step.type==='budget'){valueInput.step='1';valueInput.inputMode='numeric';}wizard.append(valueInput);}
  const next=detail(wizard,'button',step.number===5?'Tìm sân phù hợp':'Tiếp tục');next.type='submit';let draft;
  wizard.addEventListener('submit',event=>{event.preventDefault();if(busy)return;const value=step.type==='hours'?checked.filter(b=>b.checked).map(b=>b.value).join(','):valueInput.value;if(!value){label('Chọn ít nhất một giá trị để tiếp tục.');return;}if(!draft||draft.value!==value)draft={action:'set',field:step.field,value};backendFlow(draft,next);});card.append(wizard);
  if(step.type==='date'||step.type==='budget'){const quick=document.createElement('div');quick.className='sn-flow-quick';for(const choice of step.choices){const button=detail(quick,'button',choice.label);button.type='button';const payload={action:'set',field:step.field,value:choice.value};button.onclick=()=>backendFlow(payload,button);}card.append(quick);}
  node.append(card);
 }
 async function assistantAction(path,payload,button){
  if(busy)return;const version=epoch;busy=true;button.disabled=true;controls();label('Đang kiểm tra lại với hệ thống…');
  try{const data=await api(aiEndpoint,path,{method:'POST',body:JSON.stringify(payload)});if(version===epoch)renderAssistant(data);}
  catch(error){if(version===epoch){if(error.data?.step||error.data?.usage||error.data?.authRequired)renderAssistant(error.data);else{const node=plain(error.message,'error');const retry=detail(node,'button','Thử lại');retry.type='button';retry.onclick=()=>assistantAction(path,payload,retry);}button.disabled=false;}}
  finally{busy=false;controls();label('');}
 }
 function renderAssistant(data){
  log.querySelectorAll('[data-catalog-select],[data-order-select],.sn-cancel-confirm,.sn-cancel-request').forEach(b=>b.disabled=true);
  log.querySelectorAll('.sn-ai-cancel-quote').forEach(card=>card.dataset.invalidated='true');
  log.querySelectorAll('[data-review-select]').forEach(b=>b.disabled=true);
  log.querySelectorAll('[data-assistant-select],.sn-ai-confirm').forEach(b=>b.disabled=true);
  log.querySelectorAll('.sn-ai-quote').forEach(card=>card.dataset.invalidated='true');
  log.querySelectorAll('.sn-flow-step,.sn-flow-actions').forEach(card=>card.dataset.inactive='true');
  root.classList.add('sn-ai-booking-active');
  const node=plain(data.message||'','bot',data.links);node.classList.add('sn-ai-answer');
  const author=document.createElement('strong');author.className='sn-chat-author';author.textContent=data.mocked?'Sân Nhà · MOCK giao thức · Không phải AI thật':data.replayed?'Sân Nhà · Kết quả đã lưu · Không gọi lại AI':(data.interpretedByAi||data.interpretedByGemini)?'Sân Nhà · AI · Dữ liệu từ hệ thống':data.aiInvoked?'S\u00e2n Nh\u00e0 \u00b7 Y\u00eau c\u1ea7u ch\u01b0a ho\u00e0n t\u1ea5t':'Sân Nhà · Hệ thống · Không gọi AI';node.prepend(author);usage(data);

  if(data.authRequired){detail(node,'p','Nhu cầu vẫn được lưu trong phiên. Sau đăng nhập, bấm tiếp tục yêu cầu.');const a=detail(node,'a','Đăng nhập để tiếp tục','sn-chat-login');a.href=home+'/login?assistant=1';}
  else if(data.resume){const b=detail(node,'button','Tiếp tục yêu cầu đã lưu');b.type='button';b.dataset.assistantResume='true';b.onclick=()=>assistantAction('/resume',{},b);}
  for(const c of (Array.isArray(data.courts)?data.courts:[]).slice(0,3)){
   const card=document.createElement('article');card.className='sn-ai-option sn-ai-catalog';card.dataset.courtId=String(c.courtId);
   detail(card,'h3',c.venue===c.name?c.name:c.venue+' · '+c.name);detail(card,'p',c.address+' · '+c.sport+' · '+c.area);
   detail(card,'p','Mở cửa '+c.openHour+':00–'+c.closeHour+':00');detail(card,'strong','Từ '+money(c.fromHourly)+'/giờ; chưa phải tổng buổi');
   detail(card,'p','Tiện ích đã công bố: '+c.amenities);detail(card,'p',c.reviewCount?`${Number(c.average).toFixed(1)}/5 · ${c.reviewCount} đánh giá (theo địa điểm)`:'Chưa có đánh giá');
   appendLinks(card,[{label:'Xem nguồn thông tin sân',url:c.url}]);
   for(const [label,action] of [['Tra lịch','availability'],['Xem đánh giá','court_reviews']]){const b=detail(card,'button',label);b.type='button';b.onclick=()=>assistantAction('/tools',{action,courtId:c.courtId},b);}
   const select=detail(card,'button','Chọn sân này');select.type='button';select.dataset.catalogSelect=String(c.courtId);select.onclick=()=>assistantAction('/court-select',{courtId:c.courtId},select);node.append(card);
  }
  if(data.rankingCriteria)detail(node,'p',data.rankingCriteria,'sn-ai-ranking-criteria');
  for(const entry of (Array.isArray(data.reviewOptions)?data.reviewOptions:[]).slice(0,3)){
   const card=document.createElement('article');card.className='sn-ai-option sn-ai-review';
   detail(card,'h3',entry.name);detail(card,'strong',entry.total?`${Number(entry.average).toFixed(1)}/5 · ${entry.total} đánh giá`:'Chưa có đánh giá');
   detail(card,'p',entry.scope+' · '+entry.notice);
   if(entry.total)detail(card,'small','Điểm xếp hạng có trọng số: '+Number(entry.rankingScore).toFixed(2)+'/5');
   appendLinks(card,[{label:'Xem sân và đánh giá',url:entry.url}]);
   for(const [title,items] of [['Ưu điểm — câu trích có từ mô tả thuận lợi',entry.strengths],['Nhược điểm — câu trích cần cân nhắc',entry.weaknesses]]){
    detail(card,'h4',title);if(!items?.length)detail(card,'p','Chưa đủ nhận xét rõ để trích; không suy diễn.');
    for(const item of (items||[]).slice(0,3)){detail(card,'p',`“${item.text}” (${item.rating}/5 sao)`);appendLinks(card,[{label:'Xem nhận xét gốc',url:item.url}]);}
   }
   if(entry.comments?.length){const excerpts=document.createElement('details');detail(excerpts,'summary','Nhận xét công khai gần đây (đã lọc thông tin nhạy cảm)');for(const item of entry.comments){detail(excerpts,'p',`“${item.text}” (${item.rating}/5 sao)`);}card.append(excerpts);}
   const button=detail(card,'button','Tra lịch sân này');button.type='button';button.dataset.reviewSelect=String(entry.courtId);
   button.onclick=()=>assistantAction('/review-select',{courtId:entry.courtId},button);node.append(card);
  }
  for(const option of (Array.isArray(data.options)?data.options:[]).slice(0,3)){
   const card=document.createElement('article');card.className='sn-ai-option';
   if(typeof option.image==='string'&&/^\/media\/courts\/\d+\/[a-zA-Z0-9.-]+$/.test(option.image)){
    const image=document.createElement('img');image.src=home+option.image;image.alt='Ảnh '+option.venue;image.loading='lazy';image.onerror=()=>{image.hidden=true;};card.append(image);
   }else detail(card,'div','SÂN NHÀ · '+option.venue,'sn-ai-image-placeholder');
   detail(card,'h3',option.venue===option.name?option.name:option.venue+' · '+option.name);detail(card,'p',option.address);
   detail(card,'p',option.date+' · '+option.hours.map(h=>`${h}:00–${h+1}:00`).join(', '));detail(card,'strong','Tổng cả buổi: '+money(option.total));
   const button=detail(card,'button','Chọn sân này');button.type='button';button.dataset.assistantSelect=String(option.courtId);
   button.onclick=()=>assistantAction('/select',{courtId:option.courtId},button);
   node.append(card);
  }

  if(data.quote){
   const q=data.quote,d=q.details,card=document.createElement('section');card.className='sn-ai-quote';card.dataset.quoteToken=q.token;
   detail(card,'h3','Phiếu xác nhận · '+d.court);detail(card,'p',d.address+' · '+d.date);
   const list=document.createElement('ul');for(const line of d.lines)detail(list,'li',line.label+' · '+money(line.amount)+' · cọc '+money(line.deposit));card.append(list);
   detail(card,'strong','Tổng: '+money(d.total)+' · Cọc: '+money(d.deposit));detail(card,'p',d.cancellationPolicy);
   detail(card,'small','Phiếu có hạn đến '+localTime(q.expiresAt)+'. Chưa giữ chỗ.');
   const agreement=document.createElement('label');agreement.className='sn-ai-agreement';const checkbox=document.createElement('input');checkbox.type='checkbox';agreement.append(checkbox,document.createTextNode(' Tôi xác nhận đến sân, đã kiểm tra các giờ và đồng ý chính sách cọc/hủy.'));card.append(agreement);
   const button=detail(card,'button','Xác nhận đặt sân','sn-ai-confirm');button.type='button';button.disabled=true;
   checkbox.onchange=()=>{button.disabled=card.dataset.invalidated==='true'||!checkbox.checked||busy||Date.now()>=Date.parse(q.expiresAt);};
   button.onclick=()=>{if(!checkbox.checked)return;assistantAction('/confirm',{token:q.token,accepted:true},button);};
   node.append(card);card.scrollIntoView({block:'nearest'});
  }
  for(const order of (Array.isArray(data.orders)?data.orders:[]).slice(0,5)){
   const card=document.createElement('article');card.className='sn-ai-option sn-ai-order';card.dataset.bookingId=String(order.bookingId);
   detail(card,'h3','Đơn #'+order.bookingId+' · '+order.court);detail(card,'p',order.date+' · '+order.hours.map(h=>h+':00–'+(h+1)+':00').join(', '));
   detail(card,'strong',order.statusLabel+' · Tổng '+money(order.total)+' · Cọc '+money(order.deposit));bookingLink(card,order.url,'Nguồn: xem đơn');
   const view=detail(card,'button','Chọn đơn này');view.type='button';view.dataset.orderSelect=String(order.bookingId);view.onclick=()=>assistantAction('/orders/select',{bookingId:order.bookingId},view);
   if(!['CANCELLED','COMPLETED'].includes(order.status)){const cancel=detail(card,'button','Xem hậu quả hủy','sn-cancel-request');cancel.type='button';cancel.onclick=()=>assistantAction('/cancel/preview',{bookingId:order.bookingId},cancel);}node.append(card);
  }
  if(data.cancelQuote){
   const q=data.cancelQuote,d=q.details,card=document.createElement('section');card.className='sn-ai-quote sn-ai-cancel-quote';card.dataset.cancelToken=q.token;
   detail(card,'h3','Xác nhận hủy đơn #'+d.bookingId+' · '+d.court);detail(card,'p',d.date+' · '+d.hours.map(h=>h+':00').join(', '));detail(card,'p',d.consequence);
   detail(card,'strong','Cọc bị giữ lại theo ghi nhận hiện tại: '+money(d.depositAtRisk));detail(card,'small','Phiếu hủy có hạn đến '+localTime(q.expiresAt));
   if(d.allowed){const agreement=document.createElement('label');agreement.className='sn-ai-agreement';const checkbox=document.createElement('input');checkbox.type='checkbox';agreement.append(checkbox,document.createTextNode(' Tôi đã đọc hậu quả và đồng ý hủy toàn bộ nhóm giờ.'));card.append(agreement);
    const b=detail(card,'button','Xác nhận hủy đơn','sn-cancel-confirm');b.type='button';b.disabled=true;checkbox.onchange=()=>b.disabled=!checkbox.checked||busy||card.dataset.invalidated==='true'||Date.now()>=Date.parse(q.expiresAt);b.onclick=()=>{if(checkbox.checked)assistantAction('/cancel/confirm',{token:q.token,accepted:true},b);};
   }node.append(card);
  }
  if(data.cancelledBooking){const b=data.cancelledBooking;detail(node,'strong','Đơn #'+b.bookingId+' · '+b.statusLabel,'sn-ai-cancelled');bookingLink(node,b.url,'Xem đơn đã hủy');}
  if(data.receipt){
   const r=data.receipt,card=document.createElement('section');card.className='sn-ai-receipt';card.dataset.bookingStatus=r.status;detail(card,'h3','Đơn #'+r.bookingId);
   detail(card,'p','Mã từng giờ: '+r.bookingIds.map(id=>'#'+id).join(', '));detail(card,'strong','Tổng '+money(r.total)+' · Cọc '+money(r.deposit));
   if(r.holdUntil)detail(card,'p','Hạn giữ chỗ: '+localTime(r.holdUntil));detail(card,'p','Nội dung chuyển khoản: '+r.transferNote);
   if(typeof r.qrUrl==='string'&&(/^\/payment-qr\/\d+\/[a-zA-Z0-9.-]+$/.test(r.qrUrl)||r.qrUrl.startsWith('https://img.vietqr.io/image/'))){const image=document.createElement('img');image.src=r.qrUrl.startsWith('/')?home+r.qrUrl:r.qrUrl;image.alt='QR chuyển cọc cho đơn #'+r.bookingId;image.className='sn-ai-qr';image.onerror=()=>{image.hidden=true;detail(card,'p','Không tải được QR. Mở đơn để xem hướng dẫn chuyển cọc.');};card.append(image);}
   else detail(card,'p','Chưa có QR khả dụng. Mở đơn để xem hướng dẫn hoặc liên hệ chủ sân.');
   detail(card,'p','Trạng thái: '+(r.statusLabel||'Xem trên trang đơn')+'. Chỉ báo đã chuyển sau khi chuyển tiền thực tế; chủ sân sẽ kiểm tra.');bookingLink(card,r.url,'Xem đơn và bước đặt cọc');const cancel=detail(card,'button','Xem hậu quả hủy','sn-cancel-request');cancel.type='button';cancel.onclick=()=>assistantAction('/cancel/preview',{bookingId:r.bookingId},cancel);node.append(card);
  }

  log.scrollTop=log.scrollHeight;return node;
 }
 function render(message,prepend=false){
  latest=Math.max(latest,message.id);earliest=earliest?Math.min(earliest,message.id):message.id;
  const previous=nodes.get(message.id);
  if(message.aiStatus==='CANCELLED'){previous?.remove();nodes.delete(message.id);return;}
  const queued=outbox.get(message.clientId);if(queued&&message.senderId===me){queued.node.remove();outbox.delete(message.clientId);}
  const bubble=document.createElement('article');bubble.className='sn-chat-bubble '+(message.senderRole==='AI'?'sn-chat-bot':message.senderId===me?'sn-chat-user':'sn-chat-owner');bubble.dataset.unifiedMessage=message.id;bubble.dataset.senderId=message.senderId;bubble.dataset.aiStatus=message.aiStatus||'NONE';
  const name=document.createElement('strong');name.className='sn-chat-author';name.textContent=message.senderRole==='AI'?'Sân Nhà · Hỗ trợ tìm sân':message.senderName+' · '+(message.senderRole==='OWNER'?'Chủ sân':'Khách hàng');
  const text=document.createElement('p');text.textContent=message.content;const time=document.createElement('time');time.dateTime=message.sentAt;time.textContent=new Intl.DateTimeFormat('vi-VN',{timeZone:'Asia/Ho_Chi_Minh',hour:'2-digit',minute:'2-digit',day:'2-digit',month:'2-digit'}).format(new Date(message.sentAt));bubble.append(name,text,time);appendLinks(bubble,message.links);
  if(previous)previous.replaceWith(bubble);else if(prepend)log.prepend(bubble);else log.append(bubble);nodes.set(message.id,bubble);
 }
 function clear(){log.replaceChildren();nodes.clear();latest=0;earliest=0;readThrough=0;older.hidden=true;}
 // The AI chat survives a page reload: what was on screen is kept in this tab's sessionStorage (one key per
 // account, dropped on reset and logout) and shown again read-only. The server still holds the context itself.
 const transcriptPrefix='sannha.ai.transcript.',transcriptKey=transcriptPrefix+me,transcriptLimit=150000;
 function saveTranscript(){
  if(mode!=='ai'||selected)return;
  // The greeting each page load asks the server for is not history: the next load shows a fresh one.
  try{const copy=log.cloneNode(true);copy.querySelectorAll('[data-flow-greeting]').forEach(n=>n.remove());while(copy.innerHTML.length>transcriptLimit&&copy.firstElementChild)copy.firstElementChild.remove();
   if(copy.querySelector('.sn-chat-user'))sessionStorage.setItem(transcriptKey,copy.innerHTML);}
  catch(e){/* storage blocked or full: keeping the transcript is only a convenience */}
 }
 function forgetTranscripts(){try{for(const key of Object.keys(sessionStorage))if(key.startsWith(transcriptPrefix))sessionStorage.removeItem(key);}catch(e){/* nothing kept */}}
 function restoreTranscript(){
  let html='';try{html=sessionStorage.getItem(transcriptKey)||'';}catch(e){return;}
  if(!html)return;
  const saved=document.createElement('template');saved.innerHTML=html;const content=saved.content;
  content.querySelectorAll('script,style,iframe,object,embed,link,meta,base,.sn-chat-restored-note').forEach(n=>n.remove());
  // Only markup this script built ever gets saved; still drop handlers and off-site or script URLs before showing it.
  content.querySelectorAll('*').forEach(n=>{for(const a of [...n.attributes]){const url=/^(href|src|action|formaction|xlink:href)$/i.test(a.name);
   if(/^on/i.test(a.name)||url&&!/^(\/(?!\/)|https:\/\/)/i.test(a.value.trim()))n.removeAttribute(a.name);}});
  // Earlier buttons and forms belonged to answers the server may have moved past: history is read-only.
  content.querySelectorAll('button,input,select,textarea').forEach(c=>{c.disabled=true;});
  content.querySelectorAll('form').forEach(f=>f.addEventListener('submit',event=>event.preventDefault()));
  if(!content.querySelector('.sn-chat-user'))return;
  const note=document.createElement('p');note.className='sn-chat-restored-note';note.textContent='Đoạn chat trước khi tải lại trang (chỉ để xem lại)';
  log.replaceChildren(note,content);log.scrollTop=log.scrollHeight;
 }
 function setGeneral(){if(busy)return;++epoch;selected=0;mode='ai';pendingNatural=null;clear();restoreTranscript();input.value='';input.placeholder='Bạn muốn hỏi hoặc thực hiện việc gì?';peer.textContent='Hỏi về sân, đánh giá, lịch trống hoặc đặt sân bằng lời của bạn.';suggestions.hidden=true;reset.textContent='Xóa điều kiện';label('');controls();loadFlow();}
 function loginPrompt(){clear();plain('Bạn cần đăng nhập tài khoản khách hàng để chọn chủ sân và gửi tin.');const a=document.createElement('a');a.href=home+'/login';a.textContent='Đăng nhập';a.className='sn-chat-login';log.append(a);}
 function open(){panel.hidden=false;launch.setAttribute('aria-expanded','true');connect();if(selected)sync();else if(mode==='match')syncMatch();else if(role==='OWNER')inbox();else if(mode==='ai')loadFlow();input.focus();}
 function hide(){panel.hidden=true;launch.setAttribute('aria-expanded','false');(document.querySelector('[data-open-chat],[data-open-ai]')||launch).focus();}
 async function choose(id){if(busy)return;const version=++epoch;selected=id;mode='conversation';clear();label('Đang tải hội thoại…');reset.textContent='Chọn hội thoại';suggestions.hidden=true;input.placeholder=role==='OWNER'?'Trả lời khách…':'Nhắn cho chủ sân…';controls();
  try{const [thread,data]=await Promise.all([api(chatEndpoint,'/conversations/'+id),api(chatEndpoint,'/conversations/'+id+'/messages')]);if(version!==epoch)return;
   describe(thread);for(const message of data.messages)render(message);older.hidden=!data.hasMore;
   if(!data.messages.length)plain(role==='OWNER'?'Khách hàng chưa gửi tin. Bạn có thể để lại lời nhắn tại đây.':'Bạn có thể để lại tin nhắn tại đây. Tin nhắn gửi trực tiếp đến chủ sân; chủ sân sẽ trả lời tại đây.');
   for(const entry of outbox.values())if(entry.conversation===id)log.append(entry.node);
   log.scrollTop=log.scrollHeight;label('');await markRead(id);counts();
  }catch(error){if(version===epoch)label(error.message);}controls();
 }
 function describe(thread){peer.textContent=thread.peerName+' · '+(thread.peerRole==='OWNER'?'Chủ sân':'Khách hàng')+' · Tin nhắn trực tiếp';}
 async function markRead(id){
  if(panel.hidden||document.hidden||selected!==id)return;
  const bounds=log.getBoundingClientRect();if(!bounds.width||!bounds.height)return;
  let through=0;for(const [messageId,node] of nodes){const sender=Number(node.dataset.senderId),r=node.getBoundingClientRect();if(sender&&sender!==me&&Math.min(r.bottom,bounds.bottom,innerHeight)-Math.max(r.top,bounds.top,0)>=Math.min(r.height,24))through=Math.max(through,messageId);}
  if(through<=readThrough)return;const previous=readThrough;readThrough=through;
  try{await api(chatEndpoint,'/conversations/'+id+'/read',{method:'POST',body:JSON.stringify({through})});counts();}catch(error){if(selected===id&&readThrough===through)readThrough=previous;throw error;}
 }
 async function sync(){if(!selected)return;if(syncing){syncAgain=true;return;}syncing=true;const id=selected,version=epoch;
  // Decide whether to follow only after each response arrives: the reader may scroll up to history while a request is in flight.
  const atBottom=()=>log.scrollHeight-log.scrollTop-log.clientHeight<40;
  try{let more=latest>0;while(more){const data=await api(chatEndpoint,'/conversations/'+id+'/messages?after='+latest);if(version!==epoch)return;const follow=atBottom();for(const message of data.messages)render(message);if(follow)log.scrollTop=log.scrollHeight;more=data.hasMore&&data.messages.length>0;}
   const [thread,data]=await Promise.all([api(chatEndpoint,'/conversations/'+id),api(chatEndpoint,'/conversations/'+id+'/messages')]);if(version!==epoch)return;
   const follow=atBottom();describe(thread);for(const message of data.messages)render(message);if(data.messages.length&&earliest===data.messages[0].id)older.hidden=!data.hasMore;if(follow)log.scrollTop=log.scrollHeight;await markRead(id);counts();
  }catch(error){if(version===epoch)label(error.message);}finally{syncing=false;if(syncAgain){syncAgain=false;sync();}}
 }
 async function counts(){if(me)window.SanNhaMessages?.refresh();}
 async function directory(page=0,append=false){if(busy)return;if(!me){mode='picker';loginPrompt();controls();return;}if(role!=='CUSTOMER'){inbox();return;}
  const version=++epoch;mode='picker';listKind='owners';selected=0;reset.textContent='Hỏi AI';suggestions.hidden=false;peer.textContent='Chọn chủ sân để bắt đầu — không cần mở trang sân.';if(!append)clear();label('Đang tải chủ sân…');controls();
  try{const data=await api(chatEndpoint,'/owners?page='+page);if(version!==epoch)return;log.querySelector('.sn-chat-picker-more')?.remove();
   for(const owner of data.owners){const button=document.createElement('button');button.type='button';button.className='sn-chat-choice';const name=document.createElement('strong');name.textContent=owner.name;const courts=document.createElement('span');courts.textContent=owner.courts.join(' · ');button.append(name,courts);button.addEventListener('click',async()=>{if(busy)return;busy=true;controls();try{const thread=await api(chatEndpoint,'/owners/'+owner.id+'/conversation',{method:'POST'});busy=false;await choose(thread.id);}catch(error){label(error.message);}finally{busy=false;controls();}});log.append(button);}
   if(!data.owners.length&&!append)plain('Chưa có chủ sân đang nhận tư vấn. Bạn có thể hỏi AI bằng các gợi ý phía trên.');
   if(data.hasMore){const more=document.createElement('button');more.type='button';more.className='sn-chat-picker-more';more.textContent='Xem thêm chủ sân';more.onclick=()=>directory(page+1,true);log.append(more);}label('');
  }catch(error){label(error.message);}
 }
 async function inbox(page=0,append=false){if(busy)return;if(!me){mode='picker';loginPrompt();controls();return;}const version=++epoch;mode='picker';listKind='inbox';selected=0;if(!append)clear();peer.textContent=role==='CUSTOMER'?'Nhóm kèo giao lưu và hội thoại riêng với chủ sân.':'Hội thoại riêng giữa khách hàng và chủ sân.';reset.textContent='Hỏi AI';suggestions.hidden=true;controls();
  try{const groups=role==='CUSTOMER'&&!append?Promise.all([api(teamBase,'chats').catch(()=>({chats:[]})),api(matchBase,'chats').catch(()=>({chats:[]}))]).then(([t,m])=>({chats:t.chats.map(g=>({...g,base:'team'})).concat(m.chats)})):Promise.resolve({chats:[]});
   const [data,teams]=await Promise.all([api(chatEndpoint,'/conversations?page='+page),groups]);if(version!==epoch)return;log.querySelector('.sn-chat-picker-more')?.remove();
   if(teams.chats.length){let heading='';for(const group of teams.chats){const want=group.base==='team'?'Nhóm ghép đội':'Nhóm kèo giao lưu';if(want!==heading){section(want);heading=want;}const button=document.createElement('button');button.type='button';button.className='sn-chat-choice sn-chat-match';button.dataset.matchId=group.id;const name=document.createElement('strong');name.textContent=group.title;const about=document.createElement('span');about.textContent=group.when+' · '+(group.base==='team'?(group.host?'Bạn là chủ tin':'Thành viên'):(group.host?'Bạn là chủ kèo':'Người chơi'))+' · '+group.state;button.append(name,about);button.onclick=()=>chooseMatch(group);log.append(button);}if(data.conversations.length)section('Chủ sân');}
   for(const thread of data.conversations){const button=document.createElement('button');button.type='button';button.className='sn-chat-choice';button.dataset.threadId=thread.id;const name=document.createElement('strong');name.textContent=thread.peerName;const about=document.createElement('span');about.textContent=thread.courtName;const badge=document.createElement('span');badge.className='sn-chat-unread';badge.dataset.threadUnread=thread.id;badge.textContent=thread.unread?String(thread.unread):'';badge.hidden=!thread.unread;badge.setAttribute('aria-label',thread.unread+' tin chưa đọc');button.append(name,about,badge);button.onclick=()=>choose(thread.id);log.append(button);}
   if(!data.conversations.length&&!log.querySelector('.sn-chat-match'))plain(role==='CUSTOMER'?'Chưa có hội thoại. Chọn “Nhắn chủ sân”, hoặc tham gia một kèo giao lưu để chat cùng nhóm.':'Chưa có hội thoại. Khách hàng có thể chọn “Nhắn chủ sân” để bắt đầu.');
   if(data.hasMore){const more=document.createElement('button');more.type='button';more.className='sn-chat-picker-more';more.textContent='Xem thêm hội thoại';more.onclick=()=>inbox(page+1,true);log.append(more);}label('');counts();
  }catch(error){label(error.message);}
 }
 function section(text){const heading=document.createElement('p');heading.className='sn-chat-section';heading.textContent=text;log.append(heading);}
 const clock=new Intl.DateTimeFormat('vi-VN',{timeZone:'Asia/Ho_Chi_Minh',hour:'2-digit',minute:'2-digit',day:'2-digit',month:'2-digit'});
 function renderLine(line){if(nodes.has('m'+line.id))return;matchLatest=Math.max(matchLatest,line.id);
  const bubble=document.createElement('article');bubble.className='sn-chat-bubble '+(line.mine?'sn-chat-user':'sn-chat-owner');
  const name=document.createElement('strong');name.className='sn-chat-author';name.textContent=line.mine?'Bạn':line.sender;
  const text=document.createElement('p');text.textContent=line.content;const time=document.createElement('time');time.dateTime=line.sentAt;time.textContent=clock.format(new Date(line.sentAt));
  bubble.append(name,text,time);log.append(bubble);nodes.set('m'+line.id,bubble);}
 async function chooseMatch(group){if(busy)return;const version=++epoch;selected=0;mode='match';matchId=Number(group.id);const team=group.base==='team';groupBase=team?teamBase:matchBase;clear();matchLatest=0;suggestions.hidden=true;reset.textContent='Chọn hội thoại';input.placeholder=team?'Nhắn cả nhóm ghép đội…':'Nhắn cả nhóm kèo…';
  const page=document.createElement('a');page.href=home+(team?'/teammates/':'/matches/')+matchId;page.textContent=team?'Mở trang tin':'Mở trang kèo';peer.replaceChildren((team?'Nhóm ghép đội · ':'Nhóm kèo · ')+(group.title||'')+(group.when?' · '+group.when:'')+' · ',page);
  label('Đang tải nhóm chat…');controls();
  try{const data=await api(groupBase,matchId+'/messages');if(version!==epoch)return;for(const line of data.messages)renderLine(line);
   if(!data.messages.length)plain(team?'Nhóm chưa có tin nhắn. Chào mọi người, chốt sân và giờ chơi, rồi bấm “Đặt sân này cho nhóm” trên trang tin. Đừng gửi mật khẩu hay mã OTP.':'Nhóm chưa có tin nhắn. Chào mọi người và hẹn giờ gặp nhau nhé. Đừng gửi mật khẩu hay mã OTP.');log.scrollTop=log.scrollHeight;label('');
  }catch(error){if(version===epoch)label(error.message);}controls();
 }
 async function syncMatch(){if(mode!=='match'||matchSyncing)return;matchSyncing=true;const id=matchId,version=epoch;
  try{const data=await api(groupBase,id+'/messages?after='+matchLatest);if(version!==epoch)return;const follow=log.scrollHeight-log.scrollTop-log.clientHeight<40;
   if(data.messages.length)log.querySelector('.sn-chat-bot:only-child')?.remove();for(const line of data.messages)renderLine(line);if(follow)log.scrollTop=log.scrollHeight;
  }catch(error){if(version===epoch)label(error.message);}finally{matchSyncing=false;}
 }
 async function sendMatch(text){if(busy)return;const id=matchId,version=epoch;busy=true;controls();label('Đang gửi…');
  try{const line=await api(groupBase,id+'/messages',{method:'POST',body:JSON.stringify({content:text})});if(version!==epoch)return;
   input.value='';log.querySelector('.sn-chat-bot:only-child')?.remove();renderLine(line);log.scrollTop=log.scrollHeight;label('');
  }catch(error){if(version===epoch)label('Gửi thất bại: '+error.message);}finally{busy=false;controls();}
 }
 async function transmit(entry){if(busy)return;busy=true;controls();entry.retry.disabled=true;entry.state.textContent='Đang gửi…';
  try{const data=await api(chatEndpoint,'/conversations/'+entry.conversation+'/messages',{method:'POST',body:JSON.stringify({clientId:entry.id,content:entry.content,askAi:false})});outbox.delete(entry.id);entry.node.remove();if(selected===entry.conversation){render(data);sync();}counts();}
  catch(error){entry.state.textContent='Gửi thất bại: '+error.message;entry.retry.hidden=false;entry.retry.disabled=false;}
  finally{busy=false;controls();}
 }
 async function sendNatural(payload,retrying=false){
  if(busy||mode!=='ai')return;
  const version=epoch;
  if(!log.querySelector(`[data-request-id="${payload.requestId}"]`))plain(payload.message,'user').dataset.requestId=payload.requestId;
  if(!retrying)input.value='';busy=true;controls();label('Đang đọc yêu cầu và tra cứu dữ liệu…');
  try{
   const data=await api(aiEndpoint,'/messages',{method:'POST',body:JSON.stringify(payload)});
   if(version===epoch){renderAssistant(data);log.querySelectorAll(`[data-retry-for="${payload.requestId}"]`).forEach(b=>b.remove());if(pendingNatural?.requestId===payload.requestId)pendingNatural=null;}
  }catch(error){
   if(version===epoch){
    const node=error.data?.usage||error.data?.authRequired?renderAssistant(error.data):plain(error.message,'error');
    const stale=['STALE_REQUEST','REQUEST_REUSED'].includes(error.data?.code);
    if(stale&&pendingNatural?.requestId===payload.requestId)pendingNatural=null;
    if(!input.value)input.value=payload.message;
    log.querySelectorAll(`[data-retry-for="${payload.requestId}"]`).forEach(b=>b.remove());
    if(!error.data?.authRequired&&!stale){const retry=detail(node,'button','Thử lại tin này','sn-ai-retry');retry.type='button';retry.dataset.retryFor=payload.requestId;retry.onclick=()=>sendNatural(payload,true);}
   }
  }finally{busy=false;controls();label('');}
 }
 form.addEventListener('submit',async event=>{event.preventDefault();if(busy||mode==='picker')return;const text=input.value.trim(),explicit=askAiNext;askAiNext=false;if(!text||text.length>1000)return;
  if(mode==='match'){await sendMatch(text);return;}
  if(selected){if(outbox.size>=10){label('Hãy gửi lại các tin đang chờ trước.');return;}const entry={id:crypto.randomUUID(),conversation:selected,content:text,askAi:explicit,node:document.createElement('div'),state:document.createElement('small'),retry:document.createElement('button')};entry.node.className='sn-chat-bubble sn-chat-user';const content=document.createElement('p');content.textContent=text;entry.retry.type='button';entry.retry.textContent='Thử lại';entry.retry.hidden=true;entry.retry.onclick=()=>transmit(entry);entry.node.append(content,entry.state,entry.retry);log.append(entry.node);outbox.set(entry.id,entry);input.value='';log.scrollTop=log.scrollHeight;transmit(entry);return;}
  if(!pendingNatural||pendingNatural.message!==text){pendingNatural={message:text,requestId:crypto.randomUUID()};const court=pageCourtId();if(court)pendingNatural.pageCourtId=court;}
  await sendNatural(pendingNatural);
 });
 suggestions.querySelectorAll('button').forEach((button,index)=>button.onclick=()=>{if(busy)return;if(mode!=='ai')setGeneral();if(index===0){backendFlow({action:'set',field:'sport',value:'Cầu lông'},button);return;}if(index===1){backendFlow({action:'set',field:'date',value:'today'},button);return;}input.value=button.textContent;askAiNext=true;form.requestSubmit();});
 input.addEventListener('keydown',event=>{if(event.key==='Enter'&&!event.shiftKey&&!event.isComposing){event.preventDefault();form.requestSubmit();}});
 older.onclick=async()=>{if(!selected||!earliest)return;const id=selected,version=epoch;older.disabled=true;const height=log.scrollHeight;try{const data=await api(chatEndpoint,'/conversations/'+id+'/messages?before='+earliest);if(version!==epoch)return;for(const message of [...data.messages].reverse())render(message,true);older.hidden=!data.hasMore;log.scrollTop=log.scrollHeight-height;}catch(error){label(error.message);}finally{older.disabled=false;}};
 root.querySelector('[data-chat-ai]').onclick=setGeneral;root.querySelector('[data-chat-owners]').onclick=()=>directory();root.querySelector('[data-chat-inbox]').onclick=()=>inbox();
 if(root.querySelector('[data-guided-start]'))root.querySelector('[data-guided-start]').onclick=()=>{if(busy)return;if(mode!=='ai'){setGeneral();return;}const payload={action:'start'};backendFlow(payload,root.querySelector('[data-guided-start]'));};
 if(role==='OWNER')root.querySelector('[data-chat-owners]').hidden=true;
 reset.onclick=async()=>{if(mode!=='ai'){if(role==='OWNER'||mode==='match')inbox();else directory();return;}if(busy)return;try{await api(aiEndpoint,'/history',{method:'DELETE'});forgetTranscripts();setGeneral();}catch(error){label(error.message);}};
 function connect(){window.SanNhaMessages?.refresh();}
 const reconnectingText='Đang kết nối lại; tin đã lưu sẽ được tải bù.';
 document.addEventListener('sn:messages-changed',event=>{
  if(status.textContent===reconnectingText)label('');
  if(selected&&!panel.hidden&&(!event.detail.conversationId||event.detail.conversationId===selected))sync();
  else if(mode==='picker'&&listKind==='inbox'&&!panel.hidden)inbox();
 });
 document.addEventListener('sn:messages-connected',()=>{if(status.textContent===reconnectingText)label('');});
 document.addEventListener('sn:messages-disconnected',()=>{if(selected&&!panel.hidden)label(reconnectingText);});
 document.addEventListener('sn:messages-session-ended',()=>{if(selected){clear();label('Phiên nhắn tin đã kết thúc. Vui lòng đăng nhập lại.');input.disabled=true;send.disabled=true;}});
 document.addEventListener('sn:open-conversation',event=>{if(busy){event.preventDefault();label('Đợi thao tác hiện tại hoàn tất rồi mở tin nhắn.');return;}panel.hidden=false;launch.setAttribute('aria-expanded','true');choose(Number(event.detail.id));});
 let readTimer;log.addEventListener('scroll',()=>{clearTimeout(readTimer);readTimer=setTimeout(()=>{if(selected)markRead(selected).catch(()=>{});},120);},{passive:true});
launch.onclick=()=>panel.hidden?open():hide();root.querySelector('.sn-chat-close').onclick=hide;panel.addEventListener('keydown',event=>{if(event.key==='Escape'){event.preventDefault();hide();}});
 document.querySelectorAll('[data-open-chat],[data-open-ai]').forEach(button=>button.addEventListener('click',event=>{event.preventDefault();open();if(button.hasAttribute('data-open-ai'))setGeneral();else if(button.hasAttribute('data-open-chat'))inbox();}));
 const recovery=setInterval(()=>{if(!panel.hidden&&!document.hidden){if(selected)sync();counts();}},10000);
 const matchPoll=setInterval(()=>{if(mode==='match'&&!panel.hidden&&!document.hidden)syncMatch();},5000);
 document.querySelectorAll('[data-open-match-chat]').forEach(button=>button.addEventListener('click',event=>{event.preventDefault();if(busy)return;panel.hidden=false;launch.setAttribute('aria-expanded','true');connect();chooseMatch({id:button.dataset.openMatchChat,title:button.dataset.matchTitle,when:button.dataset.matchWhen,base:button.dataset.chatBase});}));
 document.addEventListener('visibilitychange',()=>{if(!document.hidden&&!panel.hidden&&mode==='match')syncMatch();if(!document.hidden&&!panel.hidden&&selected)sync();});window.addEventListener('pagehide',()=>{clearInterval(recovery);clearInterval(matchPoll);});
 // Gợi ý hỏi nhanh dưới lời chào: điền câu hỏi rồi gửi như người dùng tự gõ (ủy quyền sự kiện nên vẫn chạy sau khi khôi phục hội thoại).
 log.addEventListener('click',event=>{const chip=event.target.closest('[data-chat-quick]');if(!chip||busy||mode!=='ai')return;input.value=chip.dataset.chatQuick;chip.closest('.sn-chat-quick')?.remove();form.requestSubmit();});
 restoreTranscript();new MutationObserver(saveTranscript).observe(log,{childList:true,subtree:true,attributes:true,attributeFilter:['disabled']});
 document.querySelectorAll('form[action$="/logout"]').forEach(f=>f.addEventListener('submit',forgetTranscripts));
 if(document.querySelector('[data-auto-chat]')){open();const id=Number(new URL(location.href).searchParams.get('conversation'));if(id)choose(id);else if(role==='OWNER')inbox();else directory();}
 if(new URL(location.href).searchParams.get('assistant')==='1'&&role!=='OWNER')open();
})();
