[CmdletBinding()]
param(
    [Parameter(Mandatory)]
    [string]$PayloadRoot,
    [string]$SdkRoot,
    [string]$KeystorePath,
    [string]$OutputPath,
    [switch]$SkipBuild
)

$ErrorActionPreference = "Stop"
Set-StrictMode -Version Latest

$RepositoryRoot = Split-Path -Parent (Split-Path -Parent $MyInvocation.MyCommand.Path)
$PayloadRoot = (Resolve-Path $PayloadRoot).Path
$Out = Join-Path $RepositoryRoot "out"
$Artifacts = @{
    Xposed = Join-Path $Out "LinkToWindowsRemoteControlEnabler.apk"
    Launcher = Join-Path $Out "LinkToWindowsLauncherProxy.apk"
    PermissionOwner = Join-Path $Out "CrossDevicePermissionOwner.apk"
    Keyboard = Join-Path $Out "l2w-virtual-keyboard"
}

if ([string]::IsNullOrWhiteSpace($OutputPath)) {
    $OutputPath = Join-Path $Out "LinkToWindows-AOSP-Port-v0.2.0.zip"
}

if (!$SkipBuild) {
    $buildArguments = @{ SdkRoot = $SdkRoot }
    if (![string]::IsNullOrWhiteSpace($KeystorePath)) {
        $buildArguments.KeystorePath = $KeystorePath
    }
    & (Join-Path $RepositoryRoot "build.ps1") @buildArguments
}

foreach ($artifact in $Artifacts.Values) {
    if (!(Test-Path $artifact)) {
        throw "Missing build artifact: $artifact. Run .\build.ps1 first."
    }
}

$Payloads = @{
    LinkToWindows = Join-Path $PayloadRoot "LinkToWindows.apk"
    DeviceIntegration = Join-Path $PayloadRoot "DeviceIntegrationService.apk"
    Broker = Join-Path $PayloadRoot "CrossDeviceServiceBroker.apk"
    CrossDeviceBase = Join-Path $PayloadRoot "CrossDeviceServices\base.apk"
}
foreach ($payload in $Payloads.Values) {
    if (!(Test-Path $payload)) {
        throw "Missing stock payload: $payload"
    }
}

. (Join-Path $RepositoryRoot "scripts\android-tools.ps1")
$Android = Resolve-AndroidBuildEnvironment -SdkRoot $SdkRoot -TargetApi 36
$Aapt = Join-Path $Android.BuildTools "aapt2.exe"

function Assert-ApkPackage {
    param(
        [string]$Path,
        [string]$ExpectedPackage
    )

    $badging = & $Aapt dump badging $Path
    if ($LASTEXITCODE -ne 0) {
        throw "Could not inspect $Path."
    }
    $packageLine = $badging |
        Select-String -Pattern "^package: name='([^']+)'" |
        Select-Object -First 1
    if ($null -eq $packageLine -or
            $packageLine.Matches[0].Groups[1].Value -ne $ExpectedPackage) {
        throw "$Path is not package $ExpectedPackage."
    }
}

Assert-ApkPackage $Payloads.LinkToWindows "com.microsoft.appmanager"
Assert-ApkPackage `
    $Payloads.DeviceIntegration `
    "com.microsoft.deviceintegrationservice"
Assert-ApkPackage `
    $Payloads.Broker `
    "com.microsoftsdk.crossdeviceservicebroker"
Assert-ApkPackage `
    $Payloads.CrossDeviceBase `
    "com.google.ambient.streaming"

$Stage = Join-Path $Out "module-stage"
$KsuRoot = Join-Path $RepositoryRoot "ksu"
Remove-Item -LiteralPath $Stage -Recurse -Force -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force $Stage | Out-Null

Copy-Item -LiteralPath (Join-Path $KsuRoot "module.prop") -Destination $Stage
Copy-Item -LiteralPath (Join-Path $KsuRoot "customize.sh") -Destination $Stage
Copy-Item -LiteralPath (Join-Path $KsuRoot "service.sh") -Destination $Stage
Copy-Item -LiteralPath (Join-Path $KsuRoot "action.sh") -Destination $Stage
Copy-Item -LiteralPath (Join-Path $KsuRoot "uninstall.sh") -Destination $Stage
Copy-Item -LiteralPath (Join-Path $KsuRoot "system") `
    -Destination (Join-Path $Stage "system") -Recurse

$Directories = @(
    "bin",
    "payload",
    "system\product\priv-app\LinkToWindows",
    "system\product\priv-app\DeviceIntegrationService",
    "system\product\priv-app\CrossDeviceServices",
    "system\product\priv-app\CrossDevicePermissionOwner",
    "system\system_ext\priv-app\CrossDeviceServiceBroker"
)
foreach ($directory in $Directories) {
    New-Item -ItemType Directory -Force (Join-Path $Stage $directory) | Out-Null
}

Copy-Item -LiteralPath $Artifacts.Keyboard `
    -Destination (Join-Path $Stage "bin\l2w-virtual-keyboard")
Copy-Item -LiteralPath $Artifacts.Launcher `
    -Destination (Join-Path $Stage "payload\LinkToWindowsLauncherProxy.apk")
Copy-Item -LiteralPath $Artifacts.PermissionOwner `
    -Destination (Join-Path $Stage `
        "system\product\priv-app\CrossDevicePermissionOwner\CrossDevicePermissionOwner.apk")
Copy-Item -LiteralPath $Payloads.LinkToWindows `
    -Destination (Join-Path $Stage `
        "system\product\priv-app\LinkToWindows\LinkToWindows.apk")
Copy-Item -LiteralPath $Payloads.DeviceIntegration `
    -Destination (Join-Path $Stage `
        "system\product\priv-app\DeviceIntegrationService\DeviceIntegrationService.apk")
Copy-Item -LiteralPath $Payloads.Broker `
    -Destination (Join-Path $Stage `
        "system\system_ext\priv-app\CrossDeviceServiceBroker\CrossDeviceServiceBroker.apk")
Copy-Item -Path (Join-Path $PayloadRoot "CrossDeviceServices\*.apk") `
    -Destination (Join-Path $Stage `
        "system\product\priv-app\CrossDeviceServices")

New-Item -ItemType Directory -Force (Split-Path -Parent $OutputPath) | Out-Null
Remove-Item -LiteralPath $OutputPath -Force -ErrorAction SilentlyContinue
Compress-Archive -Path (Join-Path $Stage "*") `
    -DestinationPath $OutputPath `
    -CompressionLevel Optimal

Write-Host "Built flashable module $OutputPath"
Write-Host "Install the Xposed APK separately: $($Artifacts.Xposed)"
