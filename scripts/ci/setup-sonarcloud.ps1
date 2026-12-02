# One-time link of the team repository to SonarCloud for the "security" job of the CI/CD pipeline. Run in your own terminal:
#   powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\ci\setup-sonarcloud.ps1
# Before running, in the browser (https://sonarcloud.io, "Log in with GitHub"):
#   1. "+" -> "Analyze new project" -> import the GitHub organization/user that owns the repo and pick sports-court-booking.
#   2. My Account -> Security -> Generate token. Copy it; it is typed hidden below and never printed or put on a command line.
# The script checks the token and the project, turns off SonarCloud "Automatic Analysis" (the pipeline analyses instead,
# with test coverage; both cannot run at once), then stores SONAR_TOKEN and the two variables in the GitHub repo.
param(
  [string]$Repo = 'nhut5768/sports-court-booking',
  [string]$Organization = 'nhut5768',
  [string]$ProjectKey = 'nhut5768_sports-court-booking'
)
$ErrorActionPreference = 'Stop'
$api = 'https://sonarcloud.io/api'
$gh = (Get-Command gh -ErrorAction SilentlyContinue).Source
if (-not $gh) { $gh = 'C:\Program Files\GitHub CLI\gh.exe' }
if (-not (Test-Path $gh)) { throw 'Chưa có GitHub CLI. Chạy scripts\ci\setup-github-jira.ps1 trước.' }
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12

function Step($text) { Write-Host ''; Write-Host "== $text" -ForegroundColor Cyan }
function Set-GhSecret([string]$name, [string]$value) {
  $tmp = [IO.Path]::Combine($env:TEMP, [IO.Path]::GetRandomFileName())
  try {
    [IO.File]::WriteAllText($tmp, $value, (New-Object Text.UTF8Encoding $false))
    $p = Start-Process -FilePath $gh -ArgumentList @('secret', 'set', $name, '--repo', $Repo) -RedirectStandardInput $tmp -NoNewWindow -Wait -PassThru
    if ($p.ExitCode -ne 0) { throw "Không lưu được secret $name" }
  } finally { Remove-Item $tmp -Force -ErrorAction SilentlyContinue }
  Write-Host "  secret $name đã lưu"
}

Step 'Token SonarCloud'
Write-Host '  Tạo tại https://sonarcloud.io/account/security (My Account -> Security -> Generate token).'
$bstr = [IntPtr]::Zero
try {
  $secure = Read-Host 'Dán token SonarCloud rồi Enter (không hiện ký tự)' -AsSecureString
  $bstr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure)
  $token = ([Runtime.InteropServices.Marshal]::PtrToStringBSTR($bstr)).Trim()
  if (-not $token) { throw 'Token trống.' }
  $headers = @{ Authorization = "Bearer $token" }

  $valid = Invoke-RestMethod -Uri "$api/authentication/validate" -Headers $headers
  if (-not $valid.valid) { throw 'SonarCloud không nhận token này.' }
  Write-Host '  token hợp lệ'

  Step "Dự án $ProjectKey (tổ chức $Organization)"
  try { $c = Invoke-RestMethod -Uri "$api/components/show?component=$([uri]::EscapeDataString($ProjectKey))" -Headers $headers }
  catch {
    $list = Invoke-RestMethod -Uri "$api/components/search_projects?organization=$([uri]::EscapeDataString($Organization))&ps=50" -Headers $headers
    $keys = ($list.components | ForEach-Object key) -join ', '
    throw "Không thấy dự án $ProjectKey. Đã import repo trên SonarCloud chưa? Dự án đang có trong $Organization`: $keys. Chạy lại với -ProjectKey <khóa đúng>."
  }
  Write-Host "  tìm thấy: $($c.component.name)"

  Step 'Tắt Automatic Analysis (pipeline sẽ phân tích kèm độ phủ test)'
  try {
    Invoke-RestMethod -Method Post -Uri "$api/autoscan/activation?enable=false&projectKey=$([uri]::EscapeDataString($ProjectKey))" -Headers $headers | Out-Null
    Write-Host '  đã tắt'
  } catch {
    Write-Warning "Không tắt được qua API ($($_.Exception.Message)). Tắt tay: dự án trên SonarCloud -> Administration -> Analysis Method -> bỏ chọn Automatic Analysis."
  }

  Step "Lưu cấu hình vào GitHub $Repo"
  Set-GhSecret 'SONAR_TOKEN' $token
  & $gh variable set SONAR_ORGANIZATION --repo $Repo --body $Organization; if ($LASTEXITCODE -ne 0) { throw 'Không lưu được SONAR_ORGANIZATION' }
  & $gh variable set SONAR_PROJECT_KEY --repo $Repo --body $ProjectKey; if ($LASTEXITCODE -ne 0) { throw 'Không lưu được SONAR_PROJECT_KEY' }
  Write-Host "  variables SONAR_ORGANIZATION=$Organization, SONAR_PROJECT_KEY=$ProjectKey"
} finally {
  if ($bstr -ne [IntPtr]::Zero) { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr) }
  $token = $null; $headers = $null
}

Step 'Xong'
Write-Host "  Kết quả: https://sonarcloud.io/project/overview?id=$ProjectKey"
Write-Host '  Lần chạy CI/CD tiếp theo sẽ có bước "Bảo mật và chất lượng mã (SonarCloud)".'
