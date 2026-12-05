param(
  [string]$Exe = 'D:\summer\Pomodoro Promise\tmp\pp-win-publish\PomodoroPromise.exe',
  [string]$ServerUrl = 'http://127.0.0.1:3017',
  [string]$Token = 'pp-test-token',
  [string]$Work = 'D:\summer\Pomodoro Promise\tmp\win-sync',
  [string]$Repo = 'D:\summer\Pomodoro Promise'
)

# Windows 端同步实测：拉取 -> 推送 -> 冲突裁决
# 复用 windows/tools/verify/win32.ps1 的 UI Automation 助手（零额外依赖）

. (Join-Path $PSScriptRoot 'win32.ps1')
$ErrorActionPreference = 'Continue'
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8

if (-not (Test-Path $Work)) { New-Item -ItemType Directory -Path $Work -Force | Out-Null }
$env:PP_DATA_FILE = Join-Path $Work 'state.json'
$env:PP_SYNC_FILE = Join-Path $Work 'sync.json'

function Write-Sidecar {
  param([int]$LastRev = 0)
  $cfg = [ordered]@{
    pp_server = $ServerUrl
    pp_token = $Token
    autoSync = $true
    intervalSeconds = 10
    lastRev = $LastRev
    lastSyncAt = ''
    meta = [ordered]@{}
    pending = @()
  }
  [System.IO.File]::WriteAllText($env:PP_SYNC_FILE, ($cfg | ConvertTo-Json -Depth 6), (New-Object System.Text.UTF8Encoding $false))
}

function Get-Sidecar {
  if (-not (Test-Path $env:PP_SYNC_FILE)) { return $null }
  return (Get-Content $env:PP_SYNC_FILE -Raw -Encoding UTF8 | ConvertFrom-Json)
}

function Get-LocalState {
  if (-not (Test-Path $env:PP_DATA_FILE)) { return $null }
  $raw = Get-Content $env:PP_DATA_FILE -Raw -Encoding UTF8
  if (-not $raw.Trim()) { return $null }
  return ($raw | ConvertFrom-Json)
}

function Get-ServerState {
  $res = Invoke-WebRequest -Uri ($ServerUrl + '/api/state') -Headers @{ Authorization = 'Bearer ' + $Token } -UseBasicParsing
  return ($res.Content | ConvertFrom-Json)
}

Write-Output '=== 1. sidecar + launch ==='
Write-Sidecar 0
if (Test-Path $env:PP_DATA_FILE) { Remove-Item $env:PP_DATA_FILE -Force }
$proc = Start-Process -FilePath $Exe -PassThru
$deadline = (Get-Date).AddSeconds(30)
$mainHandle = [IntPtr]::Zero
while ((Get-Date) -lt $deadline) {
  Start-Sleep -Milliseconds 500
  if ($proc.HasExited) { throw ('app exited early: ' + $proc.ExitCode) }
  foreach ($w in (Get-PpWindows -ProcessId $proc.Id)) {
    if ($w.Title -like '番茄承诺*') { $mainHandle = $w.Handle }
  }
  if ($mainHandle -ne [IntPtr]::Zero) { break }
}
if ($mainHandle -eq [IntPtr]::Zero) { throw 'main window not found' }
$root = Get-PpRoot $mainHandle
Write-Output ('WINDOW_FOUND ' + $mainHandle)

Write-Output '=== 2. wait for incremental pull (windows <- android) ==='
Start-Sleep -Seconds 14
$side = Get-Sidecar
$local = Get-LocalState
$server = Get-ServerState
Write-Output ('SERVER_POMODORO_MINUTES ' + $server.state.settings.pomodoroMinutes)
Write-Output ('LOCAL_POMODORO_MINUTES ' + $local.settings.pomodoroMinutes)
Write-Output ('SIDECAR_LAST_REV ' + $side.lastRev)
Write-Output ('SIDECAR_LAST_SYNC_AT ' + $side.lastSyncAt)

Write-Output '=== 3. windows write: shortBreakMinutes -> 9 ==='
Invoke-PpElement (Find-PpById $root 'NavSettings')
Start-Sleep -Milliseconds 900
$root = Get-PpRoot $mainHandle
Set-PpValue (Find-PpById $root 'InputShortBreakMinutes') '9'
Invoke-PpElement (Find-PpById $root 'BtnSaveSettings')
Start-Sleep -Seconds 4
$server = Get-ServerState
Write-Output ('SERVER_SHORT_BREAK ' + $server.state.settings.shortBreakMinutes)

Write-Output '=== 4. android sees it by its own poll (android <- windows) ==='
Start-Sleep -Seconds 12
& node (Join-Path $Repo 'android\tools\verify\ui.js') get et_short_break 2>&1 | ForEach-Object { Write-Output ('ANDROID ' + $_) }

Write-Output '=== 5. conflict: same field, windows writes older timestamp ==='
# 等一次同步刚发生，把窗口拉长到 ~10 秒
$before = (Get-Sidecar).lastSyncAt
while ((Get-Sidecar).lastSyncAt -eq $before) { Start-Sleep -Milliseconds 300 }
Start-Sleep -Milliseconds 200
Invoke-PpElement (Find-PpById (Get-PpRoot $mainHandle) 'NavSettings')
Start-Sleep -Milliseconds 900
$root = Get-PpRoot $mainHandle
Set-PpValue (Find-PpById $root 'InputShortBreakMinutes') '13'
Invoke-PpElement (Find-PpById $root 'BtnSaveSettings')
# 立刻让安卓端改同一个字段（时间戳更新 -> 服务端保留安卓的值，windows 的改动被覆盖）
& node (Join-Path $Repo 'android\tools\verify\ui.js') set et_short_break 11 btn_save_settings 2>&1 | ForEach-Object { Write-Output ('ANDROID ' + $_) }
Start-Sleep -Seconds 16
$server = Get-ServerState
$local = Get-LocalState
$side = Get-Sidecar
Write-Output ('SERVER_SHORT_BREAK_AFTER_CONFLICT ' + $server.state.settings.shortBreakMinutes)
Write-Output ('LOCAL_SHORT_BREAK_AFTER_CONFLICT ' + $local.settings.shortBreakMinutes)
Write-Output ('SERVER_CONFLICT_COUNT ' + $server.state.sync.conflicts.Count)
foreach ($c in $server.state.sync.conflicts) {
  Write-Output ('CONFLICT ' + $c.path + ' | ' + $c.field + ' | serverTs=' + $c.serverTs + ' | clientTs=' + $c.clientTs)
}
$statusText = Get-PpTextById (Get-PpRoot $mainHandle) 'StatusMessage'
Write-Output ('WINDOWS_STATUS_MESSAGE ' + $statusText)

Write-Output '=== 6. cleanup ==='
try { $proc.Kill() } catch { }
Write-Output 'DONE'
