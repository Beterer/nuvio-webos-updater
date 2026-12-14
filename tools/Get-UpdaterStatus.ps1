#requires -Version 7.2
[CmdletBinding()]
param(
    [switch]$Phone,
    [switch]$TV,
    [switch]$Release,
    [ValidatePattern('^[a-zA-Z0-9][a-zA-Z0-9._-]*$')]
    [string]$Device = 'lg-tv'
)

# Deliberately opt in per source. Never echo native tool output (including errors).
$ErrorActionPreference = 'Stop'
if (!$Phone -and !$TV -and !$Release) { throw 'Choose -Phone, -TV, or -Release. They can be combined.' }
function Read-Command([string]$Tool, [string[]]$Arguments) {
    $out = & $Tool @Arguments 2>$null
    if ($LASTEXITCODE -ne 0) { throw 'Command failed' }
    return ($out -join "`n")
}
function Read-Job([string]$Dump, [int]$Number) {
    $sections = $Dump -split '(?m)(?=^\s*JOB #\S+/\d+:)'
    $job = $sections | Where-Object { $_ -match "(?m)^\s*JOB #\S+/${Number}:.*dev\.beterer\.nuvio/\.UpdateJob" } | Select-Object -First 1
    if (!$job) { return 'not seen' }
    if ($job -match '(?m)^\s*Unsatisfied constraints:\s*([A-Z_ ]+)') {
        return "registered, waiting on $($Matches[1].Trim())"
    }
    return 'registered'
}

$result = [ordered]@{ checkedUtc = [DateTime]::UtcNow.ToString('o') }
if ($Phone) {
    $result.phone = 'unavailable'
    try {
        $package = 'dev.beterer.nuvio'
        $info = Read-Command adb @('-d','shell','dumpsys','package',$package)
        if ($info -notmatch '(?m)^\s*versionName=(\d+\.\d+\.\d+)\s*$') {throw 'App not found'}
        $result.phone = 'updater found'
        $result.updaterVersion = $Matches[1]
        $result.notifications = if ($info -match 'android.permission.POST_NOTIFICATIONS: granted=(true|false)') { $Matches[1] } else { 'unknown' }
        $dump = Read-Command adb @('-d','shell','dumpsys','jobscheduler',$package)
        $result.periodic2961 = Read-Job $dump 2961
        $result.retry2962 = Read-Job $dump 2962
    } catch { $result.phone = 'check USB, ADB authorization and installed app' }
}
if ($TV) {
    $result.tv = 'unavailable'
    try {
        $profile = Read-Command ares-config @('--profile-details')
        if ($profile -notmatch '\btv\b') {throw 'Wrong CLI profile'}
        $null = Read-Command ares-device @('-i','-d',$Device)
        $result.tv = 'reachable from PC'
        $manifest = Read-Command ares-novacom @('-d',$Device,'--run','cat /media/developer/apps/usr/palm/applications/space.nuvio.webos/appinfo.json')
        $info = $manifest.Substring($manifest.IndexOf('{')) | ConvertFrom-Json
        if ($info.id -cne 'space.nuvio.webos' -or $info.version -notmatch '^\d+\.\d+\.\d+$') {throw 'Unexpected manifest'}
        $result.installed = $info.version
        $result.fullHD = $info.resolution -eq '1920x1080'
        $apps = Read-Command ares-launch @('-d',$Device,'--running')
        $result.playerReportedRunning = $apps -match '(?m)^\s*space\.nuvio\.webos\s*$'
        $result.anyReportedRunning = [bool](($apps -replace '(?m)^\[Info\][^\n]*','').Trim())
    } catch {
        if ($result.tv -eq 'unavailable') { $result.tv = 'check CLI profile, pairing, network and Developer Mode' }
        else { $result.tv = 'reachable from PC, incomplete app data' }
    }
}
if ($Release) {
    try {
        $r = Invoke-RestMethod 'https://api.github.com/repos/NuvioMedia/NuvioTVSmart/releases/latest' -TimeoutSec 20
        if ($r.draft -or $r.prerelease -or $r.tag_name -notmatch '^\d+\.\d+\.\d+$') {throw 'Invalid stable release'}
        $result.latest = $r.tag_name
        $assets = @($r.assets | Where-Object { $_.name -ceq "NuvioTV-webOS-$($r.tag_name).ipk" })
        $result.oneAssetWithDigest = $assets.Count -eq 1 -and $assets[0].digest -cmatch '^sha256:[0-9a-f]{64}$'
    } catch { $result.release = 'stable release metadata unavailable' }
}
[pscustomobject]$result
