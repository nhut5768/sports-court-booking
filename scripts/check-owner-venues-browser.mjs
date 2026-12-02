// Loopback H2 QA only. Refuses any public host; does not use production credentials.
import {spawn} from 'node:child_process';
import {mkdirSync,writeFileSync} from 'node:fs';
import {resolve} from 'node:path';
const base='http://127.0.0.1:8096',out=resolve('target/owner-venues-ui');mkdirSync(out,{recursive:true});
const chrome=spawn('C:/Program Files/Google/Chrome/Application/chrome.exe',['--headless=new','--disable-gpu','--no-first-run','--no-default-browser-check','--remote-debugging-address=127.0.0.1','--remote-debugging-port=9256',`--user-data-dir=${out}/chrome-${Date.now()}`,'about:blank'],{windowsHide:true,stdio:'ignore'});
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
try{
 let target;for(let i=0;i<50;i++){try{target=await(await fetch('http://127.0.0.1:9256/json/new?about:blank',{method:'PUT'})).json();break;}catch{await pause(200);}}
 if(!target)throw Error('Chrome did not start');
 ws=new WebSocket(target.webSocketDebuggerUrl);await new Promise((r,j)=>{ws.onopen=r;ws.onerror=j;});
 ws.onmessage=e=>{const m=JSON.parse(e.data),p=pending.get(m.id);if(p){pending.delete(m.id);m.error?p.reject(Error(m.error.message)):p.resolve(m.result);}else if(m.method==='Runtime.exceptionThrown')errors.push(m.params.exceptionDetails.text);else if(m.method==='Page.javascriptDialogOpening'){dialogs.push(m.params.message);command('Page.handleJavaScriptDialog',{accept:true}).catch(()=>{});}};
 await command('Page.enable');await command('Runtime.enable');await command('Network.enable');await command('Network.setCacheDisabled',{cacheDisabled:true});await resize(1440);
 await nav('/login');await fill({username:'owner@venue-qa.invalid',password:'Demo@12345'});await submit('form[action="/login"]');
 await nav('/owner/venues');check(await evaluate('document.querySelectorAll(".venue-card").length===2'),'one card per owned venue');await shot('venues-desktop');
 await resize(390);await shot('venues-mobile390');await resize(1440);
 const venuePath=await evaluate(`[...document.querySelectorAll('.venue-card')].find(c=>c.querySelector('h2').textContent==='Cầu lông Bình Minh').querySelector('a').getAttribute('href')`);
 const day=new Intl.DateTimeFormat('en-CA',{timeZone:'Asia/Ho_Chi_Minh',year:'numeric',month:'2-digit',day:'2-digit'}).format(new Date(Date.now()+86400000));
 await nav(venuePath+'?date='+day);await until('document.querySelectorAll(".venue-child").length===12');
 check(await evaluate(`document.querySelector('.slot[data-hour="10"]').dataset.state==='BLOCKED' && document.querySelector('.slot[data-hour="11"]').dataset.state==='BOOKED'`),'selected child calendar shows existing block and booking');await shot('venue-desktop');
 check(await evaluate(`!['.venue-child-list','.venue-calendar','.slot-grid'].some(s=>{const e=document.querySelector(s),c=getComputedStyle(e);return /auto|scroll/.test(c.overflowY)&&e.scrollHeight>e.clientHeight+2})`),'calendar and child list use page scrolling');
 await evaluate(`document.querySelector('.venue-calendar form[action$="/delete"]').requestSubmit()`);await until('!!document.querySelector(".alert-danger")');check((await title()).includes('Sân 1'),'active booking prevents deletion in UI');
 await goLink('.venue-child:nth-child(2)');check((await title())==='Sân VIP cạnh cửa sổ','child switch changes selected name');
 check(await evaluate(`document.querySelector('#venue-date').value===${JSON.stringify(day)} && document.querySelector('.slot[data-hour="18"]').textContent.includes('240.000')`),'child switch preserves day and updates hourly price');
 await goLink('.venue-court-actions a[href*="panel=edit"]');await panel();await fill({name:'Sân VIP đã chỉnh',price:'175000',peakPrice:'250000',active:false});await shot('edit-panel-desktop');
 const png=resolve(out,'qa-upload.png');writeFileSync(png,Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+aS0sAAAAASUVORK5CYII=','base64'));
 const dom=await command('DOM.getDocument');const file=await command('DOM.querySelector',{nodeId:dom.root.nodeId,selector:'#photos'});await command('DOM.setFileInputFiles',{nodeId:file.nodeId,files:[png]});
 await submit('.venue-court-editor form[enctype]');check((await title())==='Sân VIP đã chỉnh','custom name saved from panel');
 check(await evaluate(`[...document.querySelectorAll('.slot')].every(s=>s.dataset.state==='CLOSED') && document.getElementById('venue-date').value===${JSON.stringify(day)}`),'inactive status updates calendar and preserves day');
 await goLink('.venue-court-actions a[href*="panel=edit"]');await panel();check(await evaluate('document.querySelectorAll(".court-editor-image-card").length===1'),'uploaded image shown in editor');
 await resize(390);await shot('edit-panel-mobile390');check(await evaluate('getComputedStyle(document.body).overflowY==="hidden"'),'modal is the only active vertical scroller');
 await submit('.court-editor-image-card form');await panel();check(await evaluate('!document.querySelector(".court-editor-image-card")'),'image removed without leaving venue panel');
 await fill({active:true});await submit('.venue-court-editor form[enctype]');
 for(const state of ['BLOCKED','FREE']){await submit('.slot[data-hour="10"] form');check(await evaluate(`document.querySelector('.slot[data-hour="10"]').dataset.state===${JSON.stringify(state)}`),'slot becomes '+state);}
 await shot('calendar-mobile390');await resize(320);await shot('calendar-mobile320');await resize(1440);
 await goLink('.venue-page-heading a[href*="panel=venue"]');await panel();await fill({'venue-name':'Cầu lông Bình Minh mới','venue-address':'Địa chỉ chung đã chỉnh'});await submit('.venue-settings-form');
 check(await evaluate(`document.querySelector('h1').textContent==='Cầu lông Bình Minh mới' && document.querySelector('#selected-court-name').textContent==='Sân VIP đã chỉnh' && document.getElementById('venue-date').value===${JSON.stringify(day)}`),'common venue edit keeps child name, selection and day');
 await nav('/owner/venues');const emptyPath=await evaluate(`[...document.querySelectorAll('.venue-card')].find(c=>c.querySelector('h2').textContent.includes('Địa điểm mới')).querySelector('a').getAttribute('href')`);
 await nav(emptyPath+'?date='+day);check(await evaluate('!!document.querySelector(".venue-empty")'),'empty venue has add-child state');await resize(390);await shot('empty-mobile390');
 await goLink('.venue-empty a');await panel();await fill({courtCount:3,sport:'Cầu lông',price:90000});await shot('add-panel-mobile390');await submit('.venue-court-editor form[enctype]');
 const names=await evaluate('[...document.querySelectorAll(".venue-child strong")].map(e=>e.textContent)');check(names.length===3&&names.every((n,i)=>n.endsWith(' - Sân '+(i+1))),'adding three children keeps V26 default names');
 for(let i=0;i<3;i++){const name=await title();await submit('.venue-calendar form[action$="/delete"]');check(dialogs.some(d=>d.includes(name)),'delete confirms exact selected child name');}
 check(await evaluate('!!document.querySelector(".venue-empty")'),'deleting last child returns empty state');
 await nav('/owner/venues?create=true');await panel();await fill({'venue-name':'Địa điểm tạo qua panel','venue-address':'Địa chỉ chỉ dùng cho QA','venue-area':'Quận 7'});await submit('.venue-settings-form');check(await evaluate('!!document.querySelector(".venue-empty") && document.querySelector("h1").textContent==="Địa điểm tạo qua panel"'),'new venue created empty from panel');
 await nav('/owner/venues');await resize(320);await shot('venues-mobile320');
 check(errors.length===0,'no JavaScript exceptions');
 writeFileSync(`${out}/report.json`,JSON.stringify({status:'PASS',base,checks,realDatabaseTouched:false,viewports:[1440,390,320]},null,2));
}finally{if(ws?.readyState===WebSocket.OPEN){try{await command('Browser.close');}catch{}ws.close();}chrome.kill();}
