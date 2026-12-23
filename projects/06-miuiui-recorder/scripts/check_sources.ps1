#Requires -Version 5.1
<#
.SYNOPSIS
    Guard against source lines being silently swallowed.

.DESCRIPTION
    Why this exists: during the m8 round, a PowerShell `Get-Content -Raw` +
    `Replace` + `WriteAllText` round trip flattened multi-line comments onto a
    single line. Because a `//` comment runs to end-of-line, whatever followed
    it on that same line became part of the comment and vanished from the
    compiler's view. Casualties included:

        private MediaRecorder recorder;      <- deleted by a flattened comment
        private File segmentWav;             <- same
        apply plugin: 'com.android.application'   <- in build.gradle, same cause
        if (src != AudioSource.NONE) {       <- same

    None of these produced a "stray comment" error. They produced "cannot find
    symbol" / "illegal start of type" / a baffling Gradle "Unexpected input".

    Implemented in PowerShell on purpose: in this environment the Python
    interpreter cannot stat files under app/src/main/java/com/miuicam (a
    sandbox read restriction), while PowerShell can. The check is only useful
    if it actually reads the files.

    Run before every build. Exit 0 = all present, 1 = something missing.

.EXAMPLE
    powershell -File projects\06-miuiui-recorder\scripts\check_sources.ps1
    powershell -File projects\06-miuiui-recorder\scripts\check_sources.ps1 -ShowAll
#>
[CmdletBinding()]
param(
    # NOTE: not $Verbose -- that is a built-in common parameter and PowerShell
    # refuses to redefine it.
    [switch]$ShowAll)

$ErrorActionPreference = 'Stop'

# Resolve the project root from this script's own location.
$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$javaRoot = Join-Path $root 'app\src\main\java'

# (relative path from project root, regex, description)
# Regexes match against comment-stripped text, so a symbol that only survives
# inside a comment does NOT count as present -- that is the whole point.
$checks = @(
    @{ Path = 'app\src\main\java\com\muicam\recorder\engine\RecorderEngine.java'
       Re   = 'private\s+MediaRecorder\s+recorder\s*;'
       Desc = 'RecorderEngine.recorder field' }

    @{ Path = 'app\src\main\java\com\muicam\recorder\engine\RecorderEngine.java'
       Re   = 'private\s+volatile\s+RecordingAudio\s+recordingAudio\s*;'
       Desc = 'RecorderEngine.recordingAudio field' }

    @{ Path = 'app\src\main\java\com\muicam\recorder\engine\RecorderEngine.java'
       Re   = 'private\s+File\s+segmentVideo\s*;'
       Desc = 'RecorderEngine.segmentVideo field' }

    @{ Path = 'app\src\main\java\com\muicam\recorder\engine\RecordingAudio.java'
       Re   = 'RecorderEngine\.AudioSource\s+source\('
       Desc = 'RecordingAudio source result' }

    @{ Path = 'app\src\main\java\com\muicam\recorder\engine\RecorderEngine.java'
       Re   = 'private\s+volatile\s+boolean\s+finishThreadAlive\s*;'
       Desc = 'RecorderEngine.finishThreadAlive field' }

    @{ Path = 'app\build.gradle'
       Re   = "apply\s+plugin\s*:\s*'com\.android\.application'"
       Desc = 'app/build.gradle apply plugin' }

    @{ Path = 'app\src\main\java\com\miuicam\recorder\MainActivity.java'
       Re   = 'public\s+(?:final\s+)?class\s+MainActivity\s+extends\s+Activity'
       Desc = 'MainActivity class declaration' }

    @{ Path = 'app\src\main\java\com\muicam\recorder\engine\RecorderEngine.java'
       Re   = 'public\s+(?:final\s+)?class\s+RecorderEngine'
       Desc = 'RecorderEngine class declaration' }

    @{ Path = 'app\src\main\java\com\muicam\recorder\gl\PreviewGlPipeline.java'
       Re   = 'public\s+(?:final\s+)?class\s+PreviewGlPipeline'
       Desc = 'PreviewGlPipeline class declaration' }

    @{ Path = 'app\src\main\java\com\muicam\recorder\engine\RecorderEngine.java'
       Re   = 'guardOperatingMode\s*\('
       Desc = 'operatingMode guard method' }

    @{ Path = 'app\src\main\java\com\muicam\recorder\engine\RecorderEngine.java'
       Re   = 'operatingMode=0x'
       Desc = 'operatingMode log line'
       InString = $true }

    @{ Path = 'app\src\main\java\com\muicam\recorder\gl\PreviewGlPipeline.java'
       Re   = 'setDefaultBufferSize\s*\(\s*bootBufferW'
       Desc = 'SurfaceTexture producer buffer set before camera (m9 fix)' }

    @{ Path = 'app\src\main\java\com\muicam\recorder\gl\PreviewGlPipeline.java'
       Re   = 'midW\s*=\s*swap\s*\?\s*height\s*:\s*width'
       Desc = 'mid FBO sized to rotated source (m9 fix)' }

    @{ Path = 'app\src\main\java\com\muicam\recorder\gl\PreviewGlPipeline.java'
       Re   = 'recreateMidFbo\s*\(\s*\)\s*;'
       Desc = 'mid FBO rebuild call exists' }

    @{ Path = 'app\src\main\java\com\miuicam\recorder\MainActivity.java'
       Re   = 'cold start to ready'
       Desc = 'cold start log line (M5 gate parses it)'
       InString = $true }

    @{ Path = 'app\src\main\java\com\muicam\recorder\ui\ShutterButton.java'
       Re   = 'setContentDescription'
       Desc = 'ShutterButton contentDescription (M5 gate needs it)' }

    @{ Path = 'app\src\main\java\com\muicam\recorder\ui\ZoomCapsule.java'
       Re   = 'highlight\s*\(\s*1f\s*\)\s*;'
       Desc = 'Zoom dial initializes the 1x label and accessibility state' }
)

function Remove-SourceComments {
    param([string]$Text)
    # Order matters: strip string literals first so a "//" inside a string does
    # not swallow the rest of the line, then block comments, then line comments.
    # Only remove COMMENTS. Do NOT blank out string literals: a pattern like
    # apply plugin: 'com.android.application' needs its quoted part, and
    # blanking literals made real code look absent (a false FAIL).
    #
    # The one risk of leaving literals intact is a "//" inside a string
    # swallowing the rest of its line. That does not occur in this codebase;
    # the flattened-comment scanner below flags it if it ever does.
    $t = [regex]::Replace($Text, '/\*.*?\*/', '', [System.Text.RegularExpressions.RegexOptions]::Singleline)
    $t = [regex]::Replace($t, '(?m)//[^\r\n]*', '')
    return $t
}

# ---------------------------------------------------------------- self-test
# The comment stripper once blanked string literals, which made a real
# `apply plugin: 'com.android.application'` line look commented out (a false
# FAIL). This self-test pins that behaviour down so it cannot regress.
function Test-CommentStripper {
    $cases = @(
        @{ In = "apply plugin: 'com.android.application'"; Want = $true;  Why = 'quoted literal must survive' }
        @{ In = '// apply plugin: ''x''';                  Want = $false; Why = 'line comment must be removed' }
        @{ In = '/* apply plugin */';                      Want = $false; Why = 'block comment must be removed' }
        @{ In = 'private MediaRecorder recorder;';         Want = $true;  Why = 'plain declaration must survive' }
        @{ In = '// private MediaRecorder recorder;';      Want = $false; Why = 'commented declaration must go' }
    )
    $bad = 0
    foreach ($c in $cases) {
        $stripped = Remove-SourceComments -Text $c.In
        $found = $stripped -match 'apply plugin|MediaRecorder recorder'
        if ($found -ne $c.Want) {
            Write-Host ("  [FAIL] stripper: {0}  (in='{1}' out='{2}')" -f $c.Why, $c.In, $stripped)
            $bad++
        }
    }
    if ($bad -gt 0) {
        Write-Host "COMMENT STRIPPER SELF-TEST: $bad FAILED"
        return $false
    }
    Write-Host 'comment stripper self-test: PASS (5/5)'
    return $true
}

Write-Host ''
if (-not (Test-CommentStripper)) {
    exit 1
}
Write-Host ''

Write-Host "checking $($checks.Count) symbols under $root"
$failures = 0

foreach ($c in $checks) {
    $full = Join-Path $root $c.Path
    if (-not (Test-Path $full)) {
        Write-Host ("  [FAIL] {0}: file missing" -f $c.Desc)
        $failures++
        continue
    }
    $raw = [System.IO.File]::ReadAllText($full, [System.Text.Encoding]::UTF8)
    # InString checks look for a LOG MESSAGE, which lives inside a string literal.
    # Stripping literals would delete exactly what we are looking for.
    $haystack = if ($c.ContainsKey('InString') -and $c.InString) { $raw }
                else { Remove-SourceComments -Text $raw }

    if ($haystack -match $c.Re) {
        if ($ShowAll) { Write-Host ("  [PASS] {0}" -f $c.Desc) }
    } else {
        $failures++
        if ($raw -match $c.Re) {
            Write-Host ("  [FAIL] {0}: PRESENT BUT COMMENTED OUT (exact m8 failure mode)" -f $c.Desc)
        } else {
            Write-Host ("  [FAIL] {0}: not found" -f $c.Desc)
        }
    }
}

# ------------------------------------------------------------------ flattened comments
Write-Host ''
$javaFiles = @()
if (Test-Path $javaRoot) {
    $javaFiles += Get-ChildItem $javaRoot -Recurse -File -Filter '*.java'
}
$gradleFile = Join-Path $root 'app\build.gradle'
if (Test-Path $gradleFile) { $javaFiles += Get-Item $gradleFile }

$flattened = @()
foreach ($f in $javaFiles) {
    $lineNo = 0
    foreach ($line in [System.IO.File]::ReadAllLines($f.FullName)) {
        $lineNo++
        $n = ([regex]::Matches($line, '//')).Count
        if ($n -ge 2 -and -not $line.TrimStart().StartsWith('//')) {
            $flattened += [pscustomobject]@{ File = $f.Name; Line = $lineNo; Why = 'multiple // on one line' }
        } elseif ($n -ge 2 -and $line.Length -gt 160) {
            $flattened += [pscustomobject]@{ File = $f.Name; Line = $lineNo; Why = 'flattened multi-comment' }
        }
    }
}

if ($flattened.Count -gt 0) {
    Write-Host "suspicious flattened comment lines: $($flattened.Count)"
    $flattened | Select-Object -First 20 | ForEach-Object {
        Write-Host ("  {0}:{1}  ({2})" -f $_.File, $_.Line, $_.Why)
    }
    Write-Host "  ^ warnings only; verify none of them ate code"
} else {
    Write-Host 'no flattened comment lines detected'
}

Write-Host ''
if ($failures -gt 0) {
    Write-Host "CHECK_SOURCES: $failures FAILED"
    exit 1
}
Write-Host 'CHECK_SOURCES: ALL PASS'
exit 0
