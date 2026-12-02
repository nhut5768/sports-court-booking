# One-time setup of the CI/CD -> Jira link for the team repository, run in your own terminal:
#   powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\ci\setup-github-jira.ps1
# 1. signs in to GitHub CLI (browser), 2. checks the Jira token by creating one [DEMO] issue,
# 3. stores Jira secrets/variables in the repo, 4. creates the "production" environment with you as approver,
# 5. opens the pull request for the sync branch. The Jira token is typed hidden and only passed to gh via a
# temporary file that is deleted right after; it is never printed or put on a command line.
param(
  [string]$Repo = 'nhut5768/sports-court-booking',
  [string]$JiraUrl = 'https://hkdnnhom2.atlassian.net',
  [string]$ProjectKey = 'KAN',
  [string]$Branch = 'sync/san-nha-v26-cicd'
)
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
$gh = (Get-Command gh -ErrorAction SilentlyContinue).Source
if (-not $gh) { $gh = 'C:\Program Files\GitHub CLI\gh.exe' }
if (-not (Test-Path $gh)) { winget install --id GitHub.cli -e --source winget --accept-package-agreements --accept-source-agreements --silent; $gh = 'C:\Program Files\GitHub CLI\gh.exe' }
# Skip the Microsoft Store "python" alias in WindowsApps: it only prints an install hint.
$python = @(Get-ChildItem "$env:LOCALAPPDATA\Programs\Python\Python3*\python.exe" -ErrorAction SilentlyContinue | Sort-Object FullName -Descending | ForEach-Object FullName) +
  @(Get-Command python, py -All -ErrorAction SilentlyContinue | Where-Object { $_.Source -notlike '*\WindowsApps\*' } | ForEach-Object Source) | Select-Object -First 1
if (-not $python) { throw 'Không tìm thấy Python 3 thật (chỉ có lối tắt Microsoft Store). Cài Python từ python.org rồi chạy lại.' }

function Step($text) { Write-Host ''; Write-Host "== $text" -ForegroundColor Cyan }
function Invoke-Gh { & $gh @args; if ($LASTEXITCODE -ne 0) { throw "gh $($args[0]) $($args[1]) thất bại (mã $LASTEXITCODE)" } }
function Set-GhSecret([string]$name, [string]$value) {
  $tmp = [IO.Path]::Combine($env:TEMP, [IO.Path]::GetRandomFileName())
  try {
    [IO.File]::WriteAllText($tmp, $value, (New-Object Text.UTF8Encoding $false))
    $p = Start-Process -FilePath $gh -ArgumentList @('secret', 'set', $name, '--repo', $Repo) -RedirectStandardInput $tmp -NoNewWindow -Wait -PassThru
    if ($p.ExitCode -ne 0) { throw "Không lưu được secret $name" }
  } finally { Remove-Item $tmp -Force -ErrorAction SilentlyContinue }
  Write-Host "  secret $name đã lưu"
}

Step 'Đăng nhập GitHub CLI'
# Windows PowerShell turns redirected native stderr into errors; check the status without stopping.
$ErrorActionPreference = 'Continue'; & $gh auth status --hostname github.com *> $null; $signedIn = $LASTEXITCODE -eq 0; $ErrorActionPreference = 'Stop'
if (-not $signedIn) { Invoke-Gh auth login --hostname github.com --git-protocol https --web --scopes 'repo,workflow' }
$login = (& $gh api user --jq .login).Trim(); $userId = (& $gh api user --jq .id).Trim()
Write-Host "  đăng nhập: $login"
$perm = (& $gh api "repos/$Repo" --jq .permissions.admin).Trim()
if ($perm -ne 'true') { throw "Tài khoản $login không có quyền admin trên $Repo, không đặt secret được." }

Step "Kiểm tra token Jira ($JiraUrl, dự án $ProjectKey)"
Write-Host '  Email phải là email đăng nhập Atlassian của người tạo token. Token mới tạo có thể cần 1 phút mới dùng được.'
$bstr = [IntPtr]::Zero; $token = $null
try {
  for ($attempt = 1; ; $attempt++) {
    $email = (Read-Host 'Email tài khoản Atlassian (chủ của token)').Trim()
    $secure = Read-Host 'Dán Jira API token rồi Enter (không hiện ký tự)' -AsSecureString
    if ($bstr -ne [IntPtr]::Zero) { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr) }
    $bstr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure)
    $token = ([Runtime.InteropServices.Marshal]::PtrToStringBSTR($bstr)).Trim()
    if (-not $token) { Write-Warning 'Token trống.'; continue }
    $env:JIRA_API_TOKEN = $token; $env:JIRA_BASE_URL = $JiraUrl; $env:JIRA_EMAIL = $email; $env:JIRA_PROJECT_KEY = $ProjectKey
    $env:FAILED_STAGE = 'test'; $env:DEMO = 'true'; $env:BRANCH = 'setup'; $env:COMMIT_AUTHOR = $login
    $env:COMMIT_SHA = 'setup' + (Get-Date -Format 'MMddHHmm'); $env:COMMIT_MESSAGE = 'Kiểm tra kết nối CI/CD với Jira khi cài đặt'
    $env:RUN_URL = "https://github.com/$Repo"; $env:PYTHONIOENCODING = 'utf-8'
    & $python (Join-Path $root 'scripts\ci\jira_issue.py')
    if ($LASTEXITCODE -eq 0) { break }
    if ($attempt -ge 3) { throw 'Jira từ chối 3 lần: kiểm tra email, token và quyền tạo issue trong dự án KAN.' }
    Write-Warning "Jira chưa nhận (lần $attempt/3). Nhập lại email và token."
  }

  Step 'Lưu secrets và variables vào GitHub'
  Set-GhSecret 'JIRA_BASE_URL' $JiraUrl
  Set-GhSecret 'JIRA_EMAIL' $email
  Set-GhSecret 'JIRA_API_TOKEN' $token
  Invoke-Gh variable set JIRA_PROJECT_KEY --repo $Repo --body $ProjectKey
  Write-Host "  variable JIRA_PROJECT_KEY=$ProjectKey"
} finally {
  [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr); $token = $null
  Remove-Item Env:JIRA_API_TOKEN, Env:JIRA_EMAIL -ErrorAction SilentlyContinue
}

Step 'Tạo environment production (mỗi lần deploy cần bạn duyệt)'
$body = @{ reviewers = @(@{ type = 'User'; id = [int64]$userId }); deployment_branch_policy = $null } | ConvertTo-Json -Depth 4 -Compress
$tmp = [IO.Path]::Combine($env:TEMP, [IO.Path]::GetRandomFileName())
[IO.File]::WriteAllText($tmp, $body, (New-Object Text.UTF8Encoding $false))
try {
  & $gh api -X PUT "repos/$Repo/environments/production" --input $tmp | Out-Null
  if ($LASTEXITCODE -ne 0) { Write-Warning 'Không đặt được người duyệt (repo private gói miễn phí không hỗ trợ). Hãy giữ CD_ENABLED tắt cho tới khi duyệt bằng tay.' }
  else { Write-Host "  environment production: người duyệt $login" }
} finally { Remove-Item $tmp -Force -ErrorAction SilentlyContinue }

Step "Mở pull request cho nhánh $Branch"
$existing = (& $gh pr list --repo $Repo --head $Branch --state open --json url --jq '.[0].url')
if ($existing) { Write-Host "  PR đã có: $existing" }
else {
  $prBody = @'
Đồng bộ mã đang chạy trên sannha.site (Flyway V26) lên repo nhóm và thêm CI/CD:
test → build image → deploy (cần duyệt) → kiểm tra sau deploy; lỗi ở bước nào cũng tự tạo BUG trên Jira KAN.

- Deploy tự động đang tắt cho tới khi đặt biến `CD_ENABLED=true` và cấu hình SSH tới VPS.
- Script VPS từ chối bản có migration cũ hơn production, backup trước khi đổi và tự rollback khi lỗi.
- `mvnw verify`: 503 tests, 0 lỗi. Tài liệu tuần 2–3 của các thành viên được giữ nguyên.
- Hướng dẫn: docs/CICD.md. Trong cùng một file, bản V26 thay cho bản cũ trên main; mọi người xem phần mình phụ trách trước khi merge.

🤖 Generated with [Claude Code](https://claude.com/claude-code)
'@
  $tmp = [IO.Path]::Combine($env:TEMP, [IO.Path]::GetRandomFileName())
  [IO.File]::WriteAllText($tmp, $prBody, (New-Object Text.UTF8Encoding $false))
  try { Invoke-Gh pr create --repo $Repo --base main --head $Branch --title 'Đồng bộ mã V26 đang chạy trên sannha.site và thêm CI/CD tự báo BUG sang Jira' --body-file $tmp }
  finally { Remove-Item $tmp -Force -ErrorAction SilentlyContinue }
}

Step 'Xong'
Write-Host "  - Jira: một issue [DEMO] vừa được tạo trong $ProjectKey để xác nhận token."
Write-Host "  - PR đang chạy kiểm thử: https://github.com/$Repo/actions"
Write-Host "  - Sau khi merge: Actions -> CI/CD -> Run workflow, tích simulate_failure để demo BUG tự động."
