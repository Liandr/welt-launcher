[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)][ValidateNotNullOrEmpty()][string]$Serial,
    [string]$AdbPath = 'adb',
    [string]$ApkPath,
    [string]$ToolsRoot = (Join-Path $PSScriptRoot 'tools'),
    [switch]$Install,
    [switch]$AllowSameVersion
)

# Optional deployment helper. Merely building the project never executes this file.
# Default invocation performs read-only preflight. -Install explicitly enables writes.
$ErrorActionPreference = 'Stop'
$targetArgs = @('-s', $Serial)
$packageName = 'com.welt.launcher.v2'
$apkBaseName = 'WeltLauncherV2'
$defaultApk = 'dist\WeltLauncher-3.6.11.apk'
if (-not $PSBoundParameters.ContainsKey('ApkPath')) {
    $ApkPath = Join-Path $PSScriptRoot $defaultApk
}
$remoteBase = "/system/priv-app/$apkBaseName"
$remoteApk = "$remoteBase/$apkBaseName.apk"
$aaptPath = Join-Path $ToolsRoot 'android-11\aapt.exe'
$signerJar = Join-Path $ToolsRoot 'android-11\lib\apksigner.jar'

function Invoke-Adb {
    param([Parameter(ValueFromRemainingArguments = $true)][string[]]$Arguments)
    $result = & $AdbPath @targetArgs @Arguments 2>&1
    if ($LASTEXITCODE -ne 0) { throw "ADB failed: $($Arguments -join ' ')`n$($result -join "`n")" }
    return ($result -join "`n").Trim()
}

function Get-ApkMetadata {
    param([string]$Path)
    $badging = & $aaptPath dump badging $Path 2>&1
    if ($LASTEXITCODE -ne 0) { throw "Cannot inspect APK: $Path" }
    $match = [regex]::Match(($badging -join "`n"), "(?m)^package: name='([^']+)' versionCode='([0-9]+)'")
    if (-not $match.Success) { throw 'Missing APK package metadata' }
    return [pscustomobject]@{Package=$match.Groups[1].Value; VersionCode=[int]$match.Groups[2].Value}
}

function Get-LauncherOverlayVersion {
    param([string]$InstalledPath, [string]$Dump, [int]$CandidateVersion)
    if ($InstalledPath -cnotmatch '^package:(/data/app/com\.welt\.launcher\.v2-[0-9]+)/base\.apk$') {
        throw 'Unexpected path for the active launcher update.'
    }
    $activeDir = $Matches[1]
    $sections = [regex]::Split($Dump, '(?m)^Hidden system packages:[ \t\r]*$')
    if ($sections.Count -ne 2) { throw 'Welt Launcher has no single registered hidden system base.' }
    $active = [regex]::Match($sections[0], '(?ms)^Packages:\s*?  Package \[com\.welt\.launcher\.v2\][^\n]*\n(.*?)(?=^  Package \[|^\S|\z)').Groups[1].Value
    $base = [regex]::Match($sections[1], '(?ms)^  Package \[com\.welt\.launcher\.v2\][^\n]*\n(.*?)(?=^  Package \[|^\S|\z)').Groups[1].Value
    $flags = [regex]::Match($active, '(?m)^    flags=\[([^\]]+)\]').Groups[1].Value.Trim() -split '\s+'
    if ($flags -cnotcontains 'SYSTEM' -or $flags -cnotcontains 'UPDATED_SYSTEM_APP' -or
        $active -cnotmatch ('(?m)^    codePath=' + [regex]::Escape($activeDir) + '[ \t\r]*$') -or
        $base -cnotmatch '(?m)^    codePath=/system/priv-app/WeltLauncherV2[ \t\r]*$') {
        throw 'The active APK is not an update of the expected system launcher.'
    }
    $code = [regex]::Match($active, '(?m)^    versionCode=([0-9]+)\b')
    if (-not $code.Success -or $CandidateVersion -le [int]$code.Groups[1].Value) {
        throw 'The new system launcher versionCode must be strictly greater than the active data update.'
    }
    return [int]$code.Groups[1].Value
}

function Get-ApkSigner {
    param([string]$Path)
    $output = & java -jar $signerJar verify --min-sdk-version 23 --print-certs $Path 2>&1
    if ($LASTEXITCODE -ne 0) { throw "APK signature verification failed: $Path" }
    $match = [regex]::Match(($output -join "`n"), 'Signer #1 certificate SHA-256 digest: ([0-9a-fA-F]+)')
    if (-not $match.Success) { throw 'Missing signer certificate digest' }
    return $match.Groups[1].Value.ToLowerInvariant()
}

function Get-DeviceSha256 {
    param([string]$Remote)
    $output = Invoke-Adb shell "$deviceHashCommand '$Remote'"
    $match = [regex]::Match($output, '(?m)^([a-fA-F0-9]{64})[ \t]+\*?' + [regex]::Escape($Remote) + '\r?$')
    if (-not $match.Success) { throw "No SHA256 for $Remote on the device." }
    return $match.Groups[1].Value.ToLowerInvariant()
}

function Find-LocalApk {
    param([string]$RemoteHash, [string[]]$Files)
    foreach ($file in $Files) {
        try { $digest = (Get-FileHash -LiteralPath $file -Algorithm SHA256 -ErrorAction Stop).Hash }
        catch { Write-Verbose "Skipping inaccessible cache entry: $file"; continue }
        if ($digest -eq $RemoteHash) { return $file }
    }
}

function Resolve-PreviousApk {
    param([string]$Remote, [string]$FallbackPath, [string[]]$Files)
    $hash = Get-DeviceSha256 $Remote
    $local = Find-LocalApk $hash $Files
    if ($local) {
        Write-Host "Existing local APK verified against ${Remote}: $local"
        return [pscustomobject]@{Path=$local; Sha256=$hash; Downloaded=$false}
    }
    $partial = "$FallbackPath.partial"
    try {
        Invoke-Adb pull $Remote $partial | Write-Host
        if ((Get-FileHash -LiteralPath $partial -Algorithm SHA256).Hash -ne $hash) {
            throw "The retrieved APK differs from the device checksum: $Remote"
        }
        [IO.File]::Move($partial, $FallbackPath)
    } finally {
        if (Test-Path -LiteralPath $partial -PathType Leaf) { Remove-Item -LiteralPath $partial }
    }
    return [pscustomobject]@{Path=$FallbackPath; Sha256=$hash; Downloaded=$true}
}

function Assert-SystemReadOnly {
    param([string]$MountInfo, [string]$Namespace)
    $lines = @($MountInfo -split "`n" | Where-Object { $_ -match '^\d+ \d+ \S+ \S+ /system ' })
    if ($lines.Count -ne 1) { throw "Expected one /system mount in $Namespace; inspect mount namespaces manually." }
    $fields = $lines[0].Trim() -split '\s+'
    foreach ($options in @($fields[5], $fields[-1])) {
        $flags = $options -split ','
        if ($flags -notcontains 'ro' -or $flags -contains 'rw') {
            throw "/system mount or its superblock is writable in $Namespace."
        }
    }
}

if (-not (Test-Path -LiteralPath $ApkPath -PathType Leaf)) { throw "APK not found: $ApkPath" }
if (-not (Test-Path -LiteralPath $aaptPath -PathType Leaf)) { throw 'Android Build Tools 30.0.3 must be present in ToolsRoot\android-11.' }
if (-not (Test-Path -LiteralPath $signerJar -PathType Leaf)) { throw 'apksigner.jar is missing from ToolsRoot\android-11\lib.' }
$resolvedApk = (Resolve-Path -LiteralPath $ApkPath).Path
$candidate = Get-ApkMetadata $resolvedApk
if ($candidate.Package -ne $packageName) { throw "Refusing an APK outside $packageName." }
$newSigner = Get-ApkSigner $resolvedApk
$apkHash = (Get-FileHash -LiteralPath $resolvedApk -Algorithm SHA256).Hash.ToLowerInvariant()

$state = Invoke-Adb get-state
if ($state -ne 'device') { throw "Target is not ready: $state" }
$sdk = Invoke-Adb shell getprop ro.build.version.sdk
if ($sdk -ne '23') { throw "This helper is for the examined Android 6 / API23 head unit. Found API$sdk." }
$identity = Invoke-Adb shell id
$model = Invoke-Adb shell getprop ro.product.model
$installedPath = ''
$packages = (Invoke-Adb shell pm list packages $packageName) -split '\r?\n'
if ($packages -ccontains "package:$packageName") {
    $installedPath = Invoke-Adb shell pm path $packageName
    if (-not $installedPath) { throw 'The launcher is installed but its APK path could not be read.' }
}
Write-Host "Target: $Serial / $model / Android API$sdk"
Write-Host "ADB: $identity"
Write-Host "Candidate: $resolvedApk"
Write-Host "SHA256: $apkHash"
Write-Host "Installed own package: $installedPath"
Write-Host "Destination: $remoteApk"

$overlayCode = $null
if ($installedPath -and $installedPath -ne "package:$remoteApk") {
    $overlayCode = Get-LauncherOverlayVersion $installedPath (Invoke-Adb shell dumpsys package $packageName) $candidate.VersionCode
    Write-Host "System base update $($candidate.VersionCode) supersedes active data update $overlayCode at boot."
}
if (-not $Install) {
    Write-Host 'Read-only preflight finished. Add -Install only when ready to deploy this APK.'
    Write-Host 'The script never selects HOME, changes stock Launcher, roots adbd or reboots Android.'
    exit 0
}

if ($identity -notmatch '^uid=0\(') {
    throw 'Privileged install requires an already enabled root ADB shell. Enable it explicitly, reconnect, then rerun this command. No writes were made.'
}
if ($installedPath -and $installedPath -ne "package:$remoteApk" -and $null -eq $overlayCode) {
    throw 'The package is installed at another path (possibly /data/app). Back up its settings and resolve that installation manually before using this privileged installer.'
}

$processes = Invoke-Adb shell ps
$serverMatch = [regex]::Match($processes, '(?m)^\S+\s+(\d+)\s+.*\s+system_server\s*$')
if (-not $serverMatch.Success) { throw 'Cannot identify system_server for mount-namespace checks.' }
$serverPid = $serverMatch.Groups[1].Value
Assert-SystemReadOnly (Invoke-Adb shell cat /proc/self/mountinfo) 'adbd/shell'
Assert-SystemReadOnly (Invoke-Adb shell cat /proc/1/mountinfo) 'init'
Assert-SystemReadOnly (Invoke-Adb shell cat "/proc/$serverPid/mountinfo") 'system_server'

$linkCheck = Invoke-Adb shell "if [ -L '$remoteBase' ] || [ -L '$remoteApk' ]; then echo unsafe; else echo safe; fi"
if ($linkCheck -ne 'safe') { throw 'Refusing a symbolic link at the fixed deployment path.' }
$exists = (Invoke-Adb shell "if [ -f '$remoteApk' ]; then echo yes; else echo no; fi") -eq 'yes'
if ($null -ne $overlayCode -and -not $exists) { throw 'The registered system launcher APK is missing.' }
$runId = [guid]::NewGuid().ToString('N')
$safeSerial = $Serial -replace '[^A-Za-z0-9_.-]', '_'
$backupRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot 'backups'))
$backupDir = [IO.Path]::GetFullPath((Join-Path $backupRoot "$safeSerial\$runId"))
if (-not $backupDir.StartsWith($backupRoot + [IO.Path]::DirectorySeparatorChar, [StringComparison]::OrdinalIgnoreCase)) { throw 'Backup path escaped workspace.' }
New-Item -ItemType Directory -Path $backupDir -Force | Out-Null
$remoteStage = "/data/local/tmp/welt-launcher-$runId"
$deviceHashCommand = 'sha256sum'
$hasher = $null
if ((Invoke-Adb shell 'if command -v sha256sum >/dev/null 2>&1; then echo yes; else echo no; fi') -ne 'yes') {
    # Stock CQ1301 has sha1sum. Use a standalone API 23 dex for SHA256 without installing an app.
    $d8Jar = Join-Path $ToolsRoot 'android-11\lib\d8.jar'
    $androidJar = Join-Path $ToolsRoot 'android-6.0\android.jar'
    $source = Join-Path $PSScriptRoot 'installer\FileSha256.java'
    $classes = Join-Path $backupDir 'hasher-classes'
    $hasher = Join-Path $backupDir 'filesha256.jar'
    New-Item -ItemType Directory -Path $classes | Out-Null
    & javac --release 8 -d $classes $source
    if ($LASTEXITCODE -ne 0) { throw 'Cannot compile the SHA-256 helper with javac.' }
    & java -cp $d8Jar com.android.tools.r8.D8 --min-api 23 --lib $androidJar --output $hasher (Join-Path $classes 'FileSha256.class')
    if ($LASTEXITCODE -ne 0) { throw 'Cannot convert the SHA-256 helper to Android bytecode.' }
}
Invoke-Adb shell "umask 077; mkdir '$remoteStage'" | Write-Host
if ($hasher) {
    $hasherSha1 = (Get-FileHash -LiteralPath $hasher -Algorithm SHA1).Hash.ToLowerInvariant()
    $remoteHasher = "$remoteStage/filesha256.jar"
    Invoke-Adb push $hasher $remoteHasher | Write-Host
    $hashLine = Invoke-Adb shell sha1sum $remoteHasher
    if ($hashLine -cnotmatch ('^' + $hasherSha1 + '\s+\*?' + [regex]::Escape($remoteHasher) + '$')) {
        throw 'The hash utility was not transferred intact.'
    }
    $deviceHashCommand = "CLASSPATH='$remoteHasher' app_process /system/bin FileSha256"
}
$localFiles = @($resolvedApk)
$dist = Join-Path $PSScriptRoot 'dist'
if (Test-Path -LiteralPath $dist -PathType Container) {
    $localFiles += @(Get-ChildItem -LiteralPath $dist -File -Filter '*.apk' | Select-Object -ExpandProperty FullName)
}
$localFiles += @(Get-ChildItem -LiteralPath $backupRoot -File -Filter '*.apk' -Recurse | Select-Object -ExpandProperty FullName)
$localFiles = @($localFiles | Select-Object -Unique)
$baseHash = $null
$baseVersion = $null
$previousApk = $null
$overlayApk = $null
$overlayHash = $null
if ($exists) {
    $source = Resolve-PreviousApk $remoteApk (Join-Path $backupDir "$apkBaseName.previous.apk") $localFiles
    $previousApk = $source.Path
    $base = Get-ApkMetadata $previousApk
    $baseVersion = $base.VersionCode
    $baseHash = $source.Sha256
    if ($base.Package -ne $packageName) { throw 'Existing destination contains another package. Refusing replacement.' }
    if ((Get-ApkSigner $previousApk) -ne $newSigner) { throw 'Existing launcher has a different signing certificate. Refusing replacement.' }
    if ($baseVersion -gt $candidate.VersionCode) {
        throw 'Refusing a system launcher downgrade.'
    }
    if ($baseVersion -eq $candidate.VersionCode -and $baseHash -ne $apkHash) {
        if (-not $AllowSameVersion) {
            throw 'The system launcher has the same versionCode. Use -AllowSameVersion for an intentional replacement.'
        }
        Write-Host "Replacing the system launcher with another APK at versionCode $baseVersion."
    }
}
if ($null -ne $overlayCode) {
    $source = Resolve-PreviousApk ($installedPath.Substring(8)) (Join-Path $backupDir 'WeltLauncherV2.data-update.apk') (@($previousApk) + $localFiles)
    $overlayApk = $source.Path
    $overlayHash = $source.Sha256
    $active = Get-ApkMetadata $overlayApk
    if ($active.Package -ne $packageName -or $active.VersionCode -ne $overlayCode -or
        (Get-ApkSigner $overlayApk) -ne $newSigner) { throw 'The active update package, version or signer does not match.' }
}
$manifest = [ordered]@{
    serial = $Serial; model = $model; sdk = $sdk; target = $remoteApk; package = $packageName;
    stagedAt = $remoteStage; candidateSha256 = $apkHash; signerSha256 = $newSigner;
    hadPreviousApk = $exists; candidateVersionCode = $candidate.VersionCode;
    previousBaseVersionCode = $baseVersion; previousBaseSha256 = $baseHash; previousDataVersionCode = $overlayCode;
    previousBaseApk = $previousApk; previousDataApk = $overlayApk; previousDataSha256 = $overlayHash;
    candidateApk = $resolvedApk;
    createdUtc = [DateTime]::UtcNow.ToString('o')
}
$manifest | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $backupDir 'install.json') -Encoding UTF8
if ($installedPath -ceq "package:$remoteApk" -and $baseHash -eq $apkHash) {
    Write-Host "The requested APK is already in the system base. Verified SHA256: $apkHash"
    Write-Host 'If a system update is awaiting a reboot, it will become active at the next boot.'
    exit 0
}

# Fixed paths and hexadecimal GUID only are interpolated into shell code.
# No filename, serial, APK path, or user-controlled argument enters the shell program.
$installScript = @'
#!/system/bin/sh
set -eu
BASE=__BASE__
TARGET=__TARGET__
STAGE=__STAGE__
SERVER_PID=__SERVER_PID__
CANDIDATE="$BASE/.candidate___RUN_ID__"
HOLD_PREFIX="$BASE/.welt-launcher-hold-"
CHANGED_MOUNT=0
COMMITTED=0

verify_ro() {
    count=0
    while IFS= read -r line; do
        set -- $line
        if [ "$5" = /system ]; then
            count=$((count + 1))
            case ",$6," in *,ro,*) ;; *) return 1 ;; esac
            case ",${line##* }," in *,ro,*) ;; *) return 1 ;; esac
        fi
    done < "$1"
    [ "$count" = 1 ]
}

valid_boot() {
    case "$1" in *[!0-9a-f-]*) return 1 ;; esac
    case "$1" in ????????-????-????-????-????????????) return 0 ;; *) return 1 ;; esac
}

prune_old_holds() {
    for held in "$HOLD_PREFIX"*.old; do
        [ -f "$held" ] && [ ! -L "$held" ] || continue
        name=${held#"$HOLD_PREFIX"}
        name=${name%.old}
        generation=${name%-*}
        token=${name##*-}
        valid_boot "$generation" && [ "$generation" != "$BOOT" ] && [ "${#token}" -eq 32 ] || continue
        case "$token" in *[!0-9a-f]*) continue ;; esac
        # A mapped file can have no open fd. Inspect both before removing its last name.
        set -- $(ls -id "$held")
        case "${1:-}" in ''|*[!0-9]*) continue ;; esac
        if grep -Eq "[[:space:]]$1[[:space:]]+/system/" /proc/[0-9]*/maps 2>/dev/null; then continue
        else [ "$?" = 1 ] || continue; fi
        [ "$held" -ef "$held" ] || continue
        for fd in /proc/[0-9]*/fd/*; do
            if [ "$fd" -ef "$held" ]; then continue 2; fi
        done
        rm "$held"
    done
}

finish() {
    result=$?
    trap - 0 1 2 15
    if [ "$CHANGED_MOUNT" = 1 ]; then
        sync
        if ! mount -o remount,ro /system; then
            echo 'ERROR: /system could not be restored read-only. Inspect mount state manually; no bind fallback or reboot was attempted.' >&2
            result=2
        fi
    fi
    if ! verify_ro /proc/self/mountinfo || ! verify_ro /proc/1/mountinfo || ! verify_ro "/proc/$SERVER_PID/mountinfo"; then
        echo 'ERROR: read-only protection was not confirmed in all three namespaces.' >&2
        result=2
    fi
    if [ "$COMMITTED" = 1 ] && [ "$result" = 0 ]; then
        echo "WELT_INSTALLED_NEEDS_MANUAL_REBOOT __RUN_ID__"
    fi
    exit "$result"
}
trap finish 0
trap 'exit 1' 1 2 15
[ "$(id -u)" = 0 ]
[ ! -L "$BASE" ]
[ ! -L "$TARGET" ]
[ ! -e "$CANDIDATE" ]
[ ! -L "$CANDIDATE" ]
[ -f "$STAGE/candidate.apk" ]
BOOT=$(cat /proc/sys/kernel/random/boot_id)
valid_boot "$BOOT"
if [ -n '__PREVIOUS_HASH__' ]; then
    readback=$(__HASH_COMMAND__ "$TARGET") || exit 1
    [ "${readback%% *}" = '__PREVIOUS_HASH__' ] || exit 1
else
    [ ! -e "$TARGET" ] || exit 1
fi
CHANGED_MOUNT=1
mount -o remount,rw /system
mkdir -p "$BASE"
chown 0:0 "$BASE"
chmod 0755 "$BASE"
prune_old_holds
cp "$STAGE/candidate.apk" "$CANDIDATE"
chown 0:0 "$CANDIDATE"
chmod 0644 "$CANDIDATE"
if command -v restorecon >/dev/null 2>&1; then restorecon -R "$BASE"; fi
if [ -f "$TARGET" ]; then
    # Open or mapped APKs with no remaining hard link prevent ext4 from becoming read-only.
    held="${HOLD_PREFIX}${BOOT}-__RUN_ID__.old"
    [ ! -e "$held" ]
    [ ! -L "$held" ]
    ln "$TARGET" "$held"
fi
mv "$CANDIDATE" "$TARGET"
if command -v restorecon >/dev/null 2>&1; then restorecon "$TARGET"; fi
COMMITTED=1
'@
$installScript = $installScript.Replace('__STAGE__', $remoteStage).Replace('__SERVER_PID__', $serverPid).Replace('__RUN_ID__', $runId).Replace('__BASE__', $remoteBase).Replace('__TARGET__', $remoteApk).Replace('__PREVIOUS_HASH__', [string]$baseHash).Replace('__HASH_COMMAND__', $deviceHashCommand).Replace("`r`n", "`n")
$localScript = Join-Path $backupDir 'install-on-device.sh'
[IO.File]::WriteAllText($localScript, $installScript + "`n", [Text.UTF8Encoding]::new($false))
Invoke-Adb push $resolvedApk "$remoteStage/candidate.apk" | Write-Host
if ((Get-DeviceSha256 "$remoteStage/candidate.apk") -ne $apkHash) { throw 'Staged APK differs from the signed candidate.' }
Invoke-Adb push $localScript "$remoteStage/install.sh" | Write-Host
$installResult = Invoke-Adb shell sh "$remoteStage/install.sh"
Write-Host $installResult
if (($installResult -split '[\r\n]+') -cnotcontains "WELT_INSTALLED_NEEDS_MANUAL_REBOOT $runId") {
    throw 'No verified-install marker from the device. Inspect the transaction and /system mount state.'
}
Assert-SystemReadOnly (Invoke-Adb shell cat /proc/self/mountinfo) 'adbd/shell'
Assert-SystemReadOnly (Invoke-Adb shell cat /proc/1/mountinfo) 'init'
Assert-SystemReadOnly (Invoke-Adb shell cat "/proc/$serverPid/mountinfo") 'system_server'
$installedHash = Get-DeviceSha256 $remoteApk
if ($installedHash -ne $apkHash) { throw 'Installed APK failed byte-for-byte SHA256 verification. Backup and staging files were retained.' }
Write-Host "APK installed and verified. Installation record: $backupDir"
Write-Host 'No reboot or HOME switch was performed. Reboot manually, verify granted permissions, then select the launcher in Android settings.'
Write-Host "Staging retained for recovery: $remoteStage"
