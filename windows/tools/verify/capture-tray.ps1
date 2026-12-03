param(
  [Parameter(Mandatory=$true)][string]$Path,
  [string]$Match = 'Pomodoro'
)

# Captures ONLY the app's own tray icon.
#
# On Windows 11 a freshly added tray icon lives in the "hidden icons" overflow,
# and the notification area exposes neither UIA elements nor a classic toolbar.
# So: open the overflow flyout, locate OUR icon through UI Automation, and copy
# exactly its bounding rectangle. Nothing else on screen is ever captured.

. (Join-Path $PSScriptRoot 'win32.ps1')
$ErrorActionPreference = 'Stop'

function Find-TrayButton {
  $root = [System.Windows.Automation.AutomationElement]::RootElement
  $cond = New-Object System.Windows.Automation.PropertyCondition(
    [System.Windows.Automation.AutomationElement]::ControlTypeProperty,
    [System.Windows.Automation.ControlType]::Button)
  $buttons = $root.FindAll([System.Windows.Automation.TreeScope]::Descendants, $cond)
  $best = $null
  $bestArea = [double]::MaxValue
  foreach ($b in $buttons) {
    $n = $b.Current.Name
    if ($n -notlike ('*' + $Match + '*')) { continue }
    if ($n -like '*.js' -or $n -like '*.json' -or $n -like '*.xml' -or $n -like '*.zip') { continue }
    $r = $b.Current.BoundingRectangle
    if ($r.Width -le 0 -or $r.Height -le 0) { continue }
    if ($r.Width -gt 90 -or $r.Height -gt 90) { continue }
    if ($r.Y -lt 900) { continue }
    $area = $r.Width * $r.Height
    if ($area -lt $bestArea) { $bestArea = $area; $best = $r }
  }
  return $best
}

function Get-NotificationRect {
  $taskbar = [PpWin32]::FindWindow('Shell_TrayWnd', $null)
  if ($taskbar -eq [IntPtr]::Zero) { return $null }
  $notify = [PpWin32]::FindWindowEx($taskbar, [IntPtr]::Zero, 'TrayNotifyWnd', $null)
  if ($notify -eq [IntPtr]::Zero) { return $null }
  $r = New-Object PpWin32+RECT
  if (-not [PpWin32]::GetWindowRect($notify, [ref]$r)) { return $null }
  return $r
}

$rect = Find-TrayButton
$opened = $false

if ($null -eq $rect) {
  $notify = Get-NotificationRect
  if ($null -eq $notify) {
    Write-Output 'TRAY_ICON_NOT_FOUND'
    exit 3
  }
  # open the "hidden icons" flyout: the chevron sits at the left edge of the notification area
  $cx = $notify.Left + 11
  $cy = $notify.Top + [int]($notify.Bottom - $notify.Top) / 2
  [void][PpWin32]::SetCursorPos($cx, $cy)
  Start-Sleep -Milliseconds 400
  [PpWin32]::mouse_event(0x0002, 0, 0, 0, [UIntPtr]::Zero)
  Start-Sleep -Milliseconds 120
  [PpWin32]::mouse_event(0x0004, 0, 0, 0, [UIntPtr]::Zero)
  Start-Sleep -Seconds 2
  $opened = $true
  $rect = Find-TrayButton
}

if ($null -eq $rect) {
  Write-Output 'TRAY_ICON_NOT_FOUND'
  exit 3
}

$x = [int][math]::Floor($rect.X)
$y = [int][math]::Floor($rect.Y)
$w = [int][math]::Ceiling($rect.Width)
$h = [int][math]::Ceiling($rect.Height)

$bmp = New-Object System.Drawing.Bitmap $w, $h
$g = [System.Drawing.Graphics]::FromImage($bmp)
$g.CopyFromScreen($x, $y, 0, 0, (New-Object System.Drawing.Size $w, $h))
$g.Dispose()
$dir = Split-Path -Parent $Path
if ($dir -and -not (Test-Path $dir)) { New-Item -ItemType Directory -Path $dir -Force | Out-Null }
$bmp.Save($Path, [System.Drawing.Imaging.ImageFormat]::Png)
$bmp.Dispose()
Write-Output ("TRAY_ICON_OK {0} ({1}x{2} at {3},{4}) overflowOpened={5}" -f $Path, $w, $h, $x, $y, $opened)

if ($opened) {
  # close the flyout again so it does not stay on the user's screen
  [void][PpWin32]::SetCursorPos(600, 400)
  [PpWin32]::mouse_event(0x0002, 0, 0, 0, [UIntPtr]::Zero)
  Start-Sleep -Milliseconds 100
  [PpWin32]::mouse_event(0x0004, 0, 0, 0, [UIntPtr]::Zero)
  Start-Sleep -Milliseconds 400
}
exit 0
