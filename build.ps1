param(
    [switch]$SkipApi23Check,
    [string]$ToolsRoot = (Join-Path $PSScriptRoot "tools"),
    [string]$Python = "python",
    [ValidateSet('V2')][string]$Variant = 'V2'
)
$ErrorActionPreference = "Stop"
$taskBuildArguments = @((Join-Path $PSScriptRoot "build.py"), "--tools", $ToolsRoot, "--variant", $Variant.ToLowerInvariant())
if ($SkipApi23Check) { $taskBuildArguments += "--skip-api23-check" }
& $Python @taskBuildArguments
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
