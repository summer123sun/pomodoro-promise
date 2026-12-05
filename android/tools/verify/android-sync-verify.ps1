param(
  [string]$Server = 'http://10.0.2.2:3017',
  [string]$Token = 'pp-test-token',
  [string]$Adb = 'D:\Users\summer\Downloads\Android\Sdk\platform-tools\adb.exe',
  [string]$ShotDir = 'D:\summer\maxmin\images\pomodoro-android',
  [string]$Work = 'D:\summer\Pomodoro Promise\tmp\android-verify',
  [string]$Pkg = 'com.xy.promisepromise',
  [switch]$SkipInstall
)

# 安卓端 UI 自动化验证（零依赖：adb + uiautomator dump + input tap）
# 覆盖：连接设置 -> 同步状态 -> 本地写 -> 推送 -> 服务端确认

# adb 的 stderr 输出（pull 进度等）在 PS 5.1 下会被当成错误记录，这里用 Continue + 显式 throw
$ErrorActionPreference = 'Continue'
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8

if (-not (Test-Path $ShotDir)) { New-Item -ItemType Directory -Path $ShotDir -Force | Out-Null }
if (-not (Test-Path $Work)) { New-Item -ItemType Directory -Path $Work -Force | Out-Null }
$uiFile = Join-Path $Work 'ui.xml'

function Get-Ui {
  & $Adb shell uiautomator dump /sdcard/pp-ui.xml 2>&1 | Out-Null
  & $Adb pull /sdcard/pp-ui.xml $uiFile 2>&1 | Out-Null
  [xml]$doc = Get-Content $uiFile -Encoding UTF8
  # XmlDocument 是 IEnumerable，直接 return 会被 PowerShell 展开成子节点；用逗号阻止展开
  return ,$doc
}

function Find-ById($doc, $id) {
  foreach ($n in $doc.SelectNodes('//node')) {
    if ($n.'resource-id' -eq ($Pkg + ':id/' + $id)) { return $n }
  }
  return $null
}

function Find-ByText($doc, $text) {
  foreach ($n in $doc.SelectNodes('//node')) {
    if ($n.text -eq $text -or $n.'content-desc' -eq $text) { return $n }
  }
  return $null
}

function Get-Center($node) {
  $b = ($node.bounds -replace '[^0-9,]', '') -split ','
  $x = [int](([int]$b[0] + [int]$b[2]) / 2)
  $y = [int](([int]$b[1] + [int]$b[3]) / 2)
  return @($x, $y)
}

function Tap-Id($doc, $id) {
  $n = Find-ById $doc $id
  if ($null -eq $n) { throw ("id not found: " + $id) }
  $c = Get-Center $n
  & $Adb shell input tap $c[0] $c[1] 2>&1 | Out-Null
  Start-Sleep -Milliseconds 700
}

function Tap-Text($doc, $text) {
  $n = Find-ByText $doc $text
  if ($null -eq $n) { throw ("text not found: " + $text) }
  $c = Get-Center $n
  & $Adb shell input tap $c[0] $c[1] 2>&1 | Out-Null
  Start-Sleep -Milliseconds 700
}

function Set-Field($doc, $id, $value) {
  Tap-Id $doc $id
  & $Adb shell input keyevent KEYCODE_MOVE_END 2>&1 | Out-Null
  for ($i = 0; $i -lt 40; $i++) { & $Adb shell input keyevent KEYCODE_DEL 2>&1 | Out-Null }
  & $Adb shell input text $value 2>&1 | Out-Null
  Start-Sleep -Milliseconds 400
}

function Shot($name) {
  $path = Join-Path $ShotDir $name
  & $Adb exec-out screencap -p > $path
  Write-Output ("SHOT " + $path)
}

Write-Output '=== 1. launch ==='
& $Adb shell pm grant $Pkg android.permission.POST_NOTIFICATIONS 2>&1 | Out-Null
& $Adb shell am force-stop $Pkg 2>&1 | Out-Null
Start-Sleep -Milliseconds 800
& $Adb shell am start -n ($Pkg + '/.MainActivity') 2>&1 | Out-Null
Start-Sleep -Seconds 4

Write-Output '=== 2. settings page: server + token ==='
$doc = Get-Ui
Tap-Id $doc 'nav_settings'
Start-Sleep -Seconds 1
$doc = Get-Ui
Set-Field $doc 'et_server' $Server
Set-Field $doc 'et_token' $Token
Tap-Id $doc 'btn_save_server'
Start-Sleep -Seconds 4
$doc = Get-Ui
$status = Find-ById $doc 'tv_sync_status'
Write-Output ("SYNC_STATUS " + $(if ($status) { $status.text } else { '<missing>' }))
Shot '01-settings-connected.png'

Write-Output '=== 3. android write: pomodoroMinutes -> 27 ==='
$doc = Get-Ui
Set-Field $doc 'et_pomodoro' '27'
Tap-Id $doc 'btn_save_settings'
Start-Sleep -Seconds 5
$doc = Get-Ui
$status = Find-ById $doc 'tv_sync_status'
Write-Output ("SYNC_STATUS_AFTER_WRITE " + $(if ($status) { $status.text } else { '<missing>' }))
Shot '02-after-android-write.png'

Write-Output '=== 4. server state ==='
try {
  $res = Invoke-WebRequest -Uri ($Server.Replace('10.0.2.2','127.0.0.1') + '/api/state') -Headers @{ Authorization = 'Bearer ' + $Token } -UseBasicParsing
  $json = $res.Content | ConvertFrom-Json
  Write-Output ("SERVER_POMODORO_MINUTES " + $json.state.settings.pomodoroMinutes)
  Write-Output ("SERVER_REV " + $json.state.sync.rev)
} catch {
  Write-Output ("SERVER_ERROR " + $_.Exception.Message)
}
