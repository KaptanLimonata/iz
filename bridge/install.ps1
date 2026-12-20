<#
.SYNOPSIS
  Installs the İz bridge on this computer (claude-bridge.md section 4).

.DESCRIPTION
  1. dotnet publish (Release, one folder) into <InstallRoot>\bin.
  2. A Task Scheduler task that starts "IzBridge.exe serve" at Windows logon (a persistent system setting; an existing
     task of the same name is updated, and the script says so).
  3. Starts the server once and waits until it listens.
  4. Registers it with Claude Code: "claude mcp add --transport http --scope user <McpName> http://127.0.0.1:<port>/mcp"
     with the entry token as the Authorization header. The token is read from "IzBridge.exe token local" into memory
     only: it is never printed and never written to a file by this script (Claude Code keeps it in ~/.claude.json).
  5. Final check: the server's listening addresses (127.0.0.1 only), the task, the MCP entry.

  Run it in your own terminal (not from inside an app sandbox): %LOCALAPPDATA% seen from an app's sessions can be a
  private copy. Undo with uninstall.ps1 (backups in <InstallRoot> stay).

.PARAMETER InstallRoot  The bridge's data folder; the program goes to <InstallRoot>\bin. Default %LOCALAPPDATA%\IzBridge.
.PARAMETER TaskName     The Task Scheduler task. Default IzBridge.
.PARAMETER McpName      The Claude Code MCP server name. Default iz.
.PARAMETER AdbPath      Optional adb path for the server (default: the server's own choice, the Android SDK's adb).
.PARAMETER SkipTask     Do not create the logon task (for a trial).
.PARAMETER SkipMcp      Do not register with Claude Code (for a trial).
#>
param(
    [string]$InstallRoot = (Join-Path $env:LOCALAPPDATA 'IzBridge'),
    [string]$TaskName = 'IzBridge',
    [string]$McpName = 'iz',
    [string]$AdbPath = '',
    [switch]$SkipTask,
    [switch]$SkipMcp
)
$ErrorActionPreference = 'Stop'
$InstallRoot = [System.IO.Path]::GetFullPath($InstallRoot)
$bin = Join-Path $InstallRoot 'bin'
$exe = Join-Path $bin 'IzBridge.exe'
$project = Join-Path $PSScriptRoot 'IzBridge\IzBridge.csproj'

function Step($text) { Write-Host "== $text" }
# a native command's exit code with its output dropped; PowerShell 5.1 turns a native stderr line into a terminating
# error under ErrorActionPreference Stop even when redirected, so it runs under Continue
function Invoke-Native([scriptblock]$Command) {
    $old = $ErrorActionPreference; $ErrorActionPreference = 'Continue'
    try { & $Command *> $null; return $LASTEXITCODE } finally { $ErrorActionPreference = $old }
}

# the server's arguments: its data folder, optionally adb, then serve
$serveArgs = @('--data', $InstallRoot)
if ($AdbPath) { $serveArgs += @('--adb', $AdbPath) }
$serveArgs += 'serve'

# the ports the server listens on (tracking.json beside the executable, bridge section; defaults 47801, 47802, 47803)
function Get-Ports {
    $local = 47801; $duet = 47802; $phone = 47803
    $cfg = Join-Path $bin 'tracking.json'
    if (Test-Path $cfg) {
        $b = (Get-Content $cfg -Raw -Encoding UTF8 | ConvertFrom-Json).bridge
        if ($b -and $b.localPort) { $local = [int]$b.localPort }
        if ($b -and $b.duetPort) { $duet = [int]$b.duetPort }
        if ($b -and $b.phonePort) { $phone = [int]$b.phonePort }
    }
    return @($local, $duet, $phone)
}

Step "1. publish to $bin"
$running = Get-Process -Name IzBridge -ErrorAction SilentlyContinue | Where-Object { $_.Path -eq $exe }
if ($running) { Write-Host "   stopping the running copy in $bin"; $running | Stop-Process -Force; Start-Sleep -Seconds 1 }
dotnet publish $project -c Release -o $bin --nologo -v quiet
if ($LASTEXITCODE -ne 0) { throw "dotnet publish failed ($LASTEXITCODE)" }
if (-not (Test-Path $exe)) { throw "$exe is missing after publish" }
Write-Host "   $exe"

# one argument line with paths quoted: Start-Process (PowerShell 5.1) joins an array without quoting, so a path with a
# space would split
$argLine = ($serveArgs | ForEach-Object { if ($_ -match '\s') { '"' + $_ + '"' } else { $_ } }) -join ' '
if ($SkipTask) {
    Step "2. logon task: skipped (-SkipTask)"
} else {
    Step "2. logon task '$TaskName'"
    # the ScheduledTasks module keeps the program and its arguments apart (no nested quotes for schtasks /TR)
    if (Get-ScheduledTask -TaskName $TaskName -ErrorAction SilentlyContinue) { Write-Host "   a task '$TaskName' exists: it is updated" }
    $action = New-ScheduledTaskAction -Execute $exe -Argument $argLine -WorkingDirectory $bin
    $trigger = New-ScheduledTaskTrigger -AtLogOn -User "$env:USERDOMAIN\$env:USERNAME"
    $principal = New-ScheduledTaskPrincipal -UserId "$env:USERDOMAIN\$env:USERNAME" -LogonType Interactive -RunLevel Limited
    $settings = New-ScheduledTaskSettingsSet -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries -ExecutionTimeLimit ([TimeSpan]::Zero)
    Register-ScheduledTask -TaskName $TaskName -Action $action -Trigger $trigger -Principal $principal -Settings $settings -Force | Out-Null
    Write-Host "   at logon of $env:USERDOMAIN\$env:USERNAME (limited): $exe $argLine"
}

Step "3. start the server once"
# the phone's adb serial comes from the user environment; without it the server runs with the USB path off
if (-not ([Environment]::GetEnvironmentVariable('IZ_PHONE_SERIAL', 'User') -or [Environment]::GetEnvironmentVariable('IZ_PHONE_SERIAL', 'Machine'))) {
    Write-Host "   note: IZ_PHONE_SERIAL is not set; the server starts without the USB path (setx IZ_PHONE_SERIAL <serial from adb devices>, then run install.ps1 again from a new terminal)"
}
$ports = Get-Ports
$proc = Start-Process -FilePath $exe -ArgumentList $argLine -WorkingDirectory $bin -WindowStyle Hidden -PassThru
$deadline = (Get-Date).AddSeconds(20)
do {
    Start-Sleep -Milliseconds 500
    $listening = Get-NetTCPConnection -State Listen -OwningProcess $proc.Id -ErrorAction SilentlyContinue
} while (-not $listening -and (Get-Date) -lt $deadline -and -not $proc.HasExited)
if (-not $listening) { throw "the server did not start listening (process $($proc.Id))" }
Write-Host "   process $($proc.Id) listens"

if ($SkipMcp) {
    Step "4. Claude Code registration: skipped (-SkipMcp)"
} else {
    Step "4. register '$McpName' with Claude Code (user scope)"
    $token = (& $exe --data $InstallRoot token local | Out-String).Trim()
    if (-not $token) { throw "no entry token" }
    Invoke-Native { claude mcp remove $McpName --scope user } | Out-Null    # an earlier entry of the same name is replaced
    $addExit = Invoke-Native { claude mcp add --transport http --scope user $McpName "http://127.0.0.1:$($ports[0])/mcp" --header "Authorization: Bearer $token" }
    $token = $null
    if ($addExit -ne 0) { throw "claude mcp add failed ($addExit)" }
    Write-Host "   registered (the token is not shown)"
}

Step "5. final check"
$addresses = Get-NetTCPConnection -State Listen -OwningProcess $proc.Id | ForEach-Object { "$($_.LocalAddress):$($_.LocalPort)" } | Sort-Object -Unique
Write-Host "   listening: $($addresses -join ', ')"
$expected = @("127.0.0.1:$($ports[0])", "127.0.0.1:$($ports[1])", "127.0.0.1:$($ports[2])") | Sort-Object
$ok = (Compare-Object $addresses $expected) -eq $null
Write-Host ("   only 127.0.0.1:{0}, :{1} and :{2}: {3}" -f $ports[0], $ports[1], $ports[2], $(if ($ok) { 'yes' } else { 'NO' }))
if (-not $SkipTask) { & schtasks.exe /Query /TN $TaskName | Out-Host }   # the same task as Windows lists it
if (-not $SkipMcp) {
    $old = $ErrorActionPreference; $ErrorActionPreference = 'Continue'
    $line = & claude mcp list 2>$null | Select-String -SimpleMatch "${McpName}:"
    $ErrorActionPreference = $old
    Write-Host "   claude mcp list: $(if ($line) { ($line.Line -split ' - ')[0] + ' - ' + ($line.Line -split ' - ')[-1] } else { 'NOT FOUND' })"
}
if (-not $ok) { exit 1 }
Write-Host "kuruldu"
