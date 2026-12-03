param(
  [Parameter(Mandatory=$true)][IntPtr]$Handle,
  [Parameter(Mandatory=$true)][string]$Path,
  [switch]$ScreenFallback
)

# Window-level screenshot. Uses PrintWindow so only the target window is rendered
# (no other window content can leak in). Falls back to a rect crop only when asked.

. (Join-Path $PSScriptRoot 'win32.ps1')
$ErrorActionPreference = 'Stop'

if ($ScreenFallback) {
  Write-Output (Save-PpScreenRegion -Handle $Handle -Path $Path)
} else {
  Write-Output (Save-PpWindowShot -Handle $Handle -Path $Path)
}
