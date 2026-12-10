param(
  [string]$Exe = 'D:\summer\maxmin\tmp\PomodoroPromise.exe',
  [string]$DataFile = 'D:\summer\maxmin\tmp\pp-verify\state.json',
  [string]$ShotDir = 'D:\summer\maxmin\images\pomodoro-windows'
)

# Drives the real WPF window through the whole product flow with UI Automation,
# asserting every step, and captures the delivery screenshots.
#
# This file contains Chinese literals, therefore it MUST be saved as UTF-8 WITH BOM
# (PowerShell 5.1 mis-decodes UTF-8 without BOM). Use:
#   [System.IO.File]::WriteAllText($p, [System.IO.File]::ReadAllText($p, [System.Text.Encoding]::UTF8), (New-Object System.Text.UTF8Encoding $true))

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

function Read-PpState {
  if (-not (Test-Path $DataFile)) { return $null }
  $text = [System.IO.File]::ReadAllText($DataFile, [System.Text.Encoding]::UTF8)
  if (-not $text.Trim()) { return $null }
  return ($text | ConvertFrom-Json)
}

function Get-PpWindowsOf {
  param([int]$ProcessId)
  return Get-PpWindows -ProcessId $ProcessId
}

function Wait-Pp {
  param([int]$Ms)
  Start-Sleep -Milliseconds $Ms
}

function Show-Page {
  param($Root, [string]$NavId)
  $btn = Find-PpById $Root $NavId
  if ($null -eq $btn) { throw "nav button not found: $NavId" }
  Invoke-PpElement $btn
  Wait-Pp 400
}

Write-Output '=== 0. prepare ==='
if (Test-Path $DataFile) { Remove-Item $DataFile -Force }
if (Test-Path (Split-Path -Parent $DataFile)) { New-Item -ItemType Directory -Path (Split-Path -Parent $DataFile) -Force | Out-Null }
if (-not (Test-Path $ShotDir)) { New-Item -ItemType Directory -Path $ShotDir -Force | Out-Null }
$env:PP_DATA_FILE = $DataFile

Write-Output '=== 1. launch ==='
$proc = Start-Process -FilePath $Exe -PassThru
$deadline = (Get-Date).AddSeconds(25)
$mainHandle = [IntPtr]::Zero
$stickyHandle = [IntPtr]::Zero
while ((Get-Date) -lt $deadline) {
  Wait-Pp 400
  if ($proc.HasExited) { throw "app exited early with code $($proc.ExitCode)" }
  $wins = Get-PpWindowsOf $proc.Id
  foreach ($w in $wins) {
    if ($w.Title -eq 'PP Sticky') { $stickyHandle = $w.Handle }
    elseif ($w.Handle -ne [IntPtr]::Zero) { $mainHandle = $w.Handle }
  }
  if ($mainHandle -ne [IntPtr]::Zero -and $stickyHandle -ne [IntPtr]::Zero) { break }
}
Assert-Pp 'app launches and shows main window' ($mainHandle -ne [IntPtr]::Zero) 'no main window handle'
Assert-Pp 'app shows floating sticky window' ($stickyHandle -ne [IntPtr]::Zero) 'no sticky window handle'
if ($mainHandle -eq [IntPtr]::Zero) { Stop-Process -Id $proc.Id -Force; exit 2 }

$root = Get-PpRoot -Handle $mainHandle
Write-Output ("main window handle = " + $mainHandle + ", sticky = " + $stickyHandle)

try {

Write-Output '=== 2. list page: create activity ==='
Show-Page $root 'NavList'
Set-PpValue (Find-PpById $root 'InputActivityTitle') '客厅整洁'
Set-PpValue (Find-PpById $root 'InputActivityEstimate') '3'
Invoke-PpElement (Find-PpById $root 'BtnActivitySubmit')
Wait-Pp 600

$st = Read-PpState
Assert-Pp 'activity created (title)' ($st -ne $null -and $st.activityList.Count -eq 1 -and $st.activityList[0].title -eq '客厅整洁') ('activityList=' + $(if ($st) { $st.activityList.Count } else { 'null' }))
Assert-Pp 'activity created (estimate=3)' ($st -ne $null -and $st.activityList[0].estimate -eq 3) 'estimate mismatch'
$actId = if ($st) { $st.activityList[0].id } else { '' }

Write-Output '=== 3. list page: select + commit today (R10) ==='
Set-PpToggle (Find-PpById $root ('ChkSelect_' + $actId)) $true
Wait-Pp 300
Invoke-PpElement (Find-PpById $root 'BtnCommitToday')
Wait-Pp 600
$st = Read-PpState
Assert-Pp 'committed to today (1 entry)' ($st -ne $null -and $st.today.committed.Count -eq 1) ('committed=' + $(if ($st) { $st.today.committed.Count } else { 'null' }))
Assert-Pp 'committed entry has 3 box slots' ($st -ne $null -and $st.today.committed[0].slots.Count -eq 3) 'slot count mismatch'
Assert-Pp 'activity marked committedOn' ($st -ne $null -and $st.activityList[0].committedOn -eq $st.today.date) 'committedOn mismatch'

Write-Output '=== 4. today page: pick current activity, start timer, then void it (R14/R1) ==='
Show-Page $root 'NavToday'
Invoke-PpElement (Find-PpById $root ('BtnPick_' + $actId))
Wait-Pp 500
$st = Read-PpState
Assert-Pp 'R14 picked as the single current activity' ($st -ne $null -and $st.today.currentActivityId -eq $actId) ('currentActivityId=' + $(if ($st) { $st.today.currentActivityId } else { 'null' }))

Invoke-PpElement (Find-PpById $root 'BtnStartTimer')
Wait-Pp 900
$st = Read-PpState
Assert-Pp 'timer running' ($st -ne $null -and $st.timer.status -eq 'running') ('status=' + $(if ($st) { $st.timer.status } else { 'null' }))
Assert-Pp 'timer bound to current activity' ($st -ne $null -and $st.timer.activityId -eq $actId) 'activityId mismatch'

Invoke-PpElement (Find-PpById $root 'BtnStopTimer')
Wait-Pp 700
$st = Read-PpState
Assert-Pp 'R1 void: pomodoros NOT counted' ($st -ne $null -and $st.today.pomodorosCompleted -eq 0) ('pomodoros=' + $(if ($st) { $st.today.pomodorosCompleted } else { 'null' }))
Assert-Pp 'R1 void: voidedCount +1' ($st -ne $null -and $st.timer.voidedCount -eq 1) ('voided=' + $(if ($st) { $st.timer.voidedCount } else { 'null' }))
Assert-Pp 'R1 void: no slot marked filled' ($st -ne $null -and $st.today.committed[0].slots[0].filled -eq $false) 'a slot got filled'
$bucket25 = $false
if ($st -and $st.today.pomodorosByMinutes) {
  $bucket25 = @($st.today.pomodorosByMinutes.PSObject.Properties | Where-Object { $_.Name -eq '25' }).Count -gt 0
}
Assert-Pp 'R1 void: no minute bucket' (-not $bucket25) 'bucket 25 exists'

Write-Output '=== 5. list page: edit + delete ==='
Show-Page $root 'NavList'
Invoke-PpElement (Find-PpById $root ('BtnEdit_' + $actId))
Wait-Pp 400
Set-PpValue (Find-PpById $root 'InputActivityTitle') '客厅整洁（已改）'
Set-PpValue (Find-PpById $root 'InputActivityEstimate') '4'
Invoke-PpElement (Find-PpById $root 'BtnActivitySubmit')
Wait-Pp 600
$st = Read-PpState
Assert-Pp 'activity title edited' ($st -ne $null -and $st.activityList[0].title -eq '客厅整洁（已改）') ('title=' + $(if ($st) { $st.activityList[0].title } else { 'null' }))
Assert-Pp 'activity estimate edited' ($st -ne $null -and $st.activityList[0].estimate -eq 4) 'estimate mismatch'

Invoke-PpElement (Find-PpById $root ('BtnDelete_' + $actId))
Wait-Pp 500
Invoke-PpElement (Find-PpById $root ('BtnDelete_' + $actId))
Wait-Pp 700
$st = Read-PpState
Assert-Pp 'activity deleted' ($st -ne $null -and $st.activityList.Count -eq 0) ('count=' + $(if ($st) { $st.activityList.Count } else { 'null' }))
Assert-Pp 'committed entry removed with activity' ($st -ne $null -and $st.today.committed.Count -eq 0) 'committed not cleaned'

Write-Output '=== 6. review page: four stages (R11) ==='
Show-Page $root 'NavReview'
Invoke-PpElement (Find-PpById $root 'BtnReviewTracked')
Wait-Pp 350
Invoke-PpElement (Find-PpById $root 'BtnReviewRecorded')
Wait-Pp 350
Invoke-PpElement (Find-PpById $root 'BtnReviewProcessed')
Wait-Pp 350
Invoke-PpElement (Find-PpById $root 'BtnReviewVisualized')
Wait-Pp 600
$st = Read-PpState
Assert-Pp 'R11 record created' ($st -ne $null -and $st.records.Count -eq 1) ('records=' + $(if ($st) { $st.records.Count } else { 'null' }))
Assert-Pp 'R11 reviewed = true' ($st -ne $null -and $st.records[0].reviewed -eq $true) 'reviewed not true'
Assert-Pp 'R11 all four stages marked' ($st -ne $null -and $st.records[0].stages.tracked -and $st.records[0].stages.recorded -and $st.records[0].stages.processed -and $st.records[0].stages.visualized) 'stage flags missing'

Write-Output '=== 7. settings page: save and take effect ==='
Show-Page $root 'NavSettings'
Set-PpValue (Find-PpById $root 'InputUserName') '小夏'
Set-PpValue (Find-PpById $root 'InputPomodoroMinutes') '30'
Set-PpValue (Find-PpById $root 'InputBufferDays') '12'
Set-PpToggle (Find-PpById $root 'ChkSoundEnabled') $false
Invoke-PpElement (Find-PpById $root 'BtnSaveSettings')
Wait-Pp 700
$st = Read-PpState
Assert-Pp 'settings userName saved' ($st -ne $null -and $st.settings.userName -eq '小夏') 'userName mismatch'
Assert-Pp 'settings pomodoroMinutes saved' ($st -ne $null -and $st.settings.pomodoroMinutes -eq 30) 'pomodoroMinutes mismatch'
Assert-Pp 'settings bufferDays saved' ($st -ne $null -and $st.settings.bufferDays -eq 12) 'bufferDays mismatch'
Assert-Pp 'settings soundEnabled saved' ($st -ne $null -and $st.settings.soundEnabled -eq $false) 'soundEnabled mismatch'

Write-Output '=== 8. screenshots: four pages ==='
Show-Page $root 'NavToday'
Wait-Pp 500
Write-Output (Save-PpWindowShot -Handle $mainHandle -Path (Join-Path $ShotDir '01-today.png'))
Show-Page $root 'NavList'
Wait-Pp 500
Write-Output (Save-PpWindowShot -Handle $mainHandle -Path (Join-Path $ShotDir '02-list.png'))
Show-Page $root 'NavReview'
Wait-Pp 500
Write-Output (Save-PpWindowShot -Handle $mainHandle -Path (Join-Path $ShotDir '03-review.png'))
Show-Page $root 'NavSettings'
Wait-Pp 500
Write-Output (Save-PpWindowShot -Handle $mainHandle -Path (Join-Path $ShotDir '04-settings.png'))

Write-Output '=== 9. sticky: expanded / capsule / hover / expand ==='
$wins = Get-PpWindowsOf $proc.Id
foreach ($w in $wins) { if ($w.Title -eq 'PP Sticky') { $stickyHandle = $w.Handle } }
$r = New-Object PpWin32+RECT
[void][PpWin32]::GetWindowRect($stickyHandle, [ref]$r)
$stickyW = $r.Right - $r.Left
Assert-Pp 'sticky starts expanded (320 logical px)' ($stickyW -gt 400) ('physical=' + $stickyW)
Write-Output (Save-PpWindowShot -Handle $stickyHandle -Path (Join-Path $ShotDir '05-sticky-expanded.png'))

# drag the sticky to the left screen edge -> it must collapse into a 44px capsule
$grabX = $r.Left + 16
$grabY = $r.Top + 14
[void][PpWin32]::SetForegroundWindow($stickyHandle)
Wait-Pp 300
[void][PpWin32]::SetCursorPos($grabX, $grabY)
Wait-Pp 250
[PpWin32]::mouse_event(0x0002, 0, 0, 0, [UIntPtr]::Zero)
$steps = 24
for ($i = 1; $i -le $steps; $i++) {
  $x = [int]($grabX + (12 - $grabX) * $i / $steps)
  [void][PpWin32]::SetCursorPos($x, $grabY)
  Wait-Pp 25
}
Wait-Pp 250
[PpWin32]::mouse_event(0x0004, 0, 0, 0, [UIntPtr]::Zero)
Wait-Pp 900

[void][PpWin32]::GetWindowRect($stickyHandle, [ref]$r)
$capsuleW = $r.Right - $r.Left
$capsuleH = $r.Bottom - $r.Top
$scale = if ($stickyW -gt 0) { $stickyW / 320.0 } else { 1.0 }
$capsuleLogical = [math]::Round($capsuleW / $scale, 1)
# Capsule contract (SPEC 17): horizontal pill, visible area 210x46 DIP; the window adds
# 8px shadow margin per side = 226x62 DIP. $dpiScale converts physical pixels to real DIP
# (expanded window is 336 DIP wide), so the assertions below check the VISIBLE pill.
$dpiScale = if ($stickyW -gt 0) { $stickyW / 336.0 } else { 1.0 }
$pillLogicalW = [math]::Round($capsuleW / $dpiScale - 16, 1)
$pillLogicalH = [math]::Round($capsuleH / $dpiScale - 16, 1)
Assert-Pp 'sticky collapses to horizontal pill capsule (46 logical px tall)' ([math]::Abs($pillLogicalH - 46) -le 3) ('physical=' + $capsuleW + 'x' + $capsuleH + ' logical=' + $pillLogicalW + 'x' + $pillLogicalH + ' oldscale=' + $capsuleLogical)
Assert-Pp 'sticky capsule is a horizontal pill (>= 200 logical px wide)' ($pillLogicalW -ge 200) ('logical=' + $pillLogicalW)
Assert-Pp 'sticky snapped to screen edge' ($r.Left -le 30) ('left=' + $r.Left)

Write-Output ("capsule shot via " + (Save-PpLayeredShot -Handle $stickyHandle -Path (Join-Path $ShotDir '06-sticky-capsule.png')))

# hover preview (tooltip) over the capsule
[void][PpWin32]::SetCursorPos(($r.Left + 20), ($r.Top + 20))
Wait-Pp 1500
$desk = [System.Windows.Automation.AutomationElement]::RootElement
$tipCond = New-Object System.Windows.Automation.PropertyCondition(
  [System.Windows.Automation.AutomationElement]::ControlTypeProperty,
  [System.Windows.Automation.ControlType]::ToolTip)
$tips = $desk.FindAll([System.Windows.Automation.TreeScope]::Descendants, $tipCond)
$tipFound = $false
foreach ($t in $tips) {
  $names = $t.FindAll([System.Windows.Automation.TreeScope]::Descendants, [System.Windows.Automation.Condition]::TrueCondition)
  foreach ($n in $names) { if ($n.Current.Name) { $tipFound = $true } }
}
Assert-Pp 'sticky hover shows tooltip preview' $tipFound ('tooltip elements=' + $tips.Count)

# click the capsule -> expands again
[void][PpWin32]::SetCursorPos(($r.Left + 20), ($r.Top + 20))
[PpWin32]::mouse_event(0x0002, 0, 0, 0, [UIntPtr]::Zero)
Wait-Pp 80
[PpWin32]::mouse_event(0x0004, 0, 0, 0, [UIntPtr]::Zero)
Wait-Pp 800
[void][PpWin32]::GetWindowRect($stickyHandle, [ref]$r)
$afterW = $r.Right - $r.Left
$afterLogical = [math]::Round($afterW / $scale, 1)
Assert-Pp 'sticky expands again on click' ([math]::Abs($afterLogical - 320) -le 6) ('physical=' + $afterW + ' logical=' + $afterLogical)

Write-Output '=== 10. tray icon ==='
& powershell -NoProfile -ExecutionPolicy Bypass -File (Join-Path $PSScriptRoot 'capture-tray.ps1') -Path (Join-Path $ShotDir '07-tray.png')
Write-Output ('tray capture exit=' + $LASTEXITCODE)

Write-Output '=== 11. final state dump ==='
$st = Read-PpState
Write-Output ('records=' + $st.records.Count + ' reviewed=' + $st.records[0].reviewed + ' pomodoros=' + $st.today.pomodorosCompleted + ' voided=' + $st.timer.voidedCount)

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
