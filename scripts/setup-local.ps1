param([string[]]$Update=@(),[switch]$NonInteractive)
$ErrorActionPreference='Stop'
. (Join-Path $PSScriptRoot 'local-settings.ps1')
$config=Read-LocalConfig
$defaults=@{DB_USERNAME='court_app';DB_NAME='sports_court_booking';SPRING_MAIL_HOST='smtp.gmail.com';SPRING_MAIL_PORT='587';SPRING_MAIL_USERNAME='nhut0868103349@gmail.com';SPRING_MAIL_PROPERTIES_MAIL_SMTP_AUTH='true';SPRING_MAIL_PROPERTIES_MAIL_SMTP_STARTTLS_ENABLE='true'}
$names=@('DB_USERNAME','DB_NAME','DB_PASSWORD','GOOGLE_CLIENT_ID','GOOGLE_CLIENT_SECRET','SPRING_MAIL_HOST','SPRING_MAIL_PORT','SPRING_MAIL_USERNAME','SPRING_MAIL_PASSWORD','SPRING_MAIL_PROPERTIES_MAIL_SMTP_AUTH','SPRING_MAIL_PROPERTIES_MAIL_SMTP_STARTTLS_ENABLE','GEMINI_API_KEY','GEMINI_MODEL')
$secrets=@('DB_PASSWORD','GOOGLE_CLIENT_SECRET','SPRING_MAIL_PASSWORD','GEMINI_API_KEY')
foreach($name in $Update){if($name -notin $names){throw 'Unknown configuration field.'}}
if(@($Update|Where-Object {$_ -in @('GOOGLE_CLIENT_ID','GOOGLE_CLIENT_SECRET')}).Count){$Update+=@('GOOGLE_CLIENT_ID','GOOGLE_CLIENT_SECRET')}
try {
 foreach($name in $names){
  if($name -notin $Update -and -not [string]::IsNullOrWhiteSpace($config[$name])){continue}
  $value=[Environment]::GetEnvironmentVariable($name,'Process')
  if(-not $value){$value=[Environment]::GetEnvironmentVariable($name,'User')}
  if($name -in $Update){$value=$null}
  if(-not $value -and $defaults.ContainsKey($name) -and $name -notin $Update){$value=$defaults[$name]}
  if([string]::IsNullOrWhiteSpace($value)){
   if($NonInteractive){throw ('Missing '+$name+'. Run setup-local.ps1 interactively; never send secrets in chat.')}
   if($name -in $secrets){$secure=Read-Host ($name+' (hidden)') -AsSecureString;try{$value=[Net.NetworkCredential]::new('',$secure).Password}finally{$secure.Dispose()}}
   else {$value=Read-Host $name}
  }
  if([string]::IsNullOrWhiteSpace($value)){throw ('Required field missing: '+$name)}
  $config[$name]=$value;$value=$null
 }
 if($config.DB_NAME -notmatch '^[a-zA-Z][a-zA-Z0-9_]{0,63}$' -or $config.DB_USERNAME -notmatch '^[A-Za-z0-9_]+$'){throw 'Invalid local database identifier.'}
 if($config.GEMINI_MODEL -cnotmatch '^gemini-[A-Za-z0-9.-]{1,70}$'){throw 'Invalid GEMINI_MODEL; use a bare gemini-... ID.'}
 if($config.SPRING_MAIL_HOST -ne 'smtp.gmail.com' -or $config.SPRING_MAIL_PORT -ne '587' -or $config.SPRING_MAIL_USERNAME -ne 'nhut0868103349@gmail.com' -or $config.SPRING_MAIL_PROPERTIES_MAIL_SMTP_AUTH -ne 'true' -or $config.SPRING_MAIL_PROPERTIES_MAIL_SMTP_STARTTLS_ENABLE -ne 'true'){throw 'Gmail requires the system mailbox, port 587, AUTH and STARTTLS.'}
 Save-LocalConfig $config
 Write-Host 'Saved with Windows DPAPI CurrentUser. No credential values printed.'
} finally {$config.Clear();$value=$null}
