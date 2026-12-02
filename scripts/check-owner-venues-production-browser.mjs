// Loopback H2 QA only. Refuses any public host; does not use production credentials.
import {spawn} from 'node:child_process';
import {mkdirSync,writeFileSync,readFileSync} from 'node:fs';
import {resolve} from 'node:path';
const cfg=JSON.parse(readFileSync(0,'utf8').replace(/^\uFEFF/,'')); if(!/^qa-venues-[a-f0-9]{10}-owner@example\.invalid$/.test(cfg.email)||![cfg.venueId,cfg.emptyVenueId,cfg.foreignVenueId,cfg.courtId].every(Number.isSafeInteger))throw Error('Refusing non-QA fixtures');
const base='https://sannha.site',out=resolve('target/owner-venues-production-ui');mkdirSync(out,{recursive:true});
const chrome=spawn('C:/Program Files/Google/Chrome/Application/chrome.exe',['--headless=new','--disable-gpu','--no-first-run','--no-default-browser-check','--remote-debugging-address=127.0.0.1','--remote-debugging-port=9258',`--user-data-dir=${out}/chrome-${Date.now()}`,'about:blank'],{windowsHide:true,stdio:'ignore'});
const pause=ms=>new Promise(r=>setTimeout(r,ms));let ws,seq=0;const pending=new Map(),checks=[],errors=[],dialogs=[];
function check(ok,label){if(!ok)throw Error(label);checks.push(label);console.log('PASS '+label);}
function command(method,params={}){return new Promise((resolve,reject)=>{const id=++seq;pending.set(id,{resolve,reject});ws.send(JSON.stringify({id,method,params}));setTimeout(()=>{if(pending.delete(id))reject(Error('CDP timeout '+method));},20000).unref();});}
async function evaluate(expression){const r=await command('Runtime.evaluate',{expression,returnByValue:true,awaitPromise:true});if(r.exceptionDetails)throw Error('Browser evaluation failed: '+r.exceptionDetails.text);return r.result.value;}
async function until(expression,label=expression){for(let i=0;i<120;i++){try{if(await evaluate(expression))return;}catch{}await pause(150);}throw Error('UI condition timed out: '+label);}
async function nav(path){if(!path.startsWith('/'))throw Error('Refusing external navigation');await evaluate('window.__venueQaPending=true');await command('Page.navigate',{url:base+path});await until('!window.__venueQaPending && document.readyState!=="loading" && !!document.querySelector("main")');}
async function goLink(selector){const path=await evaluate(`document.querySelector(${JSON.stringify(selector)}).getAttribute('href')`);await nav(path);}
async function submit(selector){await evaluate(`window.__venueQaPending=true;document.querySelector(${JSON.stringify(selector)}).requestSubmit()`);await until('!window.__venueQaPending && document.readyState!=="loading"');}
async function fill(values){await evaluate(`(()=>{for(const [id,value] of Object.entries(${JSON.stringify(values)})){const e=document.getElementById(id);if(!e)throw Error('Missing field '+id);if(e.type==='checkbox')e.checked=value;else e.value=value;}})()`);}
async function resize(width){await command('Emulation.setDeviceMetricsOverride',{width,height:1000,deviceScaleFactor:1,mobile:width<768});await pause(200);}
async function shot(name){await until(`[...document.images].filter(i=>{const r=i.getBoundingClientRect();return r.width&&r.height&&r.top<innerHeight&&r.bottom>0}).every(i=>i.complete)`,'visible images finish loading');check(await evaluate(`[...document.images].filter(i=>{const r=i.getBoundingClientRect();return r.width&&r.height&&r.top<innerHeight&&r.bottom>0}).every(i=>i.naturalWidth>0)`),'visible images load: '+name);check(await evaluate('document.documentElement.scrollWidth<=innerWidth+2'),'no horizontal overflow: '+name);const r=await command('Page.captureScreenshot',{format:'png',captureBeyondViewport:false});writeFileSync(`${out}/${name}.png`,Buffer.from(r.data,'base64'));}
async function panel(){await until('document.querySelector("[data-venue-dialog]")?.matches(":modal")','native panel opens');}
const title=()=>evaluate('document.querySelector("#selected-court-name")?.textContent');
let documentStatus=0;
async function login(email){await command('Network.clearBrowserCookies');await nav('/login');await fill({username:email,password:cfg.password});await submit('.login-form');check(await evaluate('location.pathname!=="/login"'),'QA login accepted');}
const venuePath='/owner/venues/'+cfg.venueId;
const current=venuePath+'?courtId='+cfg.courtId+'&date='+cfg.date;
try{
 let target;for(let i=0;i<50;i++){try{target=await(await fetch('http://127.0.0.1:9258/json/new?about:blank',{method:'PUT'})).json();break;}catch{await pause(200);}}
 if(!target)throw Error('Chrome did not start');
 ws=new WebSocket(target.webSocketDebuggerUrl);await new Promise((r,j)=>{ws.onopen=r;ws.onerror=j;});
 ws.onmessage=e=>{const m=JSON.parse(e.data),p=pending.get(m.id);if(p){pending.delete(m.id);m.error?p.reject(Error(m.error.message)):p.resolve(m.result);}else if(m.method==='Runtime.exceptionThrown')errors.push(m.params.exceptionDetails.text);else if(m.method==='Network.responseReceived'&&m.params.type==='Document')documentStatus=m.params.response.status;else if(m.method==='Page.javascriptDialogOpening'){dialogs.push(m.params.message);command('Page.handleJavaScriptDialog',{accept:true}).catch(()=>{});}};
 await command('Page.enable');await command('Runtime.enable');await command('Network.enable');await command('Network.setCacheDisabled',{cacheDisabled:true});await resize(1440);
 await login(cfg.email);await nav('/owner/venues');
 const ids=await evaluate('[...document.querySelectorAll(".venue-card")].map(e=>Number(e.dataset.venueId))');
 check(ids.length===2&&ids.includes(cfg.venueId)&&ids.includes(cfg.emptyVenueId)&&!ids.includes(cfg.foreignVenueId),'production cards contain only owned QA venues, once each');
 await shot('venues-desktop');await resize(390);await shot('venues-mobile390');await resize(320);await shot('venues-mobile320');await resize(1440);
 await nav(current);check((await title())===cfg.finalName,'selected QA court shown');
 check(await evaluate(`Number(document.querySelector('.venue-calendar').dataset.selectedCourt)===${cfg.courtId}&&document.getElementById('venue-date').value===${JSON.stringify(cfg.date)}`),'selected court and requested day match');
 check(await evaluate(`document.querySelector('.slot[data-hour="12"]').dataset.state==='BOOKED'`),'existing QA booking shown in calendar');
 check(await evaluate(`!['.venue-child-list','.venue-calendar','.slot-grid'].some(s=>{const e=document.querySelector(s),c=getComputedStyle(e);return /auto|scroll/.test(c.overflowY)&&e.scrollHeight>e.clientHeight+2})`),'no nested calendar or child-list scrolling');
 await shot('calendar-desktop');
 await goLink('.venue-court-actions a[href*="panel=edit"]');await panel();await fill({name:cfg.finalName+' UI',price:5000,peakStart:18,peakEnd:20,peakPrice:6000,active:false});
 const dom=await command('DOM.getDocument');const file=await command('DOM.querySelector',{nodeId:dom.root.nodeId,selector:'#photos'});await command('DOM.setFileInputFiles',{nodeId:file.nodeId,files:[resolve('.local/vps-session-owner-followup/downloads/qa-upload.png')]});
 await shot('edit-desktop');await submit('.venue-court-editor form[enctype]');
 check((await title())===cfg.finalName+' UI','custom name saved through production panel');
 check(await evaluate(`[...document.querySelectorAll('.slot')].every(s=>s.dataset.state==='CLOSED'||(s.dataset.hour==='12'&&s.dataset.state==='BOOKED'))&&document.getElementById('venue-date').value===${JSON.stringify(cfg.date)}&&document.querySelector('.venue-calendar-heading').textContent.includes('Ngừng nhận đặt')`),'inactive status closes free hours, preserves existing booking and selected day');
 await goLink('.venue-court-actions a[href*="panel=edit"]');await panel();check(await evaluate('document.querySelectorAll(".court-editor-image-card").length===2'),'uploaded image shown beside existing QA image');
 await resize(390);await shot('edit-mobile390');check(await evaluate('getComputedStyle(document.body).overflowY==="hidden"'),'panel is the only active vertical scroller');
 await submit('.court-editor-image-card:last-child form');await panel();check(await evaluate('document.querySelectorAll(".court-editor-image-card").length===1'),'image removed in production panel');
 await fill({active:true});await submit('.venue-court-editor form[enctype]');
 for(const state of ['BLOCKED','FREE']){await submit('.slot[data-hour="10"] form');check(await evaluate(`document.querySelector('.slot[data-hour="10"]').dataset.state===${JSON.stringify(state)}`),'QA hour becomes '+state);}
 check(await evaluate(`document.querySelector('.slot[data-hour="18"]').textContent.includes('6.000')&&Number(document.querySelector('.venue-calendar').dataset.selectedCourt)===${cfg.courtId}`),'saved hourly price and selected court match');
 await shot('calendar-mobile390');await resize(320);await shot('calendar-mobile320');await resize(1440);
 await submit('.venue-calendar form[action$="/delete"]');check(await evaluate('document.body.innerText.includes("đơn còn hiệu lực")'),'active QA booking prevents deletion in browser');check(dialogs.some(d=>d.includes(cfg.finalName+' UI')),'delete confirmation identifies exact QA court');
 await goLink('.venue-page-heading a[href*="panel=venue"]');await panel();await fill({'venue-name':cfg.run+' UI VENUE','venue-address':'QA UI ADDRESS - KHONG DAT'});await submit('.venue-settings-form');
 check((await title())===cfg.finalName+' UI'&&await evaluate(`document.getElementById('venue-date').value===${JSON.stringify(cfg.date)}`),'common venue edit preserves private child name and day');
 await nav('/owner/venues/'+cfg.emptyVenueId+'?date='+cfg.date);check(await evaluate('!!document.querySelector(".venue-empty")'),'production empty venue state');
 await goLink('.venue-empty a');await panel();await fill({courtCount:3,sport:'Bóng bàn',price:1000});await submit('.venue-court-editor form[enctype]');
 check(await evaluate(`[...document.querySelectorAll('.venue-child strong')].map(e=>e.textContent).every((n,i)=>n.endsWith(' - Sân '+(i+1)))&&document.querySelectorAll('.venue-child').length===3`),'three new QA children use V26 default names');
 for(let i=0;i<3;i++){const name=await title();await submit('.venue-calendar form[action$="/delete"]');check(dialogs.some(d=>d.includes(name)),'free QA child deletion confirms correct name');}
 check(await evaluate('!!document.querySelector(".venue-empty")'),'deleting last QA child returns empty state');
 await login(cfg.otherEmail);await nav('/owner/venues');check(await evaluate(`document.querySelectorAll('.venue-card').length===1&&Number(document.querySelector('.venue-card').dataset.venueId)===${cfg.foreignVenueId}`),'other OWNER sees only own QA venue');
 await nav(venuePath);check(documentStatus===403,'other OWNER cannot open primary QA venue by changing ID');
 await login(cfg.guestEmail);await nav('/courts/'+cfg.courtId+'?date='+cfg.date);check(await evaluate(`document.body.innerText.includes(${JSON.stringify(cfg.finalName+' UI')})&&document.body.innerText.includes('5.000')`),'guest court page reflects saved name and default price');await shot('guest-desktop');
 await nav(cfg.bookingPath);check(await evaluate(`document.body.innerText.includes('4.000')&&document.body.innerText.includes(${JSON.stringify(cfg.finalName+' UI')})`),'guest booking receipt retains original amount and current court name');await resize(390);await shot('receipt-mobile390');
 check(errors.length===0,'no JavaScript exceptions');
 writeFileSync(`${out}/report.json`,JSON.stringify({status:'PASS',base,checks,fixtureRun:cfg.run,fixtureCourtId:cfg.courtId,viewports:[1440,390,320],realInventoryModified:false,paymentTransferred:false},null,2));
}finally{if(ws?.readyState===WebSocket.OPEN){try{await command('Browser.close');}catch{}ws.close();}chrome.kill();}
