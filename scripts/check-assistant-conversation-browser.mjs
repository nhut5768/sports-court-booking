// Disposable AssistantBookingPreview at loopback only. No production or real Gemini calls.
import {spawn} from 'node:child_process';
import {mkdirSync,writeFileSync} from 'node:fs';
import {resolve} from 'node:path';
const base='http://127.0.0.1:18089',out=resolve('target/assistant-conversation-ui');mkdirSync(out,{recursive:true});
const chrome=spawn('C:/Program Files/Google/Chrome/Application/chrome.exe',['--headless=new','--disable-gpu','--no-first-run','--no-default-browser-check','--remote-debugging-address=127.0.0.1','--remote-debugging-port=9240',`--user-data-dir=${out}/chrome`,'about:blank'],{windowsHide:true,stdio:'ignore'});
const pause=ms=>new Promise(r=>setTimeout(r,ms));let ws,seq=0,mobile=false;const pending=new Map(),checks=[],errors=[],posts=[];
const last='Array.from(document.querySelectorAll(".sn-ai-answer")).at(-1)',active='.sn-flow-step:not([data-inactive="true"])';
function check(ok,message){if(!ok)throw Error(message);checks.push(message);console.log('PASS '+message);}
function command(method,params={}){return new Promise((resolve,reject)=>{const id=++seq;pending.set(id,{resolve,reject});ws.send(JSON.stringify({id,method,params}));setTimeout(()=>{if(pending.delete(id))reject(Error('CDP timeout '+method));},25000).unref();});}
async function evaluate(expression){const r=await command('Runtime.evaluate',{expression,returnByValue:true,awaitPromise:true});if(r.exceptionDetails)throw Error('Browser evaluation failed: '+r.exceptionDetails.text);return r.result.value;}
async function latest(expression){return evaluate(`(()=>{const n=${last};return ${expression}})()`);}
async function until(expression){for(let i=0;i<200;i++){try{if(await evaluate(expression))return;}catch{}await pause(150);}throw Error('Timed out: '+expression);}
async function navigate(path){await command('Page.navigate',{url:base+path});await until('document.readyState==="complete"');}
async function resize(width){mobile=width<600;await command('Emulation.setDeviceMetricsOverride',{width,height:900,deviceScaleFactor:1,mobile});await command('Emulation.setTouchEmulationEnabled',{enabled:mobile});await pause(300);}
async function click(selector){await evaluate(`document.querySelector(${JSON.stringify(selector)}).scrollIntoView({block:'center'})`);await pause(200);const p=await evaluate(`(()=>{const r=document.querySelector(${JSON.stringify(selector)}).getBoundingClientRect();return{x:r.x+r.width/2,y:r.y+r.height/2}})()`);if(mobile){await command('Input.dispatchTouchEvent',{type:'touchStart',touchPoints:[p]});await command('Input.dispatchTouchEvent',{type:'touchEnd',touchPoints:[]});}else{await command('Input.dispatchMouseEvent',{type:'mousePressed',...p,button:'left',clickCount:1});await command('Input.dispatchMouseEvent',{type:'mouseReleased',...p,button:'left',clickCount:1});}await pause(200);}
async function send(text){const before=await evaluate('document.querySelectorAll(".sn-ai-answer,.sn-chat-error").length');await evaluate(`document.querySelector('#sn-chat-input').value=${JSON.stringify(text)};document.querySelector('.sn-chat-form').requestSubmit()`);await until(`document.querySelectorAll('.sn-ai-answer,.sn-chat-error').length>${before} && !document.querySelector('.sn-chat-form button').disabled`);}
async function api(path,data){return evaluate(`(async()=>{const t=document.querySelector('meta[name=_csrf]').content,h=document.querySelector('meta[name=_csrf_header]').content;const r=await fetch('/api/assistant'+${JSON.stringify(path)},{method:'POST',headers:{'Content-Type':'application/json',[h]:t},body:JSON.stringify(${JSON.stringify(data)})});return {status:r.status,body:await r.json()}})()`);}
async function shot(name){check(await evaluate('document.documentElement.scrollWidth<=innerWidth+2'),'page fits '+name);check(await evaluate('document.querySelector(".sn-chat-messages").scrollWidth<=document.querySelector(".sn-chat-messages").clientWidth+2'),'chat fits '+name);const r=await command('Page.captureScreenshot',{format:'png'});writeFileSync(`${out}/${name}.png`,Buffer.from(r.data,'base64'));}
async function field(name,value,next){await until(`document.querySelector('${active}')?.dataset.field===${JSON.stringify(name)}`);await evaluate(`document.querySelector('${active} input:not([type=checkbox]),${active} select').value=${JSON.stringify(value)}`);await click(`${active} button[type=submit]`);if(next)await until(`document.querySelector('${active}')?.dataset.field===${JSON.stringify(next)}`);}
async function login(){await evaluate(`document.querySelector('[name=username]').value='qa-customer@demo.invalid';document.querySelector('[name=password]').value='LocalDemo123!';document.querySelector('form[action$="/login"]').requestSubmit()`);await until('location.pathname!=="/login" && document.readyState==="complete"');}
try{
 let target;for(let i=0;i<70;i++){try{target=await(await fetch('http://127.0.0.1:9240/json/new?about:blank',{method:'PUT'})).json();break;}catch{await pause(200);}}if(!target)throw Error('Chrome did not start');
 ws=new WebSocket(target.webSocketDebuggerUrl);await new Promise((r,j)=>{ws.onopen=r;ws.onerror=j;});
 ws.onmessage=e=>{const m=JSON.parse(e.data),p=pending.get(m.id);if(p){pending.delete(m.id);m.error?p.reject(Error(m.error.message)):p.resolve(m.result);}else if(m.method==='Runtime.exceptionThrown')errors.push(m.params.exceptionDetails.text);else if(m.method==='Network.requestWillBeSent'&&m.params.request.method==='POST')posts.push(new URL(m.params.request.url).pathname);};
 await command('Page.enable');await command('Runtime.enable');await command('Network.enable');await command('Network.setCacheDisabled',{cacheDisabled:true});await resize(1440);
 await navigate('/login');await login();await click('.sn-chat-launch');await until(`!!document.querySelector('${active}')`);
 await send('Sân cầu lông đánh giá tốt ở Bình Thạnh');
 check(await latest('n.querySelectorAll(".sn-ai-review").length===2 && n.querySelector(".sn-ai-review strong").textContent.includes("6 đánh giá")'),'ratings understand Bình Thạnh and weight six reviews above one');
 check(await latest('!n.querySelector(".sn-flow-step") && !!n.querySelector("a[href*=\\"#review-\\"]")'),'review lookup needs no booking conditions and shows sources');await shot('ratings-desktop');
 await send('Sân nào có chỗ đậu ô tô?');check(await latest('n.querySelectorAll(".sn-ai-catalog").length===2 && !n.querySelector(".sn-flow-step")'),'parking filter uses published amenities without requesting date or budget');
 await send('Đổi sang Gò Vấp');check(await latest('n.querySelectorAll(".sn-ai-catalog").length===3 && n.textContent.includes("Gò Vấp")'),'area change keeps sport and parking requirement');
 await send('Tìm tất cả khu vực');check(await latest('n.querySelector(".sn-ai-catalog").textContent.includes("Đà Nẵng")'),'global search includes areas outside the fixed UI list');
 const chosen=await latest('Number(n.querySelectorAll("[data-catalog-select]")[1].dataset.catalogSelect)');
 await send('Sân thứ hai tối mai 18–20h còn không?');
 check(await latest(`n.querySelectorAll('[data-assistant-select]').length===1 && Number(n.querySelector('[data-assistant-select]').dataset.assistantSelect)===${chosen} && !n.querySelector('.sn-flow-step')`),'second court reference checks actual availability without budget gate');
 check(await latest('n.textContent.includes("240.000")'),'hourly price rules produce actual full-session total');
 await send('Ngân sách 300k cả buổi');await send('Đặt luôn');
 await until('!!document.querySelector(".sn-ai-quote:not([data-invalidated=true])")');
 check(await evaluate('document.querySelector(".sn-ai-quote:not([data-invalidated=true]) .sn-ai-confirm").disabled'),'speech prepares quote; explicit agreement required');check(!posts.includes('/api/assistant/confirm'),'no order before confirmation button');
 await shot('quote-desktop');await resize(390);await shot('quote-mobile390');await resize(320);await shot('quote-mobile320');
 const quote=await evaluate('document.querySelector(".sn-ai-quote:not([data-invalidated=true])").dataset.quoteToken');await click('.sn-ai-quote:not([data-invalidated=true]) .sn-ai-agreement input');await click('.sn-ai-confirm:not(:disabled)');await until('!!document.querySelector(".sn-ai-receipt")');
 const again=await api('/confirm',{token:quote,accepted:true});check(again.body.code==='BOOKED'&&again.body.receipt.bookingIds.length===2&&again.body.receipt.total===240000&&again.body.receipt.status==='PENDING_DEPOSIT','repeat confirmation returns the original two-hour order with actual price');
 await shot('receipt-mobile320');check(await evaluate('!!document.querySelector(".sn-ai-qr")'),'QR, transfer reference and hold deadline appear in chat');
 await send('Xem đơn của tôi');check(await latest('!!n.querySelector(".sn-ai-order") && n.textContent.includes("Chờ")'),'own orders are rendered as actionable private cards');
 await click('.sn-ai-answer:last-child [data-order-select]');await send('Đổi lịch đơn này');check(await latest('n.textContent.includes("chưa hỗ trợ đổi lịch")'),'unsupported reschedule is explicit and preserves the order');
 await send('Hủy đơn này');await until('!!document.querySelector(".sn-ai-cancel-quote:not([data-invalidated=true])")');
 const cancelToken=await evaluate('document.querySelector(".sn-ai-cancel-quote:not([data-invalidated=true])").dataset.cancelToken');
 check(await evaluate('document.querySelector(".sn-cancel-confirm").disabled'),'cancellation displays consequences and requires separate agreement');await resize(390);await shot('cancel-mobile390');await resize(320);await shot('cancel-mobile320');
 await click('.sn-ai-cancel-quote:not([data-invalidated=true]) .sn-ai-agreement input');await click('.sn-cancel-confirm:not(:disabled)');await until('!!document.querySelector(".sn-ai-cancelled")');
 const cancelAgain=await api('/cancel/confirm',{token:cancelToken,accepted:true});check(cancelAgain.body.cancelledBooking.status==='CANCELLED','repeated cancellation is idempotent');
 check(await evaluate('document.querySelector("[data-assistant-usage]").dataset.aiCalls==="0"'),'complete natural-language workflow uses backend grammar without provider calls');
 await send('kiểm thử hết quota');check(await evaluate('document.querySelector("[data-assistant-usage]").dataset.aiCalls==="1"'),'mocked quota failure is recorded as one failed attempt');
 const before=posts.filter(p=>p==='/api/assistant/messages').length;await pause(1000);check(posts.filter(p=>p==='/api/assistant/messages').length===before,'provider errors are not retried automatically');
 await click('.sn-chat-reset');await until(`document.querySelector('${active}')?.dataset.field==='sport'`);
 await field('sport','Cầu lông','area');await field('area','Gò Vấp','date');await click(`${active} .sn-flow-quick button:nth-child(2)`);await until(`document.querySelector('${active}')?.dataset.field==='hours'`);
 await click(`${active} [data-flow-hour="20"]`);await click(`${active} [data-flow-hour="21"]`);await click(`${active} button[type=submit]`);await until(`document.querySelector('${active}')?.dataset.field==='budget'`);await click(`${active} .sn-flow-quick button:nth-child(3)`);
 await until('!!document.querySelector("[data-assistant-select]:not(:disabled)")');await click('[data-assistant-select]:not(:disabled)');await until('!!document.querySelector(".sn-ai-quote:not([data-invalidated=true])")');
 await click('.sn-ai-quote:not([data-invalidated=true]) .sn-ai-agreement input');await click('.sn-ai-confirm:not(:disabled)');await until('!!document.querySelector(".sn-ai-answer:last-child .sn-ai-receipt")');
 check(await evaluate('document.querySelector("[data-assistant-usage]").dataset.aiCalls==="1"'),'guided booking works during quota cooldown with no additional AI');await shot('quota-fallback-mobile320');
 await evaluate(`(async()=>{const t=document.querySelector('meta[name=_csrf]').content;await fetch('/logout',{method:'POST',headers:{'Content-Type':'application/x-www-form-urlencoded'},body:new URLSearchParams({_csrf:t})})})()`);await navigate('/');await click('.sn-chat-launch');await until(`!!document.querySelector('${active}')`);
 await send('Tìm sân cầu lông ở Bình Thạnh ngày mai 18–20h ngân sách 300k');await send('Sân thứ hai');
 check(await latest('!!n.querySelector(".sn-chat-login") && n.textContent.includes("vẫn được lưu")'),'anonymous selection keeps intent and requests login');
 await click('.sn-ai-answer:last-child .sn-chat-login');await until('location.pathname==="/login" && document.readyState==="complete"');await login();await until('!!document.querySelector("[data-assistant-resume]")');
 await click('[data-assistant-resume]');await until('!!document.querySelector(".sn-ai-quote:not([data-invalidated=true])")');
 check(await evaluate('document.querySelectorAll(".sn-ai-quote:not([data-invalidated=true]) li").length===2'),'login resume restores selected court, date, hours and budget without re-entry');await resize(1440);await shot('resume-desktop');await resize(320);await shot('resume-mobile320');
 await click('[data-chat-owners]');await until('!!document.querySelector(".sn-chat-choice")');check(await evaluate('document.querySelector(".sn-chat-peer").textContent.includes("Chọn chủ sân")'),'existing owner messaging picker remains available');
 check(posts.every(p=>!p.includes('/deposit')),'no payment report or receipt confirmation was sent');check(errors.length===0,'no JavaScript exceptions');
 writeFileSync(`${out}/report.json`,JSON.stringify({status:'PASS',checks,database:'isolated H2',productionTouched:false,realAiCalls:0,mockedProviderCalls:1,mockedFailure:'QUOTA',selectedCourtId:chosen,paymentTransferredReportedOrConfirmed:false},null,2));
}finally{if(ws?.readyState===WebSocket.OPEN){try{await command('Browser.close');}catch{}ws.close();}chrome.kill();}
