param([ValidateSet('Before','After')][string]$Phase='After')
$ErrorActionPreference='Stop'
. (Join-Path $PSScriptRoot 'local-settings.ps1')
. (Join-Path $PSScriptRoot 'local-mysql.ps1')
$config=Read-LocalConfig
$database=$config.DB_NAME
if($database -notmatch '^[A-Za-z][A-Za-z0-9_]{0,63}$'){throw 'Invalid saved local database name.'}
$snapshot=Join-Path (Split-Path -Parent $PSScriptRoot) '.local/multicourt-before.json'
try {
 $prefix='USE '+$database+'; '
 $result=@{}
 foreach($table in @('accounts','courts','bookings','blocked_slots','reviews','court_images')){
  $result[$table]=Invoke-LocalMysql ($prefix+'SELECT COUNT(*) FROM '+$table+';') $config.DB_USERNAME $config.DB_PASSWORD
 }
 $result.bookingIds=Invoke-LocalMysql ($prefix+'SELECT COALESCE(SUM(id),0) FROM bookings;') $config.DB_USERNAME $config.DB_PASSWORD
 $result.bookingAmounts=Invoke-LocalMysql ($prefix+'SELECT COALESCE(SUM(amount),0) FROM bookings;') $config.DB_USERNAME $config.DB_PASSWORD
 $version=Invoke-LocalMysql ($prefix+'SELECT MAX(CAST(version AS UNSIGNED)) FROM flyway_schema_history WHERE success=1;') $config.DB_USERNAME $config.DB_PASSWORD
 if($Phase -eq 'Before'){
  $result|ConvertTo-Json|Set-Content -LiteralPath $snapshot -Encoding UTF8
  Write-Output ('Pre-migration snapshot saved. Flyway='+$version+'; courts='+$result.courts+'; bookings='+$result.bookings)
 }else{
  if(Test-Path -LiteralPath $snapshot){
   $before=Get-Content -LiteralPath $snapshot -Raw|ConvertFrom-Json
   foreach($entry in $result.GetEnumerator()){if([string]$before.($entry.Key) -ne [string]$entry.Value){throw ('Data verification mismatch: '+$entry.Key)}}
  }
  $unmapped=Invoke-LocalMysql ($prefix+'SELECT COUNT(*) FROM courts c LEFT JOIN venues v ON v.id=c.venue_id WHERE v.id IS NULL OR v.owner_id<>c.owner_id;') $config.DB_USERNAME $config.DB_PASSWORD
  if($version -ne '21' -or $unmapped -ne '0'){throw 'Migration version or venue ownership check failed.'}
  Write-Output ('Local MySQL V21 verified. Historical counts, booking IDs and amounts unchanged; all courts mapped. courts='+$result.courts+'; bookings='+$result.bookings)
 }
}finally{$config.Clear()}
