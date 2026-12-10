# Theme screenshots for the Windows client (light + dark).
# Uses PrintWindow so only the target window is captured (no desktop leakage).
# ASCII-only on purpose so PS 5.1 never mis-decodes it.

param(
  [string]$Exe = '',
  [string]$OutDir = 'D:\summer\maxmin\images',
  [string]$ThemeFile = ''
)

$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8

. (Join-Path $PSScriptRoot 'win32.ps1')

if ([string]::IsNullOrWhiteSpace($Exe)) {
  $repo = Resolve-Path (Join-Path $PSScriptRoot '..\..\..')
  $Exe = Join-Path $repo 'windows\src\PomodoroPromise.App\bin\Release\net10.0-windows\win-x64\publish\PomodoroPromise.exe'
}
if (-not (Test-Path $Exe)) { Write-Error "exe not found: $Exe" }
if (-not (Test-Path $OutDir)) { New-Item -ItemType Directory -Path $OutDir -Force | Out-Null }

if ([string]::IsNullOrWhiteSpace($ThemeFile)) {
  $ThemeFile = Join-Path ([Environment]::GetFolderPath('ApplicationData')) 'PomodoroPromise\theme.json'
}
$themeDir = Split-Path $ThemeFile -Parent
if (-not (Test-Path $themeDir)) { New-Item -ItemType Directory -Path $themeDir -Force | Out-Null }
$backup = $null
if (Test-Path $ThemeFile) { $backup = $ThemeFile + '.bak'; Copy-Item $ThemeFile $backup -Force }

$dataFile = Join-Path $env:TEMP ('pp-shot-' + [Guid]::NewGuid().ToString('N') + '.json')
$env:PP_DATA_FILE = $dataFile

function Capture-Theme {
  param([string]$Name, [string]$ThemeValue)
  [System.IO.File]::WriteAllText($ThemeFile, ('{"pp_theme":"' + $ThemeValue + '"}'), (New-Object System.Text.UTF8Encoding $false))
  $proc = Start-Process -FilePath $Exe -PassThru
  try {
    $handle = [IntPtr]::Zero
    for ($i = 0; $i -lt 40; $i++) {
      Start-Sleep -Milliseconds 500
      $proc.Refresh()
      if ($proc.MainWindowHandle -ne [IntPtr]::Zero) { $handle = $proc.MainWindowHandle; break }
    }
    if ($handle -eq [IntPtr]::Zero) { Write-Warning "no window handle for $Name"; return }
    Start-Sleep -Seconds 2
    $out = Join-Path $OutDir $Name
    Write-Host "[shot] $Name -> $out"
    & (Join-Path $PSScriptRoot 'capture.ps1') -Handle $handle -Path $out | Out-Null
  } finally {
    try { $proc.CloseMainWindow() | Out-Null } catch { }
    Start-Sleep -Milliseconds 800
    try { if (-not $proc.HasExited) { $proc.Kill() } } catch { }
  }
}

Capture-Theme -Name 'windows-light.png' -ThemeValue 'light'
Capture-Theme -Name 'windows-dark.png' -ThemeValue 'dark'

if ($backup) { Move-Item $backup $ThemeFile -Force }
Write-Host '[shot] done'
