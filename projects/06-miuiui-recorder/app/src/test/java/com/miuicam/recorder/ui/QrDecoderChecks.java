package com.miuicam.recorder.ui;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;

import java.util.Arrays;
import java.util.Collections;

public final class QrDecoderChecks {
    private static int checks;

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
        checks++;
    }

    public static void main(String[] args) throws Exception {
        final int w = 1080, h = 1440;
        byte[] luma = new byte[w * h];
        check(QrDecoder.decode(luma, w, h) == null, "blank frame");
        for (String text : new String[]{"https://example.org/photo?test=small&n=123456789",
                "相机测试\n第二行", "WIFI:T:WPA;S:Lab;P:example;;", "intent://example/#Intent;end"}) {
            BitMatrix code = new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 124, 124,
                    Collections.singletonMap(EncodeHintType.CHARACTER_SET, "UTF-8"));
            for (int rotation = 0; rotation < 4; rotation++) {
                Arrays.fill(luma, (byte) 78);
                // Off-center, roughly the size of a QR on a business card at 1x.
                int left = rotation == 0 ? 42 : 360, top = rotation == 3 ? 100 : 864;
                for (int y = 0; y < code.getHeight(); y++) {
                    for (int x = 0; x < code.getWidth(); x++) {
                        luma[(top + y) * w + left + x] = (byte) (code.get(x, y) ? 25 : 226);
                    }
                }
                check(text.equals(QrDecoder.decode(luma, w, h)), "rotation " + rotation);
                code.rotate90();
            }
        }
        check("example.org".equals(QrDecoder.webHost("HTTPS://example.org:443/abc")), "HTTPS link");
        check("example.org".equals(QrDecoder.webHost("http://example.org/test")), "HTTP link");
        for (String literal : new String[]{"ordinary text", "intent://somewhere", "javascript:alert(1)",
                "file:///path", "https://", "https://example.org@other.invalid/", "https://example.org:70000",
                "http://example.org\nhttps://other.invalid", "WIFI:T:WPA;S:Lab;P:example;;"}) {
            check(QrDecoder.webHost(literal) == null, "non-web or ambiguous input");
        }
        System.out.println("QrDecoderChecks PASS: " + checks);
    }
}
