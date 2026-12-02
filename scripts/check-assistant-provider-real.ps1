# Explicit opt-in only. Does not read Gemini/DPAPI credentials or fall back to another provider.
$ErrorActionPreference='Stop'
$repo=Split-Path -Parent $PSScriptRoot
$missing=@('CHAT_PROVIDER','CHAT_BASE_URL','CHAT_MODEL','CHAT_API_KEY')|Where-Object {[string]::IsNullOrWhiteSpace([Environment]::GetEnvironmentVariable($_,'Process'))}
if($missing.Count -gt 0 -or $env:CHAT_PROVIDER -ne 'openai-compatible'){
 $report=@{status='NOT_CONFIGURED';realProviderAccepted=$false;providerCalls=0;missingVariables=@($missing);requiredProvider='openai-compatible';mockAcceptedAsReal=$false}
 [void][IO.Directory]::CreateDirectory((Join-Path $repo 'target'))
 $report|ConvertTo-Json -Depth 3|Set-Content -Encoding UTF8 (Join-Path $repo 'target/assistant-compatible-real.json')
 Write-Host 'No configured OpenAI-compatible provider; no API called. See target/assistant-compatible-real.json.'
 return
}
[xml]$test=Get-Content -Raw -Encoding UTF8 (Join-Path $repo 'target/surefire-reports/TEST-vn.uth.court.AssistantConversationIntegrationTest.xml')
if([int]$test.testsuite.failures -ne 0 -or [int]$test.testsuite.errors -ne 0){throw 'Run passing assistant tests before real provider acceptance.'}
$classpath=($test.testsuite.properties.property|Where-Object name -eq 'java.class.path').value
if(-not $classpath){throw 'Missing tested classpath.'}
$argsFile=Join-Path $repo 'target/assistant-compatible-real.args'
[IO.File]::WriteAllLines($argsFile,@('-cp',('"'+$classpath.Replace('\','/')+'"'),'vn.uth.court.AssistantProviderProbe'),[Text.UTF8Encoding]::new($false))
$start=[Diagnostics.ProcessStartInfo]::new('java','@"'+$argsFile+'"');$start.WorkingDirectory=$repo;$start.UseShellExecute=$false;$start.CreateNoWindow=$true
# Process inherits CHAT_*; no key is written to argv, files, console or logs.
$process=[Diagnostics.Process]::Start($start);$process.WaitForExit()
if($process.ExitCode -ne 0){throw 'Provider probe failed. Check the safe structured report; no automatic retry.'}
