// Local disposable AssistantBookingPreview only. Never targets production.
import {spawn} from 'node:child_process';
import {mkdirSync,writeFileSync} from 'node:fs';
import {resolve} from 'node:path';
const base='http://127.0.0.1:18089',out=resolve('target/assistant-ui');mkdirSync(out,{recursive:true});
const chrome=spawn('C:/Program Files/Google/Chrome/Application/chrome.exe',['--headless=new','--disable-gpu','--no-first-run','--no-default-browser-check','--remote-debugging-address=127.0.0.1','--remote-debugging-port=9237',`--user-data-dir=${out}/chrome`,'about:blank'],{windowsHide:true,stdio:'ignore'});
const pause=ms=>new Promise(r=>setTimeout(r,ms));let ws,seq=0,mobile=false,lastNaturalPayload;const pending=new Map(),checks=[],errors=[],mutations=[];
function check(ok,message){if(!ok)throw Error(message);checks.push(message);console.log('PASS '+message);}
function command(method,params={}){return new Promise((resolve,reject)=>{const id=++seq;pending.set(id,{resolve,reject});ws.send(JSON.stringify({id,method,params}));setTimeout(()=>{if(pending.delete(id))reject(Error('CDP timeout '+method));},20000).unref();});}
async function evaluate(expression){const r=await command('Runtime.evaluate',{expression,returnByValue:true,awaitPromise:true});if(r.exceptionDetails)throw Error('Browser evaluation failed: '+r.exceptionDetails.text);return r.result.value;}
async function until(expression){for(let i=0;i<120;i++){try{if(await evaluate(expression))return;}catch{}await pause(150);}throw Error('Timed out: '+expression);}
async function navigate(path){await command('Page.navigate',{url:base+path});await until('document.readyState==="complete"');}
async function resize(width){mobile=width<600;await command('Emulation.setDeviceMetricsOverride',{width,height:900,deviceScaleFactor:1,mobile});await command('Emulation.setTouchEmulationEnabled',{enabled:mobile});await pause(350);}
async function click(selector){await evaluate(`document.querySelector(${JSON.stringify(selector)}).scrollIntoView({block:'center'})`);await pause(250);const p=await evaluate(`(()=>{const r=document.querySelector(${JSON.stringify(selector)}).getBoundingClientRect();return{x:r.x+r.width/2,y:r.y+r.height/2}})()`);if(mobile){await command('Input.dispatchTouchEvent',{type:'touchStart',touchPoints:[p]});await command('Input.dispatchTouchEvent',{type:'touchEnd',touchPoints:[]});}else{await command('Input.dispatchMouseEvent',{type:'mousePressed',...p,button:'left',clickCount:1});await command('Input.dispatchMouseEvent',{type:'mouseReleased',...p,button:'left',clickCount:1});}await pause(250);}
async function send(text){const before=await evaluate('document.querySelectorAll(".sn-ai-answer,.sn-chat-error").length');await evaluate(`document.querySelector('#sn-chat-input').value=${JSON.stringify(text)};document.querySelector('.sn-chat-form').requestSubmit()`);await until(`document.querySelectorAll('.sn-ai-answer,.sn-chat-error').length>${before} && !document.querySelector('.sn-chat-form button').disabled`);}
async function shot(name){check(await evaluate('document.documentElement.scrollWidth<=innerWidth+2'),'page fits '+name);check(await evaluate('document.querySelector(".sn-chat-messages").scrollWidth<=document.querySelector(".sn-chat-messages").clientWidth+2'),'chat fits '+name);const data=await command('Page.captureScreenshot',{format:'png'});writeFileSync(`${out}/${name}.png`,Buffer.from(data.data,'base64'));}
const active='.sn-flow-step:not([data-inactive="true"])';
async function field(name,value,next){await until(`document.querySelector('${active}')?.dataset.field===${JSON.stringify(name)}`);await evaluate(`document.querySelector('${active} input:not([type=checkbox]),${active} select').value=${JSON.stringify(value)}`);await click(`${active} button[type=submit]`);await until(`document.querySelector('${active}')?.dataset.field===${JSON.stringify(next)}`);}
async function guided(){
 await field('sport','Cầu lông','area');await field('area','Thủ Đức','date');
 await click(`${active} .sn-flow-quick button:nth-child(2)`);await until(`document.querySelector('${active}')?.dataset.field==='hours'`);
 await click(`${active} [data-flow-hour="18"]`);await click(`${active} [data-flow-hour="19"]`);await click(`${active} button[type=submit]`);await until(`document.querySelector('${active}')?.dataset.field==='budget'`);
 await click(`${active} .sn-flow-quick button:nth-child(3)`);await until('document.querySelectorAll("[data-assistant-select]:not(:disabled)").length===3');
}
try{
 let target;for(let i=0;i<60;i++){try{target=await(await fetch('http://127.0.0.1:9237/json/new?about:blank',{method:'PUT'})).json();break;}catch{await pause(200);}}if(!target)throw Error('Chrome did not start');
 ws=new WebSocket(target.webSocketDebuggerUrl);await new Promise((r,j)=>{ws.onopen=r;ws.onerror=j;});
 ws.onmessage=e=>{const m=JSON.parse(e.data),p=pending.get(m.id);if(p){pending.delete(m.id);m.error?p.reject(Error(m.error.message)):p.resolve(m.result);}else if(m.method==='Runtime.exceptionThrown')errors.push(m.params.exceptionDetails.text);else if(m.method==='Network.requestWillBeSent'&&m.params.request.method==='POST'){const path=new URL(m.params.request.url).pathname;mutations.push(path);if(path==='/api/assistant/messages')lastNaturalPayload=JSON.parse(m.params.request.postData);}};
 await command('Page.enable');await command('Runtime.enable');await command('Network.enable');await command('Network.setCacheDisabled',{cacheDisabled:true});await resize(1440);
 await navigate('/login');await evaluate(`document.querySelector('[name=username]').value='qa-customer@demo.invalid';document.querySelector('[name=password]').value='LocalDemo123!';document.querySelector('form[action$="/login"]').requestSubmit()`);await until('location.pathname!=="/login" && document.readyState==="complete"');
 if(process.argv.includes('--reviews')){
  await click('.sn-chat-launch');await until(`document.querySelector('${active}')?.dataset.field==='sport'`);
  await send('Tìm sân đánh giá tốt cầu lông Thủ Đức');await until('document.querySelectorAll(".sn-ai-review").length===3');
  check(await evaluate('document.querySelector(".sn-ai-review h3").textContent==="Sân con 2"'),'six 4-star reviews rank ahead of one 5-star review');
  check(await evaluate('document.querySelector(".sn-ai-review strong").textContent.includes("4.0/5 · 6")'),'rating and count are displayed');
  check(await evaluate('document.querySelectorAll(".sn-ai-review")[1].textContent.includes("Quá ít") && document.querySelectorAll(".sn-ai-review")[2].textContent.includes("Chưa có đánh giá")'),'sparse and missing reviews are explicit');
  check(await evaluate('document.querySelector(".sn-ai-review").textContent.includes("Sân sạch và rộng") && document.querySelector(".sn-ai-review").textContent.includes("Giá đắt")'),'summary contains actual favorable and unfavorable excerpts');
  check(await evaluate('!!document.querySelector(".sn-ai-review a[href$=\\"#reviews\\"]") && !!document.querySelector(".sn-ai-review a[href*=\\"#review-\\"]")'),'court and source review links are visible');
  await shot('reviews-desktop');await resize(390);await shot('reviews-mobile390');await resize(320);await shot('reviews-mobile320');
  check(!mutations.includes('/api/assistant/confirm'),'review lookup creates no booking');
  await click('[data-review-select]:not(:disabled)');await until(`document.querySelector('${active}')?.dataset.field==='date'`);
  await click(`${active} .sn-flow-quick button:nth-child(2)`);await until(`document.querySelector('${active}')?.dataset.field==='hours'`);
  await click(`${active} [data-flow-hour="18"]`);await click(`${active} [data-flow-hour="19"]`);await click(`${active} button[type=submit]`);await until(`document.querySelector('${active}')?.dataset.field==='budget'`);await click(`${active} .sn-flow-quick button:nth-child(3)`);
  await until('document.querySelectorAll("[data-assistant-select]:not(:disabled)").length===1');
  check(await evaluate('document.querySelector("[data-assistant-select]:not(:disabled)").closest("article").textContent.includes("Sân con 2")'),'availability stays on the selected rated court');
  await click('[data-assistant-select]:not(:disabled)');await until('!!document.querySelector(".sn-ai-quote")');
  check(await evaluate('document.querySelector(".sn-ai-confirm").disabled'),'review booking still requires explicit agreement');
  await click('.sn-ai-agreement input');await click('.sn-ai-confirm');await until('!!document.querySelector(".sn-ai-receipt")');
  check(await evaluate('document.querySelector(".sn-ai-receipt").dataset.bookingStatus==="PENDING_DEPOSIT" && !!document.querySelector(".sn-ai-receipt img")'),'review selection reaches order and QR without payment confirmation');
  await shot('reviews-receipt-mobile320');check(errors.length===0,'no JavaScript exceptions');
  writeFileSync(`${out}/reviews-report.json`,JSON.stringify({status:'PASS',checks,database:'disposable H2',gemini:'mocked',production:false},null,2));
 }else{
 await click('.sn-chat-launch');await until(`document.querySelector('${active}')?.dataset.field==='sport'`);await shot('guided-sport-desktop');await guided();
 await click('[data-flow-action="budget"]:not(:disabled)');await until(`document.querySelector('${active}')?.dataset.field==='budget'`);await click(`${active} .sn-flow-quick button:first-child`);await until('document.querySelectorAll("[data-assistant-select]:not(:disabled)").length===0 && !!document.querySelector("[data-flow-action=budget]:not(:disabled)")');
 await click('[data-flow-action="budget"]:not(:disabled)');await until(`document.querySelector('${active}')?.dataset.field==='budget'`);await click(`${active} .sn-flow-quick button:nth-child(3)`);await until('document.querySelectorAll("[data-assistant-select]:not(:disabled)").length===3');check(await evaluate('document.querySelector("[data-assistant-usage]").dataset.aiCalls==="0"'),'budget changes after no matches require no AI');
 check(!mutations.includes('/api/assistant/messages'),'guided search sends no natural-language AI requests');check(await evaluate('document.querySelector("[data-assistant-usage]").dataset.aiCalls==="0"'),'guided search uses zero Gemini calls');check(!mutations.includes('/api/assistant/confirm'),'search creates no confirmation request');await shot('options-desktop');
 await click('[data-assistant-select]:not(:disabled)');await until('!!document.querySelector(".sn-ai-quote")');check(await evaluate('document.querySelectorAll(".sn-ai-quote li").length===2 && document.querySelector(".sn-ai-confirm").disabled'),'two hourly prices and explicit agreement');await shot('quote-desktop');
 await resize(390);await shot('quote-mobile390');await click('.sn-ai-agreement input');await until('!document.querySelector(".sn-ai-confirm").disabled');const quoteToken=await evaluate('document.querySelector(".sn-ai-quote").dataset.quoteToken');await click('.sn-ai-confirm');await until('!!document.querySelector(".sn-ai-receipt")');check(await evaluate('document.querySelector(".sn-ai-receipt").dataset.bookingStatus==="PENDING_DEPOSIT"'),'booking remains pending deposit');await shot('receipt-mobile390');
 const duplicate=await evaluate(`(async()=>{const token=document.querySelector('meta[name=_csrf]').content,header=document.querySelector('meta[name=_csrf_header]').content;const r=await fetch('/api/assistant/confirm',{method:'POST',headers:{'Content-Type':'application/json',[header]:token},body:JSON.stringify({token:${JSON.stringify(quoteToken)},accepted:true})});return await r.json()})()`);
 check(duplicate.code==='BOOKED'&&duplicate.receipt.bookingIds.length===2,'retry returns original two-hour group');
 check(await evaluate('document.querySelector("[data-assistant-usage]").dataset.aiCalls==="0"'),'quote, confirmation, QR and retry use zero Gemini calls');
 await send('kiểm thử hết quota');await until('document.querySelector("[data-assistant-usage]").dataset.aiCalls==="1"');const before=mutations.filter(p=>p==='/api/assistant/messages').length;await pause(1200);check(mutations.filter(p=>p==='/api/assistant/messages').length===before,'no automatic retry after quota');
 const replay=await evaluate(`(async()=>{const token=document.querySelector('meta[name=_csrf]').content,header=document.querySelector('meta[name=_csrf_header]').content;const r=await fetch('/api/assistant/messages',{method:'POST',headers:{'Content-Type':'application/json',[header]:token},body:JSON.stringify(${JSON.stringify(lastNaturalPayload)})});return await r.json()})()`);check(replay.replayed&&replay.usage.aiCalls===1,'duplicate failed request does not call Gemini again');
 await click('.sn-chat-reset');await until(`document.querySelector('${active}')?.dataset.field==='sport'`);await shot('guided-quota-mobile390');await guided();await click('[data-assistant-select]:not(:disabled)');await until('!!document.querySelector(".sn-ai-quote")');await click('.sn-ai-agreement input');await click('.sn-ai-confirm');await until('!!document.querySelector(".sn-ai-receipt")');check(await evaluate('document.querySelector("[data-assistant-usage]").dataset.aiCalls==="1"'),'guided booking after quota calls no further AI');
 await resize(320);await shot('receipt-mobile320');check(errors.length===0,'no JavaScript exceptions');
 writeFileSync(`${out}/report.json`,JSON.stringify({status:'PASS',checks,gemini:'mocked, including quota error',aiCallsBeforeQuota:0,aiCallsAfterQuota:1,database:'disposable H2',production:false},null,2));
 }
}finally{if(ws?.readyState===WebSocket.OPEN){try{await command('Browser.close');}catch{}ws.close();}chrome.kill();}
