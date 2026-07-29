[CmdletBinding()]
param([string]$Root)

$ErrorActionPreference = "Stop"
Set-StrictMode -Version Latest

if ([string]::IsNullOrWhiteSpace($Root)) {
    $Root = Split-Path -Parent (Split-Path -Parent $MyInvocation.MyCommand.Path)
}
$Root = (Resolve-Path $Root).Path
$VerifierPath = $MyInvocation.MyCommand.Path

$BlockedExtensions = @(
    ".apk", ".apks", ".aab", ".dex", ".jar",
    ".jks", ".keystore", ".zip", ".7z", ".tar", ".gz",
    ".img", ".bin", ".so", ".dll", ".pdb", ".log"
)
$BlockedNames = @("packages.xml", "settings_ssaid.xml")
$BlockedPatterns = @(
    "-----BEGIN (?:RSA |EC |OPENSSH )?PRIVATE KEY-----",
    "github_pat_[A-Za-z0-9_]+",
    "ghp_[A-Za-z0-9]+",
    "[A-Z]:\\Users\\Loukios\\",
    "[A-Z]:\\Apps\\Reversing\\"
)

$Files = Get-ChildItem -LiteralPath $Root -Recurse -File |
    Where-Object {
        $_.FullName -notlike "$Root\.git\*" -and
        $_.FullName -notlike "$Root\out\*" -and
        $_.FullName -ne $VerifierPath
    }

$Problems = [System.Collections.Generic.List[string]]::new()
foreach ($file in $Files) {
    if ($BlockedExtensions -contains $file.Extension.ToLowerInvariant()) {
        $Problems.Add("Blocked binary/archive: $($file.FullName)")
        continue
    }
    if ($BlockedNames -contains $file.Name) {
        $Problems.Add("Blocked device data: $($file.FullName)")
        continue
    }
    if ($file.Length -gt 2MB) {
        $Problems.Add("Unexpected file larger than 2 MiB: $($file.FullName)")
        continue
    }

    $content = Get-Content -LiteralPath $file.FullName -Raw -ErrorAction SilentlyContinue
    foreach ($pattern in $BlockedPatterns) {
        if ($content -match $pattern) {
            $Problems.Add("Sensitive pattern in $($file.FullName): $pattern")
        }
    }
}

if ($Problems.Count -gt 0) {
    throw ($Problems -join [Environment]::NewLine)
}

Write-Host "Public tree verification passed ($($Files.Count) files)."
