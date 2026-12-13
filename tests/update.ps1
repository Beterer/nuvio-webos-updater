# Windows only. All external commands are shadowed in this script scope.
$ErrorActionPreference = 'Stop'
if (!$IsWindows) {throw 'Windows DPAPI required'}
$updater = Join-Path $PSScriptRoot '../tools/Update-Nuvio.ps1'
$oldLocal = $env:LOCALAPPDATA
$oldTemp = $env:TEMP
$base = Join-Path $oldTemp ("nuvio-test-" + [guid]::NewGuid())
New-Item -ItemType Directory $base | Out-Null
$env:LOCALAPPDATA = $env:TEMP = $base
$script:LASTEXITCODE = 0
$state = @{version='1.0.0'; running=$true; installs=0; invalid=$false; downloads=0}
function npm { 'mock-modules' }
function ares-config { 'Current profile set to tv' }
function ares-device { if ($args[-1] -ne 'mock-tv') {throw 'Wrong target'} }
function ares-novacom {
    @{id='space.nuvio.webos';resolution='1920x1080';version=$state.version} | ConvertTo-Json
}
function ares-launch {
    if ($args -contains '--running') {
        if ($state.running) {'space.nuvio.webos'}
    } else { $state.running = $args -notcontains '-c' }
}
function Start-Sleep {}
function Invoke-RestMethod {
    $filename = 'NuvioTV-webOS-1.0.1.ipk'
    $hash = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData([byte[]](1,2,3))).ToLowerInvariant()
    @{tag_name='1.0.1';assets=@(@{name=$filename;digest="sha256:$hash"
      browser_download_url="https://github.com/NuvioMedia/NuvioTVSmart/releases/download/1.0.1/$filename"})}
}
function Invoke-WebRequest($url,$OutFile) {
    $state.downloads++
    [IO.File]::WriteAllBytes($OutFile,[byte[]](1,2,3))
    if ($state.invalid) {Add-Content $OutFile 'corrupt'}
}
function node {
    if ($args[2] -ne 'mock-tv') {throw 'Wrong inspector target'}
    if ($args[3] -eq 'compare') {
        if (($input | ConvertFrom-Json).profile -ne 'sample') {throw 'Round trip failed'}
        'verified'
    } else {
        '{"app":"space.nuvio.webos","signedIn":true,"profile":"sample","values":{"playerSettings":"{}"}}'
    }
}
function ares-install {
    if ($state.running -or !(Get-ChildItem "$base/NuvioTVSmart/Backups/*.dpapi")) {throw 'Unsafe install order'}
    $state.installs++
    $state.version = '1.0.1'
}
try {
    $state.invalid=$true
    try {
        & $updater -Device mock-tv
        throw 'Corrupt package accepted'
    } catch { if ($_.Exception.Message -ne 'Checksum mismatch') {throw} }
    if ($state.installs -or !$state.running) {throw 'Bad checksum disrupted player'}
    $state.invalid=$false
    $report = & $updater -Device mock-tv
    if ($report -ne 'verified' -or !$state.running -or $state.installs -ne 1) {throw 'Update failed'}
    & $updater -Device mock-tv
    if ($state.downloads -ne 2 -or $state.installs -ne 1) {throw 'Did not skip current release'}
    'Mock update checks passed'
} finally {
    $env:LOCALAPPDATA = $oldLocal
    $env:TEMP = $oldTemp
    if ((Split-Path $base -Parent) -eq $oldTemp.TrimEnd('\') -and (Split-Path $base -Leaf) -match '^nuvio-test-[a-f0-9-]{36}$') {
        Remove-Item -LiteralPath $base -Recurse -Force
    }
}
