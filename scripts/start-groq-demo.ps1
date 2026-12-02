# Interactive new key only. Never reads previous credentials, DPAPI, images or clipboard.
$ErrorActionPreference='Stop'
$repo=Split-Path -Parent $PSScriptRoot
Set-Location $repo
$reportPath=Join-Path $repo 'target/groq-bootstrap.json'
function State([string]$Stage,[string]$Status,[int]$HttpStatus=0,[string]$Code=''){
 @{provider='openai-compatible';vendor='Groq';candidateModel='openai/gpt-oss-120b';stage=$Stage;status=$Status;httpStatus=$HttpStatus;code=$Code;demoUrl='http://127.0.0.1:18092';keyRecorded=$false}|ConvertTo-Json|Set-Content -Encoding UTF8 $reportPath
}
function GroqRequest([string]$Method,[string]$Path,$Body=$null){
 try{
  $params=@{Uri=('https://api.groq.com/openai/v1/'+$Path);Method=$Method;Headers=@{Authorization=('Bearer '+$env:CHAT_API_KEY)};TimeoutSec=25;UseBasicParsing=$true}
  if($null -ne $Body){$params.ContentType='application/json; charset=utf-8';$params.Body=[Text.Encoding]::UTF8.GetBytes(($Body|ConvertTo-Json -Depth 15 -Compress))}
  $response=Invoke-WebRequest @params
  return @{status=[int]$response.StatusCode;body=($response.Content|ConvertFrom-Json)}
 }catch [Net.WebException]{
  $status=0;$code='CONNECTION_OR_TIMEOUT';$response=$_.Exception.Response
  if($response){$status=[int]$response.StatusCode;try{$reader=[IO.StreamReader]::new($response.GetResponseStream());$errorBody=$reader.ReadToEnd()|ConvertFrom-Json;$candidate=[string]$errorBody.error.code;if($candidate -in @('invalid_api_key','rate_limit_exceeded','insufficient_quota','model_not_found','model_decommissioned','tool_use_failed','invalid_request_error')){$code=$candidate}else{$code='PROVIDER_REJECTED'}}catch{$code='UNPARSEABLE_ERROR'}}
  State 'provider-check' 'STOPPED' $status $code
  throw "Groq request stopped: HTTP $status; code=$code. No retry; no secret response printed."
 }
}
[void][IO.Directory]::CreateDirectory((Join-Path $repo 'target'))
State 'new-key-input' 'WAITING'
$secret=Read-Host 'Enter NEW Groq API key (hidden; do not paste into chat)' -AsSecureString
try{
 $env:CHAT_API_KEY=[Net.NetworkCredential]::new('', $secret).Password
 if([string]::IsNullOrWhiteSpace($env:CHAT_API_KEY)){throw 'Empty key; no API called.'}
 $env:CHAT_PROVIDER='openai-compatible';$env:CHAT_BASE_URL='https://api.groq.com/openai/v1'
 Remove-Item Env:CHAT_MODEL -ErrorAction SilentlyContinue
 State 'models' 'RUNNING'
 $models=GroqRequest 'GET' 'models'
 $selected=@($models.body.data|Where-Object {$_.id -eq 'openai/gpt-oss-120b'})
 if($selected.Count -ne 1 -or $selected[0].active -eq $false){State 'models' 'STOPPED' 200 'MODEL_NOT_AVAILABLE';throw 'Candidate model unavailable for this account; no alternative model selected.'}
 State 'function-calling' 'RUNNING'
 $body=@{model='openai/gpt-oss-120b';stream=$false;max_completion_tokens=256;messages=@(@{role='user';content='Call capability_probe with the question: Which sport and area do you want?'});tools=@(@{type='function';function=@{name='capability_probe';description='Ask the missing sport and area; no side effect.';parameters=@{type='object';properties=@{question=@{type='string'}};required=@('question');additionalProperties=$false}}});tool_choice=@{type='function';function=@{name='capability_probe'}};parallel_tool_calls=$false}
 $capability=GroqRequest 'POST' 'chat/completions' $body
 $calls=@($capability.body.choices[0].message.tool_calls)
 if($calls.Count -ne 1 -or $calls[0].function.name -ne 'capability_probe' -or -not $calls[0].id){State 'function-calling' 'STOPPED' 200 'INVALID_TOOL_RESPONSE';throw 'Tool calling not verified; stopping without retry.'}
 $arguments=$calls[0].function.arguments|ConvertFrom-Json
 if(-not $arguments.question){State 'function-calling' 'STOPPED' 200 'INVALID_ARGUMENTS';throw 'Tool arguments invalid; stopping.'}
 $env:CHAT_MODEL='openai/gpt-oss-120b';$env:CHAT_RESPONSE_FORMAT='json_object';$env:CHAT_TOKEN_PARAMETER='max_completion_tokens'
 State 'assistant-probe' 'RUNNING'
 & (Join-Path $PSScriptRoot 'check-assistant-provider-real.ps1')
 $probe=Get-Content -Raw -Encoding UTF8 (Join-Path $repo 'target/assistant-compatible-real.json')|ConvertFrom-Json
 if($probe.status -ne 'PASS'){State 'assistant-probe' 'STOPPED' 0 'ASSISTANT_PROBE_NOT_ACCEPTED';throw 'Assistant real-provider probe did not pass. No retry or fallback; inspect safe report.'}
 $start=[Diagnostics.ProcessStartInfo]::new('powershell.exe',('-NoProfile -ExecutionPolicy Bypass -File "'+(Join-Path $PSScriptRoot 'run-assistant-demo.ps1')+'" -RealAi -SkipTests -Port 18092'))
 $start.WorkingDirectory=$repo;$start.UseShellExecute=$false;$start.CreateNoWindow=$true
 $demo=[Diagnostics.Process]::Start($start)
 State 'demo-started' 'READY' 200
 Write-Host "Groq verified; H2 demo starting at http://127.0.0.1:18092. Launcher PID=$($demo.Id). No key persisted."
}catch{
 if((Get-Content -Raw -Encoding UTF8 $reportPath|ConvertFrom-Json).status -notin @('STOPPED')){State 'bootstrap' 'STOPPED' 0 'LOCAL_CHECK_FAILED'}
 Write-Host 'Stopped. See target/groq-bootstrap.json. No retry, billing change or fallback.'
}finally{Remove-Item Env:CHAT_API_KEY -ErrorAction SilentlyContinue;$secret=$null}
