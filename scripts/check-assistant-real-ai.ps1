# Explicit opt-in: reuse the local private configuration, never put credentials on argv/disk/stdout.
$ErrorActionPreference='Stop'
$repo=Split-Path -Parent $PSScriptRoot
Push-Location $repo
try {
 . (Join-Path $PSScriptRoot 'local-settings.ps1')
 $assistantConfig=Read-LocalConfig
 try {
  if([string]::IsNullOrWhiteSpace($assistantConfig['GEMINI_API_KEY']) -or $assistantConfig['GEMINI_MODEL'] -notmatch '^gemini-[A-Za-z0-9.-]{1,70}$'){throw 'No valid local Gemini configuration. No provider called.'}
  [xml]$report=Get-Content -Raw -Encoding UTF8 'target/surefire-reports/TEST-vn.uth.court.AssistantConversationIntegrationTest.xml'
  $classpath=($report.testsuite.properties.property|Where-Object name -eq 'java.class.path').value
  if(-not $classpath){throw 'Run the conversation tests before the explicit real AI probe.'}
  $argsFile=Join-Path $repo 'target/assistant-real-probe.args'
  [IO.File]::WriteAllLines($argsFile,@('-cp',('"'+$classpath.Replace('\','/')+'"'),'vn.uth.court.AssistantRealAiProbe'),[Text.UTF8Encoding]::new($false))
  $start=[Diagnostics.ProcessStartInfo]::new('java','@"'+$argsFile+'"')
  $start.WorkingDirectory=$repo;$start.UseShellExecute=$false;$start.CreateNoWindow=$true
  $start.EnvironmentVariables['GEMINI_API_KEY']=$assistantConfig['GEMINI_API_KEY'];$start.EnvironmentVariables['GEMINI_MODEL']=$assistantConfig['GEMINI_MODEL']
  $process=[Diagnostics.Process]::Start($start)
  $assistantConfig.Clear();$start.EnvironmentVariables.Remove('GEMINI_API_KEY');$start.EnvironmentVariables.Remove('GEMINI_MODEL')
  $process.WaitForExit();if($process.ExitCode -ne 0){throw 'Real AI probe failed; inspect the safe local log. No secrets printed.'}
 } finally {$assistantConfig.Clear()}
} finally {Pop-Location}
