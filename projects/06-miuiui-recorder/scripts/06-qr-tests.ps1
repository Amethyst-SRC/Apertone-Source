$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$jdk = $env:JAVA_HOME
if (!$jdk) { throw 'Set JAVA_HOME to JDK 17.' }
$classes = Join-Path $root 'build/qr-tests'
New-Item -ItemType Directory -Force -Path $classes | Out-Null
$homes = @($env:GRADLE_USER_HOME, (Join-Path $root '../../toolchain/gradle-home'), (Join-Path $HOME '.gradle'))
foreach ($dir in $homes) {
    if (!$dir) { continue }
    $cache = Join-Path $dir 'caches/modules-2/files-2.1/com.google.zxing/core/3.5.3'
    if (Test-Path -LiteralPath $cache) {
        $jar = Get-ChildItem -Path $cache -Recurse -Filter 'core-3.5.3.jar' | Select-Object -First 1
        if ($jar) { break }
    }
}
if (!$jar) { throw 'Build the app first to populate the Gradle ZXing cache.' }
$src = Join-Path $root 'app/src/main/java/com/muicam/recorder/ui/QrDecoder.java'
$test = Join-Path $root 'app/src/test/java/com/miuicam/recorder/ui/QrDecoderChecks.java'
& "$jdk/bin/javac" --release 17 -encoding UTF-8 -cp $jar.FullName -d $classes $src $test
if ($LASTEXITCODE) { exit $LASTEXITCODE }
& "$jdk/bin/java" -ea -cp "$classes$([IO.Path]::PathSeparator)$($jar.FullName)" com.miuicam.recorder.ui.QrDecoderChecks
exit $LASTEXITCODE
