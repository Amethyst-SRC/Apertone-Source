package com.miuicam.recorder.settings;

import com.nbrecorder.audio.UacDescriptors;
import com.nbrecorder.audio.UacDescriptors.Mode;
import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import java.util.List;

/** Run on the host via scripts/06-audio-tests.ps1. No Android device required. */
public final class UsbFormatChecks {
    private static int count;
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
        count++;
    }

    private static void bytes(ByteArrayOutputStream out, int... bytes) {
        for (int b : bytes) out.write(b);
    }

    private static void alt(ByteArrayOutputStream out, int alt, int bits, int slot, int channels, int rate) {
        bytes(out, 9,4,1,alt,1,1,2,0,0, 7,36,1,1,1,1,0,
                11,36,2,1,channels,slot,bits,1,rate,rate>>8,rate>>16,
                7,5,129,1,0,4,1);
    }

    public static void main(String[] args) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        bytes(out, 9,2,0,0,2,1,0,128,50, 9,4,0,0,0,1,1,0,0);
        alt(out, 1, 16, 2, 1, 44100);
        alt(out, 2, 24, 4, 2, 48000);
        alt(out, 3, 32, 4, 2, 96000);
        alt(out, 4, 32, 3, 2, 48000);
        bytes(out, 9,2,0,0,2,2,0,128,50);
        alt(out, 1, 16, 2, 2, 192000);
        List<Mode> modes = UacDescriptors.parse(out.toByteArray(), 1).modes;
        check(modes.size() == 3, "ignore inactive config and invalid bit depth");
        UsbFormats formats = new UsbFormats(modes);
        check(formats.supports(0, 0, 0) && formats.supports(24, 2, 48000), "automatic and exact");
        check(!formats.supports(32, 2, 48000), "24 valid bits in four bytes is not 32 bit");
        check(!formats.supports(16, 2, 44100), "no Cartesian product of USB settings");
        check(formats.options(UsbFormats.BITS, 0, 2, 0).equals(Arrays.asList("24 bit", "32 bit")), "stereo depths");
        check(formats.options(UsbFormats.RATE, 24, 0, 0).equals(Arrays.asList("48000 Hz")), "rate filtered by bits");
        check(formats.options(UsbFormats.CHANNELS, 16, 0, 0).equals(Arrays.asList("单声道")), "mono only");
        check(formats.details.contains("705.6 kbps") && formats.details.contains("2304 kbps"), "PCM payload");
        check(UsbFormats.parse(UsbFormats.RATE, "自动（跟随设备）") == 0, "automatic label");
        check(UsbFormats.parse(UsbFormats.BITS, "24 bit") == 24, "stored bit depth");
        check(UsbFormats.parse(UsbFormats.CHANNELS, "立体声") == 2, "legacy stereo");
        check(UsbFormats.parse(UsbFormats.CHANNELS, "6 声道") == 6, "multichannel");
        check(UsbFormats.parse(UsbFormats.RATE, "88200 Hz") == 88200, "non-preset rate");
        check(UsbFormats.parse(UsbFormats.RATE, "384000 Hz") == 0, "capture rate limit");

        out.reset();
        bytes(out, 9,2,0,0,2,1,0,128,50, 9,4,0,0,0,1,1,32,0,
                8,36,10,10,3,7,0,0, 12,36,3,4,1,1,0,2,10,0,0,0,
                9,4,1,1,1,1,2,32,0, 16,36,1,4,0,1,1,0,0,0,2,0,0,0,0,0,
                6,36,2,1,3,24, 7,5,129,1,64,2,1);
        Mode m = UacDescriptors.parse(out.toByteArray(), 1).modes.get(0);
        check(m.clockEntity == 10 && m.version == 2 && m.matches(24, 2, 0), "UAC2 terminal clock");
        check(new UsbFormats(Arrays.asList(m)).incomplete, "unknown clock is not an invented rate");
        m.ranges.add(new UacDescriptors.RateRange(32000, 192000, 16000));
        m.limitBandwidth(1000);
        check(m.accepts(96000) && !m.accepts(192000), "packet bandwidth cap");
        check(!m.accepts(44100) && m.selectableRates().contains(48000), "clock step");
        m.limitBandwidth(8000);
        check(m.accepts(192000), "high speed packet budget");
        m.ranges.clear();
        m.currentRateOnly = true;
        m.rates.add(48000);
        check(new UsbFormats(Arrays.asList(m)).summary.contains("仅显示已确认"), "current rate only");
        System.out.println("PASS " + count + " USB format assertions");
    }
}
