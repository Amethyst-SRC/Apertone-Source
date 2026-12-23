package com.miuicam.recorder.engine;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import com.miuicam.recorder.settings.AudioFxSettings;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;

/** Bounded monitoring work. A blocked or absent playback device never holds capture up. */
final class AudioLiveMonitor implements AutoCloseable {
    private static final String TAG = "MCAM_Monitor";
    private static final int RATE = PcmTimeline.RATE;
    private static final byte[] SILENCE = new byte[RATE * PcmTimeline.FRAME_BYTES / 100];
    private final AudioManager manager;
    private final ArrayBlockingQueue<byte[]> queue = new ArrayBlockingQueue<>(4);
    private final Thread worker;
    private final MonitorWrites writes = new MonitorWrites();
    private volatile AudioFxSettings preferences;
    private volatile boolean closed;
    private volatile AudioInputMeter outputMeter;
    private volatile AudioEffectTelemetry telemetry;
    private volatile int sourceGeneration;
    private volatile String status = "";

    private final String take;
    AudioLiveMonitor(Context context, AudioFxSettings preferences,String take) {
        this.take=take;
        manager = context.getSystemService(AudioManager.class);
        this.preferences = preferences;
        worker = new Thread(this::run, TAG);
        worker.start();
    }

    void configure(AudioFxSettings preferences) { this.preferences = preferences; }
    String status() { return preferences.monitorEnabled ? status : ""; }

    void showOutputMeter(boolean show) {
        if (show && outputMeter == null) outputMeter = new AudioInputMeter(false, true);
        if (!show) {
            outputMeter = null;
            telemetry = null;
        }
    }

    AudioInputMeter.Reading outputLevels() {
        AudioInputMeter meter = outputMeter;
        return meter == null ? null : meter.snapshot();
    }

    AudioEffectTelemetry telemetry() { return outputMeter == null ? null : telemetry; }

    void offer(byte[] pcm, int bytes) {
        if (bytes == 0 || (outputMeter == null
                && (!preferences.monitorEnabled || preferences.monitorDevice.isEmpty()))) return;
        byte[] block = Arrays.copyOf(pcm, bytes);
        if (!queue.offer(block)) {
            byte[] stale = queue.poll();
            if (stale != null) writes.queueDrops.addAndGet(stale.length/4);
            if (!queue.offer(block)) writes.queueDrops.addAndGet(block.length/4);
        }
    }

    void boundary() {
        for (byte[] stale; (stale = queue.poll()) != null;) writes.queueDrops.addAndGet(stale.length/4);
        sourceGeneration++;
        telemetry = null;
    }

    private void run() {
        Playback output = null;
        TakeEffects dsp = null;
        AudioFxSettings applied = null;
        int generation = -1;
        long retryAt = 0, nextTelemetry = 0;
        String lastDevice = "";
        try {
            while (!closed) {
                AudioFxSettings next = preferences;
                AudioInputMeter meter = outputMeter;
                if (!lastDevice.equals(next.monitorDevice)) {
                    lastDevice = next.monitorDevice;
                    retryAt = 0;
                }
                AudioDeviceInfo device = next.monitorEnabled ? AudioDevices.output(manager, next.monitorDevice) : null;
                if (output != null && (device == null || output.id != device.getId())) {
                    output.close();
                    output = null;
                }
                if (device == null) {
                    status = next.monitorEnabled ? (next.monitorDevice.isEmpty() ? "请选择耳返输出" : "耳返设备未连接") : "";
                    if (meter == null) dsp = null;
                }
                byte[] pcm = queue.poll(100, TimeUnit.MILLISECONDS);
                if (pcm == null || closed || (device == null && meter == null)) continue;

                int currentGeneration = sourceGeneration;
                if (dsp == null || generation != currentGeneration) {
                    if (output != null) output.clearBufferedAudio();
                    if (meter != null) meter.reset();
                    dsp = new TakeEffects(RATE, 2, 2, 16, 16, next.config);
                    generation = currentGeneration;
                } else if (next != applied) {
                    dsp.update(next.config);
                }
                applied = next;
                dsp.manualGainDb = next.inputGain;
                dsp.autoGain = next.autoGain;
                byte[] processed = dsp.process(pcm, pcm.length);
                if (meter != null && currentGeneration == sourceGeneration) {
                    meter.accept(processed, processed.length);
                    long now = SystemClock.elapsedRealtime();
                    if (now >= nextTelemetry && meter == outputMeter) {
                        telemetry = new AudioEffectTelemetry(dsp.meter());
                        nextTelemetry = now + 90;
                    }
                }

                if (device == null || !preferences.monitorEnabled || !lastDevice.equals(preferences.monitorDevice)
                        || generation != sourceGeneration || SystemClock.elapsedRealtime() < retryAt) continue;
                try {
                    if (output == null) output = new Playback(manager, device,take);
                    status = output.write(processed) ? "耳返开启"
                            : output.verified ? "耳返输出拥塞，已丢弃未写入帧" : "正在确认耳返路由…";
                } catch (IOException | RuntimeException ex) {
                    status = "耳返路由不可用";
                    Log.w(TAG, status, ex);
                    if (output != null) output.close();
                    output = null;
                    retryAt = SystemClock.elapsedRealtime() + 500;
                }
            }
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException ex) {
            status = "实时处理不可用";
            Log.w(TAG, status, ex);
        } finally {
            if (output != null) output.close();
        }
    }

    @Override public void close() {
        closed = true;
        worker.interrupt();
        try { worker.join(300); } catch (InterruptedException ex) { Thread.currentThread().interrupt(); }
    }

    private final class Playback implements AutoCloseable {
        final AudioTrack track;
        final int id;
        private final AudioDevices.CommunicationRoute communicationRoute;
        private final AudioTrack.OnRoutingChangedListener routeListener = routing -> muteIfRerouted();
        private boolean verified, closed;

        final String tid;
        final String monitorId=AudioJournal.id();
        private AudioDeviceInfo observed;
        private String state="INACTIVE",lastMismatch="";
        private int observedCount;
        Playback(AudioManager manager, AudioDeviceInfo device,String take) throws IOException {
            tid=take;
            id = device.getId();
            int mask = AudioFormat.CHANNEL_OUT_STEREO;
            int min = AudioTrack.getMinBufferSize(RATE, mask, AudioFormat.ENCODING_PCM_16BIT);
            int usage = AudioRoutePolicy.communicationOutput(device.getType()) ? AudioAttributes.USAGE_VOICE_COMMUNICATION
                    : AudioAttributes.USAGE_MEDIA;
            communicationRoute = AudioRoutePolicy.communicationOutput(device.getType())
                    ? AudioDevices.CommunicationRoute.acquire(manager, device) : null;
            AudioTrack building = null;
            try {
                building = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder().setUsage(usage).build())
                    .setAudioFormat(new AudioFormat.Builder().setSampleRate(RATE).setChannelMask(mask)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                    .setTransferMode(AudioTrack.MODE_STREAM).setBufferSizeInBytes(Math.max(min, SILENCE.length * 3))
                    .build();
                track = building;
                if (track.getState()!=AudioTrack.STATE_INITIALIZED)throw new IllegalStateException("Monitor init failed");
                boolean accepted=track.setPreferredDevice(device);
                AudioJournal.instance.monitor(tid,monitorId,id,null,track,"PREFERENCE",accepted,0);
                if (!accepted)throw new IllegalStateException("Preferred output refused");
                track.setVolume(0);
                track.addOnRoutingChangedListener(routeListener, new Handler(Looper.getMainLooper()));
                track.play();
            } catch (RuntimeException ex) {
                if (building != null) building.release();
                if (communicationRoute != null) communicationRoute.close();
                throw ex;
            }
        }

        private AudioDeviceInfo verifiedRoute() {
            if(Build.VERSION.SDK_INT>=36){
                List<AudioDeviceInfo> devices=track.getRoutedDevices();
                observedCount=devices.size();
                observed=devices.isEmpty()?null:devices.get(0);
            }else{
                observed=track.getRoutedDevice();
                observedCount=observed==null?0:1;
            }
            state=AudioRoutePolicy.output(track.getPlayState()==AudioTrack.PLAYSTATE_PLAYING,id,
                observed==null?-1:observed.getId(),observedCount);
            return state.equals("VERIFIED")?observed:null;
        }

        private synchronized void muteIfRerouted() {
            if (closed) return;
            if (verifiedRoute() == null) track.setVolume(0);
        }

        synchronized void clearBufferedAudio() {
            track.setVolume(0);
            track.pause();
            track.flush();
            track.play();
            verified = false;
        }

        synchronized boolean write(byte[] pcm) {
            AudioDeviceInfo routed = verifiedRoute();
            if (routed == null) {
                track.setVolume(0);
                if(!lastMismatch.equals(state)){
                    lastMismatch=state;
                    AudioJournal.instance.monitor(tid,monitorId,id,observed,track,state,true,observedCount);
                }
                if (verified) throw new IllegalStateException("Monitor output route changed");
                writes.routeDrops += pcm.length / 4;
                if (track.write(SILENCE, 0, SILENCE.length, AudioTrack.WRITE_NON_BLOCKING) < 0)
                    throw new IllegalStateException("Monitor route probe failed");
                return false;
            }
            if (!verified) {
                verified = true;
                AudioJournal.instance.monitor(tid,monitorId,id,routed,track,"VERIFIED",true,observedCount);
                Log.i(TAG, "Verified headphone route id=" + id + " type=" + routed.getType());
            }
            track.setVolume(1f);
            if (pcm.length == 0) return true;
            int result = track.write(pcm, 0, pcm.length, AudioTrack.WRITE_NON_BLOCKING);
            boolean complete = writes.accept(pcm.length, result);
            if (result < 0) throw new IllegalStateException("AudioTrack write failed");
            return complete;
        }

        @Override public synchronized void close() {
            closed = true;
            try {
                org.json.JSONObject totals=AudioChecks.obj("monitorSessionId",monitorId,"takeId",tid,
                        "scope","monitor worker cumulative","requestedFrames",writes.requested,
                        "acceptedFrames",writes.written,"unwrittenFrames",writes.dropped,
                        "full",writes.full,"short",writes.partial,"zero",writes.zero,"errors",writes.error,
                        "routeDrops",writes.routeDrops,"queueDrops",writes.queueDrops.get(),
                        "trackUnderruns",Build.VERSION.SDK_INT>=24?track.getUnderrunCount():null);
                SessionStats.put("monitor.writes",totals);
                AudioJournal.instance.monitorWrites(totals);
                AudioJournal.instance.monitor(tid,monitorId,id,null,track,"CLOSE",true,0);
                track.removeOnRoutingChangedListener(routeListener);
                track.setVolume(0);
                track.pause();
                track.flush();
            } catch (IllegalStateException ignored) {
            } finally {
                try { track.release(); }
                finally { if (communicationRoute != null) communicationRoute.close(); }
            }
        }
    }
}
