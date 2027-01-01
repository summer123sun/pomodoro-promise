param(
  [string]$Exe = 'D:\summer\Pomodoro Promise\windows\src\PomodoroPromise.App\bin\Release\net10.0-windows\win-x64\publish\PomodoroPromise.exe',
  [string]$DataFile = 'D:\summer\Pomodoro Promise\tmp\corrupt-verify\state.json',
  [string]$ShotDir = 'D:\summer\Pomodoro Promise\tmp\corrupt-verify\shots'
)

# SPEC 13.3 destructive check: write invalid JSON into state.json, start the app and
# assert that the corrupt backup file exists AND the UI really shows the notice
# (element AutomationId = CorruptNotice). Also captures the main window screenshot.
#
# This file contains Chinese literals, therefore it MUST be saved as UTF-8 WITH BOM
# (PowerShell 5.1 mis-decodes UTF-8 without BOM).

. (Join-Path $PSScriptRoot 'win32.ps1')
$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8

$script:Fails = New-Object System.Collections.ArrayList

function Assert-Pp {
  param([string]$Name, [bool]$Ok, [string]$Detail)
  if ($Ok) { Write-Output ("PASS  " + $Name) }
  else {
    [void]$script:Fails.Add($Name + ' :: ' + $Detail)
    Write-Output ("FAIL  " + $Name + ' :: ' + $Detail)
  }
}

Write-Output '=== 0. prepare: write invalid JSON into state.json ==='
$dir = Split-Path -Parent $DataFile
if ($dir -and -not (Test-Path $dir)) { New-Item -ItemType Directory -Path $dir -Force | Out-Null }
Get-ChildItem -Path $dir -Filter 'state.json.corrupt-*' -ErrorAction SilentlyContinue | Remove-Item -Force -ErrorAction SilentlyContinue
if (Test-Path $DataFile) { Remove-Item $DataFile -Force }
[System.IO.File]::WriteAllText($DataFile, '{ this is not valid json ', (New-Object System.Text.UTF8Encoding $false))
Write-Output ('corrupt file written: ' + $DataFile)
if (-not (Test-Path $ShotDir)) { New-Item -ItemType Directory -Path $ShotDir -Force | Out-Null }
$env:PP_DATA_FILE = $DataFile

Write-Output '=== 1. launch ==='
$proc = Start-Process -FilePath $Exe -PassThru
$deadline = (Get-Date).AddSeconds(25)
$mainHandle = [IntPtr]::Zero
while ((Get-Date) -lt $deadline) {
  Start-Sleep -Milliseconds 400
  if ($proc.HasExited) { throw "app exited early with code $($proc.ExitCode)" }
  foreach ($w in (Get-PpWindows -ProcessId $proc.Id)) {
    if ($w.Title -ne 'PP Sticky' -and $w.Handle -ne [IntPtr]::Zero) { $mainHandle = $w.Handle }
  }
  if ($mainHandle -ne [IntPtr]::Zero) { break }
}
Assert-Pp 'app launches with corrupt state file' ($mainHandle -ne [IntPtr]::Zero) 'no main window handle'
if ($mainHandle -eq [IntPtr]::Zero) { Stop-Process -Id $proc.Id -Force; exit 2 }
Start-Sleep -Milliseconds 800

try {
Write-Output '=== 2. corrupt backup file on disk ==='
$backups = @(Get-ChildItem -Path $dir -Filter 'state.json.corrupt-*' -ErrorAction SilentlyContinue)
Assert-Pp 'corrupt backup file exists (state.json.corrupt-<epochMs>)' ($backups.Count -ge 1) ('count=' + $backups.Count)
if ($backups.Count -ge 1) { Write-Output ('backup: ' + $backups[0].FullName) }

Write-Output '=== 3. UI notice ==='
$root = Get-PpRoot -Handle $mainHandle
$notice = Find-PpById $root 'CorruptNotice'
Assert-Pp 'UI shows the corrupt notice element (AutomationId=CorruptNotice)' ($null -ne $notice) 'element not found in UI Automation tree'
$text = ''
if ($null -ne $notice) {
  $text = $notice.Current.Name
  Write-Output ('notice text: ' + $text)
  Assert-Pp 'notice text mentions 状态文件损坏' ($text -like '*状态文件损坏*') ('text=' + $text)
  Assert-Pp 'notice text contains the backup path' ($text -like ('*' + $backups[0].Name + '*')) ('text=' + $text)
  Assert-Pp 'notice element is on screen (not offscreen)' (-not $notice.Current.IsOffscreen) 'element is offscreen'
}

Write-Output '=== 4. screenshot ==='
Write-Output (Save-PpWindowShot -Handle $mainHandle -Path (Join-Path $ShotDir 'corrupt-notice.png'))
}
finally {
  if (-not $proc.HasExited) { Stop-Process -Id $proc.Id -Force -ErrorAction SilentlyContinue }
}

Write-Output ''
if ($script:Fails.Count -eq 0) {
  Write-Output 'VERIFY_RESULT ALL_PASS'
  exit 0
}
Write-Output ('VERIFY_RESULT FAILED ' + $script:Fails.Count)
foreach ($f in $script:Fails) { Write-Output ('  - ' + $f) }
exit 1
