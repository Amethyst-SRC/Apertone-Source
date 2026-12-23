package com.miuicam.recorder.settings;

import com.nbrecorder.audio.FxConfig;
import java.util.HashMap;
import java.util.Map;

/** A take owns one validated snapshot for both USB and AudioRecord. */
public final class AudioFxSettings {
    private static final String INPUT = "输入增益";
    private static final String EQ = "参数均衡";
    private static final String NOISE = "降噪与噪声门";
    private static final String COMPRESSOR = "动态压缩";
    private static final String LIMITER = "峰值限幅";

    public final FxConfig config;
    public final double inputGain;
    public final boolean autoGain, render, meter;
    public final boolean monitorEnabled;
    public final String monitorDevice;

    public AudioFxSettings(CameraSettings settings) { this(settings, false); }

    AudioFxSettings(CameraSettings settings, boolean graph) {
        config = new FxConfig();
        config.enabled = graph || on(settings, "audio.fx.enabled", false);
        meter = on(settings, "audio.meter", true);
        monitorEnabled = on(settings, "audio.monitor.enabled", false);
        monitorDevice = settings.get("audio.monitor.device", "");
        inputGain = config.enabled ? settings.number(INPUT, "audio.fx.gain") : 0;
        autoGain = config.enabled && on(settings, "audio.fx.agc", false);
        if (config.enabled) {
            config.eq = on(settings, "audio.fx.eq", false);
            config.preGain = settings.number(EQ, "audio.fx.preGain");
            config.postGain = settings.number(INPUT, "audio.fx.postGain");
            config.bands.clear();
            int bands = AudioFxPresets.bandCount(settings);
            for (int i = 1; i <= bands; i++) {
                String key = "audio.fx.band." + i + ".";
                String page = "均衡频段 " + i;
                FxConfig.Band band = new FxConfig.Band(settings.number(page, key + "frequency"));
                band.enabled = on(settings, key + "enabled", i <= 5);
                int type = java.util.Arrays.asList(FxConfig.TYPES).indexOf(settings.get(key + "type", "PEAK"));
                band.type = Math.max(0, type);
                band.gain = settings.number(page, key + "gain");
                band.q = settings.number(page, key + "q");
                config.bands.add(band);
            }
            config.denoise = on(settings, "audio.fx.denoise", false);
            config.noiseMode = "人声".equals(settings.get("audio.fx.noiseMode", "通用")) ? 1 : 0;
            boolean gate = on(settings, "audio.fx.gate", false);
            com.miuicam.recorder.engine.TakeEffects.gate(config, gate);
            config.noiseStrength = settings.number(NOISE, "audio.fx.noiseStrength");
            config.gateThreshold = settings.number(NOISE, "audio.fx.gateThreshold");
            config.gateHold = settings.number(NOISE, "audio.fx.gateHold");
            config.gateRelease = settings.number(NOISE, "audio.fx.gateRelease");
            config.gateRange = settings.number(NOISE, "audio.fx.gateRange");
            config.compressor = on(settings, "audio.fx.compressor", false);
            config.autoMakeup = on(settings, "audio.fx.autoMakeup", false);
            config.threshold = settings.number(COMPRESSOR, "audio.fx.threshold");
            config.ratio = settings.number(COMPRESSOR, "audio.fx.ratio");
            config.knee = settings.number(COMPRESSOR, "audio.fx.knee");
            config.attack = settings.number(COMPRESSOR, "audio.fx.attack");
            config.release = settings.number(COMPRESSOR, "audio.fx.release");
            config.makeup = settings.number(COMPRESSOR, "audio.fx.makeup");
            config.limiter = on(settings, "audio.fx.limiter", false);
            config.lookahead = on(settings, "audio.fx.lookahead", true);
            config.ceiling = settings.number(LIMITER, "audio.fx.ceiling");
            config.limiterAttack = settings.number(LIMITER, "audio.fx.limiterAttack");
            config.limiterRelease = settings.number(LIMITER, "audio.fx.limiterRelease");
            config.lookaheadMs = settings.number(LIMITER, "audio.fx.lookaheadMs");
            config.limiterDrive = settings.number(LIMITER, "audio.fx.limiterDrive");
        }
        if (!graph && com.miuicam.recorder.engine.TakeEffects.excessive(config)) {
            config.eq = false;
            com.miuicam.recorder.engine.SessionStats.put("audio.eq","组合增益过高，已旁路均衡");
        }
        render = !config.bypass() || inputGain != 0 || autoGain;
    }

    private static boolean on(CameraSettings settings, String key, boolean fallback) {
        return "true".equals(settings.get(key, String.valueOf(fallback)));
    }

    static void applyPreset(CameraSettings settings, String preset) {
        Map<String, String> values = new HashMap<>();
        values.put(AudioFxPresets.ACTIVE_NAME, preset);
        if ("峰值保护".equals(preset) || "人声".equals(preset)) {
            values.put("audio.fx.enabled", "true");
            values.put("audio.fx.limiter", "true");
        }
        if ("人声".equals(preset)) {
            values.put("audio.fx.denoise", "true");
            values.put("audio.fx.noiseMode", "人声");
            values.put("audio.fx.noiseStrength", "0.35");
            values.put("audio.fx.gate", "true");
            values.put("audio.fx.compressor", "true");
            values.put("audio.fx.ratio", "2");
        }
        settings.replaceGroup("audio.fx.", values);
    }
}
