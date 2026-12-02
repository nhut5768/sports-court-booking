// Local isolated H2 acceptance. Provider mode is explicitly recorded in the report.
import {spawn} from 'node:child_process';
import {mkdirSync,writeFileSync} from 'node:fs';
import {resolve} from 'node:path';
const demoPort=Number(process.env.ASSISTANT_DEMO_PORT||18091);if(!Number.isInteger(demoPort)||demoPort<1024||demoPort>65535)throw Error('Invalid loopback demo port');
const base='http://127.0.0.1:'+demoPort,out=resolve('target/assistant-retry-ui');mkdirSync(out,{recursive:true});
const chrome=spawn('C:/Program Files/Google/Chrome/Application/chrome.exe',['--headless=new','--disable-gpu','--no-first-run','--no-default-browser-check','--remote-debugging-address=127.0.0.1','--remote-debugging-port=9242',`--user-data-dir=${out}/chrome`,'about:blank'],{windowsHide:true,stdio:'ignore'});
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
async function shot(name){await evaluate('document.querySelector(".sn-chat-messages").scrollTop=document.querySelector(".sn-chat-messages").scrollHeight');if(name.includes('receipt'))await evaluate('document.querySelector(".sn-ai-receipt .sn-ai-qr")?.scrollIntoView({block:"center"})');await pause(200);check(await evaluate('document.documentElement.scrollWidth<=innerWidth+2'),'page fits '+name);check(await evaluate('document.querySelector(".sn-chat-messages").scrollWidth<=document.querySelector(".sn-chat-messages").clientWidth+2'),'chat fits '+name);const r=await command('Page.captureScreenshot',{format:'png'});writeFileSync(`${out}/${name}.png`,Buffer.from(r.data,'base64'));}
async function field(name,value,next){await until(`document.querySelector('${active}')?.dataset.field===${JSON.stringify(name)}`);await evaluate(`document.querySelector('${active} input:not([type=checkbox]),${active} select').value=${JSON.stringify(value)}`);await click(`${active} button[type=submit]`);if(next)await until(`document.querySelector('${active}')?.dataset.field===${JSON.stringify(next)}`);}
async function login(){await evaluate(`document.querySelector('[name=username]').value='qa-customer@demo.invalid';document.querySelector('[name=password]').value='LocalDemo123!';document.querySelector('form[action$="/login"]').requestSubmit()`);await until('location.pathname!=="/login" && document.readyState==="complete"');}
let failure=null;
try{
 let target;for(let i=0;i<70;i++){try{target=await(await fetch('http://127.0.0.1:9242/json/new?about:blank',{method:'PUT'})).json();break;}catch{await pause(200);}}if(!target)throw Error('Chrome did not start');
 ws=new WebSocket(target.webSocketDebuggerUrl);await new Promise((r,j)=>{ws.onopen=r;ws.onerror=j;});
 ws.onmessage=e=>{const m=JSON.parse(e.data),p=pending.get(m.id);if(p){pending.delete(m.id);m.error?p.reject(Error(m.error.message)):p.resolve(m.result);}else if(m.method==='Runtime.exceptionThrown')errors.push(m.params.exceptionDetails.text);};
 await command('Page.enable');await command('Runtime.enable');await command('Network.setCacheDisabled',{cacheDisabled:true});await resize(1440);await navigate('/');
 await evaluate(`(()=>{const original=window.fetch;window.qaRetry=[];window.fetch=async(...args)=>{if(!String(args[0]).endsWith('/api/assistant/messages'))return original(...args);const n=window.qaRetry.length;window.qaRetry.push(JSON.parse(args[1].body));if(n===4)await new Promise(r=>setTimeout(r,1200));if(n===5)throw new TypeError('Failed to fetch');const failed=n===0||n===2;return new Response(JSON.stringify({mocked:true,message:failed?'[MOCK UI] Lỗi kết nối đã mô phỏng; điều kiện vẫn được giữ.':'[MOCK UI] Bạn muốn chơi môn gì và ở khu vực nào?',code:failed?'TIMEOUT':undefined,contextRetained:failed,kind:failed?undefined:'clarification',usage:{aiCalls:0,failed:0,replayedRequests:0}}),{status:failed?504:200,headers:{'Content-Type':'application/json'}});};})()`);
 await click('.sn-chat-launch');await until('!!document.querySelector(".sn-ai-answer")');
 await send('tôi muốn đặt sân');await until('!!document.querySelector(".sn-ai-retry")');
 check(await evaluate('document.querySelectorAll(".sn-chat-user").length===1'),'one user bubble after simulated failure');
 check(await evaluate('document.querySelector(".sn-ai-retry").closest(".sn-chat-bubble")!==null && document.querySelector(".sn-ai-retry").getBoundingClientRect().height>=44'),'retry uses chat action styling and 44px touch target');
 await resize(390);await shot('retry-mobile390');await resize(320);await shot('retry-mobile320');await resize(1440);
 await click('.sn-ai-retry');await until('!document.querySelector(".sn-ai-retry") && !document.querySelector(".sn-chat-form button").disabled');
 check(await evaluate('window.qaRetry[0].requestId===window.qaRetry[1].requestId && document.querySelectorAll(".sn-chat-user").length===1'),'retry reuses request ID and never adds duplicate user bubble');
 await send('Giữ cầu lông tại Bình Thạnh cho mình');await until('!!document.querySelector(".sn-ai-retry")');
 await send('Mình muốn hỏi thêm tiện ích');
 await click('.sn-ai-retry');check(await evaluate('document.querySelector(".sn-ai-retry").disabled'),'retry disabled while a request is processing');
 await evaluate(`document.querySelector('.sn-ai-retry').click();document.querySelector('#sn-chat-input').value='Bản nháp đang soạn';`);
 await until('window.qaRetry.length===5 && !document.querySelector(".sn-chat-form button").disabled');
 check(await evaluate('window.qaRetry[2].requestId===window.qaRetry[4].requestId && window.qaRetry[2].message===window.qaRetry[4].message'),'older failed message keeps original request and context after a newer message');
 check(await evaluate('document.querySelectorAll(".sn-chat-user").length===3 && document.querySelector("#sn-chat-input").value==="Bản nháp đang soạn"'),'double click cannot send twice and retry preserves the draft');
 await send('Câu kiểm tra mất mạng');await until('!!document.querySelector(".sn-ai-retry")');
 check(await evaluate('!!document.querySelector(".sn-chat-error .sn-ai-retry")'),'network failure retry stays inside styled error bubble');
 await click('.sn-ai-retry');await until('window.qaRetry.length===7 && !document.querySelector(".sn-chat-form button").disabled');
 check(await evaluate('window.qaRetry[5].requestId===window.qaRetry[6].requestId && document.querySelectorAll(".sn-chat-user").length===4'),'network retry does not duplicate the user message');
 check(await evaluate('!document.querySelector(".sn-flow-step")'),'failures never introduce a five-step form');check(errors.length===0,'no JavaScript exceptions');
}catch(error){failure=error.message;console.log('FAIL '+failure);}
finally{writeFileSync(`${out}/report.json`,JSON.stringify({status:failure?'FAIL':'PASS',provider:'MOCK_HTTP_FAILURES_ONLY',realAiCalls:0,databaseTouched:false,productionTouched:false,checks,failure},null,2));if(ws?.readyState===WebSocket.OPEN){try{await command('Browser.close');}catch{}ws.close();}chrome.kill();}
