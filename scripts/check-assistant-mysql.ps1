param([switch]$KeepRunning)
$ErrorActionPreference='Stop'
$repo=Split-Path -Parent $PSScriptRoot
$bin='C:\Program Files\MySQL\MySQL Server 26.10\bin'
$runDir=Join-Path $repo ('target\mysql-assistant-'+[DateTime]::UtcNow.ToString('yyyyMMddTHHmmss'))
if(Test-Path -LiteralPath $runDir){throw 'QA directory already exists; refusing reuse.'}
[void][IO.Directory]::CreateDirectory($runDir)
$dataDir=Join-Path $runDir 'data'
$portCheck=[Net.Sockets.TcpClient]::new()
try{$portCheck.Connect('127.0.0.1',13317);throw 'QA port 13317 is occupied; refusing to reuse any existing server.'}catch [Net.Sockets.SocketException]{}finally{$portCheck.Dispose()}
function Run-QaProcess([string]$Program,[string]$Arguments,[string]$InputText=''){
 $info=[Diagnostics.ProcessStartInfo]::new($Program,$Arguments);$info.UseShellExecute=$false;$info.CreateNoWindow=$true
 $info.RedirectStandardInput=$true;$info.RedirectStandardOutput=$true;$info.RedirectStandardError=$true
 $process=[Diagnostics.Process]::Start($info);$out=$process.StandardOutput.ReadToEndAsync();$err=$process.StandardError.ReadToEndAsync()
 if($InputText){$bytes=[Text.Encoding]::UTF8.GetBytes($InputText);$process.StandardInput.BaseStream.Write($bytes,0,$bytes.Length)}
 $process.StandardInput.Close();if(-not $process.WaitForExit(90000)){$process.Kill();throw 'QA subprocess timeout.'}
 if($process.ExitCode -ne 0){$errorText=$err.GetAwaiter().GetResult();$errorCode=[regex]::Match($errorText,'\bERROR\s+(\d+)\s+\(([A-Z0-9]+)\)').Value;throw ('QA subprocess failed: '+[IO.Path]::GetFileName($Program)+' '+$errorCode+'. No secret output printed.')}
 return $out.GetAwaiter().GetResult()
}
$server=$null;$qaPassword=$null
try{
 [void](Run-QaProcess (Join-Path $bin 'mysqld.exe') ('--no-defaults --initialize-insecure --datadir="'+$dataDir+'"'))
 $serverInfo=[Diagnostics.ProcessStartInfo]::new((Join-Path $bin 'mysqld.exe'),('--no-defaults --datadir="'+$dataDir+'" --bind-address=127.0.0.1 --port=13317 --loose-mysqlx=0 --skip-log-bin --innodb-buffer-pool-size=64M --max-connections=30 --log-error="'+(Join-Path $runDir 'mysql-error.log')+'"'))
 $serverInfo.UseShellExecute=$false;$serverInfo.CreateNoWindow=$true;$server=[Diagnostics.Process]::Start($serverInfo)
 $ready=$false;for($i=0;$i -lt 30;$i++){try{$client=[Net.Sockets.TcpClient]::new();$client.Connect('127.0.0.1',13317);$client.Dispose();$ready=$true;break}catch{Start-Sleep -Milliseconds 500}}
 if(-not $ready -or $server.HasExited){throw 'Dedicated QA MySQL failed to start. No other server was modified.'}
 $qaPassword=([guid]::NewGuid().ToString('N')+[guid]::NewGuid().ToString('N'))
 $sql="CREATE DATABASE assistant_llm_qa CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci; CREATE DATABASE assistant_llm_ui_qa CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci; CREATE USER 'qa_assistant'@'localhost' IDENTIFIED BY '$qaPassword'; GRANT ALL ON assistant_llm_qa.* TO 'qa_assistant'@'localhost'; GRANT ALL ON assistant_llm_ui_qa.* TO 'qa_assistant'@'localhost';"
 [void](Run-QaProcess (Join-Path $bin 'mysql.exe') '--no-defaults --protocol=TCP --host=127.0.0.1 --port=13317 --user=root --default-character-set=utf8mb4' $sql);$sql=$null
 $env:ASSISTANT_QA_JDBC_URL='jdbc:mysql://127.0.0.1:13317/assistant_llm_qa?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Ho_Chi_Minh'
 $env:ASSISTANT_QA_JDBC_PASSWORD=$qaPassword
 $maven='C:\Users\thanh\.m2\wrapper\dists\apache-maven-3.9.16\0daed3be3ebd1c706f0e69e8b07c6b73f5cc4ea3dfce72a8d0ec2e849ca2ddb0\bin\mvn.cmd'
 $info=[Diagnostics.ProcessStartInfo]::new('cmd.exe',('/d /c ""'+$maven+'" -B -ntp -Dtest=AssistantMysqlAcceptanceTest,AssistantBookingMysqlAcceptanceTest test > target\assistant-mysql-tests.log 2>&1"'))
 $info.WorkingDirectory=$repo;$info.UseShellExecute=$false;$info.CreateNoWindow=$true
 $test=[Diagnostics.Process]::Start($info);$test.WaitForExit()
 if($test.ExitCode -ne 0){throw 'Isolated MySQL tests failed; inspect target/assistant-mysql-tests.log.'}
 $total=0;foreach($suite in @('AssistantMysqlAcceptanceTest','AssistantBookingMysqlAcceptanceTest')){
  [xml]$r=Get-Content -Raw -Encoding UTF8 (Join-Path $repo ('target/surefire-reports/TEST-vn.uth.court.'+$suite+'.xml'))
  if([int]$r.testsuite.skipped -ne 0 -or [int]$r.testsuite.tests -lt 1 -or [int]$r.testsuite.errors -ne 0 -or [int]$r.testsuite.failures -ne 0){throw 'MySQL gate requires executed tests without skips.'};$total+=[int]$r.testsuite.tests
 }
 @{status='PASS';tests=$total;skipped=0;database='isolated MySQL port 13317';dataDirectory=$runDir;realDataTouched=$false}|ConvertTo-Json|Set-Content -Encoding UTF8 (Join-Path $repo 'target/assistant-mysql-verification.json')
 Write-Host "MySQL acceptance PASS: $total tests, no skips. Dedicated server PID=$($server.Id)."
 if($KeepRunning){Write-Host 'Keeping isolated server for UI acceptance; no production credentials stored.';while(-not $server.HasExited){Start-Sleep -Seconds 2}}
}finally{
 Remove-Item Env:ASSISTANT_QA_JDBC_PASSWORD -ErrorAction SilentlyContinue;Remove-Item Env:ASSISTANT_QA_JDBC_URL -ErrorAction SilentlyContinue;$qaPassword=$null
 if($server -and -not $server.HasExited){$server.Kill();$server.WaitForExit()}
}
