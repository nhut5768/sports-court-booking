param([int]$Port=18091,[switch]$SkipTests,[switch]$RealAi)
$ErrorActionPreference='Stop'
$repo=Split-Path -Parent $PSScriptRoot
Push-Location $repo
try {
 if(-not $SkipTests){
  & .\mvnw.cmd '-q' '-Dtest=AssistantBookingIntegrationTest,AssistantConversationIntegrationTest' 'test'
  if($LASTEXITCODE -ne 0){throw 'Assistant tests failed; demo not started.'}
 }
 [xml]$report=Get-Content -Raw -Encoding UTF8 'target/surefire-reports/TEST-vn.uth.court.AssistantConversationIntegrationTest.xml'
 if([int]$report.testsuite.failures -ne 0 -or [int]$report.testsuite.errors -ne 0){throw 'Latest conversation tests did not pass.'}
 $classpath=($report.testsuite.properties.property | Where-Object name -eq 'java.class.path').value
 if(-not $classpath){throw 'Missing tested classpath.'}
 $argumentFile=Join-Path $repo 'target/assistant-preview.args'
 $arguments=@('-cp',('"'+$classpath.Replace('\','/')+'"'),'vn.uth.court.AssistantBookingPreview',"--server.port=$Port",'--server.address=127.0.0.1','--spring.profiles.active=demo','--app.preview.real-ai=false','--app.demo.seed=false','--app.hold-job.enabled=false','--spring.datasource.url=jdbc:h2:mem:assistant-preview;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE','--app.ai.gemini.model=')
 $arguments+=@('--logging.file.name=target/assistant-demo-runtime.log','--logging.level.root=WARN','--logging.level.vn.uth.court.AiIntentClient=INFO','--logging.level.vn.uth.court.AssistantController=INFO','--logging.level.org.springframework.web=WARN','--logging.level.org.springframework.security=WARN','--logging.level.org.springframework.jdbc=WARN','--logging.level.org.springframework.jdbc.core=WARN','--logging.level.org.hibernate.SQL=WARN','--logging.level.org.hibernate.orm.jdbc.bind=OFF','--spring.jpa.show-sql=false')
 [IO.File]::WriteAllLines($argumentFile,$arguments,[Text.UTF8Encoding]::new($false))
 if($RealAi -and $env:CHAT_PROVIDER -eq 'openai-compatible'){
  if([string]::IsNullOrWhiteSpace($env:CHAT_API_KEY) -or [string]::IsNullOrWhiteSpace($env:CHAT_MODEL) -or [string]::IsNullOrWhiteSpace($env:CHAT_BASE_URL)){throw 'Set CHAT_API_KEY, CHAT_MODEL and CHAT_BASE_URL in the process environment first; no provider called.'}
  $arguments=$arguments | Where-Object {$_ -ne '--app.preview.real-ai=false'}
  $arguments+='--app.preview.real-ai=true'
  [IO.File]::WriteAllLines($argumentFile,$arguments,[Text.UTF8Encoding]::new($false))
  $start=[Diagnostics.ProcessStartInfo]::new('java','@"'+$argumentFile+'"');$start.WorkingDirectory=$repo;$start.UseShellExecute=$false;$start.CreateNoWindow=$true
  $process=[Diagnostics.Process]::Start($start)
  Write-Host "Configured OpenAI-compatible provider + isolated H2: http://127.0.0.1:$Port. Key inherited through environment only."
  Write-Host "Demo PID=$($process.Id). Stop: Stop-Process -Id $($process.Id)"
  try{$process.WaitForExit()}finally{if(-not $process.HasExited){$process.Kill()}}
 }elseif($RealAi){
  . (Join-Path $PSScriptRoot 'local-settings.ps1')
  $demoConfig=Read-LocalConfig
  try{
   if([string]::IsNullOrWhiteSpace($demoConfig['GEMINI_API_KEY']) -or $demoConfig['GEMINI_MODEL'] -notmatch '^gemini-[A-Za-z0-9.-]{1,70}$'){throw 'Missing valid local Gemini configuration.'}
   $arguments=$arguments | Where-Object {$_ -notlike '--app.ai.gemini.*' -and $_ -ne '--app.preview.real-ai=false'}
   $arguments+='--app.preview.real-ai=true'
   [IO.File]::WriteAllLines($argumentFile,$arguments,[Text.UTF8Encoding]::new($false))
   $start=[Diagnostics.ProcessStartInfo]::new('java','@"'+$argumentFile+'"');$start.WorkingDirectory=$repo;$start.UseShellExecute=$false;$start.CreateNoWindow=$true
   $start.EnvironmentVariables['GEMINI_API_KEY']=$demoConfig['GEMINI_API_KEY'];$start.EnvironmentVariables['GEMINI_MODEL']=$demoConfig['GEMINI_MODEL']
   $process=[Diagnostics.Process]::Start($start);$demoConfig.Clear();$start.EnvironmentVariables.Remove('GEMINI_API_KEY');$start.EnvironmentVariables.Remove('GEMINI_MODEL')
   Write-Host "Real Gemini + isolated H2: http://127.0.0.1:$Port. No payment or production data."
   Write-Host "Demo PID=$($process.Id). Stop: Stop-Process -Id $($process.Id)"
   try{$process.WaitForExit()}finally{if(-not $process.HasExited){$process.Kill()}}
  }finally{$demoConfig.Clear()}
 }else{
  Write-Host "Protocol MOCK + isolated H2: http://127.0.0.1:$Port. Fixed UI test sequence; not natural-language AI acceptance. Stop with Ctrl+C."
  $start=[Diagnostics.ProcessStartInfo]::new('java','@"'+$argumentFile+'"');$start.WorkingDirectory=$repo;$start.UseShellExecute=$false;$start.CreateNoWindow=$true
  $process=[Diagnostics.Process]::Start($start);Write-Host "Demo PID=$($process.Id). Stop: Stop-Process -Id $($process.Id)"
  try{$process.WaitForExit()}finally{if(-not $process.HasExited){$process.Kill()}}
  if($process.ExitCode -ne 0){throw 'Isolated demo process failed.'}
 }
} finally {Pop-Location}
