param(
  [string]$Exe = 'D:\summer\Pomodoro Promise\tmp\pp-win-publish\PomodoroPromise.exe',
  [string]$Work = 'D:\summer\Pomodoro Promise\tmp\win-sync',
  [string]$Repo = 'D:\summer\Pomodoro Promise',
  [string]$Node = 'D:\Users\summer\node.exe',
  [string]$ServerDataFile = 'D:\summer\Pomodoro Promise\tmp\sync-test\state.json'
)
. (Join-Path $PSScriptRoot 'win32.ps1')
$ErrorActionPreference = 'Continue'
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
if (-not (Test-Path $Work)) { New-Item -ItemType Directory -Path $Work -Force | Out-Null }
$env:PP_DATA_FILE = Join-Path $Work 'state4.json'
$env:PP_SYNC_FILE = Join-Path $Work 'sync4.json'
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
$cfg = [ordered]@{ pp_server = 'http://127.0.0.1:3017'; pp_token = 'pp-test-token'; autoSync = $true; intervalSeconds = 10; lastRev = 0; lastSyncAt = ''; meta = [ordered]@{}; pending = @() }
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
Start-Sleep -Seconds 12
Write-Output '=== stop server -> windows local write 45 (queued) ==='
Stop-PpServer
Invoke-PpElement (Find-PpById (Get-PpRoot $mainHandle) 'NavSettings')
Start-Sleep -Milliseconds 900
$root = Get-PpRoot $mainHandle
Set-PpValue (Find-PpById $root 'InputShortBreakMinutes') '45'
Invoke-PpElement (Find-PpById $root 'BtnSaveSettings')
Start-Sleep -Seconds 3
Write-Output ('WINDOWS_PENDING ' + (Get-Content $env:PP_SYNC_FILE -Raw -Encoding UTF8 | ConvertFrom-Json).pending.Count)
Write-Output '=== server back -> other client writes 50 with a newer clock ==='
Start-PpServer
$future = (Get-Date).AddSeconds(120).ToUniversalTime().ToString('yyyy-MM-ddTHH:mm:ss.fffZ')
& node (Join-Path $Repo 'tmp\push-change.js') settings/shortBreakMinutes 50 $future 2>&1 | ForEach-Object { Write-Output ('PUSH ' + $_) }
Write-Output '=== wait for windows retry push ==='
Start-Sleep -Seconds 18
Write-Output ('WINDOWS_PENDING_AFTER ' + (Get-Content $env:PP_SYNC_FILE -Raw -Encoding UTF8 | ConvertFrom-Json).pending.Count)
Write-Output ('WINDOWS_SYNC_STATUS ' + (Get-PpTextById (Get-PpRoot $mainHandle) 'SyncStatus'))
Write-Output ('LOCAL_SHORT_BREAK ' + (Get-Content $env:PP_DATA_FILE -Raw -Encoding UTF8 | ConvertFrom-Json).settings.shortBreakMinutes)
try { $proc.Kill() } catch { }
Write-Output 'DONE'
