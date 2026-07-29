[CmdletBinding()]
param(
    [string]$SdkRoot,
    [string]$KeystorePath,
    [string]$StorePassword = "android",
    [string]$KeyPassword = "android",
    [string]$KeyAlias = "androiddebugkey"
)

$ErrorActionPreference = "Stop"
Set-StrictMode -Version Latest

$Root = Split-Path -Parent $MyInvocation.MyCommand.Path
$Out = Join-Path $Root "out"

if ([string]::IsNullOrWhiteSpace($KeystorePath)) {
    $KeystorePath = Join-Path $Out "debug.keystore"
}

Remove-Item -LiteralPath (Join-Path $Out "build") `
    -Recurse -Force -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force $Out | Out-Null

$SigningArguments = @{
    SdkRoot = $SdkRoot
    KeystorePath = $KeystorePath
    StorePassword = $StorePassword
    KeyPassword = $KeyPassword
    KeyAlias = $KeyAlias
}

& (Join-Path $Root "xposed\build.ps1") @SigningArguments `
    -OutputPath (Join-Path $Out "LinkToWindowsRemoteControlEnabler.apk")
& (Join-Path $Root "helpers\launcher-proxy\build.ps1") @SigningArguments `
    -OutputPath (Join-Path $Out "LinkToWindowsLauncherProxy.apk")
& (Join-Path $Root "helpers\permission-owner\build.ps1") @SigningArguments `
    -OutputPath (Join-Path $Out "CrossDevicePermissionOwner.apk")
& (Join-Path $Root "ksu\build-native.ps1") `
    -SdkRoot $SdkRoot `
    -OutputPath (Join-Path $Out "l2w-virtual-keyboard")

Write-Host "All artifacts are in $Out"
