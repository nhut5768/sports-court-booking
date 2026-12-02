param([int]$Port=18095)
$ErrorActionPreference='Stop'
$repo=Split-Path -Parent $PSScriptRoot
Push-Location $repo
try{
 [xml]$test=Get-Content -Raw -Encoding UTF8 'target/surefire-reports/TEST-vn.uth.court.CourtMessagingIntegrationTest.xml'
 if([int]$test.testsuite.failures -ne 0 -or [int]$test.testsuite.errors -ne 0){throw 'Run passing CourtMessagingIntegrationTest first.'}
 $classpath=($test.testsuite.properties.property | Where-Object name -eq 'java.class.path').value
 if(!$classpath){throw 'Missing tested classpath.'}
 $argsFile=Join-Path $repo 'target/chat-notification-preview.args'
 $arguments=@('-cp',('"'+$classpath.Replace('\','/')+'"'),'vn.uth.court.ChatNotificationPreview',"--server.port=$Port",'--server.address=127.0.0.1','--spring.profiles.active=demo','--spring.datasource.url=jdbc:h2:mem:chat-notification-qa;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1','--spring.datasource.username=sa','--spring.datasource.password=','--app.demo.seed=false','--app.hold-job.enabled=false','--app.ai.provider=disabled','--logging.level.root=WARN','--logging.level.org.springframework.web=WARN','--logging.level.org.springframework.security=WARN','--logging.level.org.hibernate.SQL=WARN','--spring.jpa.show-sql=false','--logging.file.name=target/chat-notifications-demo.log')
 [IO.File]::WriteAllLines($argsFile,$arguments,[Text.UTF8Encoding]::new($false))
 $start=[Diagnostics.ProcessStartInfo]::new('java','@"'+$argsFile+'"');$start.WorkingDirectory=$repo;$start.UseShellExecute=$false;$start.CreateNoWindow=$true
 # This human-chat demo must never inherit a provider key or production datasource configuration.
 foreach($name in @('CHAT_API_KEY','GEMINI_API_KEY','SPRING_DATASOURCE_URL','SPRING_DATASOURCE_USERNAME','SPRING_DATASOURCE_PASSWORD','SPRING_PROFILES_ACTIVE')){$start.EnvironmentVariables.Remove($name)}
 $process=[Diagnostics.Process]::Start($start);Write-Host "Human messaging/SSE + isolated H2: http://127.0.0.1:$Port. PID=$($process.Id). No real AI or production data."
 try{$process.WaitForExit()}finally{if(-not $process.HasExited){$process.Kill()}}
}finally{Pop-Location}
