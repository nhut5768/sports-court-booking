# Reuse the existing Windows vault during migration; never delete its entries.
. (Join-Path $PSScriptRoot 'local-credentials.ps1')
function Get-LocalConfigPath { return Join-Path (Split-Path -Parent $PSScriptRoot) '.local/credentials.dpapi' }
function Read-LocalConfig {
 $path=Get-LocalConfigPath
 $config=@{}
 if(Test-Path -LiteralPath $path){
  try {
   $secure=Get-Content -LiteralPath $path -Raw | ConvertTo-SecureString -ErrorAction Stop
   try {$text=[Net.NetworkCredential]::new('',$secure).Password;$decoded=$text|ConvertFrom-Json}
   finally {$secure.Dispose();$text=$null}
  } catch {throw 'Cannot decrypt DPAPI settings. Use the Windows account that saved them. No settings overwritten.'}
 } else {
  $text=[SanNhaLocalVault]::Read('SanNha/localhost8082')
  if($text){$decoded=$text|ConvertFrom-Json};$text=$null
 }
 if($decoded){foreach($p in $decoded.PSObject.Properties){$config[$p.Name]=[string]$p.Value}}
 $decoded=$null
 return $config
}
function Save-LocalConfig([hashtable]$Config) {
 $path=Get-LocalConfigPath;$folder=Split-Path -Parent $path
 [void][IO.Directory]::CreateDirectory($folder)
 $acl=[Security.AccessControl.DirectorySecurity]::new();$acl.SetAccessRuleProtection($true,$false)
 $sid=[Security.Principal.WindowsIdentity]::GetCurrent().User
 $acl.SetAccessRule([Security.AccessControl.FileSystemAccessRule]::new($sid,'FullControl','ContainerInherit,ObjectInherit','None','Allow'))
 [IO.DirectoryInfo]::new($folder).SetAccessControl($acl)
 $secure=ConvertTo-SecureString ($Config|ConvertTo-Json -Compress) -AsPlainText -Force
 try {
  # Omitting -Key invokes Windows DPAPI CurrentUser.
  $encrypted=ConvertFrom-SecureString $secure
  [IO.File]::WriteAllText($path+'.tmp',$encrypted,[Text.Encoding]::ASCII)
  if(Test-Path -LiteralPath $path){[IO.File]::Replace($path+'.tmp',$path,$path+'.previous')}else{[IO.File]::Move($path+'.tmp',$path)}
 } finally {$secure.Dispose();$encrypted=$null}
}
