[CmdletBinding()]
param(
    [string]$SdkRoot,
    [string]$OutputPath,
    [string]$KeystorePath,
    [string]$StorePassword = "android",
    [string]$KeyPassword = "android",
    [string]$KeyAlias = "androiddebugkey"
)

$ErrorActionPreference = "Stop"
Set-StrictMode -Version Latest

$ComponentRoot = Split-Path -Parent $MyInvocation.MyCommand.Path
$RepositoryRoot = Split-Path -Parent (Split-Path -Parent $ComponentRoot)
. (Join-Path $RepositoryRoot "scripts\android-tools.ps1")

if ([string]::IsNullOrWhiteSpace($OutputPath)) {
    $OutputPath = Join-Path $RepositoryRoot "out\CrossDevicePermissionOwner.apk"
}
if ([string]::IsNullOrWhiteSpace($KeystorePath)) {
    $KeystorePath = Join-Path $RepositoryRoot "out\debug.keystore"
}

$Android = Resolve-AndroidBuildEnvironment -SdkRoot $SdkRoot -TargetApi 36
$BuildRoot = Join-Path $RepositoryRoot "out\build\permission-owner"
$Unsigned = Join-Path $BuildRoot "permission-owner.unsigned.apk"

Remove-Item -LiteralPath $BuildRoot -Recurse -Force -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force $BuildRoot | Out-Null
New-Item -ItemType Directory -Force (Split-Path -Parent $OutputPath) | Out-Null

Invoke-Checked (Join-Path $Android.BuildTools "aapt2.exe") @(
    "link",
    "--manifest", (Join-Path $ComponentRoot "AndroidManifest.xml"),
    "-I", $Android.AndroidJar,
    "-o", $Unsigned,
    "--min-sdk-version", "35",
    "--target-sdk-version", "36"
)

Sign-AndroidApk `
    -Android $Android `
    -UnsignedApk $Unsigned `
    -OutputApk $OutputPath `
    -KeystorePath $KeystorePath `
    -StorePassword $StorePassword `
    -KeyPassword $KeyPassword `
    -Alias $KeyAlias

Write-Host "Built $OutputPath"
