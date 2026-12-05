param(
  [string]$Exe = 'D:\summer\Pomodoro Promise\tmp\pp-win-publish\PomodoroPromise.exe',
  [string]$Work = 'D:\summer\Pomodoro Promise\tmp\win-sync3',
  [string]$Repo = 'D:\summer\Pomodoro Promise',
  [string]$Node = 'D:\Users\summer\node.exe',
  [string]$ServerDataFile = 'D:\summer\Pomodoro Promise\tmp\sync-test\state.json'
)
. (Join-Path $Repo 'windows\tools\verify\win32.ps1')
$ErrorActionPreference = 'Continue'
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
if (-not (Test-Path $Work)) { New-Item -ItemType Directory -Path $Work -Force | Out-Null }
$env:PP_DATA_FILE = Join-Path $Work 'state.json'
$env:PP_SYNC_FILE = Join-Path $Work 'sync.json'

function Stop-PpServer {
  Get-CimInstance Win32_Process -Filter "Name='node.exe'" | Where-Object { $_.CommandLine -like '*server*index.js*' } | ForEach-Object { Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue }
  Start-Sleep -Seconds 2
}
function Start-PpServer {
  $psi = New-Object System.Diagnostics.ProcessStartInfo
  $psi.FileName = $Node
  $psi.Arguments = '"' + (Join-Path $Repo 'server\index.js') + '"'
  $psi.UseShellExecute = $false
  $psi.CreateNoWindow = $true
  $psi.EnvironmentVariables['PP_DATA_FILE'] = $ServerDataFile
  $psi.EnvironmentVariables['PP_HOST'] = '0.0.0.0'
  $psi.EnvironmentVariables['PP_PORT'] = '3017'
  $psi.EnvironmentVariables['PP_TOKEN'] = 'pp-test-token'
  [System.Diagnostics.Process]::Start($psi) | Out-Null
  Start-Sleep -Seconds 3
}

# 关键：关闭自动同步（定时/启动/获得焦点都不触发），保证「立即同步」是唯一的同步触发点
$cfg = [ordered]@{ pp_server = 'http://127.0.0.1:3017'; pp_token = 'pp-test-token'; autoSync = $false; intervalSeconds = 3600; lastRev = 0; lastSyncAt = ''; meta = [ordered]@{}; pending = @() }
[System.IO.File]::WriteAllText($env:PP_SYNC_FILE, ($cfg | ConvertTo-Json -Depth 6), (New-Object System.Text.UTF8Encoding $false))
if (Test-Path $env:PP_DATA_FILE) { Remove-Item $env:PP_DATA_FILE -Force }

Write-Output '=== 0. 停服务端（让本地写入进入待推送队列）==='
Stop-PpServer

$proc = Start-Process -FilePath $Exe -PassThru
$deadline = (Get-Date).AddSeconds(40)
$mainHandle = [IntPtr]::Zero
while ((Get-Date) -lt $deadline) {
  Start-Sleep -Milliseconds 500
  foreach ($w in (Get-PpWindows -ProcessId $proc.Id)) { if ($w.Title -like '番茄承诺*') { $mainHandle = $w.Handle } }
  if ($mainHandle -ne [IntPtr]::Zero) { break }
}
if ($mainHandle -eq [IntPtr]::Zero) { throw 'main window not found' }
Start-Sleep -Seconds 4
Write-Output ('WINDOW_FOUND ' + $mainHandle)

Write-Output '=== 1. 离线下改短休息=45（进入待推送队列）==='
Invoke-PpElement (Find-PpById (Get-PpRoot $mainHandle) 'NavSettings')
Start-Sleep -Milliseconds 1200
$root = Get-PpRoot $mainHandle
Set-PpValue (Find-PpById $root 'InputShortBreakMinutes') '45'
Invoke-PpElement (Find-PpById (Get-PpRoot $mainHandle) 'BtnSaveSettings')
Start-Sleep -Seconds 3
$pending = (Get-Content $env:PP_SYNC_FILE -Raw -Encoding UTF8 | ConvertFrom-Json).pending.Count
Write-Output ('WINDOWS_PENDING ' + $pending)
Write-Output ('LOCAL_SHORT_BREAK_OFFLINE ' + (Get-Content $env:PP_DATA_FILE -Raw -Encoding UTF8 | ConvertFrom-Json).settings.shortBreakMinutes)

Write-Output '=== 2. 服务端起来，另一个客户端用更新时钟写入 50 ==='
Start-PpServer
$future = (Get-Date).AddSeconds(300).ToUniversalTime().ToString('yyyy-MM-ddTHH:mm:ss.fffZ')
& $Node (Join-Path $Repo 'tmp\push-change.js') settings/shortBreakMinutes 50 $future 2>&1 | ForEach-Object { Write-Output ('PUSH ' + $_) }

Write-Output '=== 3. 点「立即同步」-> 推送本地改动 -> 触发冲突提示 ==='
Invoke-PpElement (Find-PpById (Get-PpRoot $mainHandle) 'BtnSyncNow')
$hit = ''
for ($i = 0; $i -lt 40; $i++) {
  Start-Sleep -Milliseconds 250
  $s = Get-PpTextById (Get-PpRoot $mainHandle) 'SyncStatus'
  if ($s -match '\u8986\u76d6' -or $s -match 'conflict' -or $s -match '\u62d2\u7edd') {
    $hit = $s
    Write-Output ('NOTICE_FOUND_AT_MS ' + ($i * 250) + ' :: ' + $s)
    break
  }
}
if ($hit -eq '') { Write-Output ('NOTICE_NOT_FOUND last=' + (Get-PpTextById (Get-PpRoot $mainHandle) 'SyncStatus')) }
$status = $hit
$local = (Get-Content $env:PP_DATA_FILE -Raw -Encoding UTF8 | ConvertFrom-Json).settings.shortBreakMinutes
Write-Output ('LOCAL_SHORT_BREAK_AFTER ' + $local)
$shot = 'D:\summer\maxmin\images\pomodoro-windows\08-sync-conflict-notice.png'
Write-Output ('SHOT ' + (Save-PpWindowShot -Handle $mainHandle -Path $shot))
try { $proc.Kill() } catch { }
Write-Output 'DONE'
