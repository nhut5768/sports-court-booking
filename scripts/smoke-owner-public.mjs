// Read-only public browser checks; never signs in or changes production data.
import {spawn} from 'node:child_process';
import {mkdirSync,writeFileSync} from 'node:fs';
import {resolve} from 'node:path';
const out=resolve('.local/owner-update-public');mkdirSync(out,{recursive:true});
const pause=ms=>new Promise(r=>setTimeout(r,ms));
const chrome=spawn('C:/Program Files/Google/Chrome/Application/chrome.exe',[
 '--headless=new','--disable-gpu','--no-first-run','--no-default-browser-check',
 '--remote-debugging-address=127.0.0.1','--remote-debugging-port=9225',`--user-data-dir=${out}/profile`,'about:blank'
],{windowsHide:true,stdio:'ignore'});
let ws,seq=0;const pending=new Map(),errors=[];
function command(method,params={}){return new Promise((resolve,reject)=>{const id=++seq;pending.set(id,{resolve,reject});ws.send(JSON.stringify({id,method,params}));setTimeout(()=>{if(pending.delete(id))reject(Error('CDP timeout'));},15000).unref();});}
async function evaluate(expression){const r=await command('Runtime.evaluate',{expression,returnByValue:true,awaitPromise:true});if(r.exceptionDetails)throw Error('Browser evaluation failed');return r.result.value;}
async function navigate(path){await evaluate('window.__smokePending=true');await command('Page.navigate',{url:'https://sannha.site'+path});for(let i=0;i<80;i++){await pause(200);try{if(await evaluate('!window.__smokePending && document.readyState==="complete" && location.hostname==="sannha.site"'))return;}catch{}}throw Error('Navigation timeout');}
async function screenshot(name,width,height){await command('Emulation.setDeviceMetricsOverride',{width,height,deviceScaleFactor:1,mobile:width<600});await pause(300);const layout=await evaluate('({width:innerWidth,content:document.documentElement.scrollWidth})');if(layout.content>layout.width+2)throw Error('Horizontal overflow: '+name);const r=await command('Page.captureScreenshot',{format:'png'});writeFileSync(`${out}/${name}.png`,Buffer.from(r.data,'base64'));}
try{
 let target;for(let i=0;i<40;i++){try{target=await(await fetch('http://127.0.0.1:9225/json/new?about:blank',{method:'PUT'})).json();break;}catch{await pause(250);}}
 if(!target)throw Error('Chrome did not start');
 ws=new WebSocket(target.webSocketDebuggerUrl);await new Promise((r,j)=>{ws.onopen=r;ws.onerror=j;});
 ws.onmessage=e=>{const m=JSON.parse(e.data);if(m.id){const p=pending.get(m.id);pending.delete(m.id);if(p)m.error?p.reject(Error(m.error.message)):p.resolve(m.result);}else if(m.method==='Runtime.exceptionThrown')errors.push('JavaScript exception');};
 await command('Page.enable');await command('Runtime.enable');
 await navigate('/');
 const paths=await evaluate('[...new Set([...document.querySelectorAll("a")].filter(a=>a.pathname.startsWith("/courts/")).map(a=>a.getAttribute("href")))]');
 if(!paths.length)throw Error('No public courts');
 let switches=0;
 for(const path of paths){
  await navigate(path);
  if(!(await evaluate('!!document.getElementById("court-prices") && document.getElementById("court-prices").getBoundingClientRect().top<document.getElementById("subcourts").getBoundingClientRect().top')))throw Error('Public price panel misplaced');
  const child=await evaluate('document.querySelector(".child-card:not(.selected)")?.getAttribute("href")');
  if(child){await navigate(child);if(!(await evaluate('document.querySelector("#court-prices .court-price-heading").textContent.includes(document.querySelector(".child-card.selected strong").textContent.trim())')))throw Error('Selected price name mismatch');switches++;}
  if(switches)break;
 }
 await command('Runtime.evaluate',{expression:'scrollTo(0,0)'});
 await screenshot('detail-desktop',1440,1100);await screenshot('detail-mobile',390,844);
 if(errors.length)throw Error(errors.join(', '));
 console.log('PUBLIC_BROWSER_PASS: HTTPS detail, price above child selection, selected child name, desktop/mobile without overflow. Child switches='+switches);
}finally{if(ws?.readyState===WebSocket.OPEN){try{await command('Browser.close');}catch{}ws.close();}chrome.kill();}
