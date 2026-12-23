$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$jdk = $env:JAVA_HOME
if (!$jdk) { throw 'Set JAVA_HOME to JDK 17.' }
$classes = Join-Path $root 'build/focus-tests'
New-Item -ItemType Directory -Force -Path $classes | Out-Null
$src = Join-Path $root 'app/src/main/java/com/muicam/recorder'
$test = Join-Path $root 'app/src/test/java/com/miuicam/recorder'
& "$jdk/bin/javac" --release 17 -encoding UTF-8 -d $classes `
    "$src/engine/VideoOrientation.java" "$test/engine/VideoOrientationChecks.java" `
    "$src/engine/PhotoLimits.java" "$test/engine/PhotoLimitsChecks.java" `
    "$src/ui/TopBarGeometry.java" "$test/ui/TopBarGeometryChecks.java" `
    "$src/ui/FocusSlider.java" "$test/ui/FocusSliderChecks.java"
if ($LASTEXITCODE) { exit $LASTEXITCODE }
& "$jdk/bin/java" -ea -cp $classes com.miuicam.recorder.engine.VideoOrientationChecks
if ($LASTEXITCODE) { exit $LASTEXITCODE }
& "$jdk/bin/java" -ea -cp $classes com.miuicam.recorder.engine.PhotoLimitsChecks
if ($LASTEXITCODE) { exit $LASTEXITCODE }
& "$jdk/bin/java" -ea -cp $classes com.miuicam.recorder.ui.TopBarGeometryChecks
if ($LASTEXITCODE) { exit $LASTEXITCODE }
& "$jdk/bin/java" -ea -cp $classes com.miuicam.recorder.ui.FocusSliderChecks
exit $LASTEXITCODE
