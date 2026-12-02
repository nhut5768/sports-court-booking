# Temporary transfer file and DPAPI recovery copy; neither is printed or committed.
$ErrorActionPreference='Stop'
$repo=Split-Path -Parent $PSScriptRoot
. (Join-Path $PSScriptRoot 'local-settings.ps1')
$dir=Join-Path $repo '.local/vps-session'
$recovery=Join-Path $dir 'production-env.dpapi'
$transfer=Join-Path $dir 'production-env.transfer'
if(Test-Path -LiteralPath $recovery){throw 'Production credentials already prepared; preserve recovery copy.'}
$config=Read-LocalConfig
try {
 $required=@('GOOGLE_CLIENT_ID','GOOGLE_CLIENT_SECRET','SPRING_MAIL_PASSWORD','GEMINI_API_KEY','GEMINI_MODEL')
 foreach($name in $required){if(-not $config[$name]){throw ('Missing saved setting: '+$name)}}
 function New-PrivatePassword {
  $bytes=New-Object byte[] 32
  $rng=[Security.Cryptography.RandomNumberGenerator]::Create()
  try{$rng.GetBytes($bytes);return ([BitConverter]::ToString($bytes)).Replace('-','').ToLowerInvariant()}finally{$rng.Dispose()}
 }
 $values=[ordered]@{
  APP_IMAGE='sannha:20261114-first'
  DATA_SET='local20261114a'
  SITE_HOST='sannha.site'
  WWW_HOST='www.sannha.site'
  ACME_EMAIL='nhut0868103349@gmail.com'
  DB_PASSWORD=(New-PrivatePassword)
  MYSQL_ROOT_PASSWORD=(New-PrivatePassword)
  SPRING_MAIL_HOST='smtp.gmail.com'
  SPRING_MAIL_PORT='587'
  SPRING_MAIL_USERNAME='nhut0868103349@gmail.com'
  SPRING_MAIL_PROPERTIES_MAIL_SMTP_AUTH='true'
  SPRING_MAIL_PROPERTIES_MAIL_SMTP_STARTTLS_ENABLE='true'
 }
 foreach($name in $required){$values[$name]=$config[$name]}
 $lines=foreach($entry in $values.GetEnumerator()){
  $value=[string]$entry.Value
  if($value.IndexOfAny([char[]]"`r`n'\") -ge 0){throw ('Setting requires manual dotenv quoting: '+$entry.Key)}
  $entry.Key+"='"+$value+"'"
 }
 $content=($lines -join "`n")+"`n"
 $secure=ConvertTo-SecureString $content -AsPlainText -Force
 try{[IO.File]::WriteAllText($recovery,(ConvertFrom-SecureString $secure),[Text.Encoding]::ASCII)}finally{$secure.Dispose()}
 [IO.File]::WriteAllText($transfer,$content,[Text.UTF8Encoding]::new($false))
 Write-Output 'Private environment prepared for encrypted SFTP transfer; DPAPI recovery copy saved. Values hidden.'
}finally{$config.Clear();if($values){$values.Clear()};$content=$null;$lines=$null}
