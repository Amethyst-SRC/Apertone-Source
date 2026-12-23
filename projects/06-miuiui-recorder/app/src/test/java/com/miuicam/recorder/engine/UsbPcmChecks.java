package com.miuicam.recorder.engine;

import com.nbrecorder.audio.FxConfig;

import java.io.File;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/** Tests the capture writer, optional DSP and the actual bytes in the MP4, without Android. */
public final class UsbPcmChecks {
    private static final long ORIGIN = 1_000_000_000L;
    private static int assertions;
    private static File directory;

    private static void check(boolean value, String label) {
        assertions++;
        if (!value) throw new AssertionError(label);
    }

    private static byte[] command(String... args) throws Exception {
        Process p = new ProcessBuilder(args).redirectError(ProcessBuilder.Redirect.INHERIT).start();
        byte[] result = p.getInputStream().readAllBytes();
        check(p.waitFor() == 0, Arrays.toString(args));
        return result;
    }

    private static File video(boolean fast) throws Exception {
        File video = new File(directory, fast ? "fast.mp4" : "tail.mp4");
        command("ffmpeg", "-v", "error", "-y", "-f", "lavfi", "-i", "testsrc2=size=160x96:rate=30:d=1",
                "-c:v", "mpeg4", "-an", "-movflags", fast ? "+faststart" : "0", video.getPath());
        return video;
    }

    private static byte[] videoBytes(File file) throws Exception {
        return command("ffmpeg", "-v", "error", "-xerror", "-i", file.getPath(),
                "-map", "0:v:0", "-c", "copy", "-f", "data", "-");
    }

    private static void mux(File video, File raw, PcmFormat f, byte[] expected, String label) throws Exception {
        File target = new File(directory, label + ".mp4");
        PcmMp4.mux(video, raw, target, 0);
        String probe = new String(command("ffprobe", "-v", "error", "-select_streams", "a:0",
                "-show_entries", "stream=codec_name,sample_rate,channels,bits_per_sample,bit_rate,duration",
                "-of", "default=nw=1", target.getPath()), StandardCharsets.UTF_8);
        for (String field : List.of("sample_rate=" + f.rate, "channels=" + f.channels,
                "bits_per_sample=" + f.bits, "codec_name=pcm_s" + f.bits + "le",
                "bit_rate=" + (8 * f.bytesPerSecond), "duration=1.000000"))
            check(probe.lines().anyMatch(field::equals), label + " missing " + field + " in " + probe);
        byte[] decoded = command("ffmpeg", "-v", "error", "-xerror", "-i", target.getPath(),
                "-map", "0:a:0", "-f", "s" + f.bits + "le", "-");
        check(Arrays.equals(decoded, expected), label + " decoded PCM differs");
        check(Arrays.equals(videoBytes(video), videoBytes(target)), label + " video bitstream changed");
        System.out.println("PCM round trip OK " + label + " " + (f.bytesPerSecond * 8) + " bps");
    }

    private static void capture(int rate, int channels, int bits, int slot, File video) throws Exception {
        String label = rate + "-" + channels + "ch-" + bits + "in" + (slot * 8);
        PcmFormat f = new PcmFormat(rate, channels, bits);
        File raw = new File(directory, label + ".wav");
        File processed = new File(directory, label + "-fx.wav");
        byte[] expected = new byte[f.bytesPerSecond];
        new Random(78).nextBytes(expected); // includes nonzero low bytes and both signs
        byte[] packet = new byte[rate * channels * slot];
        Arrays.fill(packet, (byte)0xad); // USB padding must never survive packing
        for (int i = 0; i < rate * channels; i++)
            System.arraycopy(expected, i * f.width, packet, (i + 1) * slot - f.width, f.width);
        PcmTimeline.Clock clock = new PcmTimeline.Clock();
        clock.origin = ORIGIN;
        int[] preview = {0};
        List<PcmTimeline.Span> spans;
        try (PcmTimeline pcm = new PcmTimeline(raw, true, null, new PcmTimeline.Tap() {
            public void accept(byte[] data, int bytes, long frame) {
                preview[0] += bytes;
                Arrays.fill(data, 0, bytes, (byte)0);
            }
            public void boundary() {}
        })) {
            pcm.startUsb(rate, channels, bits);
            for (int pos = 0; pos < rate; pos += 283) {
                int n = Math.min(283, rate - pos);
                int stride = channels * slot;
                byte[] block = Arrays.copyOfRange(packet, pos * stride, (pos + n) * stride);
                double step = 1e9 / (rate * 1.00025);
                pcm.accept(block, block.length, channels, slot, bits, true,
                        ORIGIN + Math.round(pos * step), step, clock, Long.MAX_VALUE);
            }
            spans = pcm.spans();
            check(pcm.frames() == rate, label + " packet jitter altered frame count");
            check(preview[0] == 48000 * 4, label + " preview format");
        }
        PcmTimeline.fitToVideo(raw, 1_000_000, 0);
        byte[] wav = Files.readAllBytes(raw.toPath());
        check(Arrays.equals(expected, Arrays.copyOfRange(wav, 44, 44 + expected.length)), label + " low bits lost");
        FxConfig flat = new FxConfig();
        flat.enabled = true;
        flat.limiter = false;
        VideoAudioFx.render(raw, processed, spans, flat, -6, false);
        byte[] fx = Files.readAllBytes(processed.toPath());
        check(fx.length == wav.length, label + " DSP length");
        check(Arrays.equals(fx, 0, 44, wav, 0, 44), label + " DSP header");
        int sample = f.frameBytes * (rate / 2) + 44;
        int in = PcmFormat.signed(wav, sample, f.width);
        int out = PcmFormat.signed(fx, sample, f.width);
        check(Math.abs(out - in * Math.pow(10, -6 / 20.0)) < Math.max(2, Math.abs(in) * 0.00001),
                label + " DSP sample " + in + " -> " + out);
        VideoAudioFx.render(raw, processed, spans, flat, 0, false,
                List.of(new VideoAudioFx.Change(rate / 2, flat, -6, false)));
        check(processed.length() == wav.length, label + " live DSP length");
        if (video != null && (bits != 16 || rate > 65535)) mux(video, raw, f, expected, label);
    }

    private static void drift(int ppm) throws Exception {
        File raw = new File(directory, "usb-clock.wav");
        PcmTimeline.Clock clock = new PcmTimeline.Clock();
        clock.origin = ORIGIN;
        int rate = 48000;
        double step = 1e9 / (rate * (1 + ppm / 1e6));
        byte[] packet = new byte[480 * 3];
        Arrays.fill(packet, (byte)0x53);
        try (PcmTimeline pcm = new PcmTimeline(raw, true, null)) {
            pcm.startUsb(rate, 1, 24);
            for (int i = 0; i < 6000; i++) {
                pcm.accept(packet, packet.length, 1, 3, 24, true,
                        ORIGIN + Math.round(i * 480 * step), step, clock, Long.MAX_VALUE);
            }
            check(Math.abs(pcm.frames() - 60 * rate / (1 + ppm / 1e6)) <= rate * .0051, "clock drift");
        }
        byte[] wav = Files.readAllBytes(raw.toPath());
        boolean same = true;
        for (int i = 44; i < wav.length - 1; i++) same &= wav[i] == 0x53;
        check(same, "clock correction changed sample words or inserted silence");
    }

    private static void fallback() throws Exception {
        File raw = new File(directory, "fallback.wav");
        PcmTimeline.Clock c = new PcmTimeline.Clock();
        c.origin = ORIGIN;
        byte[] packet = new byte[9600 * 3];
        Arrays.fill(packet, (byte)0x34);
        try (PcmTimeline pcm = new PcmTimeline(raw, true, null)) {
            pcm.startUsb(96000, 1, 24);
            pcm.accept(packet, packet.length, 1, 3, 24, true, ORIGIN, 1e9 / 96000, c, Long.MAX_VALUE);
            c.pause(ORIGIN + 100_000_000);
            c.resume(ORIGIN + 200_000_000);
            pcm.startSystem();
            byte[] system = new byte[4800 * 4];
            Arrays.fill(system, (byte)0x12);
            pcm.accept(system, system.length, 2, 2, 16, true, ORIGIN + 210_000_000, 1e9 / 48000, c, Long.MAX_VALUE);
            check(pcm.frames() == 20160, "switch gap and pause");
        }
        PcmTimeline.fitToVideo(raw, 210010, 0);
        try (RandomAccessFile in = new RandomAccessFile(raw, "r")) {
            PcmFormat f = PcmFormat.read(in);
            check(f.channels == 1 && f.rate == 96000 && f.bits == 24, "fallback format");
            check(f.dataBytes(in) == 20161 * 3 && in.length() == 44 + 20161 * 3 + 1, "odd RIFF pad");
            in.seek(44 + 9600 * 3);
            byte[] gap = new byte[960 * 3];
            in.readFully(gap);
            check(Arrays.equals(gap, new byte[gap.length]), "switch silence");
            in.seek(44 + 14000 * 3);
            check(in.readUnsignedByte() == 0 && in.readUnsignedShort() == 0x1212, "system sample alignment");
        }
        PcmTimeline.fitToVideo(raw, 200000, 0);
        check(raw.length() == 44 + 19200 * 3, "trim odd RIFF");
    }

    private static void channelStats(){
        ChannelStats stats=new ChannelStats();
        byte[] data=new byte[1024];
        for(int i=0;i<128;i++){
            data[i*8+3]=data[i*8+7]=(byte)(i-64);
        }
        stats.add(data,data.length,2,4,24);
        check(stats.frames==128&&stats.unequal==0&&stats.correlation()==1,"duplicated 24 in 32");
        check(Math.abs(stats.peakL-.5)<1e-7,"24 in 32 alignment");
        stats.reset();
        for(int i=0;i<128;i++)data[i*8+7]=(byte)-data[i*8+3];
        stats.add(data,data.length,2,4,32);
        check(stats.unequal==127&&stats.correlation()==-1,"anti-phase");
        stats.reset();
        for(int i=0;i<128;i++)data[i*8+7]=0;
        stats.add(data,data.length-1,2,4,32);
        check(stats.incomplete==7&&stats.peakR==0&&stats.verdict().contains("单侧"),"dead right channel");
        stats.reset();
        stats.add(new byte[384],384,1,3,24);
        check(stats.count==1&&stats.frames==128&&Double.isNaN(stats.correlation()),"mono 24-bit");
    }

    public static void main(String[] args) throws Exception {
        channelStats();
        directory = new File(args[0]);
        boolean ffmpeg = args.length > 1;
        File fast = ffmpeg ? video(true) : null, tail = ffmpeg ? video(false) : null;
        capture(48000, 2, 16, 2, fast);
        capture(48000, 2, 24, 3, tail);
        capture(44100, 1, 24, 3, fast);
        capture(96000, 2, 24, 4, fast);
        capture(192000, 2, 32, 4, tail);
        capture(48000, 6, 24, 4, fast);
        capture(96000, 1, 16, 2, tail);
        drift(250);
        drift(-250);
        fallback();
        System.out.println("PASS " + assertions + " USB PCM assertions");
    }
}
