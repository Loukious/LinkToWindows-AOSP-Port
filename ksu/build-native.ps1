[CmdletBinding()]
param(
    [string]$SdkRoot,
    [string]$OutputPath
)

$ErrorActionPreference = "Stop"
Set-StrictMode -Version Latest

$ComponentRoot = Split-Path -Parent $MyInvocation.MyCommand.Path
$RepositoryRoot = Split-Path -Parent $ComponentRoot
. (Join-Path $RepositoryRoot "scripts\android-tools.ps1")

if ([string]::IsNullOrWhiteSpace($OutputPath)) {
    $OutputPath = Join-Path $RepositoryRoot "out\l2w-virtual-keyboard"
}

$Android = Resolve-AndroidBuildEnvironment `
    -SdkRoot $SdkRoot `
    -TargetApi 36 `
    -RequireNdk
$Toolchain = Join-Path $Android.NdkRoot `
    "toolchains\llvm\prebuilt\windows-x86_64\bin"
$Compiler = Join-Path $Toolchain "aarch64-linux-android26-clang.cmd"
$Strip = Join-Path $Toolchain "llvm-strip.exe"

if (!(Test-Path $Compiler)) {
    throw "Android arm64 compiler not found at $Compiler."
}

New-Item -ItemType Directory -Force (Split-Path -Parent $OutputPath) | Out-Null
Invoke-Checked $Compiler @(
    "-std=c11",
    "-Oz",
    "-fPIE",
    "-pie",
    "-Wall",
    "-Wextra",
    (Join-Path $ComponentRoot "native\l2w_virtual_keyboard.c"),
    "-o", $OutputPath
)
Invoke-Checked $Strip @("--strip-unneeded", $OutputPath)

Write-Host "Built $OutputPath"
