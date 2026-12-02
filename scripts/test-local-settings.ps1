param([string]$ReadFixture='')
$ErrorActionPreference='Stop'
. (Join-Path $PSScriptRoot 'local-settings.ps1')
if($ReadFixture){
 $script:fixturePath=$ReadFixture
 function Get-LocalConfigPath {return $script:fixturePath}
 $config=Read-LocalConfig
 if($config.fixture -ne 'synthetic-local-test'){throw 'DPAPI fresh-process read failed.'}
 Write-Output 'Fresh PowerShell process decrypted the fixture successfully.'
 $config.Clear();return
}
$script:fixturePath=Join-Path (Split-Path -Parent $PSScriptRoot) ('.local/test-'+[guid]::NewGuid().ToString('N')+'.dpapi')
function Get-LocalConfigPath {return $script:fixturePath}
try {
 Save-LocalConfig @{fixture='synthetic-local-test'}
 Save-LocalConfig @{fixture='synthetic-local-test';revision='2'}
 if([IO.File]::ReadAllText($script:fixturePath).Contains('synthetic-local-test')){throw 'Fixture was not encrypted.'}
 & powershell.exe -NoProfile -ExecutionPolicy Bypass -File $PSCommandPath -ReadFixture $script:fixturePath
 if($LASTEXITCODE -ne 0){throw 'Fresh-process test failed.'}
 Write-Output 'DPAPI encryption and fresh-process test passed; real settings were not modified.'
} finally {foreach($file in @($script:fixturePath,($script:fixturePath+'.previous'))){if(Test-Path -LiteralPath $file){Remove-Item -LiteralPath $file}}}
