package com.miuicam.recorder.engine;

import android.content.Context;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioRecordingConfiguration;
import android.media.AudioTimestamp;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;

import com.miuicam.recorder.settings.CameraSettings;
import com.miuicam.recorder.settings.AudioFxSettings;
import com.miuicam.recorder.settings.UsbFormats;
import com.nbrecorder.audio.UsbSession;

import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** One audio worker owns the source and file for the lifetime of a video take. */
final class RecordingAudio {
    private static final String TAG = "MCAM_AUDIO";
    private static final AtomicBoolean INPUT_OWNED = new AtomicBoolean();
    private static final long NO_USB_PCM_NS = 450_000_000L;
    private static final long NO_SYSTEM_PCM_NS = 1_200_000_000L;
    private final Context app;
    private final CameraSettings settings;
    private final boolean preferUsb;
    private final boolean bypassPhone;
    private final String selectedInput;
    final AudioFxSettings fx;
    private volatile AudioFxSettings currentFx;
    private volatile AudioLiveMonitor liveMonitor;
    private volatile boolean renderEffects;
    final List<VideoAudioFx.Change> changes = new ArrayList<>();
    final AudioInputMeter meter;
    List<PcmTimeline.Span> spans = Collections.emptyList();
    volatile MeterInput meterInput;
    private final int requestedRate, requestedChannels, requestedBits;
    private final CountDownLatch closed = new CountDownLatch(1);
    final File file;
    final PcmTimeline.Clock clock = new PcmTimeline.Clock();
    private volatile long usbCutoff = Long.MAX_VALUE;
    private volatile String usbName;
    private volatile String switchReason;
    private volatile boolean cancelled;
    private boolean usedUsb, usedSystem, hasAudio;
    private long frames;
    volatile PcmFormat format = PcmFormat.SYSTEM;
    private String failure;
    private final InputRecovery recovery = new InputRecovery();
    private boolean captureComplete, closeOk, wavReadable;
    boolean usableWav() { return closed() && closeOk && hasAudio && wavReadable; }

    RecordingAudio(Context app, CameraSettings settings, File file) {
        this.app = app;
        this.settings = settings;
        this.file = file;
        selectedInput = settings.get(AudioDevices.INPUT, AudioDevices.AUTO);
        preferUsb = usbEnabled(settings);
        // Like the input route, this is fixed for the lifetime of a preview or take.
        bypassPhone = Boolean.parseBoolean(settings.get("audio.phone.unprocessed", "true"));
        fx = new AudioFxSettings(settings);
        currentFx = fx;
        renderEffects = fx.render;
        meter = new AudioInputMeter(fx.meter, false);
        requestedRate = UsbFormats.parse(UsbFormats.RATE, settings.get(UsbFormats.RATE, ""));
        requestedChannels = UsbFormats.parse(UsbFormats.CHANNELS, settings.get(UsbFormats.CHANNELS, ""));
        requestedBits = UsbFormats.parse(UsbFormats.BITS, settings.get(UsbFormats.BITS, ""));
    }

    static boolean usbEnabled(CameraSettings settings) {
        return AudioDevices.prefersUsb(settings);
    }

    static boolean owned(){return INPUT_OWNED.get();}
    static boolean acquireTest(){return INPUT_OWNED.compareAndSet(false,true);}
    static void releaseTest(){INPUT_OWNED.set(false);}
    private final ChannelStats rawStats=new ChannelStats(), monitorStats=new ChannelStats();
    private void sample(byte[] data,int n,int ch,int width,int bits){
        rawStats.add(data,n,ch,width,bits);
    }
    private boolean permitted() {
        return app.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    boolean start() {
        if (!permitted()) return false;
        if (!INPUT_OWNED.compareAndSet(false, true)) return false;
        try {
            new Thread(this::capture, "MCAM_RecordAudio").start();
            return true;
        } catch (RuntimeException | Error ex) {
            INPUT_OWNED.set(false);
            throw ex;
        }
    }

    boolean directActive() { return usbName != null && usbCutoff == Long.MAX_VALUE; }

    void detached(UsbDevice device) {
        if (device != null && device.getDeviceName().equals(usbName)) cutUsb("USB detached");
    }

    private synchronized void cutUsb(String reason) {
        if (usbCutoff != Long.MAX_VALUE) return;
        switchReason = reason;
        usbCutoff = SystemClock.elapsedRealtimeNanos();
        meterInput = null;
        meter.reset();
    }

    void stop(long when, boolean cancel) {
        cancelled = cancel;
        clock.stop = when;
        recovery.stop();
    }

    private boolean running() { return clock.stop == Long.MAX_VALUE; }

    boolean await() { return await(5_000); }

    boolean await(long milliseconds) {
        try {
            return closed.await(milliseconds, TimeUnit.MILLISECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    boolean hasAudio() { return hasAudio; }
    boolean renderEffects() { return renderEffects; }
    boolean closed() { return closed.getCount() == 0; }

    void configure(AudioFxSettings preferences) {
        currentFx = preferences;
        AudioLiveMonitor monitor = liveMonitor;
        if (monitor != null) monitor.configure(preferences);
    }

    private volatile boolean showEffectLevels;

    synchronized void showEffectLevels(boolean show) {
        showEffectLevels = show;
        meter.showDetails(show);
        AudioLiveMonitor monitor = liveMonitor;
        if (monitor != null) monitor.showOutputMeter(show);
    }

    boolean needsPreviewInput() { return fx.meter || currentFx.monitorEnabled || showEffectLevels; }

    AudioEffectTelemetry effectTelemetry() {
        AudioLiveMonitor monitor = liveMonitor;
        return monitor == null ? null : monitor.telemetry();
    }

    AudioInputMeter.Reading outputLevels() {
        AudioLiveMonitor monitor = liveMonitor;
        return monitor == null ? null : monitor.outputLevels();
    }

    String monitorStatus() {
        AudioLiveMonitor monitor = liveMonitor;
        return monitor == null ? "" : monitor.status();
    }
    long frames() { return frames; }
    String failure() { return failure; }
    RecorderEngine.AudioSource source() {
        if (usedUsb && usedSystem) return RecorderEngine.AudioSource.UAC_TO_SYSTEM;
        if (usedUsb) return RecorderEngine.AudioSource.UAC_DIRECT;
        if (usedSystem) return preferUsb ? RecorderEngine.AudioSource.SYSTEM_FALLBACK : RecorderEngine.AudioSource.SYSTEM_MIC;
        return RecorderEngine.AudioSource.NONE;
    }

    final String takeId=AudioJournal.id();
    private void capture() {
        try {
            captureOwned();
        } finally {
            liveMonitor = null;
            meterInput = null;
            meter.reset();
            INPUT_OWNED.set(false);
            closed.countDown();
        }
    }

    private void captureOwned() {
        AudioJournal.instance.bindTake(file==null?null:takeId);
        SessionStats.trace("audio.start","purpose",file==null?"preview":"video","uac",preferUsb);
        SessionStats.put("audio.request",AudioChecks.obj("source",selectedInput,"uac",preferUsb,"rate",requestedRate,"channels",requestedChannels,"bits",requestedBits));
        if (file == null) clock.origin = SystemClock.elapsedRealtimeNanos();
        PcmTimeline written = null;
        try (AudioLiveMonitor output = new AudioLiveMonitor(app, currentFx,file==null?null:takeId);
             PcmTimeline timeline = new PcmTimeline(file, file != null, meter, new PcmTimeline.Tap() {
                 AudioFxSettings recorded = fx;
                 @Override public void accept(byte[] pcm, int bytes, long frame) {
                     AudioFxSettings requested = currentFx;
                     if (file != null && requested != recorded) {
                         if (recorded.render || requested.render) {
                             changes.add(new VideoAudioFx.Change(frame, requested.config,
                                     requested.inputGain, requested.autoGain));
                             renderEffects = true;
                         }
                         recorded = requested;
                     }
                     monitorStats.add(pcm,bytes,2,2,16);
                     try { output.offer(pcm, bytes); }
                catch (RuntimeException ex) { throw new MonitorFailure(ex); }
                 }
                 @Override public void boundary() {
                try { output.boundary(); }
                catch (RuntimeException ex) { throw new MonitorFailure(ex); }
            }
             })) {
            written = timeline;
            synchronized (this) {
                liveMonitor = output;
                output.showOutputMeter(showEffectLevels);
            }
            output.configure(currentFx);
            if (!permitted()) throw new SecurityException("麦克风授权已撤销");
            if (preferUsb && running()) captureUsb(timeline);
            if (running()) captureSystem(timeline);
            captureComplete = failure == null && !cancelled && !running();
        } catch (IOException | RuntimeException | LinkageError ex) {
            SessionStats.event("音频采集异常",ex);
            failure = stage(ex) + ": " + ex.getClass().getSimpleName();
            Log.w(TAG, "Recording audio failed", ex);
        } finally {
            if (written != null) {
                hasAudio = written.hasAudio();
                frames = written.frames();
                format = written.format();
                spans = new ArrayList<>(written.spans());
                closeOk = written.closeOk();
                wavReadable = closeOk && hasAudio && TakeSafety.readable(file, format, frames);
            }
            if(file!=null){
                org.json.JSONArray regions = new org.json.JSONArray();
                boolean switched = false;
                String prior = null;
                if (written != null) {
                    usedUsb = written.committedUsb;
                    usedSystem = written.committedSystem;
                    for (PcmTimeline.SourceSpan span : written.sources) {
                        regions.put(AudioChecks.obj("startFrame",span.start,"endExclusive",span.end,
                                "input",span.source,"reason",span.reason));
                        if (!"no_input".equals(span.source)) {
                            switched |= prior != null && !prior.equals(span.source);
                            prior = span.source;
                        }
                    }
                }
                org.json.JSONObject take=AudioChecks.obj("takeId",takeId,"endedElapsedNs",SystemClock.elapsedRealtimeNanos(),
                    "source",source().name(),"requestedUsb",preferUsb,"switchReason",switchReason,"failure",failure==null?null:failure.split(":",2)[0],
                    "pcmIn",AudioChecks.stats(rawStats),"monitorStereo",AudioChecks.stats(monitorStats),
                    "savedChannels",format.channels,"savedBits",format.bits,"rate",format.rate,"frames",frames,
                    "hasSamples",hasAudio,"captureComplete",captureComplete,"closeOk",closeOk,
                    "wavReadable",wavReadable,"cancelled",cancelled,"switched",switched,
                    "sourceSpans",regions,"sourceSpansEvicted",written==null?0:written.evictedSources,
                    "timelineSilenceFrames",written==null?0:written.silentFrames,"fxRequested",renderEffects);
                SessionStats.put("audio.lastTake",take);
                try{AudioJournal.instance.finished(new org.json.JSONObject(take.toString()));}catch(org.json.JSONException ignored){}
            }
            AudioJournal.instance.bindTake(null);
            SessionStats.put("audio.inputStats",AudioChecks.stats(rawStats));
            SessionStats.put("audio.monitorBus",AudioChecks.stats(monitorStats));
            SessionStats.put("audio.pcm",AudioChecks.obj("rate",format.rate,"channels",format.channels,"bits",format.bits,"frameBytes",format.frameBytes,"interleave","LE","monitorChannels",2,"inputToTimeline",rawStats.count==format.channels?"same":rawStats.count>format.channels?"downmix":"upmix","sourceChanged",usedUsb&&usedSystem));
            SessionStats.trace("audio.end","usb",usedUsb,"system",usedSystem,"frames",frames,"reason",switchReason==null?null:"fallback");
            if (cancelled && closeOk && !hasAudio && file != null && file.length() <= 44) file.delete();
        }
    }

    private void captureUsb(PcmTimeline timeline) throws IOException {
        UsbManager manager;
        List<UsbDevice> candidates;
        try {
            manager = app.getSystemService(UsbManager.class);
            if (manager == null) { cutUsb("USB host unavailable"); return; }
            candidates = UsbSession.devices(manager);
        } catch (RuntimeException ex) {
            cutUsb("USB enumeration: " + ex.getClass().getSimpleName());
            SessionStats.event("USB 枚举失败", ex);
            return;
        }
        if (candidates.isEmpty()) { cutUsb("USB empty"); return; }
        long deadline = SystemClock.elapsedRealtime() + 1200;
        UsbSession usb = null;
        String product = null;
        UsbDevice delayed = null;
        String delayedConnection = null;
        for (UsbDevice candidate : candidates) {
            if (!running() || !usbEnabled(settings) || SystemClock.elapsedRealtime() >= deadline) break;
            try {
                if (!manager.hasPermission(candidate)) { switchReason = "USB permission denied"; continue; }
            } catch (RuntimeException ex) {
                switchReason = "USB permission query: " + ex.getClass().getSimpleName();
                continue;
            }
            usbName = candidate.getDeviceName();
            try {
                usb = UsbSession.open(manager, candidate, requestedRate, requestedChannels, requestedBits, deadline,null,()->!running()||usbCutoff!=Long.MAX_VALUE);
                product = usb.productName;
                break;
            } catch (IOException | RuntimeException | LinkageError ex) {
                Log.w(TAG, "USB input rejected " + usbName, ex);
                switchReason = "USB open: " + ex.getClass().getSimpleName();
                if (file == null && ("OPEN_IN_FLIGHT".equals(ex.getMessage()) || "OPEN_DEADLINE".equals(ex.getMessage()))) {
                    delayed = candidate;
                    delayedConnection = AudioJournal.instance.connection(candidate);
                }
            }
        }
        if (usb == null) {
            usbName = null;
            if (delayed != null) {
                UsbDevice device = delayed;
                String cid = delayedConnection;
                UsbSession.afterRelease(device, () -> {
                    if (running() && AudioJournal.instance.current(device,cid)) RecordService.retryPreview(this);
                });
            }
            SessionStats.put("audio.uacFailure",switchReason==null?"未找到已授权且兼容的输入":switchReason);
            if (switchReason == null) switchReason = "No authorized compatible USB input";
            return;
        }
        try (UsbSession owned = usb) {
            SessionStats.put("audio.uacNegotiated",AudioChecks.session(owned));
            int channels = owned.mode.channels, slot = owned.mode.subslot, bits = owned.mode.bits;
            int frameBytes = channels * slot;
            byte[] data = new byte[owned.mode.packetBytes * 16];
            long[] stamp = new long[3];
            long lastValid = SystemClock.elapsedRealtimeNanos();
            SampleClock sourceClock = new SampleClock(owned.sampleRate);
            while (running() && usbCutoff == Long.MAX_VALUE) {
                if (!permitted()) throw new SecurityException("麦克风授权已撤销");
                if (!usbEnabled(settings)) {
                    cutUsb("UAC disabled");
                    break;
                }
                int count;
                try {
                    count = owned.read(data, stamp);
                } catch (IOException ex) {
                    cutUsb("USB read: " + ex.getMessage());
                    break;
                }
                long now = SystemClock.elapsedRealtimeNanos();
                int n = count / frameBytes;
                if (count > 0 && count % frameBytes == 0 && now - stamp[1] < NO_USB_PCM_NS
                        && usbCutoff == Long.MAX_VALUE) {
                    if (stamp[2] > 0) {
                        lastValid = now;
                        if (!usedUsb) {
                            timeline.startUsb(owned.sampleRate, channels, bits);
                        timeline.input("UAC " + owned.sampleRate + "Hz " + channels + "ch "
                                + bits + "bit/" + slot + "B", "direct");
                            format = timeline.format();
                            meterInput = new MeterInput("UAC-" + deviceName(product,"USB 麦克风"),channels,owned.sampleRate,bits,"UAC");
                            Log.i(TAG, "USB UAC Audio v" + owned.mode.version + " " + owned.sampleRate + " Hz, "
                                    + channels + " ch, " + bits + " bit, " + owned.sampleRateEvidence);
                        }
                        usedUsb = true;
                        sample(data,count,channels,slot,bits);
                        sourceClock.observe(stamp[0] + n, stamp[1], true);
                    }
                    if (sourceClock.ready())
                        timeline.accept(data, count, channels, slot, bits, stamp[2] > 0,
                                sourceClock.at(stamp[0]), sourceClock.step, clock, usbCutoff);
                }
                if (now - lastValid >= NO_USB_PCM_NS) cutUsb("USB stream stalled");
            }
            owned.cancelled=!running()&&!usedUsb;
            AudioJournal.instance.event(owned.sessionId,"PCM","stats",AudioChecks.stats(rawStats),"reason",switchReason);
            long[] counters = owned.stats();
            SessionStats.put("audio.transport",AudioChecks.counters(counters,frameBytes));
            Log.i(TAG, "USB PCM received=" + counters[3] + " B failedPackets=" + counters[1]
                    + " concealedFrames=" + counters[2]);
        } finally {
            usbName = null;
            if(meterInput!=null)SessionStats.event("UAC 输入结束",null);
            meterInput = null;
        }
    }

    // With direct USB disabled, automatic routing is owned by Android. Do not pin
    // it to the phone or change its old source when another mic may be selected.
    private static boolean onlyPhoneInputs(AudioManager manager) {
        boolean phone = false;
        try {
            for (AudioDeviceInfo device : manager.getDevices(AudioManager.GET_DEVICES_INPUTS)) {
                int type = device.getType();
                if (type == AudioDeviceInfo.TYPE_BUILTIN_MIC) phone = true;
                else if (type != AudioDeviceInfo.TYPE_TELEPHONY
                        && type != AudioDeviceInfo.TYPE_FM_TUNER) return false;
            }
        } catch (RuntimeException unavailable) {
            return false;
        }
        return phone;
    }

    int systemSource(AudioManager manager, boolean phoneSelected) {
        if (AudioDevices.SYSTEM.equals(selectedInput)) return MediaRecorder.AudioSource.DEFAULT;
        if (!phoneSelected && !(AudioDevices.AUTO.equals(selectedInput) && onlyPhoneInputs(manager))) {
            return Build.VERSION.SDK_INT >= 24 ? MediaRecorder.AudioSource.UNPROCESSED
                    : MediaRecorder.AudioSource.MIC;
        }
        if (!bypassPhone) return MediaRecorder.AudioSource.MIC;
        if (Build.VERSION.SDK_INT >= 24) {
            try {
                if (Boolean.parseBoolean(manager.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED)))
                    return MediaRecorder.AudioSource.UNPROCESSED;
            } catch (RuntimeException unavailable) {
                // A missing capability must not prevent the normal recording retries.
            }
        }
        return MediaRecorder.AudioSource.VOICE_RECOGNITION;
    }

    private void captureSystem(PcmTimeline timeline) throws IOException {
        if(usedUsb){SessionStats.put("audio.beforeFallback",AudioChecks.stats(rawStats));rawStats.reset();}
        if(switchReason!=null)SessionStats.trace("audio.fallback","reason",switchReason.startsWith("USB")?switchReason.split(":")[0]:"设备或格式不可用");
        timeline.startSystem();
        format = timeline.format();
        AudioManager manager;
        try { manager = app.getSystemService(AudioManager.class); }
        catch (RuntimeException unavailable) { manager = null; }
        boolean bluetooth = AudioDevices.BLUETOOTH.equals(selectedInput);
        boolean fallback = preferUsb || bluetooth;
        if (bluetooth && running() && manager != null) {
            try (AudioDevices.CommunicationRoute route = AudioDevices.CommunicationRoute.acquire(manager, null)) {
                readSystem(timeline, AudioDevices.input(manager, true),
                        MediaRecorder.AudioSource.VOICE_COMMUNICATION, 1, false, true, false);
                return;
            } catch (OutputFailure ex) {
                throw ex;
            } catch (IOException | RuntimeException ex) {
                if (!permitted()) throw new SecurityException("麦克风授权已撤销", ex);
                switchReason = "蓝牙麦克风不可用";
                Log.w(TAG, "Bluetooth microphone unavailable", ex);
                timeline.sourceBoundary();
            }
        }

        boolean preferBuiltIn = fallback || AudioDevices.PHONE.equals(selectedInput);
        for (int attempt = 0; running(); attempt++) {
            if (!permitted()) throw new SecurityException("麦克风授权已撤销");
            int pass = attempt % 3;
            try {
                manager = app.getSystemService(AudioManager.class);
                if (manager == null) throw new IOException("Audio service unavailable");
                AudioDeviceInfo builtIn = preferBuiltIn ? AudioDevices.input(manager, false) : null;
                if (AudioDevices.PHONE.equals(selectedInput) && builtIn == null)
                    throw new IOException("手机麦克风暂不可用");
                int channels = pass < 2 ? primaryChannels(builtIn) : 1;
                int source = pass < 2 ? systemSource(manager, builtIn != null) : MediaRecorder.AudioSource.MIC;
                readSystem(timeline, builtIn, source,
                        channels, pass == 0, false, fallback);
                return;
            } catch (OutputFailure fatal) {
                throw fatal;
            } catch (IOException | RuntimeException ex) {
                if (!running()) return;
                if (ex instanceof SecurityException || !permitted()) throw new SecurityException("系统拒绝录音", ex);
                switchReason = "system retry " + (attempt + 1) + ": " + ex.getClass().getSimpleName();
                SessionStats.trace("audio.retry","attempt",attempt+1,"profile",pass,"cause",ex.getClass().getSimpleName());
                meterInput = null;
                timeline.sourceBoundary();
                if (!recovery.awaitRetry()) return;
            }
        }
    }

    private static final class MonitorFailure extends RuntimeException {
        MonitorFailure(RuntimeException cause) { super(cause); }
    }

    // Output and release failures must leave the retry loop. Preserve the failing stage.
    private static final class OutputFailure extends IOException {
        final String stage;
        OutputFailure(String stage, Exception cause) {
            super(stage, cause);
            this.stage = stage;
        }
    }

    private static String stage(Throwable error) {
        if (error instanceof OutputFailure) return ((OutputFailure)error).stage;
        if (error instanceof MonitorFailure) return "Monitor";
        if (error instanceof SecurityException) return "Permission";
        if (error instanceof IOException) return "PCM_IO";
        return error.getClass().getSimpleName();
    }

    private static int primaryChannels(AudioDeviceInfo input) {
        if (input == null || input.getChannelCounts().length==0) return 2;
        for (int count : input.getChannelCounts()) if (count == 2) return 2;
        return 1;
    }

    private void readSystem(PcmTimeline timeline, AudioDeviceInfo preferred, int source, int channels,
                            boolean floating, boolean requireBluetooth, boolean fallback) throws IOException {
        if (app.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            throw new IOException("未授予麦克风权限");
        }
        int rate = PcmTimeline.RATE, slot = floating ? 4 : 2, frameBytes = channels * slot;
        int encoding = floating ? AudioFormat.ENCODING_PCM_FLOAT : AudioFormat.ENCODING_PCM_16BIT;
        int mask = channels == 2 ? AudioFormat.CHANNEL_IN_STEREO : AudioFormat.CHANNEL_IN_MONO;
        int min = AudioRecord.getMinBufferSize(rate, mask, encoding);
        SessionStats.put("audio.systemRequest",AudioChecks.obj("source",source,"channels",channels,"mask",mask,"encoding",encoding,"rate",rate,"minBytes",min));
        if (min <= 0) throw new IOException("PCM profile unavailable");
        String sid=AudioJournal.instance.begin(null,"capture");
        AudioJournal.instance.event(sid,"REQUEST","source",source,"rate",rate,"channels",channels,"encoding",encoding,
                "preferredId",preferred==null?null:preferred.getId(),"fallback",fallback,"reason",switchReason);
        rawStats.reset();
        try{
        AudioRecord record = new AudioRecord.Builder().setAudioSource(source)
                .setAudioFormat(new AudioFormat.Builder().setEncoding(encoding).setSampleRate(rate).setChannelMask(mask).build())
                .setBufferSizeInBytes(Math.max(min * 2, rate * frameBytes / 5)).build();
        try {
            SessionStats.put("audio.init",record.getState());
            if (record.getState() != AudioRecord.STATE_INITIALIZED) throw new IOException("AudioRecord init failed");
            int clientRate = record.getSampleRate(), clientChannels = record.getChannelCount();
            int clientEncoding = record.getAudioFormat();
            boolean match = InputRecovery.compatible(rate, channels, encoding, clientRate, clientChannels, clientEncoding);
            AudioJournal.instance.event(sid, "CLIENT_FORMAT", "rate", clientRate, "channels", clientChannels,
                    "encoding", clientEncoding, "frameBytes", match ? frameBytes : null, "formatMatch", match);
            if (!match) throw new IOException("Unsupported AudioRecord client format");
            if (preferred != null && !record.setPreferredDevice(preferred))
                throw new IOException("Input route preference refused");
            if (!running()) return;
            record.startRecording();
            if (record.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING)
                throw new IOException("AudioRecord did not start");
            byte[] data = new byte[rate * frameBytes / 50];
            float[] floats = floating ? new float[data.length / 4] : null;
            AudioManager manager = app.getSystemService(AudioManager.class);
            AudioTimestamp timestamp = Build.VERSION.SDK_INT >= 24 ? new AudioTimestamp() : null;
            SampleClock sourceClock = new SampleClock(record.getSampleRate());
            long position = 0, lastValid = SystemClock.elapsedRealtimeNanos(), nextCheck = 0;
            long timeout = requireBluetooth ? 2_800_000_000L : NO_SYSTEM_PCM_NS;
            int routeId = -1, routeType = -1, stableFrames = 0;
            String routeName = null;
            boolean acceptable = false, confirmed = false;
            while (running()) {
                int count;
                if (floats == null) {
                    count = record.read(data, 0, data.length, AudioRecord.READ_NON_BLOCKING);
                } else {
                    int samples = record.read(floats, 0, floats.length, AudioRecord.READ_NON_BLOCKING);
                    if (samples < 0) throw new IOException("AudioRecord.read returned " + samples);
                    count = PcmFormat.floatsToPcm32(floats, samples, data);
                }
                long now = SystemClock.elapsedRealtimeNanos();
                if (count < 0 || count % frameBytes != 0) throw new IOException("Invalid AudioRecord byte count " + count);
                if (now >= nextCheck) {
                    if (!permitted()) throw new SecurityException("麦克风授权已撤销");
                    nextCheck = now + 80_000_000L;
                    AudioDeviceInfo actual = record.getRoutedDevice();
                    boolean silenced = false;
                    if (Build.VERSION.SDK_INT >= 29) {
                        AudioRecordingConfiguration config = record.getActiveRecordingConfiguration();
                        if (config != null) {
                            if (actual == null) actual = config.getAudioDevice();
                            silenced = config.isClientSilenced();
                        }
                    }
                    int id = actual == null ? -1 : actual.getId();
                    int type = actual == null ? -1 : actual.getType();
                    boolean valid = id != -1 && (preferred == null || id == preferred.getId())
                            && (!requireBluetooth || AudioDevices.bluetoothMic(type))
                            && !silenced
                            && (manager == null || (!manager.isMicrophoneMute() && routeIsPresent(manager, id)));
                    if (id != routeId || valid != acceptable) {
                        AudioJournal.instance.event(sid,routeId==-1?"ROUTE_OBSERVED":"ROUTE_CHANGED",
                            "from",routeId,"routeId",id,"type",type,"route",AudioRoutePolicy.input(type),
                            "accepted",valid,"silenced",silenced);
                        stableFrames = 0;
                        confirmed = false;
                        sourceClock = new SampleClock(record.getSampleRate());
                        try { timeline.sourceBoundary(); }
                        catch (IOException | RuntimeException failure) { throw new OutputFailure(stage(failure),failure); }
                        if (routeId != -1) switchReason = "route changed";
                        meterInput = null;
                    }
                    routeId = id;
                    routeType = type;
                    CharSequence product = actual == null ? null : actual.getProductName();
                    routeName = product == null ? null : product.toString();
                    acceptable = valid;
                }
                int n = count / frameBytes;
                if (n > 0 && acceptable) {
                    lastValid = now;
                    stableFrames += n;
                    if (Build.VERSION.SDK_INT >= 24
                            && record.getTimestamp(timestamp, AudioTimestamp.TIMEBASE_BOOTTIME) == AudioRecord.SUCCESS) {
                        sourceClock.observe(timestamp.framePosition, timestamp.nanoTime, false);
                    } else if (!sourceClock.ready()) {
                        sourceClock.observe(position + n, now, true);
                    }
                    if (stableFrames >= rate / 50) {
                        if (!confirmed) {
                            org.json.JSONObject routeInfo=AudioChecks.record(record);
                            AudioJournal.instance.event(sid,"START_TRANSFER","route",routeInfo);
                            AudioJournal.instance.event(sid,"FIRST_VALID_PCM","verifiedFrames",stableFrames);
                            SessionStats.put("audio.actual",routeInfo);
                            SessionStats.put("audio.readBytes",count);
                            String route=AudioRoutePolicy.input(routeType);
                            timeline.input(route + " port=" + routeId + " " + clientRate + "Hz " + channels
                                    + "ch " + (floating ? "float32" : "pcm16") + "/" + slot + "B"
                                    + (channels == 1 && format.channels >= 2 ? " mono-copy" : "")
                                    + (format.channels > 2 ? " padded" : ""), switchReason);
                            meterInput = new MeterInput(routeType == AudioDeviceInfo.TYPE_BUILTIN_MIC
                                    ? route : deviceName(routeName,route),channels,record.getSampleRate(),floating?32:16,route);
                            Log.i(TAG, "AudioRecord route=" + routeId + " type=" + routeType + " source=" + source
                                    + " float=" + floating + " channels=" + channels);
                            confirmed = true;
                        }
                        usedSystem = true;
                        sample(data,n*frameBytes,channels,slot,slot*8);
                        try {
                            timeline.accept(data, n * frameBytes, channels, slot, slot * 8, true,
                                    sourceClock.at(position), sourceClock.step, clock, Long.MAX_VALUE);
                        } catch (IOException | RuntimeException failure) { throw new OutputFailure(stage(failure),failure); }
                    }
                }
                position += n;
                if (now - lastValid > timeout) throw new IOException("No PCM from a verified input route");
                if (n == 0) SystemClock.sleep(4);
            }
        } finally {
            try {
                AudioJournal.instance.event(sid,"AUDIO_RECORD_STOP_BEGIN");
                try {
                    if (record.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) record.stop();
                } catch (RuntimeException stopError) { SessionStats.event("AudioRecord.stop",stopError); }
                AudioJournal.instance.event(sid,"AUDIO_RECORD_STOP_END");
            } finally {
                meterInput = null;
                AudioJournal.instance.event(sid,"AUDIO_RECORD_RELEASE_BEGIN");
                try { record.release(); }
                catch (RuntimeException releaseError) { throw new OutputFailure("AudioRecord.release",releaseError); }
                AudioJournal.instance.event(sid,"AUDIO_RECORD_RELEASE_END");
            }
        }
        }catch(IOException | RuntimeException e){
            AudioJournal.instance.event(sid,"FAILED","stage",e instanceof OutputFailure?stage(e):"AudioRecord","error",e.getClass().getSimpleName());throw e;
        }finally{
            AudioJournal.instance.event(sid,"PCM","stats",AudioChecks.stats(rawStats));
            AudioJournal.instance.event(sid,"CLOSE_DEVICE","streamStarted",rawStats.total>0);
        }
    }

    private static String deviceName(String product, String fallback) {
        if (product == null) return fallback;
        String name = product.replace('\n', ' ').replace('\r', ' ').trim();
        return name.isEmpty() ? fallback : name;
    }

    private static boolean routeIsPresent(AudioManager manager, int routeId) {
        for (AudioDeviceInfo input : manager.getDevices(AudioManager.GET_DEVICES_INPUTS))
            if (input.getId() == routeId) return true;
        return false;
    }

    /** Estimates source frame cadence against BOOTTIME. Bounds corrections to reject queue jitter. */
    private static final class SampleClock {
        final double nominal;
        double step;
        private long referenceFrame, referenceNs, slopeFrame, slopeNs;
        private boolean estimated;

        SampleClock(int rate) {
            nominal = step = 1_000_000_000.0 / rate;
        }

        boolean ready() { return referenceNs > 0; }
        long at(long frame) { return referenceNs + Math.round((frame - referenceFrame) * step); }

        void observe(long frame, long time, boolean arrival) {
            if (time <= 0) return;
            // API 24 may initially return only a read time. Replace it once a real
            // AudioRecord timestamp is available. USB always uses the URB clock.
            if (!ready() || (!arrival && estimated)) {
                referenceFrame = slopeFrame = frame;
                referenceNs = slopeNs = time;
                estimated = arrival;
                return;
            }
            if (frame <= slopeFrame || time - slopeNs < (arrival ? 1_500_000_000L : 750_000_000L)) return;
            double measured = (time - slopeNs) / (double)(frame - slopeFrame);
            if (Math.abs(measured / nominal - 1.0) < 0.004) {
                long predicted = at(frame);
                long phase = Math.max(-1_500_000, Math.min(1_500_000, time - predicted));
                referenceFrame = frame;
                referenceNs = predicted + phase;
                step = 0.85 * step + 0.15 * measured;
            }
            slopeFrame = frame;
            slopeNs = time;
        }
    }
}
