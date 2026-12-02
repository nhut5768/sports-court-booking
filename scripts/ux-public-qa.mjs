// Test passwords remain in memory and reach browser QA through stdin only.
import {spawn,spawnSync} from 'node:child_process';
import {randomBytes} from 'node:crypto';
import {readFileSync,writeFileSync,renameSync,createWriteStream,existsSync} from 'node:fs';
import {resolve} from 'node:path';
const session=resolve('.local/vps-session'),password=randomBytes(27).toString('base64url'),prefix='ux-test-'+randomBytes(6).toString('hex');
const hashed=spawnSync('py',['-3','-c',`import sys;sys.path.insert(0,r'${resolve('.local/vps-tools/ssh-libs')}');import bcrypt;print(bcrypt.hashpw(sys.stdin.buffer.read(),bcrypt.gensalt()).decode())`],{input:password,encoding:'utf8',windowsHide:true});
if(hashed.status!==0)throw Error('Test password hashing unavailable');const hash=hashed.stdout.trim();
const pause=ms=>new Promise(r=>setTimeout(r,ms));
async function job(name,command){
 const path=resolve(session,'jobs',name+'.json'),result=resolve(session,'results',name+'.json');if(existsSync(path)||existsSync(result))throw Error('Job identity already used');
 writeFileSync(path+'.tmp',JSON.stringify({action:'exec',command,timeout:120}));renameSync(path+'.tmp',path);
 for(let i=0;i<300;i++){await pause(500);if(!existsSync(result))continue;const r=JSON.parse(readFileSync(result,'utf8'));if(r.status==='running')continue;if(r.status!=='complete'||r.exit_code!==0)throw Error('Remote test operation failed: '+name);return r.stdout;}
 throw Error('SSH operation timed out');
}
const common=`import subprocess,json,re
def sql(query):
 r=subprocess.run(['bash','deploy/compose.sh','exec','-T','mysql','sh','-c','MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -u root -N -B --default-character-set=utf8mb4 sports_court_booking'],input=query,text=True,capture_output=True)
 if r.returncode: raise RuntimeError('Synthetic fixture query failed')
 return r.stdout.strip()
def q(v): return 'CONVERT(0x'+str(v).encode().hex()+' USING utf8mb4) COLLATE utf8mb4_unicode_ci'
def insert(t,v): return int(sql('INSERT INTO '+t+'('+','.join(v)+') VALUES('+','.join(v.values())+');SELECT LAST_INSERT_ID();'))
`;
const setup=common+`
prefix=${JSON.stringify(prefix)};hashed=${JSON.stringify(hash)}
f={'prefix':prefix}
for name,role in [('owner','OWNER'),('guest','CUSTOMER'),('admin','ADMIN'),('pending','OWNER'),('disposable','CUSTOMER')]:
 email=prefix+'-'+name+'@example.invalid'
 values=dict(name=q('Kiểm thử UX '+name+' '+prefix[-6:]),email=q(email),password=q(hashed),phone='NULL',role=q(role),created_at='NOW()',must_change_password='0',locked='0',security_version='0',email_verified='1',email_verification_required='0',owner_approval_required='1' if name=='pending' else '0',owner_approval_status=q('PENDING' if name=='pending' else 'APPROVED'),opening_fee_status=q('NOT_REQUIRED'),owner_terms_version=q('2026-11-14.1'),owner_terms_accepted_at='NOW()')
 aid=insert('accounts',values);phone='09'+str(70000000+aid).zfill(8)
 assert not sql('SELECT id FROM accounts WHERE phone='+q(phone))
 sql('UPDATE accounts SET phone='+q(phone)+' WHERE id='+str(aid))
 f[name]={'id':aid,'email':email}
owner=f['owner']['id']
v=insert('venues',dict(owner_id=str(owner),name=q('Địa điểm kiểm thử UX '+prefix[-6:]),address=q('Dữ liệu test riêng · không phải địa điểm kinh doanh'),area=q('Thủ Đức')))
c=insert('courts',dict(owner_id=str(owner),venue_id=str(v),name=q('Sân kiểm thử UX '+prefix[-6:]),sport=q('Cầu lông'),area=q('Thủ Đức'),address=q('Dữ liệu test riêng · không phải địa điểm kinh doanh'),price='100000',min_price='100000',open_hour='6',close_hour='23',active='1',created_at='NOW()'))
f['courtId']=c;f['venueId']=v;f['pendingId']=f['pending']['id'];f['disposableId']=f['disposable']['id']
print(json.dumps(f))
`;
let fixture;
try{
 const response=await job('080-'+prefix+'-fixture',"cd /opt/sannha && python3 - <<'PY'\n"+setup+"\nPY");fixture=JSON.parse(response.trim());
 const credentials={...fixture};for(const role of ['owner','guest','admin'])credentials[role]={...credentials[role],password};
 const child=spawn(process.execPath,['scripts/ux-browser.mjs'],{env:{...process.env,UX_BASE:'https://sannha.site',UX_PHASE:'public-after',UX_INTERACTIONS:'1',UX_CREDENTIALS_STDIN:'1'},stdio:['pipe','pipe','pipe'],windowsHide:true});
 const log=createWriteStream('ux-public-browser.log');child.stdout.pipe(log);child.stderr.pipe(log);child.stdin.end(JSON.stringify(credentials));
 const code=await new Promise((r,j)=>{child.on('error',j);child.on('close',r);});log.end();if(code!==0)throw Error('Public browser QA failed; inspect ux-public-browser.log');console.log('PUBLIC_UX_BROWSER_PASS: test-only accounts and court');
}finally{
 if(fixture){
  const ids=['owner','guest','admin','pending','disposable'].map(k=>fixture[k].id);if(!ids.every(Number.isInteger))throw Error('Invalid fixture IDs');
  const cleanup=common+`
f=${JSON.stringify(fixture)}
ids=${JSON.stringify(ids)}
assert sql('SELECT COUNT(*) FROM accounts WHERE id IN ('+','.join(map(str,ids))+') AND email LIKE '+q(f['prefix']+'-%@example.invalid'))=='5'
assert sql('SELECT owner_id FROM courts WHERE id='+str(f['courtId']))==str(f['owner']['id'])
sql("UPDATE bookings SET status='CANCELLED',active_slot_key=NULL WHERE court_id="+str(f['courtId'])+" AND customer_id="+str(f['guest']['id'])+" AND status IN ('PENDING_DEPOSIT','DEPOSIT_SENT','CONFIRMED');")
sql('UPDATE courts SET active=0 WHERE id='+str(f['courtId'])+';UPDATE accounts SET locked=1,security_version=security_version+1 WHERE id IN ('+','.join(map(str,ids))+');')
print('Synthetic test accounts locked; test court hidden; only synthetic holds released. No real account, booking or payment changed.')
`;
  console.log((await job('081-'+prefix+'-disable',"cd /opt/sannha && python3 - <<'PY'\n"+cleanup+"\nPY")).trim());
 }else{
  const cleanup=common+`\nprefix=${JSON.stringify(prefix)}\nassert re.fullmatch(r'ux-test-[0-9a-f]{12}',prefix)\npattern=q(prefix+'-%@example.invalid')\nsql('UPDATE courts c JOIN accounts a ON a.id=c.owner_id SET c.active=0 WHERE a.email LIKE '+pattern+';UPDATE accounts SET locked=1,security_version=security_version+1 WHERE email LIKE '+pattern+';')\nprint('Partial synthetic fixture disabled by its unique test prefix.')\n`;
  console.log((await job('081-'+prefix+'-partial-disable',"cd /opt/sannha && python3 - <<'PY'\n"+cleanup+"\nPY")).trim());
 }
}
