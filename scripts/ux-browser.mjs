// Browser QA against an isolated demo or the explicitly supplied test account set.
import {spawn} from 'node:child_process';
import {mkdirSync,writeFileSync,readFileSync} from 'node:fs';
import {resolve} from 'node:path';
const base=process.env.UX_BASE||'http://127.0.0.1:8094',phase=process.env.UX_PHASE||'before';
const out=resolve('target/ux-'+phase);mkdirSync(out,{recursive:true});
const credentials=process.env.UX_CREDENTIALS_STDIN?JSON.parse(readFileSync(0,'utf8')):Object.fromEntries(['owner','guest','admin'].map(r=>[r,{email:r+'@demo.vn',password:'Demo@12345'}]));
const chrome=spawn('C:/Program Files/Google/Chrome/Application/chrome.exe',['--headless=new','--disable-gpu','--no-first-run','--no-default-browser-check','--remote-debugging-address=127.0.0.1','--remote-debugging-port=9234',`--user-data-dir=${out}/profile`,'about:blank'],{windowsHide:true,stdio:'ignore'});
const pause=ms=>new Promise(r=>setTimeout(r,ms));let ws,seq=0;const pending=new Map(),report=[],errors=[],checks=[],dialogs=[];
function check(value,message){if(!value)throw Error(message);checks.push(message);console.log('PASS: '+message);}
function command(method,params={}){return new Promise((resolve,reject)=>{const id=++seq;pending.set(id,{resolve,reject});ws.send(JSON.stringify({id,method,params}));setTimeout(()=>{if(pending.delete(id))reject(Error('CDP timeout '+method));},20000).unref();});}
async function evaluate(expression){const r=await command('Runtime.evaluate',{expression,returnByValue:true,awaitPromise:true});if(r.exceptionDetails)throw Error('Evaluation failed: '+r.exceptionDetails.text);return r.result.value;}
async function navigate(path){await command('Page.navigate',{url:base+path});await pause(650);for(let i=0;i<40;i++){try{if(await evaluate('document.readyState==="complete"'))return;}catch{}await pause(150);}throw Error('Navigation timeout '+path);}
async function login(role){await command('Network.clearBrowserCookies');await navigate('/login');const c=credentials[role];await evaluate(`document.querySelector('[name=username]').value=${JSON.stringify(c.email)};document.querySelector('[name=password]').value=${JSON.stringify(c.password)};document.querySelector('form[action$="/login"]').requestSubmit()`);await pause(950);const path=await evaluate('location.pathname');if(path==='/login')throw Error('Login failed for '+role);}
async function capture(name,path){for(const [mode,width,height] of [['desktop',1440,1000],['mobile',390,844]]){
 await command('Emulation.setDeviceMetricsOverride',{width,height,deviceScaleFactor:1,mobile:width<600});await navigate(path);
 if(phase!=='before'){const height=await evaluate('document.documentElement.scrollHeight');for(let y=0;y<height;y+=700){await evaluate(`scrollTo(0,${y})`);await pause(55);}await evaluate('scrollTo(0,0)');await pause(150);}
 const data=await evaluate(`({path:location.pathname,title:document.title,h1:document.querySelector('h1')?.textContent.trim(),errorPage:document.body.classList.contains('sn-error'),width:innerWidth,scroll:document.documentElement.scrollWidth,broken:[...document.images].filter(i=>i.getAttribute('src')&&i.complete&&!i.naturalWidth).map(i=>i.getAttribute('src')),navigation:[...document.querySelectorAll('nav a')].map(a=>({label:a.textContent.trim(),href:a.getAttribute('href')}))})`);
 const shot=await command('Page.captureScreenshot',{format:'png',captureBeyondViewport:true});writeFileSync(`${out}/${name}-${mode}.png`,Buffer.from(shot.data,'base64'));report.push({name,mode,...data});
 if(phase!=='before'&&(data.path!==new URL(base+path).pathname||!data.h1||data.errorPage||data.h1.includes('Chưa thể thực hiện')))throw Error('Requested page not reached: '+name+' '+data.path);
 if(phase!=='before'&&(data.scroll>width+2||data.broken.length))throw Error('Layout/image failure: '+name+' '+mode+' '+JSON.stringify(data));
 if(phase!=='before'&&['owner-overview','admin-overview'].includes(name)){
  check(await evaluate('document.querySelectorAll(".workspace-nav [aria-current=page]").length===1'),'one active workspace destination '+name+' '+mode);
  if(mode==='mobile'){
   await evaluate('document.querySelector("[data-workspace-open]").click()');check(await evaluate('document.body.classList.contains("workspace-nav-open")'),'mobile drawer opens '+name);
   const shot=await command('Page.captureScreenshot',{format:'png'});writeFileSync(`${out}/${name}-drawer-mobile.png`,Buffer.from(shot.data,'base64'));
   await command('Input.dispatchKeyEvent',{type:'keyDown',key:'Escape',code:'Escape',windowsVirtualKeyCode:27});await command('Input.dispatchKeyEvent',{type:'keyUp',key:'Escape',code:'Escape',windowsVirtualKeyCode:27});check(await evaluate('!document.body.classList.contains("workspace-nav-open")'),'Escape closes drawer '+name);
  }else{await evaluate('document.querySelector("[data-workspace-collapse]").click()');check(await evaluate('document.querySelector(".workspace-nav").getBoundingClientRect().width<100'),'desktop sidebar collapses '+name);await evaluate('document.querySelector("[data-workspace-collapse]").click()');}
 }
}}
try{
 let target;for(let i=0;i<50;i++){try{target=await(await fetch('http://127.0.0.1:9234/json/new?about:blank',{method:'PUT'})).json();break;}catch{await pause(200);}}
 if(!target)throw Error('Chrome unavailable');ws=new WebSocket(target.webSocketDebuggerUrl);await new Promise((r,j)=>{ws.onopen=r;ws.onerror=j;});
 ws.onmessage=e=>{const m=JSON.parse(e.data);if(m.id){const p=pending.get(m.id);pending.delete(m.id);if(p)m.error?p.reject(Error(m.error.message)):p.resolve(m.result);}else if(m.method==='Runtime.exceptionThrown')errors.push(m.params.exceptionDetails.text);else if(m.method==='Page.javascriptDialogOpening'){dialogs.push(m.params.message);command('Page.handleJavaScriptDialog',{accept:true}).catch(()=>{});}};
 await command('Page.enable');await command('Runtime.enable');await command('Network.enable');
 if(process.env.UX_AUTH_ONLY==='1'){
  for(const [name,path] of [['login','/login'],['register-customer','/register'],['register-owner','/register/owner'],['forgot-password','/password/forgot'],['verify-email','/email/verify']])await capture(name,path);
 }else{
 await capture('home','/');await navigate('/');const court=credentials.courtId?'/courts/'+credentials.courtId+'?date='+new Date(Date.now()+86400000).toLocaleDateString('sv-SE',{timeZone:'Asia/Ho_Chi_Minh'}):await evaluate(`document.querySelector('a[href^="/courts/"]')?.getAttribute('href')`);
 if(court)await capture('detail',court);
 await login('guest');await capture('customer-bookings','/bookings');await capture('customer-account','/account');
 if(court)await capture('customer-detail',court);
 await login('owner');await capture('owner-overview','/owner');await capture('owner-fees','/owner/fees');
 if(phase!=='before'){for(const section of ['courts','calendar','bookings','revenue'])await capture('owner-'+section,'/owner?view='+section);}
 await login('admin');await capture('admin-overview','/admin');await capture('admin-accounts','/admin/accounts'+(credentials.prefix?'?q='+credentials.prefix:''));await capture('admin-owners','/admin/owners');await capture('admin-revenue','/admin/revenue');await capture('admin-audit','/admin/audit');
 if(phase!=='before'){
  const pendingId=credentials.pendingId||4,disposableId=credentials.disposableId||5;
  await capture('admin-owner-profile','/admin/owners/'+pendingId);await capture('admin-account-detail','/admin/accounts/'+disposableId);await capture('admin-fee-settings','/admin/revenue/settings');
 }
 if(process.env.UX_INTERACTIONS==='1'){
  await login('guest');await navigate(court);const selected=await evaluate(`(()=>{const choices=[...document.querySelectorAll('input[form="multi-hours"][name=hours]')].slice(0,2);if(choices.length<2)throw Error('Not enough free test slots');for(const e of choices){e.click();}return choices.map(e=>({hour:e.value,price:Number(e.dataset.price)}));})()`);
  check(await evaluate('!document.getElementById("multi-submit").disabled'),'multi-hour selection enables checkout');
  await evaluate('document.getElementById("multi-submit").click()');await pause(750);check((await evaluate('location.pathname'))==='/bookings/confirm','multi-hour confirmation page');
  await capture('customer-confirm',await evaluate('location.pathname+location.search'));
  await evaluate('document.querySelector(".cf-back").click()');await pause(700);check((await evaluate('document.querySelectorAll("input[form=multi-hours]:checked").length'))===2,'back navigation preserves valid selected hours');
  await evaluate('document.getElementById("multi-submit").click()');await pause(650);
  await evaluate(`document.getElementById('confirm-agreement').checked=true;const b=document.querySelector('form[action$="/bookings"] button[type=submit]');b.click();b.click()`);await pause(850);
  const bookingPath=await evaluate('location.pathname');check(/^\/bookings\/\d+$/.test(bookingPath),'double submit creates one booking group');
  check((await evaluate('document.querySelectorAll(".group-lines tbody tr").length'))===2,'booking retains exactly two hourly rows');await capture('customer-order',bookingPath);
  await login('owner');await capture('owner-order',bookingPath.replace('/bookings/','/owner/bookings/'));await capture('owner-settings','/account');await capture('owner-court-form','/owner/courts/new');await capture('owner-messages','/owner/messages');
  await navigate('/owner?view=calendar');check(await evaluate('!!document.querySelector(".owner-calendar")'),'owner calendar shows hourly grid');
  await login('admin');await navigate('/admin/owners/'+(credentials.pendingId||4));
  await evaluate('document.querySelector("[data-reject-owner]").click()');check(dialogs.length===0,'rejection requires reason before confirmation');
  await evaluate('document.querySelector("[name=reason]").value="Kiểm thử giao diện · hồ sơ test riêng";document.querySelector("[data-reject-owner]").click()');await pause(750);check(await evaluate('document.body.textContent.includes("Đã từ chối")'),'reasoned rejection submitted with named action');check(dialogs.some(t=>t.includes('Từ chối hồ sơ')),'owner rejection confirmation names action');
  await navigate('/admin/accounts/'+(credentials.disposableId||5));await evaluate('document.querySelector("[name=reason]").value="Kiểm thử giao diện · tài khoản test riêng";document.querySelector("[data-delete-account]").requestSubmit()');await pause(750);check(await evaluate('document.body.textContent.includes("Tài khoản đã xóa")'),'V23 soft deletion remains usable');check(dialogs.some(t=>t.includes('Xóa tài khoản')),'account deletion confirmation displayed');
 }
 }
 if(errors.length)throw Error('JavaScript errors: '+errors.join(', '));
 console.log('UX_BROWSER_PASS '+phase+'; views='+report.length);
}finally{writeFileSync(`${out}/report.json`,JSON.stringify({base,phase,report,errors,checks},null,2));if(ws?.readyState===WebSocket.OPEN){try{await command('Browser.close');}catch{}ws.close();}chrome.kill();}
