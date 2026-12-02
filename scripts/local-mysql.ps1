# Shared local MySQL client helper. Passwords stay out of argv and files.
function Backup-LocalBeforeMigration([string]$Database,[string]$Username,[string]$Password) {
 if($Database -notmatch '^[A-Za-z][A-Za-z0-9_]{0,63}$' -or $Username -notmatch '^[A-Za-z0-9_]+$'){throw 'Invalid local database identifier.'}
 $command=Get-Command mysqldump.exe -ErrorAction SilentlyContinue
 $bin=if($command){$command.Source}else{Get-ChildItem 'C:\Program Files\MySQL' -Directory -ErrorAction SilentlyContinue|ForEach-Object {Join-Path $_.FullName 'bin/mysqldump.exe'}|Where-Object {Test-Path -LiteralPath $_}|Select-Object -First 1}
 if(-not $bin){throw 'mysqldump missing; migration was not started.'}
 $extras=Invoke-LocalMysql ("SELECT (SELECT COUNT(*) FROM information_schema.routines WHERE routine_schema='"+$Database+"')+(SELECT COUNT(*) FROM information_schema.events WHERE event_schema='"+$Database+"');") $Username $Password
 if($extras -ne '0'){throw 'Database contains routines/events; obtain a full DBA backup before migration. Nothing changed.'}
 $folder=Join-Path (Split-Path -Parent $PSScriptRoot) '.local/backups'
 [void][IO.Directory]::CreateDirectory($folder)
 $file=Join-Path $folder ($Database+'-'+[DateTime]::UtcNow.ToString('yyyyMMdd-HHmmssfff')+'.sql')
 $info=[Diagnostics.ProcessStartInfo]::new();$info.FileName=$bin
 $info.Arguments='--host=127.0.0.1 --port=3306 --user='+$Username+' --single-transaction --no-tablespaces --set-gtid-purged=OFF --triggers --result-file="'+$file+'" '+$Database
 $info.UseShellExecute=$false;$info.CreateNoWindow=$true;$info.RedirectStandardError=$true;$info.RedirectStandardOutput=$true
 $info.EnvironmentVariables['MYSQL_PWD']=$Password
 $child=[Diagnostics.Process]::new();$child.StartInfo=$info
 try {
  [void]$child.Start();$err=$child.StandardError.ReadToEndAsync();$output=$child.StandardOutput.ReadToEndAsync()
  if(-not $child.WaitForExit(60000)){$child.Kill();throw 'Backup timed out; no migration started.'}
  if($child.ExitCode -ne 0 -or (Get-Item -LiteralPath $file).Length -eq 0){
   $detail=$err.GetAwaiter().GetResult()
   $category='unknown'
   foreach($term in @('PROCESS','SHOW VIEW','EVENT','routines','COLUMN_STATISTICS','GTID','Access denied','unknown option','unknown variable')){if($detail -match [regex]::Escape($term)){$category=$term}}
   $detail=$null
   throw ('Backup failed; no migration started. Safe category: '+$category)
  }
  Write-Host 'Pre-migration MySQL backup saved inside the private, Git-ignored .local/backups directory.'
 } finally {$child.Dispose();$info.EnvironmentVariables.Clear();$Password=$null}
}
function Invoke-LocalMysql([string]$Sql,[string]$Username,[string]$Password) {
 if($Username -notmatch '^[A-Za-z0-9_]+$'){throw 'Invalid local database username.'}
 $command=Get-Command mysql.exe -ErrorAction SilentlyContinue
 if($command){$executable=$command.Source}else{
  $candidate=Get-ChildItem 'C:\Program Files\MySQL' -Directory -ErrorAction SilentlyContinue | ForEach-Object {Join-Path $_.FullName 'bin/mysql.exe'} | Where-Object {Test-Path -LiteralPath $_} | Select-Object -First 1
  if(-not $candidate){throw 'MySQL client not found.'};$executable=$candidate
 }
 $info=[Diagnostics.ProcessStartInfo]::new();$info.FileName=$executable
 $info.Arguments='--host=127.0.0.1 --port=3306 --user='+$Username+' --default-character-set=utf8mb4 --batch --skip-column-names'
 $info.UseShellExecute=$false;$info.CreateNoWindow=$true
 $info.RedirectStandardInput=$true;$info.RedirectStandardOutput=$true;$info.RedirectStandardError=$true
 $info.StandardOutputEncoding=[Text.UTF8Encoding]::new($false)
 $info.EnvironmentVariables['MYSQL_PWD']=$Password
 $child=[Diagnostics.Process]::new();$child.StartInfo=$info
 try {
  [void]$child.Start();$output=$child.StandardOutput.ReadToEndAsync();$errors=$child.StandardError.ReadToEndAsync()
  $bytes=[Text.Encoding]::UTF8.GetBytes($Sql)
  $child.StandardInput.BaseStream.Write($bytes,0,$bytes.Length);$child.StandardInput.BaseStream.Flush();$child.StandardInput.Close()
  if(-not $child.WaitForExit(60000)){$child.Kill();throw 'Local MySQL operation timed out.'}
  if($child.ExitCode -ne 0){throw 'MySQL operation failed. Check database permissions and connection; no credentials were printed.'}
  return $output.GetAwaiter().GetResult().Trim()
 } finally {$child.Dispose();$info.EnvironmentVariables.Clear();$Password=$null}
}
