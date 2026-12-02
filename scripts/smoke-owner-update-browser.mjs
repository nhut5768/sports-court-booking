// Isolated H2 demo only. Uses native Node 22+ WebSocket/CDP; no npm dependencies.
import {spawn} from 'node:child_process';
import {mkdirSync,writeFileSync} from 'node:fs';
import {resolve} from 'node:path';
const base='http://127.0.0.1:8083',out=resolve('.local/owner-update-browser');
mkdirSync(out,{recursive:true});
const chrome=spawn('C:/Program Files/Google/Chrome/Application/chrome.exe',[
  '--headless=new','--disable-gpu','--no-first-run','--no-default-browser-check',
  '--remote-debugging-address=127.0.0.1','--remote-debugging-port=9224',`--user-data-dir=${out}/profile`,'about:blank'
],{windowsHide:true,stdio:'ignore'});
const pause=ms=>new Promise(r=>setTimeout(r,ms));
let ws;let seq=0;const pending=new Map();const errors=[];const dialogs=[];
async function command(method,params={}){const id=++seq;return new Promise((resolve,reject)=>{pending.set(id,{resolve,reject});ws.send(JSON.stringify({id,method,params}));setTimeout(()=>{if(pending.has(id)){pending.delete(id);reject(new Error('CDP timeout: '+method));}},15000).unref();});}
async function evaluate(expression){const r=await command('Runtime.evaluate',{expression,returnByValue:true,awaitPromise:true});if(r.exceptionDetails)throw new Error('Browser evaluation failed');return r.result.value;}
async function navigate(path){await command('Page.navigate',{url:base+path});await pause(850);await evaluate('document.readyState');}
async function click(selector){
  await evaluate(`(()=>{const e=document.querySelector(${JSON.stringify(selector)});if(!e)throw Error('Missing element');window.__smokePending=true;e.click();})()`);
  await waitNavigation(selector);
}
async function waitNavigation(label){
  for(let i=0;i<60;i++){await pause(150);try{if(await evaluate('!window.__smokePending && document.readyState==="complete"'))return;}catch{}}
  throw new Error('Navigation did not finish after '+label);
}
async function login(email){await navigate('/login');await evaluate(`document.querySelector('[name=username]').value=${JSON.stringify(email)};document.querySelector('[name=password]').value='Demo@12345';`);await click('form[action="/login"] button[type=submit]');}
async function screenshot(name,width,height){await command('Emulation.setDeviceMetricsOverride',{width,height,deviceScaleFactor:1,mobile:width<600});await pause(250);const r=await command('Page.captureScreenshot',{format:'png',captureBeyondViewport:false});writeFileSync(`${out}/${name}.png`,Buffer.from(r.data,'base64'));const layout=await evaluate('({width:innerWidth,content:document.documentElement.scrollWidth})');if(layout.content>layout.width+2)throw new Error('Horizontal overflow: '+name+' '+JSON.stringify(layout));}
try {
 let target;for(let i=0;i<40;i++){try{target=await (await fetch('http://127.0.0.1:9224/json/new?about:blank',{method:'PUT'})).json();break;}catch{await pause(250);}}
 if(!target)throw new Error('Chrome did not start');
 ws=new WebSocket(target.webSocketDebuggerUrl);await new Promise((r,j)=>{ws.onopen=r;ws.onerror=j;});
 ws.onmessage=e=>{const m=JSON.parse(e.data);if(m.id){const p=pending.get(m.id);if(p){pending.delete(m.id);m.error?p.reject(new Error(m.error.message)):p.resolve(m.result);}}else if(m.method==='Runtime.exceptionThrown')errors.push('JavaScript exception');else if(m.method==='Page.javascriptDialogOpening'){dialogs.push(m.params.message);command('Page.handleJavaScriptDialog',{accept:true}).catch(()=>{});}};
 await command('Page.enable');await command('Runtime.enable');
 await login('owner@demo.vn');
 if((await evaluate('location.pathname'))==='/owner/terms'){await evaluate('document.querySelector("[name=accepted]").checked=true');await click('form[action="/owner/terms"] button');}
 await navigate('/owner/courts/new');
 await evaluate(`(()=>{for(const [id,v] of Object.entries({venueName:'Địa điểm kiểm tra 20 sân',name:'Sân 1',courtCount:'20',sport:'Cầu lông',area:'Thủ Đức',address:'Địa chỉ demo kiểm thử',price:'101000'})){document.getElementById(id).value=v;}})()`);
 await click('form[action="/owner/courts/save"] button[type=submit]');
 if((await evaluate('location.pathname'))!=='/owner')throw new Error('Owner create failed');
 await screenshot('owner-desktop',1440,1100);await screenshot('owner-mobile',390,844);
 const formsBefore=await evaluate('document.querySelectorAll("#owner-courts form").length');
 const deletedName=await evaluate('document.querySelector("#owner-courts form").dataset.courtName');
 const deletedId=await evaluate('new URL(document.querySelector("#owner-courts form").action).pathname.split("/")[3]');
 await click('#owner-courts form[action$="/delete"] button');
 if((await evaluate('document.querySelectorAll("#owner-courts form").length'))!==formsBefore-1)throw new Error('Child was not removed from inventory');
 if(!dialogs.some(message=>message.includes(deletedName)))throw new Error('Delete confirmation does not name the court');
 if((await evaluate(`fetch('/courts/${deletedId}').then(r=>r.status)`))!==404)throw new Error('Deleted public court still exposed');
 const childPath=await evaluate(`document.querySelector('#owner-courts a[href^="/courts/"]').getAttribute('href')`);
 const editingId=childPath.match(/courts\/(\d+)/)[1];
 await navigate('/owner/courts/'+editingId+'/edit');
 await evaluate('document.getElementById("price").value="205000"');
 await click('form[action="/owner/courts/save"] button[type=submit]');
 await command('Network.clearBrowserCookies');await login('guest@demo.vn');
 const date=await evaluate(`(()=>{const d=new Date();d.setDate(d.getDate()+1);return [d.getFullYear(),String(d.getMonth()+1).padStart(2,'0'),String(d.getDate()).padStart(2,'0')].join('-')})()`);
 await navigate(childPath+'?date='+date);
 if(!(await evaluate('document.querySelector("[data-default-price]").textContent.includes("205.000")')))throw new Error('Selected child price missing');
 if(!(await evaluate('document.getElementById("court-prices").getBoundingClientRect().top < document.getElementById("subcourts").getBoundingClientRect().top')))throw new Error('Price panel is below selector');
 if((await evaluate('document.querySelectorAll(".child-groups a").length'))!==4)throw new Error('Missing court groups');
 await screenshot('children-desktop',1440,1100);await screenshot('children-mobile',390,844);
 if((await evaluate('document.querySelector(".court-slot-legend").getBoundingClientRect().width'))<200)throw new Error('Legend layout collapsed');
 await evaluate('document.querySelector(".subcourt-list").scrollIntoView({block:"start"})');
 await screenshot('schedule-desktop',1440,1100);await screenshot('schedule-mobile',390,844);
 await evaluate('document.querySelector("input[form=multi-hours]").checked=true;window.__smokePending=true;document.getElementById("date").stepUp();document.getElementById("date").dispatchEvent(new Event("change"))');
 await waitNavigation('date change');
 if((await evaluate('document.querySelectorAll("input[form=multi-hours]:checked").length'))!==0)throw new Error('Date change retained hours');
 await click('.child-card:not(.selected)');
 if(!(await evaluate('document.querySelector("[data-default-price]").textContent.includes("101.000")')))throw new Error('Child switch did not change price');
 const bookedCourtId=await evaluate('location.pathname.split("/")[2]');
 if((await evaluate('document.querySelectorAll("input[form=multi-hours]:checked").length'))!==0)throw new Error('Child change retained hours');
 await evaluate(`(()=>{const c=[...document.querySelectorAll('input[form="multi-hours"][name=hours]')];if(c.length<2)throw Error('Not enough slots');for(const e of c.slice(0,2)){e.checked=true;e.dispatchEvent(new Event('change'));}})()`);
 await click('#multi-submit');
 if((await evaluate('location.pathname'))!=='/bookings/confirm')throw new Error('Confirm navigation failed');
 await screenshot('confirm-mobile',390,844);
 await evaluate('document.getElementById("confirm-agreement").checked=true');await click('form[action="/bookings"] button[type=submit]');
 if(!/^\/bookings\/\d+$/.test(await evaluate('location.pathname')))throw new Error('Group booking failed');
 const epoch=await evaluate('document.querySelector("[data-hold-until]").dataset.holdUntil');
 if((await evaluate('document.querySelectorAll(".group-lines tbody tr").length'))!==2)throw new Error('Not a two-hour booking');
 await command('Page.reload');await pause(850);
 if((await evaluate('document.querySelector("[data-hold-until]").dataset.holdUntil'))!==epoch)throw new Error('Reload extended hold');
 await screenshot('group-mobile',390,844);await screenshot('group-desktop',1440,1100);
 const bookingId=await evaluate('location.pathname.split("/").pop()');
 await command('Network.clearBrowserCookies');await login('owner@demo.vn');
 await navigate('/owner/bookings/'+bookingId);
 if(await evaluate('document.querySelector("form[action*=temp-password]")!==null'))throw new Error('Temporary password UI remains');
 const revoked=await evaluate(`fetch('/owner/bookings/${bookingId}/temp-password',{method:'POST',headers:{'X-CSRF-TOKEN':document.querySelector('meta[name=_csrf]').content}}).then(r=>r.status)`);
 if(revoked!==403)throw new Error('Owner temporary password endpoint still available');
 await navigate('/owner');
 await click(`form[action="/owner/courts/${bookedCourtId}/delete"] button`);
 if(!(await evaluate('document.querySelector(".alert-danger")!==null')))throw new Error('Active booking deletion was not explained');
 if((await evaluate(`fetch('/courts/${bookedCourtId}').then(r=>r.status)`))!==200)throw new Error('Active court was deleted');
 await screenshot('delete-blocked-desktop',1440,1100);await screenshot('delete-blocked-mobile',390,844);
 if(errors.length)throw new Error(errors.join(', '));
 console.log('BROWSER_PASS: price panel above selectors on desktop/mobile; selected child prices change; named delete confirmation; empty child deleted; active booking deletion blocked; revoked OWNER password endpoint returns 403; no horizontal overflow or JavaScript exception.');
}catch(error){
 if(ws?.readyState===WebSocket.OPEN){try{console.log('SMOKE_DIAGNOSTIC '+JSON.stringify(await evaluate('({path:location.pathname,title:document.title,hours:document.querySelectorAll("input[form=multi-hours]").length,forms:[...document.querySelectorAll("#owner-courts form")].map(f=>f.getAttribute("action"))})')));await screenshot('failure',390,844);}catch{}}
 throw error;
}finally{if(ws?.readyState===WebSocket.OPEN){try{await command('Browser.close');}catch{}ws.close();}chrome.kill();}
