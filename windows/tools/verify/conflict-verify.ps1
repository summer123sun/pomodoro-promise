param(
  [string]$ServerUrl = 'http://127.0.0.1:3017',
  [string]$Token = 'pp-test-token',
  [string]$Exe = 'D:\summer\Pomodoro Promise\windows\src\PomodoroPromise.App\bin\Release\net10.0-windows\win-x64\PomodoroPromise.exe',
  [string]$Work = 'D:\summer\Pomodoro Promise\tmp\win-sync',
  [string]$Repo = 'D:\summer\Pomodoro Promise',
  [string]$ServerDataFile = 'D:\summer\Pomodoro Promise\tmp\sync-test\state.json'
)

# 冲突裁决实测：
#   A. 协议层：带「更早时间戳」的客户端推入 -> 服务端保留较新值并记录冲突
#   B. 端到端：服务端不可达时两端各自改同一字段，恢复后按时间戳裁决

. (Join-Path $PSScriptRoot 'win32.ps1')
$ErrorActionPreference = 'Continue'
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8

if (-not (Test-Path $Work)) { New-Item -ItemType Directory -Path $Work -Force | Out-Null }
$env:PP_DATA_FILE = Join-Path $Work 'state.json'
$env:PP_SYNC_FILE = Join-Path $Work 'sync.json'

function Stop-PpServer {
  $procs = Get-CimInstance Win32_Process -Filter "Name='node.exe'" | Where-Object { $_.CommandLine -like '*server*index.js*' }
  foreach ($p in $procs) { Stop-Process -Id $p.ProcessId -Force -ErrorAction SilentlyContinue }
  Write-Output ('SERVER_STOPPED ' + $procs.Count)
}
function Start-PpServer {
  $env:PP_DATA_FILE = $ServerDataFile
  $env:PP_HOST = '0.0.0.0'
  $env:PP_PORT = '3017'
  $env:PP_TOKEN = $Token
  Start-Process -FilePath 'node' -ArgumentList (Join-Path $Repo 'server\index.js') -WindowStyle Hidden | Out-Null
  Start-Sleep -Seconds 3
  Write-Output 'SERVER_STARTED'
}
function Get-ServerState {
  $res = Invoke-WebRequest -Uri ($ServerUrl + '/api/state') -Headers @{ Authorization = 'Bearer ' + $Token } -UseBasicParsing
  return ($res.Content | ConvertFrom-Json)
}

Write-Output '=== A. protocol-level conflict (client with an older clock) ==='
$server = Get-ServerState
Write-Output ('SERVER_SHORT_BREAK_BEFORE ' + $server.state.settings.shortBreakMinutes)
$before = $server.state.settings.shortBreakMinutes
$old = '2000-01-01T00:00:00.000Z'
$body = @{
  baseRev = $server.state.sync.rev
  changes = @(@{
    path = 'settings/shortBreakMinutes'
    value = @{ shortBreakMinutes = 66 }
    updatedAt = $old
    fieldUpdatedAt = @{ shortBreakMinutes = $old }
  })
} | ConvertTo-Json -Depth 8
$res = Invoke-WebRequest -Uri ($ServerUrl + '/api/sync/push') -Method POST -ContentType 'application/json' -Headers @{ Authorization = 'Bearer ' + $Token } -Body $body -UseBasicParsing
$push = ($res.Content | ConvertFrom-Json)
Write-Output ('PUSH_CONFLICT_COUNT ' + $push.conflicts.Count)
foreach ($c in $push.conflicts) { Write-Output ('PUSH_CONFLICT ' + $c.path + ' | ' + $c.field + ' | serverTs=' + $c.serverTs + ' | clientTs=' + $c.clientTs) }
Write-Output ('SERVER_SHORT_BREAK_AFTER ' + $push.state.settings.shortBreakMinutes)
Write-Output ('SERVER_CONFLICT_LOG_COUNT ' + $push.state.sync.conflicts.Count)

Write-Output '=== B. end-to-end: server down -> both ends edit same field -> reconnect ==='
Stop-PpServer
Start-Sleep -Seconds 2
$cfg = [ordered]@{
  pp_server = $ServerUrl; pp_token = $Token; autoSync = $true; intervalSeconds = 10
  lastRev = 0; lastSyncAt = ''; meta = [ordered]@{}; pending = @()
}
[System.IO.File]::WriteAllText($env:PP_SYNC_FILE, ($cfg | ConvertTo-Json -Depth 6), (New-Object System.Text.UTF8Encoding $false))
if (Test-Path $env:PP_DATA_FILE) { Remove-Item $env:PP_DATA_FILE -Force }
$proc = Start-Process -FilePath $Exe -PassThru
$deadline = (Get-Date).AddSeconds(30)
$mainHandle = [IntPtr]::Zero
while ((Get-Date) -lt $deadline) {
  Start-Sleep -Milliseconds 500
  foreach ($w in (Get-PpWindows -ProcessId $proc.Id)) { if ($w.Title -like '番茄承诺*') { $mainHandle = $w.Handle } }
  if ($mainHandle -ne [IntPtr]::Zero) { break }
}
if ($mainHandle -eq [IntPtr]::Zero) { throw 'main window not found' }
Start-Sleep -Seconds 3
# 桌面端改同一字段（服务端不可达 -> 进待推送队列）
Invoke-PpElement (Find-PpById (Get-PpRoot $mainHandle) 'NavSettings')
Start-Sleep -Milliseconds 900
$root = Get-PpRoot $mainHandle
Set-PpValue (Find-PpById $root 'InputShortBreakMinutes') '44'
Invoke-PpElement (Find-PpById $root 'BtnSaveSettings')
Start-Sleep -Seconds 3
$side = Get-Content $env:PP_SYNC_FILE -Raw -Encoding UTF8 | ConvertFrom-Json
Write-Output ('WINDOWS_PENDING_COUNT ' + $side.pending.Count)
# 手机端改同一字段（服务端同样不可达 -> ��队；时间戳更晚）
& node (Join-Path $Repo 'android\tools\verify\ui.js') set et_short_break 33 btn_save_settings 2>&1 | ForEach-Object { Write-Output ('ANDROID ' + $_) }
Write-Output '--- reconnect ---'
Start-PpServer
Start-Sleep -Seconds 20
$server = Get-ServerState
$local = Get-Content $env:PP_DATA_FILE -Raw -Encoding UTF8 | ConvertFrom-Json
Write-Output ('SERVER_SHORT_BREAK_FINAL ' + $server.state.settings.shortBreakMinutes)
Write-Output ('LOCAL_SHORT_BREAK_FINAL ' + $local.settings.shortBreakMinutes)
Write-Output ('SERVER_CONFLICTS_FINAL ' + $server.state.sync.conflicts.Count)
foreach ($c in $server.state.sync.conflicts) { Write-Output ('CONFLICT ' + $c.path + ' | ' + $c.field + ' | serverTs=' + $c.serverTs + ' | clientTs=' + $c.clientTs) }
$side2 = Get-Content $env:PP_SYNC_FILE -Raw -Encoding UTF8 | ConvertFrom-Json
Write-Output ('WINDOWS_PENDING_AFTER ' + $side2.pending.Count)
Write-Output ('WINDOWS_STATUS ' + (Get-PpTextById (Get-PpRoot $mainHandle) 'StatusMessage'))
try { $proc.Kill() } catch { }
Write-Output 'DONE'
