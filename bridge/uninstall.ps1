<#
.SYNOPSIS
  Removes the İz bridge from this computer: the logon task, the Claude Code MCP entry, the running server and
  <InstallRoot>\bin. The data in <InstallRoot> (backups, snapshot, queue, tokens, logs) stays.

.PARAMETER InstallRoot  As in install.ps1. Default %LOCALAPPDATA%\IzBridge.
.PARAMETER TaskName     Default IzBridge.
.PARAMETER McpName      Default iz.
.PARAMETER SkipTask     Leave the task alone (it was not created).
.PARAMETER SkipMcp      Leave Claude Code's entries alone (none was added).
#>
param(
    [string]$InstallRoot = (Join-Path $env:LOCALAPPDATA 'IzBridge'),
    [string]$TaskName = 'IzBridge',
    [string]$McpName = 'iz',
    [switch]$SkipTask,
    [switch]$SkipMcp
)
$ErrorActionPreference = 'Stop'
$InstallRoot = [System.IO.Path]::GetFullPath($InstallRoot)
$bin = Join-Path $InstallRoot 'bin'
$exe = Join-Path $bin 'IzBridge.exe'

function Step($text) { Write-Host "== $text" }
# a native command's exit code with its output dropped; PowerShell 5.1 turns a native stderr line into a terminating
# error under ErrorActionPreference Stop even when redirected, so it runs under Continue
function Invoke-Native([scriptblock]$Command) {
    $old = $ErrorActionPreference; $ErrorActionPreference = 'Continue'
    try { & $Command *> $null; return $LASTEXITCODE } finally { $ErrorActionPreference = $old }
}

if (-not $SkipTask) {
    Step "logon task '$TaskName'"
    if (Get-ScheduledTask -TaskName $TaskName -ErrorAction SilentlyContinue) { Unregister-ScheduledTask -TaskName $TaskName -Confirm:$false; Write-Host "   removed" } else { Write-Host "   no such task" }
}
if (-not $SkipMcp) {
    Step "Claude Code entry '$McpName'"
    $code = Invoke-Native { claude mcp remove $McpName --scope user }
    Write-Host ("   " + $(if ($code -eq 0) { 'removed' } else { 'no such entry' }))
}
Step "server"
$running = Get-Process -Name IzBridge -ErrorAction SilentlyContinue | Where-Object { $_.Path -eq $exe }
if ($running) { $running | Stop-Process -Force; Start-Sleep -Seconds 1; Write-Host "   stopped $($running.Id -join ', ')" } else { Write-Host "   not running" }
Step "program folder $bin"
if (Test-Path $bin) { Remove-Item -Recurse -Force $bin; Write-Host "   removed" } else { Write-Host "   not there" }
$left = if (Test-Path $InstallRoot) { (Get-ChildItem $InstallRoot | ForEach-Object Name) -join ', ' } else { '' }
Write-Host "kept in ${InstallRoot}: $left"
Write-Host "kaldırıldı"
