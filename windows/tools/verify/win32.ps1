# Shared helpers for the Windows-client verification scripts.
# ASCII-only on purpose: PowerShell 5.1 mis-decodes UTF-8 without BOM.
# Dot-source this file:  . (Join-Path $PSScriptRoot 'win32.ps1')

Add-Type -AssemblyName System.Drawing
Add-Type -AssemblyName UIAutomationClient
Add-Type -AssemblyName UIAutomationTypes

if (-not ('PpWin32' -as [type])) {
Add-Type @"
using System;
using System.Text;
using System.Runtime.InteropServices;
public class PpWin32 {
  [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr hWnd, out RECT lpRect);
  [DllImport("user32.dll")] public static extern bool PrintWindow(IntPtr hWnd, IntPtr hdcBlt, uint nFlags);
  [DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr hWnd);
  [DllImport("user32.dll")] public static extern bool ShowWindow(IntPtr hWnd, int nCmdShow);
  [DllImport("user32.dll")] public static extern bool IsWindowVisible(IntPtr hWnd);
  [DllImport("user32.dll")] public static extern int GetWindowTextLength(IntPtr hWnd);
  [DllImport("user32.dll", CharSet=CharSet.Unicode)] public static extern int GetWindowText(IntPtr hWnd, StringBuilder s, int n);
  public delegate bool EnumWindowsProc(IntPtr hWnd, IntPtr lParam);
  [DllImport("user32.dll")] public static extern bool EnumWindows(EnumWindowsProc cb, IntPtr lParam);
  [DllImport("user32.dll")] public static extern uint GetWindowThreadProcessId(IntPtr hWnd, out uint pid);
  [DllImport("user32.dll")] public static extern bool SetCursorPos(int X, int Y);
  [DllImport("user32.dll", CharSet=CharSet.Unicode)] public static extern IntPtr FindWindow(string cls, string win);
  [DllImport("user32.dll", CharSet=CharSet.Unicode)] public static extern IntPtr FindWindowEx(IntPtr parent, IntPtr childAfter, string cls, string win);
  [DllImport("user32.dll")] public static extern void mouse_event(uint dwFlags, int dx, int dy, uint dwData, UIntPtr dwExtraInfo);
  [DllImport("user32.dll")] public static extern bool GetCursorPos(out POINT lpPoint);
  [StructLayout(LayoutKind.Sequential)]
  public struct POINT { public int X, Y; }
  [StructLayout(LayoutKind.Sequential)]
  public struct RECT { public int Left, Top, Right, Bottom; }
}
"@
}

function Get-PpWindows {
  param([int]$ProcessId)
  $found = New-Object System.Collections.ArrayList
  $cb = [PpWin32+EnumWindowsProc]{
    param($h, $l)
    $pid2 = 0
    [void][PpWin32]::GetWindowThreadProcessId($h, [ref]$pid2)
    if ($pid2 -eq $ProcessId -and [PpWin32]::IsWindowVisible($h)) {
      $len = [PpWin32]::GetWindowTextLength($h)
      $sb = New-Object System.Text.StringBuilder (($len + 1))
      [void][PpWin32]::GetWindowText($h, $sb, $sb.Capacity)
      [void]$found.Add([pscustomobject]@{ Handle = $h; Title = $sb.ToString() })
    }
    return $true
  }
  [void][PpWin32]::EnumWindows($cb, [IntPtr]::Zero)
  return $found
}

# Window-only capture: the target window paints itself into the bitmap.
# Never grabs the whole screen, so no other window can leak into the picture.
function Save-PpWindowShot {
  param([IntPtr]$Handle, [string]$Path)
  $r = New-Object PpWin32+RECT
  [void][PpWin32]::GetWindowRect($Handle, [ref]$r)
  $w = $r.Right - $r.Left
  $h = $r.Bottom - $r.Top
  if ($w -le 0 -or $h -le 0) { throw "bad window rect" }
  $bmp = New-Object System.Drawing.Bitmap $w, $h
  $g = [System.Drawing.Graphics]::FromImage($bmp)
  $hdc = $g.GetHdc()
  $ok = [PpWin32]::PrintWindow($Handle, $hdc, 2)
  $g.ReleaseHdc($hdc)
  $g.Dispose()
  if (-not $ok) { $bmp.Dispose(); throw "PrintWindow failed" }
  $dir = Split-Path -Parent $Path
  if ($dir -and -not (Test-Path $dir)) { New-Item -ItemType Directory -Path $dir -Force | Out-Null }
  $bmp.Save($Path, [System.Drawing.Imaging.ImageFormat]::Png)
  $bmp.Dispose()
  return ("{0} ({1}x{2})" -f $Path, $w, $h)
}

# Fallback for layered/transparent windows whose PrintWindow comes back blank:
# crop exactly the window rectangle from the screen bitmap (safe for TopMost windows).
function Save-PpScreenRegion {
  param([IntPtr]$Handle, [string]$Path)
  $r = New-Object PpWin32+RECT
  [void][PpWin32]::GetWindowRect($Handle, [ref]$r)
  $w = $r.Right - $r.Left
  $h = $r.Bottom - $r.Top
  if ($w -le 0 -or $h -le 0) { throw "bad window rect" }
  $bmp = New-Object System.Drawing.Bitmap $w, $h
  $g = [System.Drawing.Graphics]::FromImage($bmp)
  $g.CopyFromScreen($r.Left, $r.Top, 0, 0, (New-Object System.Drawing.Size $w, $h))
  $g.Dispose()
  $dir = Split-Path -Parent $Path
  if ($dir -and -not (Test-Path $dir)) { New-Item -ItemType Directory -Path $dir -Force | Out-Null }
  $bmp.Save($Path, [System.Drawing.Imaging.ImageFormat]::Png)
  $bmp.Dispose()
  return ("{0} ({1}x{2})" -f $Path, $w, $h)
}

# Capture a window that may be a layered/transparent window:
# try PrintWindow first (renders only this window, transparent corners stay transparent),
# and fall back to a screen-region crop only when PrintWindow comes back blank.
function Save-PpLayeredShot {
  param([IntPtr]$Handle, [string]$Path)
  $r = New-Object PpWin32+RECT
  [void][PpWin32]::GetWindowRect($Handle, [ref]$r)
  $w = $r.Right - $r.Left
  $h = $r.Bottom - $r.Top
  if ($w -le 0 -or $h -le 0) { throw "bad window rect" }

  $bmp = New-Object System.Drawing.Bitmap $w, $h
  $g = [System.Drawing.Graphics]::FromImage($bmp)
  $hdc = $g.GetHdc()
  $ok = [PpWin32]::PrintWindow($Handle, $hdc, 2)
  $g.ReleaseHdc($hdc)
  $g.Dispose()

  $blank = $true
  if ($ok) {
    $first = $bmp.GetPixel(0, 0).ToArgb()
    for ($y = 0; $y -lt $h -and $blank; $y += 3) {
      for ($x = 0; $x -lt $w; $x += 3) {
        if ($bmp.GetPixel($x, $y).ToArgb() -ne $first) { $blank = $false; break }
      }
    }
  }

  if ($ok -and -not $blank) {
    Save-Bitmap $bmp $Path
    return "printwindow"
  }

  $bmp.Dispose()
  Save-PpScreenRegion -Handle $Handle -Path $Path | Out-Null
  return "screenregion"
}

function Save-Bitmap {
  param([System.Drawing.Bitmap]$Bitmap, [string]$Path)
  $dir = Split-Path -Parent $Path
  if ($dir -and -not (Test-Path $dir)) { New-Item -ItemType Directory -Path $dir -Force | Out-Null }
  $Bitmap.Save($Path, [System.Drawing.Imaging.ImageFormat]::Png)
  $Bitmap.Dispose()
}

function Get-PpRoot {
  param([IntPtr]$Handle)
  return [System.Windows.Automation.AutomationElement]::FromHandle($Handle)
}

function Find-PpById {
  param($Root, [string]$AutomationId)
  $cond = New-Object System.Windows.Automation.PropertyCondition(
    [System.Windows.Automation.AutomationElement]::AutomationIdProperty, $AutomationId)
  return $Root.FindFirst([System.Windows.Automation.TreeScope]::Descendants, $cond)
}

function Invoke-PpElement {
  param($Element)
  if ($null -eq $Element) { throw "element not found" }
  $pattern = $Element.GetCurrentPattern([System.Windows.Automation.InvokePattern]::Pattern)
  $pattern.Invoke()
}

function Set-PpValue {
  param($Element, [string]$Text)
  if ($null -eq $Element) { throw "element not found" }
  $pattern = $Element.GetCurrentPattern([System.Windows.Automation.ValuePattern]::Pattern)
  $pattern.SetValue($Text)
}

function Get-PpText {
  param($Element)
  if ($null -eq $Element) { return $null }
  return $Element.Current.Name
}

function Get-PpTextById {
  param($Root, [string]$AutomationId)
  return Get-PpText (Find-PpById $Root $AutomationId)
}

function Set-PpToggle {
  param($Element, [bool]$On)
  if ($null -eq $Element) { throw "element not found" }
  $pattern = $Element.GetCurrentPattern([System.Windows.Automation.TogglePattern]::Pattern)
  $state = $pattern.Current.ToggleState
  $want = if ($On) { [System.Windows.Automation.ToggleState]::On } else { [System.Windows.Automation.ToggleState]::Off }
  if ($state -ne $want) { $pattern.Toggle() }
}
