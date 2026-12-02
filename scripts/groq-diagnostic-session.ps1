$ErrorActionPreference='Stop'
$repo=Split-Path -Parent $PSScriptRoot
Set-Location $repo
$state=Join-Path $repo 'target/groq-session-state.json'
$resume=Join-Path $repo 'target/groq-resume.request'
if(Test-Path $resume){Remove-Item -LiteralPath $resume}
function State($stage){@{stage=$stage;keySaved=$false;provider='Groq';model='openai/gpt-oss-120b'}|ConvertTo-Json|Set-Content -Encoding UTF8 $state}
State 'WAITING_KEY'
$secret=Read-Host 'Re-enter the NEW Groq key (hidden; never the exposed old key)' -AsSecureString
try{
 $env:CHAT_API_KEY=[Net.NetworkCredential]::new('', $secret).Password;$secret=$null
 if([string]::IsNullOrWhiteSpace($env:CHAT_API_KEY)){throw 'Empty key'}
 $env:CHAT_PROVIDER='openai-compatible';$env:CHAT_BASE_URL='https://api.groq.com/openai/v1';$env:CHAT_MODEL='openai/gpt-oss-120b';$env:CHAT_RESPONSE_FORMAT='json_object';$env:CHAT_TOKEN_PARAMETER='max_completion_tokens'
 State 'KEY_READY'
 Write-Host 'Key is in this process environment only. Waiting for diagnostic build; keep window open.'
 for($attempt=1;$attempt -le 2;$attempt++){
  while(-not (Test-Path $resume)){Start-Sleep -Milliseconds 500}
  Remove-Item -LiteralPath $resume
  State "PROBE_$attempt"
  & (Join-Path $PSScriptRoot 'check-assistant-provider-real.ps1')
  $r=Get-Content -Raw -Encoding UTF8 target/assistant-compatible-real.json|ConvertFrom-Json
  if($r.status -eq 'PASS'){
   $start=[Diagnostics.ProcessStartInfo]::new('powershell.exe',('-NoProfile -ExecutionPolicy Bypass -File "'+(Join-Path $PSScriptRoot 'run-assistant-demo.ps1')+'" -RealAi -SkipTests -Port 18092'));$start.WorkingDirectory=$repo;$start.UseShellExecute=$false;$start.CreateNoWindow=$true
   $child=[Diagnostics.Process]::Start($start);State 'DEMO_STARTING';Write-Host "Groq demo launcher PID=$($child.Id), localhost:18092";break
  }
  State "STOPPED_$attempt";Write-Host 'Probe stopped; no automatic retry. Waiting for a reviewed code fix.'
 }
}catch{State 'LOCAL_ERROR';Write-Host 'Local session stopped; no secret error content printed.'}
finally{Remove-Item Env:CHAT_API_KEY -ErrorAction SilentlyContinue;$secret=$null}
