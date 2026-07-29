Set-StrictMode -Version Latest

function Resolve-AndroidSdkRoot {
    param([string]$SdkRoot)

    $candidates = @(
        $SdkRoot,
        $env:ANDROID_SDK_ROOT,
        $env:ANDROID_HOME,
        (Join-Path $env:LOCALAPPDATA "Android\Sdk"),
        $env:LOCALAPPDATA
    )

    foreach ($candidate in $candidates) {
        if ([string]::IsNullOrWhiteSpace($candidate)) {
            continue
        }
        if ((Test-Path (Join-Path $candidate "build-tools")) -and
                (Test-Path (Join-Path $candidate "platforms"))) {
            return (Resolve-Path $candidate).Path
        }
    }

    throw "Android SDK not found. Set ANDROID_SDK_ROOT or pass -SdkRoot."
}

function Get-AndroidVersion {
    param([string]$Name)

    $match = [regex]::Match($Name, "^\d+(?:\.\d+){0,3}")
    if (!$match.Success) {
        return [version]"0.0"
    }
    return [version]$match.Value
}

function Get-LatestAndroidDirectory {
    param(
        [string]$Parent,
        [string]$RequiredFile
    )

    $directory = Get-ChildItem -LiteralPath $Parent -Directory |
        Where-Object { Test-Path (Join-Path $_.FullName $RequiredFile) } |
        Sort-Object `
            @{ Expression = { Get-AndroidVersion $_.Name }; Descending = $true },
            @{ Expression = { $_.Name }; Descending = $true } |
        Select-Object -First 1

    if ($null -eq $directory) {
        throw "No usable Android tool directory found under $Parent."
    }
    return $directory.FullName
}

function Resolve-AndroidBuildEnvironment {
    param(
        [string]$SdkRoot,
        [int]$TargetApi = 36,
        [switch]$RequireNdk
    )

    $resolvedSdk = Resolve-AndroidSdkRoot $SdkRoot
    $buildTools = Get-LatestAndroidDirectory `
        (Join-Path $resolvedSdk "build-tools") "aapt2.exe"

    $requestedPlatform = Join-Path $resolvedSdk "platforms\android-$TargetApi"
    if (Test-Path (Join-Path $requestedPlatform "android.jar")) {
        $platform = $requestedPlatform
    } else {
        $platform = Get-LatestAndroidDirectory `
            (Join-Path $resolvedSdk "platforms") "android.jar"
    }

    $ndkRoot = $null
    $ndkParent = Join-Path $resolvedSdk "ndk"
    if (Test-Path $ndkParent) {
        $ndkRoot = Get-ChildItem -LiteralPath $ndkParent -Directory |
            Sort-Object `
                @{ Expression = { Get-AndroidVersion $_.Name }; Descending = $true },
                @{ Expression = { $_.Name }; Descending = $true } |
            Select-Object -First 1 -ExpandProperty FullName
    }
    if ($RequireNdk -and [string]::IsNullOrWhiteSpace($ndkRoot)) {
        throw "Android NDK not found under $resolvedSdk\ndk."
    }

    [pscustomobject]@{
        SdkRoot = $resolvedSdk
        BuildTools = $buildTools
        AndroidJar = Join-Path $platform "android.jar"
        NdkRoot = $ndkRoot
    }
}

function Invoke-Checked {
    param(
        [string]$Executable,
        [string[]]$Arguments
    )

    & $Executable @Arguments
    if ($LASTEXITCODE -ne 0) {
        throw "$Executable failed with exit code $LASTEXITCODE."
    }
}

function New-DebugKeystore {
    param(
        [string]$Path,
        [string]$StorePassword = "android",
        [string]$KeyPassword = "android",
        [string]$Alias = "androiddebugkey"
    )

    if (Test-Path $Path) {
        return
    }

    New-Item -ItemType Directory -Force (Split-Path -Parent $Path) | Out-Null
    Invoke-Checked "keytool" @(
        "-genkeypair",
        "-keystore", $Path,
        "-storepass", $StorePassword,
        "-keypass", $KeyPassword,
        "-alias", $Alias,
        "-keyalg", "RSA",
        "-keysize", "2048",
        "-validity", "10000",
        "-dname", "CN=Android Debug,O=Android,C=US"
    )
}

function Sign-AndroidApk {
    param(
        [pscustomobject]$Android,
        [string]$UnsignedApk,
        [string]$OutputApk,
        [string]$KeystorePath,
        [string]$StorePassword = "android",
        [string]$KeyPassword = "android",
        [string]$Alias = "androiddebugkey"
    )

    New-DebugKeystore $KeystorePath $StorePassword $KeyPassword $Alias

    $aligned = [System.IO.Path]::ChangeExtension($UnsignedApk, ".aligned.apk")
    Invoke-Checked (Join-Path $Android.BuildTools "zipalign.exe") @(
        "-f", "-p", "4", $UnsignedApk, $aligned
    )
    Invoke-Checked (Join-Path $Android.BuildTools "apksigner.bat") @(
        "sign",
        "--ks", $KeystorePath,
        "--ks-key-alias", $Alias,
        "--ks-pass", "pass:$StorePassword",
        "--key-pass", "pass:$KeyPassword",
        "--out", $OutputApk,
        $aligned
    )
    Invoke-Checked (Join-Path $Android.BuildTools "apksigner.bat") @(
        "verify", "--verbose", $OutputApk
    )
}
