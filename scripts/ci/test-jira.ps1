# Creates one test Bug in the Jira project the CI/CD pipeline reports to, so the Jira setup can be checked
# before any GitHub secret is set. The API token is typed hidden and only lives in this PowerShell process.
#   powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\ci\test-jira.ps1
param(
  [string]$BaseUrl = 'https://hkdnnhom2.atlassian.net',
  [string]$ProjectKey = 'KAN'
)
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
# Skip the Microsoft Store "python" alias in WindowsApps: it only prints an install hint.
$python = @(Get-ChildItem "$env:LOCALAPPDATA\Programs\Python\Python3*\python.exe" -ErrorAction SilentlyContinue | Sort-Object FullName -Descending | ForEach-Object FullName) +
  @(Get-Command python, py -All -ErrorAction SilentlyContinue | Where-Object { $_.Source -notlike '*\WindowsApps\*' } | ForEach-Object Source) | Select-Object -First 1
if (-not $python) { throw 'Không tìm thấy Python 3 thật (chỉ có lối tắt Microsoft Store). Cài Python từ python.org rồi chạy lại.' }

$email = Read-Host 'Email tài khoản Atlassian'
$secure = Read-Host 'Jira API token (ẩn)' -AsSecureString
$bstr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure)
try {
  $env:JIRA_API_TOKEN = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($bstr)
  $env:JIRA_BASE_URL = $BaseUrl; $env:JIRA_EMAIL = $email; $env:JIRA_PROJECT_KEY = $ProjectKey
  $env:FAILED_STAGE = 'test'; $env:DEMO = 'true'; $env:BRANCH = 'local'
  $env:COMMIT_SHA = 'localtest' + (Get-Date -Format 'HHmmss'); $env:COMMIT_AUTHOR = $email
  $env:COMMIT_MESSAGE = 'Thử cấu hình Jira cho CI/CD từ máy cá nhân'; $env:RUN_URL = ''; $env:PYTHONIOENCODING = 'utf-8'
  & $python (Join-Path $root 'scripts\ci\jira_issue.py')
  if ($LASTEXITCODE -ne 0) { throw "Tạo BUG thử thất bại (mã $LASTEXITCODE)." }
} finally {
  [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr)
  Remove-Item Env:JIRA_API_TOKEN, Env:JIRA_EMAIL -ErrorAction SilentlyContinue
}
