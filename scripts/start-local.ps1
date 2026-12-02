param([switch]$SkipBuild,[switch]$NoBrowser,[switch]$Restart)
$ErrorActionPreference='Stop'
& (Join-Path $PSScriptRoot 'setup-local.ps1')
& (Join-Path $PSScriptRoot 'run-local.ps1') -SkipBuild:$SkipBuild -NoBrowser:$NoBrowser -Restart:$Restart -SkipProviderProbe
