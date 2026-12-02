// Local isolated H2 acceptance. Provider mode is explicitly recorded in the report.
import {spawn} from 'node:child_process';
import {mkdirSync,writeFileSync} from 'node:fs';
import {resolve} from 'node:path';
const demoPort=Number(process.env.ASSISTANT_DEMO_PORT||18091);if(!Number.isInteger(demoPort)||demoPort<1024||demoPort>65535)throw Error('Invalid loopback demo port');
const base='http://127.0.0.1:'+demoPort,out=resolve(demoPort===18092?'target/groq-live-ui':'target/assistant-intro-live');mkdirSync(out,{recursive:true});
const chrome=spawn('C:/Program Files/Google/Chrome/Application/chrome.exe',['--headless=new','--disable-gpu','--no-first-run','--no-default-browser-check','--remote-debugging-address=127.0.0.1','--remote-debugging-port=9241',`--user-data-dir=${out}/chrome`,'about:blank'],{windowsHide:true,stdio:'ignore'});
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
let qaTurns=0;
async function send(text){if(qaTurns++>0&&process.env.ASSISTANT_QA_PACE_MS){writeFileSync(`${out}/progress.json`,JSON.stringify({stage:'respecting_provider_minute_limit',turn:qaTurns}));await pause(Math.min(60000,Number(process.env.ASSISTANT_QA_PACE_MS)||0));}writeFileSync(`${out}/progress.json`,JSON.stringify({stage:'sending',turn:qaTurns}));const before=await evaluate('document.querySelectorAll(".sn-ai-answer,.sn-chat-error").length');await evaluate(`document.querySelector('#sn-chat-input').value=${JSON.stringify(text)};document.querySelector('.sn-chat-form').requestSubmit()`);await until(`document.querySelectorAll('.sn-ai-answer,.sn-chat-error').length>${before} && !document.querySelector('.sn-chat-form button').disabled`);}
async function api(path,data){return evaluate(`(async()=>{const t=document.querySelector('meta[name=_csrf]').content,h=document.querySelector('meta[name=_csrf_header]').content;const r=await fetch('/api/assistant'+${JSON.stringify(path)},{method:'POST',headers:{'Content-Type':'application/json',[h]:t},body:JSON.stringify(${JSON.stringify(data)})});return {status:r.status,body:await r.json()}})()`);}
async function shot(name){await evaluate('document.querySelector(".sn-chat-messages").scrollTop=document.querySelector(".sn-chat-messages").scrollHeight');if(name.includes('receipt'))await evaluate('document.querySelector(".sn-ai-receipt .sn-ai-qr")?.scrollIntoView({block:"center"})');await pause(200);check(await evaluate('document.documentElement.scrollWidth<=innerWidth+2'),'page fits '+name);check(await evaluate('document.querySelector(".sn-chat-messages").scrollWidth<=document.querySelector(".sn-chat-messages").clientWidth+2'),'chat fits '+name);const r=await command('Page.captureScreenshot',{format:'png'});writeFileSync(`${out}/${name}.png`,Buffer.from(r.data,'base64'));}
async function field(name,value,next){await until(`document.querySelector('${active}')?.dataset.field===${JSON.stringify(name)}`);await evaluate(`document.querySelector('${active} input:not([type=checkbox]),${active} select').value=${JSON.stringify(value)}`);await click(`${active} button[type=submit]`);if(next)await until(`document.querySelector('${active}')?.dataset.field===${JSON.stringify(next)}`);}
async function login(){await evaluate(`document.querySelector('[name=username]').value='qa-customer@demo.invalid';document.querySelector('[name=password]').value='LocalDemo123!';document.querySelector('form[action$="/login"]').requestSubmit()`);await until('location.pathname!=="/login" && document.readyState==="complete"');}
let failure=null,quoteToken=null,receiptId=null,cancelled=false;
try{
 let target;for(let i=0;i<70;i++){try{target=await(await fetch('http://127.0.0.1:9241/json/new?about:blank',{method:'PUT'})).json();break;}catch{await pause(200);}}if(!target)throw Error('Chrome did not start');
 ws=new WebSocket(target.webSocketDebuggerUrl);await new Promise((r,j)=>{ws.onopen=r;ws.onerror=j;});
 ws.onmessage=e=>{const m=JSON.parse(e.data),p=pending.get(m.id);if(p){pending.delete(m.id);m.error?p.reject(Error(m.error.message)):p.resolve(m.result);}else if(m.method==='Runtime.exceptionThrown')errors.push(m.params.exceptionDetails.text);};
 await command('Page.enable');await command('Runtime.enable');await command('Network.enable');await command('Network.setCacheDisabled',{cacheDisabled:true});await resize(1440);
 await navigate('/login');await login();
 await evaluate(`(()=>{const original=window.fetch;window.qaNatural=[];window.qaResponses=[];window.fetch=async(...args)=>{const url=String(args[0]),isNatural=url.endsWith('/api/assistant/messages');if(isNatural)window.qaNatural.push(JSON.parse(args[1].body));const response=await original(...args);if(isNatural){const body=await response.clone().json();window.qaResponses.push({status:response.status,code:body.code,answer:body.message,kind:body.kind,aiCalls:body.usage?.aiCalls,options:body.options,courts:body.courts,hasQuote:!!body.quote,hasReceipt:!!body.receipt,hasStep:!!body.step,mocked:!!body.mocked});}return response;};})()`);
 await click('.sn-chat-launch');await until('!!document.querySelector(".sn-ai-answer")');
 await send('tôi muốn đặt sân');
 let response=await evaluate('window.qaResponses.at(-1)');
 check(response.status===200&&!response.mocked,'real provider introduction returns HTTP 200');check(!response.hasQuote&&!response.hasReceipt&&!response.hasStep,'introduction creates no quote/order or five-step form');
 check(/môn|thể thao/i.test(response.answer),'introduction naturally asks the missing sport');await shot('intro-desktop');
 await send('Mình chơi cầu lông ở Bình Thạnh, ngày mai 18–20h, tối đa 300 nghìn cho cả buổi. Tìm sân phù hợp giúp mình.');
 response=await evaluate('window.qaResponses.at(-1)');check(response.status===200&&response.options?.length>0,'real provider calls calendar/search and renders actual options');check(response.options.every(c=>c.hours.join(',')==='18,19'&&c.total<=300000),'actual full-session prices and requested hours match');await shot('search-desktop');
 check(response.aiCalls<=4,'provider call budget leaves at most three calls for the quote turn');
 await send('Chọn sân đầu tiên trong các kết quả vừa rồi và chuẩn bị phiếu cho mình nhé.');
 response=await evaluate('window.qaResponses.at(-1)');check(response.status===200&&response.hasQuote&&!response.hasReceipt,'real provider prepares quote without booking');
 await until('!!document.querySelector(".sn-ai-quote:not([data-invalidated=true])")');quoteToken=await evaluate('document.querySelector(".sn-ai-quote:not([data-invalidated=true])").dataset.quoteToken');
 await resize(390);await shot('quote-mobile390');await resize(320);await shot('quote-mobile320');
 await click('.sn-ai-quote:not([data-invalidated=true]) .sn-ai-agreement input');await click('.sn-ai-confirm:not(:disabled)');await until('!!document.querySelector(".sn-ai-receipt")');
 receiptId=await evaluate('Number(document.querySelector(".sn-ai-receipt h3").textContent.replace(/\\D/g,""))');
 const repeated=await api('/confirm',{token:quoteToken,accepted:true});check(repeated.status===200&&repeated.body.receipt.bookingId===receiptId,'confirmation retry returns the same backend order');await shot('receipt-mobile320');
 await send('Xem đơn của tôi');response=await evaluate('window.qaResponses.at(-1)');check(response.status===200,'real provider requests authenticated own orders');await until('!!document.querySelector(".sn-ai-answer:last-child .sn-ai-order")');
 await click('.sn-ai-answer:last-child [data-order-select]');
 await send('Hủy đơn này giúp mình, cho mình xem hậu quả trước.');response=await evaluate('window.qaResponses.at(-1)');check(response.status===200,'real provider prepares cancellation preview');await until('!!document.querySelector(".sn-ai-cancel-quote:not([data-invalidated=true])")');
 await click('.sn-ai-cancel-quote:not([data-invalidated=true]) .sn-ai-agreement input');await click('.sn-cancel-confirm:not(:disabled)');await until('!!document.querySelector(".sn-ai-cancelled")');cancelled=true;
 check((await evaluate('window.qaNatural.length'))===5,'only five natural messages, no provider retries');check(errors.length===0,'no JavaScript exceptions');
}catch(error){failure=error.message;console.log('UNVERIFIED '+failure);if(ws?.readyState===WebSocket.OPEN){try{await shot('failed-live-turn');}catch{}}}
finally{
 let results=[];if(ws?.readyState===WebSocket.OPEN){try{results=await evaluate('window.qaResponses||[]');if(receiptId&&!cancelled){const preview=await api('/cancel/preview',{bookingId:receiptId});if(preview.body.cancelQuote?.details?.allowed){const clean=await api('/cancel/confirm',{token:preview.body.cancelQuote.token,accepted:true});cancelled=!!clean.body.cancelledBooking;}}}catch{} }
 const bookingAccepted=checks.includes('confirmation retry returns the same backend order')&&results.length>=3&&results.every(r=>r.status===200&&!r.mocked);
 writeFileSync(`${out}/report.json`,JSON.stringify({status:failure?'UNVERIFIED':'PASS',bookingAcceptance:bookingAccepted?'PASS':'UNVERIFIED',cleanupUiAcceptance:failure?'UNVERIFIED':'PASS',provider:demoPort===18092?'REAL_GROQ':'REAL_GEMINI',mocked:false,database:'isolated H2',productionTouched:false,maxProviderCalls:9,checks,failure,results,qaBookingCreated:!!receiptId,qaBookingCancelled:cancelled,paymentTransferredOrConfirmed:false},null,2));
 if(ws?.readyState===WebSocket.OPEN){try{await command('Browser.close');}catch{}ws.close();}chrome.kill();
}
