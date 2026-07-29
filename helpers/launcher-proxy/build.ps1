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
    $OutputPath = Join-Path $RepositoryRoot "out\LinkToWindowsLauncherProxy.apk"
}
if ([string]::IsNullOrWhiteSpace($KeystorePath)) {
    $KeystorePath = Join-Path $RepositoryRoot "out\debug.keystore"
}

$Android = Resolve-AndroidBuildEnvironment -SdkRoot $SdkRoot -TargetApi 36
$BuildRoot = Join-Path $RepositoryRoot "out\build\launcher-proxy"
$Classes = Join-Path $BuildRoot "classes"
$Dex = Join-Path $BuildRoot "dex"
$ClassesJar = Join-Path $BuildRoot "classes.jar"
$Unsigned = Join-Path $BuildRoot "launcher.unsigned.apk"

Remove-Item -LiteralPath $BuildRoot -Recurse -Force -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force $Classes, $Dex | Out-Null
New-Item -ItemType Directory -Force (Split-Path -Parent $OutputPath) | Out-Null

$Sources = @(
    Get-ChildItem -LiteralPath (Join-Path $ComponentRoot "src") `
        -Recurse -Filter "*.java" |
        Select-Object -ExpandProperty FullName
)
Invoke-Checked "javac" (@(
    "--release", "8",
    "-classpath", $Android.AndroidJar,
    "-d", $Classes
) + $Sources)
Invoke-Checked "jar" @("cf", $ClassesJar, "-C", $Classes, ".")
Invoke-Checked (Join-Path $Android.BuildTools "d8.bat") @(
    "--lib", $Android.AndroidJar,
    "--output", $Dex,
    $ClassesJar
)
Invoke-Checked (Join-Path $Android.BuildTools "aapt2.exe") @(
    "link",
    "--manifest", (Join-Path $ComponentRoot "AndroidManifest.xml"),
    "-I", $Android.AndroidJar,
    "-o", $Unsigned,
    "--min-sdk-version", "29",
    "--target-sdk-version", "36"
)
Invoke-Checked "jar" @("uf", $Unsigned, "-C", $Dex, "classes.dex")

Sign-AndroidApk `
    -Android $Android `
    -UnsignedApk $Unsigned `
    -OutputApk $OutputPath `
    -KeystorePath $KeystorePath `
    -StorePassword $StorePassword `
    -KeyPassword $KeyPassword `
    -Alias $KeyAlias

Write-Host "Built $OutputPath"
