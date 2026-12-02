$ErrorActionPreference='Stop'
Set-Location (Split-Path -Parent $PSScriptRoot)
$secret=Read-Host 'Enter the NEW Groq key to start isolated H2 demo (hidden)' -AsSecureString
try{
 $env:CHAT_API_KEY=[Net.NetworkCredential]::new('', $secret).Password;$secret=$null
 if([string]::IsNullOrWhiteSpace($env:CHAT_API_KEY)){throw 'Empty key'}
 $env:CHAT_PROVIDER='openai-compatible';$env:CHAT_BASE_URL='https://api.groq.com/openai/v1';$env:CHAT_MODEL='openai/gpt-oss-120b';$env:CHAT_RESPONSE_FORMAT='json_object';$env:CHAT_TOKEN_PARAMETER='max_completion_tokens'
 & (Join-Path $PSScriptRoot 'run-assistant-demo.ps1') -RealAi -SkipTests -Port 18092
}finally{Remove-Item Env:CHAT_API_KEY -ErrorAction SilentlyContinue;$secret=$null}
