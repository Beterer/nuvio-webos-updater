#requires -Version 7.2
# Synthetic data only. Unexpected commands must fail the assertions.
$ErrorActionPreference = 'Stop'
$script:LASTEXITCODE = 0
$state = @{offline=$false}
function adb {
    if ($args[2] -ne 'dumpsys') {throw 'Unexpected call'}
    if ($args[3] -eq 'package') {
        return "private-example`n versionName=0.1.1`n android.permission.POST_NOTIFICATIONS: granted=true, flags=[]"
    }
    if ($state.noJobs) {return "No scheduled jobs"}
    "  JOB #u0a1/2961: mock dev.beterer.nuvio/.UpdateJob`n    Unsatisfied constraints: CONNECTIVITY WITHIN_QUOTA [0x100]`n  JOB #u0a1/2962: mock dev.beterer.nuvio/.UpdateJob`n    Unsatisfied constraints: TIMING_DELAY [0x200]"
}
function ares-config { 'Current profile set to tv' }
function ares-device { if ($state.offline) {throw 'private-example'}; 'private-example' }
function ares-novacom {
    '[Info] Set target device : private-example'
    '{"id":"space.nuvio.webos","version":"1.5.9","resolution":"1920x1080"}'
}
function ares-launch {
    if ($args[-1] -ne '--running') {throw 'Unexpected launch'}
    '[Info] Set target device : private-example'
    'space.nuvio.webos'
}
function Invoke-RestMethod {
    if ($state.empty) {return @{ tag_name="1.6.0";assets=@() }}
    @{ tag_name='1.6.0';assets=@(@{name='NuvioTV-webOS-1.6.0.ipk';digest=('sha256:' + 'a'*64)}) }
}
$tool = Join-Path $PSScriptRoot '../tools/Get-UpdaterStatus.ps1'
$r = & $tool -Phone -TV -Release
if ($r.updaterVersion -ne '0.1.1' -or $r.periodic2961 -notmatch 'CONNECTIVITY' -or $r.retry2962 -notmatch 'TIMING_DELAY') {throw 'Scheduler parsing failed'}
if ($r.installed -ne '1.5.9' -or !$r.playerReportedRunning -or !$r.fullHD -or !$r.oneAssetWithDigest) {throw 'TV or release parsing failed'}
if (($r | ConvertTo-Json) -match 'private-example') {throw 'Unexpected output'}
$state.offline = $true
$r = & $tool -TV -Release
if ($r.installed -or $r.latest -ne '1.6.0' -or $r.tv -notmatch 'network') {throw 'Partial failure handling failed'}
$state.noJobs = $true
$state.empty = $true
$r = & $tool -Phone -Release
if ($r.periodic2961 -ne 'not seen' -or $r.retry2962 -ne 'not seen' -or $r.oneAssetWithDigest -ne $false -or $r.tv) {throw 'Missing job or absent release asset check failed'}
'Offline status checks passed'
