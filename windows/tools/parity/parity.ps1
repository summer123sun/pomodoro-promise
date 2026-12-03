param(
  [string]$Cases = (Join-Path $PSScriptRoot 'cases.json'),
  [string]$OutDir = (Join-Path $PSScriptRoot '.out')
)

# Runs the dual-implementation parity check:
#   1) node  side -> js-output.json   (server/domain + server/api, fixed clock)
#   2) C#   side -> cs-output.json   (PomodoroPromise.Domain, fixed clock)
#   3) byte-for-byte comparison (canonical JSON + raw key order)
# This script is intentionally ASCII-only so PS 5.1 never mis-decodes it.

$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8

$repoRoot = Resolve-Path (Join-Path $PSScriptRoot '..\..\..')
if (-not (Test-Path $OutDir)) { New-Item -ItemType Directory -Path $OutDir -Force | Out-Null }
$jsOut = Join-Path $OutDir 'js-output.json'
$csOut = Join-Path $OutDir 'cs-output.json'

Write-Host '[parity] 1/3 node side ...'
& node (Join-Path $PSScriptRoot 'parity.js') run $Cases $jsOut
if ($LASTEXITCODE -ne 0) { throw 'node side failed' }

Write-Host '[parity] 2/3 C# side ...'
& dotnet run --project (Join-Path $repoRoot 'windows\src\PomodoroPromise.Parity\PomodoroPromise.Parity.csproj') -c Release --no-launch-profile -- $Cases $csOut
if ($LASTEXITCODE -ne 0) { throw 'C# side failed' }

Write-Host '[parity] 3/3 comparing ...'
& node (Join-Path $PSScriptRoot 'parity.js') compare $Cases $jsOut $csOut
if ($LASTEXITCODE -ne 0) { throw 'parity mismatch' }

Write-Host '[parity] OK'
