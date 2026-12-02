param([string]$OutputDirectory='')
$ErrorActionPreference='Stop'
$repo=[IO.Path]::GetFullPath((Split-Path -Parent $PSScriptRoot))
if(-not $OutputDirectory){$OutputDirectory=Join-Path $repo '.local/packages'}
[void][IO.Directory]::CreateDirectory($OutputDirectory)
$file=Join-Path $OutputDirectory ('sannha-source-'+(Get-Date -Format 'yyyyMMdd-HHmmss')+'.zip')
Add-Type -AssemblyName System.IO.Compression
$files=@('pom.xml','Dockerfile','.dockerignore','.gitattributes','scripts/start-container.sh','docs/DEPLOY.md')
$files+=Get-ChildItem -LiteralPath (Join-Path $repo 'src/main') -Recurse -File | ForEach-Object {$_.FullName.Substring($repo.Length+1).Replace('\','/')}
$files+=Get-ChildItem -LiteralPath (Join-Path $repo 'deploy') -File -Force | Where-Object {
 $_.Name -in @('Caddyfile','.env.example') -or $_.Extension -in @('.sh','.py','.yaml','.service','.timer')
} | ForEach-Object {'deploy/'+$_.Name}
$partial=$file+'.partial'
$stream=[IO.File]::Open($partial,[IO.FileMode]::CreateNew)
$zip=[IO.Compression.ZipArchive]::new($stream,[IO.Compression.ZipArchiveMode]::Create,$false)
try {
 foreach($relative in $files){
  if($relative -match '(^|/)(\.env|\.local|backups|incoming|uploads|target)(/|$)' -or $relative.EndsWith('.dpapi')){throw 'Private data cannot be included in source package.'}
  $path=Join-Path $repo $relative
  $entry=$zip.CreateEntry($relative,[IO.Compression.CompressionLevel]::Optimal)
  $output=$entry.Open()
  try {$inputFile=[IO.File]::OpenRead($path);try{$inputFile.CopyTo($output)}finally{$inputFile.Dispose()}}finally{$output.Dispose()}
 }
}finally{$zip.Dispose();$stream.Dispose()}
[IO.File]::Move($partial,$file)
Write-Output ('Source package (includes current uncommitted source): '+$file)
Write-Output ('SHA256: '+(Get-FileHash -LiteralPath $file -Algorithm SHA256).Hash)
Write-Output 'No database, uploads, DPAPI, real .env, Git metadata or credentials were selected.'
