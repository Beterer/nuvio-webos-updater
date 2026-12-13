#requires -Version 7.2
[CmdletBinding(DefaultParameterSetName='Update')]
param(
    [ValidatePattern('^[a-zA-Z0-9][a-zA-Z0-9._-]*$')]
    [string]$Device = 'lg-tv',
    [Parameter(ParameterSetName='Backup')][switch]$BackupOnly,
    [Parameter(ParameterSetName='Compare')][ValidateNotNullOrEmpty()][string]$CompareBackup
)
if (!$IsWindows) {throw 'Windows DPAPI is required'}
$ErrorActionPreference = 'Stop'
$OutputEncoding = [Text.UTF8Encoding]::new($false)
[Console]::OutputEncoding = $OutputEncoding
$id = 'space.nuvio.webos'
$root = Join-Path $env:LOCALAPPDATA 'NuvioTVSmart/Backups'
$helper = Join-Path $PSScriptRoot 'nuvio-settings.mjs'
$modules = npm root -g
$scope = [Security.Cryptography.DataProtectionScope]::CurrentUser
function Get-TVManifest {
    $out = ares-novacom -d $Device --run "cat /media/developer/apps/usr/palm/applications/$id/appinfo.json"
    if ($LASTEXITCODE) {throw 'Cannot read installed app'}
    $manifest = ($out | Where-Object {$_ -notmatch '^\[Info\]'}) -join "`n" | ConvertFrom-Json
    if ($manifest.id -ne $id -or $manifest.resolution -ne '1920x1080') {throw 'Expected the full-HD Nuvio TV app'}
    return $manifest
}
function Test-PlayerRunning {
    $apps = ares-launch -d $Device --running
    if ($LASTEXITCODE) {throw 'Cannot check running apps'}
    return [bool]($apps -match '(^|\s)space\.nuvio\.webos(\s|$)')
}
function Start-Player {
    ares-launch -d $Device $id
    if ($LASTEXITCODE) {throw 'Launch failed'}
    Start-Sleep 8
    if (!(Test-PlayerRunning)) {throw 'Nuvio not running'}
}
function Read-Backup([string]$file) {
    $plain = [Security.Cryptography.ProtectedData]::Unprotect([IO.File]::ReadAllBytes($file),$null,$scope)
    return [Text.Encoding]::UTF8.GetString($plain)
}
function Compare-Settings([string]$file) {
    $result = (Read-Backup $file) | node $helper $modules $Device compare
    if ($LASTEXITCODE) {throw 'Comparison failed'}
    $result
}
$profileDetails = ares-config --profile-details
if ($profileDetails -notmatch '\btv\b') {throw 'Select the webOS tv profile'}
ares-device -i -d $Device
if ($LASTEXITCODE) {throw 'TV unavailable'}
$installed = Get-TVManifest
Write-Host "Installed $($installed.version)"
if ($CompareBackup) {
    if (!(Test-PlayerRunning)) {Start-Player}
    Compare-Settings $CompareBackup
    return
}
if (!$BackupOnly) {
    $release = Invoke-RestMethod https://api.github.com/repos/NuvioMedia/NuvioTVSmart/releases/latest
    $tag = $release.tag_name
    if ($release.prerelease -or $release.draft -or $tag -notmatch '^\d+\.\d+\.\d+$') {throw 'Unexpected stable tag'}
    if ([version]$tag -le [version]$installed.version) {Write-Host 'No newer stable version'; return}
    $assets = @($release.assets | Where-Object name -eq "NuvioTV-webOS-$tag.ipk")
    if ($assets.Count -ne 1) {throw 'Missing or ambiguous full-HD release'}
    $asset = $assets[0]
    if ($asset.browser_download_url -cne "https://github.com/NuvioMedia/NuvioTVSmart/releases/download/$tag/$($asset.name)") {throw 'Unexpected download URL'}
    $ipk = Join-Path $env:TEMP "$([guid]::NewGuid())-$($asset.name)"
    Invoke-WebRequest $asset.browser_download_url -OutFile $ipk
    $digest = 'sha256:'+(Get-FileHash -LiteralPath $ipk -Algorithm SHA256).Hash.ToLowerInvariant()
    if ($asset.digest -cne $digest) {throw 'Checksum mismatch'}
    Write-Host "Verified $tag $digest"
}
if (!(Test-PlayerRunning)) {Start-Player}
$raw = node $helper $modules $Device capture
if ($LASTEXITCODE) {throw 'Backup capture failed'}
$settings = $raw | ConvertFrom-Json -AsHashtable
if ($settings.app -ne $id -or !$settings.signedIn -or !$settings['values']['playerSettings']) {throw 'Expected signed-in Nuvio player settings'}
New-Item -ItemType Directory -Force $root | Out-Null
$file = Join-Path $root "$Device-$($installed.version)-$(Get-Date -Format yyyyMMdd-HHmmssfff).dpapi"
$encrypted = [Security.Cryptography.ProtectedData]::Protect([Text.Encoding]::UTF8.GetBytes($raw),$null,$scope)
[IO.File]::WriteAllBytes($file,$encrypted)
if ((Read-Backup $file) -cne $raw) {throw 'Encrypted backup verification failed'}
Write-Host "Verified $($settings['values'].Count) preference groups in $file"
if ($BackupOnly) {return}
ares-launch -d $Device -c $id
if ($LASTEXITCODE -or (Test-PlayerRunning)) {throw 'Player did not close'}
if ($digest -cne ('sha256:'+(Get-FileHash -LiteralPath $ipk).Hash.ToLowerInvariant())) {throw 'Package changed'}
ares-install -d $Device $ipk
if ($LASTEXITCODE) {throw 'Install failed'}
if ((Get-TVManifest).version -ne $tag) {throw 'Wrong installed version'}
Start-Player
Write-Host "Verified running version $tag"
Compare-Settings $file
