package com.miuicam.recorder.ui;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.LuminanceSource;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.ReaderException;
import com.google.zxing.common.GlobalHistogramBinarizer;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Collections;
import java.util.Map;

/** Reads the visible viewfinder's luminance plane. No Android or camera dependencies. */
final class QrDecoder {
    private static final Map<DecodeHintType, Boolean> HINTS =
            Collections.singletonMap(DecodeHintType.TRY_HARDER, true);

    static String decode(byte[] y, int width, int height) {
        LuminanceSource frame = new PlanarYUVLuminanceSource(y, width, height,
                0, 0, width, height, false);
        String value = read(frame, false);
        if (value != null) return value;
        // An alternate threshold can recover small, evenly lit codes on printed cards.
        int dx = width / 6, dy = height / 6;
        LuminanceSource center = frame.crop(dx, dy, width - 2 * dx, height - 2 * dy);
        return read(center, true);
    }

    private static String read(LuminanceSource source, boolean global) {
        try {
            BinaryBitmap bits = new BinaryBitmap(global ? new GlobalHistogramBinarizer(source)
                    : new HybridBinarizer(source));
            return new QRCodeReader().decode(bits, HINTS).getText();
        } catch (ReaderException unreadable) {
            return null;
        }
    }

    // Only a user-confirmed web URL gets an external action. Everything else stays plain text.
    static String webHost(String text) {
        try {
            URI uri = new URI(text);
            String scheme = uri.getScheme();
            if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) return null;
            if (uri.getRawUserInfo() != null || uri.getPort() > 65535) return null;
            return uri.getHost();
        } catch (URISyntaxException invalid) {
            return null;
        }
    }
}
