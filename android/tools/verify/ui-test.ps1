# Android UI automation test wrapper (ASCII-only so PS 5.1 never mis-decodes it).
#
#   powershell -ExecutionPolicy Bypass -File android/tools/verify/ui-test.ps1
#
# Steps:
#   1. start an isolated server with a temp data file (so cases start from an empty list)
#   2. resolve the device-visible server address: emulator -> 10.0.2.2, device -> LAN IP
#   3. run node ui-test.js and produce a Markdown report
#   4. stop the server and print the report path
#
# Params:
#   -Port       server port (default 3019)
#   -Server     explicit device-visible server address (default: auto)
#   -Report     report output path (default android/tools/verify/reports/ui-test-report.md)
#   -SkipServer do not start a server (use an already running one)

param(
  [int]$Port = 3019,
  [string]$Server = '',
  [string]$Report = '',
  [switch]$SkipServer
)

$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8

$repoRoot = Resolve-Path (Join-Path $PSScriptRoot '..\..\..')
$verifyDir = $PSScriptRoot
if ([string]::IsNullOrWhiteSpace($Report)) {
  $Report = Join-Path $verifyDir 'reports\ui-test-report.md'
}

$adb = $env:PP_ADB
if ([string]::IsNullOrWhiteSpace($adb)) {
  $adb = 'D:\Users\summer\Downloads\Android\Sdk\platform-tools\adb.exe'
}
if (-not (Test-Path $adb)) {
  Write-Error "adb not found: $adb (set PP_ADB to override)"
}

function Get-LanAddress {
  try {
    $ip = Get-NetIPAddress -AddressFamily IPv4 -ErrorAction Stop |
      Where-Object { $_.IPAddress -notlike '127.*' -and $_.IPAddress -notlike '169.254.*' } |
      Select-Object -First 1
    if ($ip) { return $ip.IPAddress }
  } catch { }
  return '127.0.0.1'
}

$deviceModel = ''
$isEmulator = $false
try {
  $deviceModel = (& $adb shell getprop ro.product.model 2>$null | Out-String).Trim()
  $qemu = (& $adb shell getprop ro.kernel.qemu 2>$null | Out-String).Trim()
  if ($qemu -eq '1') { $isEmulator = $true }
} catch { }

if ([string]::IsNullOrWhiteSpace($Server)) {
  if ($isEmulator) {
    $Server = "http://10.0.2.2:$Port"
  } else {
    $Server = "http://$(Get-LanAddress):$Port"
  }
}
Write-Host "[ui-test] device = $deviceModel ; server = $Server"

$serverProc = $null
if (-not $SkipServer) {
  $dataFile = Join-Path $repoRoot 'tmp\ui-test-state.json'
  New-Item -ItemType Directory -Path (Split-Path $dataFile -Parent) -Force | Out-Null
  if (Test-Path $dataFile) { Remove-Item $dataFile -Force }
  $env:PP_HOST = '0.0.0.0'
  $env:PP_PORT = "$Port"
  $env:PP_DATA_FILE = $dataFile
  $serverProc = Start-Process -FilePath 'node' -ArgumentList 'server/index.js' -WorkingDirectory $repoRoot -PassThru -WindowStyle Hidden
  Write-Host "[ui-test] server started (pid $($serverProc.Id)), data = $dataFile"

  $ready = $false
  for ($i = 0; $i -lt 30; $i++) {
    Start-Sleep -Milliseconds 500
    try {
      $r = Invoke-WebRequest -Uri "http://127.0.0.1:$Port/api/state" -UseBasicParsing -TimeoutSec 3
      if ($r.StatusCode -eq 200) { $ready = $true; break }
    } catch { }
  }
  if (-not $ready) { Write-Warning "[ui-test] server not ready after 15s; continue anyway" }
}

$exit = 1
try {
  & node (Join-Path $verifyDir 'ui-test.js') --server $Server --report $Report
  $exit = $LASTEXITCODE
} finally {
  if ($serverProc -ne $null) {
    try { Stop-Process -Id $serverProc.Id -Force -ErrorAction SilentlyContinue } catch { }
  }
}

Write-Host "[ui-test] report: $Report"
exit $exit
