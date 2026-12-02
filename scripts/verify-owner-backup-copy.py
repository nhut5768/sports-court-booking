"""Verify/assemble private backup parts. Reads archives only; never imports or extracts SQL."""
import gzip,hashlib,json,os,tarfile
from pathlib import Path,PurePosixPath
root=Path(__file__).resolve().parent.parent
private=root/'.local/vps-session-owner-followup'
result=json.loads((private/'results/01-backup-parts.json').read_text(encoding='utf-8-sig'))
assert result['exit_code']==0
manifest=json.loads(result['stdout']);parts=private/'downloads/backup-parts'
target=root/'.local/vps-session-owner-venues/downloads/production-pre-owner-venues.tar.gz'
temporary=target.with_suffix('.verified.partial')
def digest(stream):
 h=hashlib.sha256()
 for data in iter(lambda:stream.read(1024*1024),b''):h.update(data)
 return h.hexdigest()
with temporary.open('wb') as output:
 for entry in manifest['parts']:
  assert Path(entry['name']).name==entry['name']
  p=parts/entry['name'];assert p.stat().st_size==entry['bytes']
  with p.open('rb') as source:assert digest(source)==entry['sha256']
  with p.open('rb') as source:
   for data in iter(lambda:source.read(1024*1024),b''):output.write(data)
assert temporary.stat().st_size==manifest['sourceBytes']
with temporary.open('rb') as f:assert digest(f)==manifest['sha256']
with gzip.open(temporary,'rb') as f:
 for data in iter(lambda:f.read(1024*1024),b''):pass
checked=[]
with tarfile.open(temporary,'r:gz') as archive:
 members={m.name.removeprefix('./'):m for m in archive.getmembers() if m.isfile()}
 assert 'COMPLETE.txt' in members
 for name in ('SHA256SUMS','RELEASE_SHA256SUMS','ACCEPTANCE_SHA256SUMS'):
  for line in archive.extractfile(members[name]).read().decode().splitlines():
   expected,filename=line.split(maxsplit=1);filename=filename.lstrip('*')
   path=PurePosixPath(filename);assert not path.is_absolute() and '..' not in path.parts
   assert digest(archive.extractfile(members[filename]))==expected
   checked.append(filename)
os.replace(temporary,target)
report={'status':'PASS','bytes':target.stat().st_size,'sha256':manifest['sha256'],'partsVerified':len(manifest['parts']),'gzipCrcVerified':True,'internalChecksumEntriesVerified':len(checked),'sqlImportedOrExtracted':False,'localBackupPath':str(target)}
(private/'downloads/backup-copy-verification.json').write_text(json.dumps(report,indent=2))
print(json.dumps({k:v for k,v in report.items() if k!='localBackupPath'}))
