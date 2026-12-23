$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$jdk = $env:JAVA_HOME
if (!$jdk) { throw 'Set JAVA_HOME to JDK 17.' }
$build = Join-Path $root 'build/audio-tests'
New-Item -ItemType Directory -Force -Path $build | Out-Null
$up = Join-Path $root 'nbrecorder/src/main/java/com/nbrecorder/audio'
$engine = Join-Path $root 'app/src/main/java/com/muicam/recorder/engine'
$dsp = @('Biquad', 'FxConfig', 'FxProcessor', 'LoudnessMeter', 'PeakLimiter', 'PcmProcessor', 'LiveFxProcessor',
         'SignalAnalyzer', 'SpectralDenoiser', 'TruePeak', 'VoiceGate', 'LimiterWave') |
    ForEach-Object { Join-Path $up "$_.java" }
$camera = @('PcmFormat', 'ChannelStats', 'StereoProbe', 'PcmTimeline', 'AudioInputMeter', 'TakeEffects', 'VideoAudioFx', 'PcmMp4') |
    ForEach-Object { Join-Path $engine "$_.java" }
$test = Join-Path $root 'app/src/test/java/com/miuicam/recorder/engine/VideoAudioChecks.java'
$pcmTest = Join-Path $root 'app/src/test/java/com/miuicam/recorder/engine/UsbPcmChecks.java'
$usb = @('app/src/test/java/com/miuicam/recorder/engine/UsbCompatibilityChecks.java',
         'app/src/main/java/com/muicam/recorder/engine/AudioRoutePolicy.java',
         'nb-uac/src/main/java/com/nbrecorder/audio/UsbConfiguration.java',
         'nb-uac/src/main/java/com/nbrecorder/audio/UsbOpenGate.java',
         'nb-uac/src/main/java/com/nbrecorder/audio/Uac1SampleRate.java',
         'app/src/test/java/com/miuicam/recorder/engine/AudioV2Checks.java','nb-uac/src/main/java/com/nbrecorder/audio/UacDescriptors.java',
         'app/src/main/java/com/muicam/recorder/settings/UsbFormats.java',
         'app/src/test/java/com/miuicam/recorder/settings/UsbFormatChecks.java') |
    ForEach-Object { Join-Path $root $_ }
& "$jdk/bin/javac" --release 17 -encoding UTF-8 -d $build @dsp @camera @usb $test $pcmTest
if ($LASTEXITCODE) { exit $LASTEXITCODE }
& "$jdk/bin/java" -ea -cp $build com.miuicam.recorder.engine.UsbCompatibilityChecks (Join-Path $root 'app/src/test/resources/usb')
if ($LASTEXITCODE) { exit $LASTEXITCODE }
& "$jdk/bin/java" -ea -cp $build com.miuicam.recorder.engine.AudioV2Checks (Join-Path $root 'app/src/test/resources/usb')
if ($LASTEXITCODE) { exit $LASTEXITCODE }
& "$jdk/bin/java" -ea -cp $build com.miuicam.recorder.settings.UsbFormatChecks
if ($LASTEXITCODE) { exit $LASTEXITCODE }
& "$jdk/bin/java" -ea -cp $build com.miuicam.recorder.engine.VideoAudioChecks $build
if ($LASTEXITCODE) { exit $LASTEXITCODE }
$options = @()
if ((Get-Command ffmpeg -ErrorAction SilentlyContinue) -and (Get-Command ffprobe -ErrorAction SilentlyContinue)) {
    $options += 'ffmpeg'
} else { Write-Warning 'Skipping MP4 decode checks. ffmpeg and ffprobe are required.' }
& "$jdk/bin/java" -ea -cp $build com.miuicam.recorder.engine.UsbPcmChecks $build @options
exit $LASTEXITCODE
