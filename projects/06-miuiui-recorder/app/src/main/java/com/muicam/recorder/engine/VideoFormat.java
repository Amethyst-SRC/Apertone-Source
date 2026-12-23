package com.miuicam.recorder.engine;

import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.CamcorderProfile;
import android.media.EncoderProfiles;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaRecorder;
import android.os.Build;
import android.util.Log;
import android.util.Range;
import android.util.Size;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

public final class VideoFormat {
    public final Size size, input;
    public boolean cropped(){return !size.equals(input);}
    public final int fps;
    final boolean needsPreviewProbe;

    private VideoFormat(Size size, int fps, boolean needsPreviewProbe) {
        this(size,size,fps,needsPreviewProbe);
    }
    private VideoFormat(Size input,Size size,int fps,boolean needsPreviewProbe) {
        this.input=input;
        this.size = size;
        this.fps = fps;
        this.needsPreviewProbe = needsPreviewProbe;
    }

    @Override public String toString() {
        return size.getWidth() + " × " + size.getHeight() + " · " + fps + " fps";
    }

    private static List<MediaCodecInfo.VideoCapabilities> encodersFor(String mime) {
        List<MediaCodecInfo.VideoCapabilities> encoders = new ArrayList<>();
        for (MediaCodecInfo codec : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
            if (!codec.isEncoder() || !Arrays.asList(codec.getSupportedTypes()).contains(mime)) continue;
            try {
                MediaCodecInfo.CodecCapabilities codecCaps = codec.getCapabilitiesForType(mime);
                MediaCodecInfo.VideoCapabilities video = codecCaps.getVideoCapabilities();
                if (video == null) continue;
                for (int format : codecCaps.colorFormats) {
                    if (format == MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface) {
                        encoders.add(video);
                        break;
                    }
                }
            } catch (IllegalArgumentException e) {
                Log.w("VideoFormat", "Cannot query " + codec.getName(), e);
            }
        }
        return encoders;
    }

    static int bitrateFor(Size size, int fps) {
        double target = 20_000_000.0 * size.getWidth() * size.getHeight() / (1920.0 * 1080)
                * fps / 30.0;
        return (int) Math.max(4_000_000, Math.min(40_000_000, target));
    }

    static boolean supportsEncoder(String mime, Size size, int fps, int bitrate) {
        return supportsEncoder(encodersFor(mime), size, fps, bitrate);
    }

    private static boolean supportsEncoder(List<MediaCodecInfo.VideoCapabilities> encoders, Size size,
                                           int fps, int bitrate) {
        for (MediaCodecInfo.VideoCapabilities encoder : encoders) {
            if (size.getWidth()%encoder.getWidthAlignment()==0 && size.getHeight()%encoder.getHeightAlignment()==0
                    && encoder.areSizeAndRateSupported(size.getWidth(), size.getHeight(), fps)
                    && encoder.getBitrateRange().contains(bitrate)) return true;
        }
        return false;
    }

    private static Map<Size, Integer> recorderProfiles(String cameraId) {
        Map<Size, Integer> profiles = new HashMap<>();
        int[] qualities = {CamcorderProfile.QUALITY_LOW, CamcorderProfile.QUALITY_HIGH,
                CamcorderProfile.QUALITY_QCIF, CamcorderProfile.QUALITY_CIF, CamcorderProfile.QUALITY_QVGA,
                CamcorderProfile.QUALITY_VGA, CamcorderProfile.QUALITY_480P, CamcorderProfile.QUALITY_720P,
                CamcorderProfile.QUALITY_1080P, CamcorderProfile.QUALITY_QHD, CamcorderProfile.QUALITY_2K,
                CamcorderProfile.QUALITY_2160P, CamcorderProfile.QUALITY_4KDCI, CamcorderProfile.QUALITY_8KUHD};
        for (int quality : qualities) {
            try {
                if (Build.VERSION.SDK_INT >= 31) {
                    EncoderProfiles advertised = CamcorderProfile.getAll(cameraId, quality);
                    if (advertised == null) continue;
                    for (EncoderProfiles.VideoProfile profile : advertised.getVideoProfiles()) {
                        addProfile(profiles, profile.getWidth(), profile.getHeight(), profile.getFrameRate());
                    }
                } else {
                    int id = Integer.parseInt(cameraId);
                    if (!CamcorderProfile.hasProfile(id, quality)) continue;
                    CamcorderProfile profile = CamcorderProfile.get(id, quality);
                    if (profile != null) addProfile(profiles, profile.videoFrameWidth,
                            profile.videoFrameHeight, profile.videoFrameRate);
                }
            } catch (RuntimeException unsupported) {
                // Some physical and external cameras have no recorder profiles.
            }
        }
        return profiles;
    }

    private static void addProfile(Map<Size, Integer> profiles, int width, int height, int fps) {
        if (width <= 0 || height <= 0 || fps <= 0) return;
        Size size = new Size(width, height);
        Integer current = profiles.get(size);
        if (current == null || current < fps) profiles.put(size, fps);
    }

    private static long previewDuration(StreamConfigurationMap map, Size preview) {
        try {
            return map.getOutputMinFrameDuration(SurfaceTexture.class, preview);
        } catch (IllegalArgumentException unsupported) {
            return 0;
        }
    }

    static List<VideoFormat> discover(CameraCharacteristics camera, String cameraId, Size preview, String mime) {
        if (Build.VERSION.SDK_INT < 24 && "video/hevc".equals(mime)) return Collections.emptyList();
        StreamConfigurationMap map = camera.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        if (map == null) return Collections.emptyList();
        Size[] sizes = map.getOutputSizes(MediaRecorder.class);
        if (sizes == null) return Collections.emptyList();
        Arrays.sort(sizes, (a, b) -> Long.compare((long) b.getWidth() * b.getHeight(), (long) a.getWidth() * a.getHeight()));
        Map<Size, Integer> profiles = recorderProfiles(cameraId);
        List<MediaCodecInfo.VideoCapabilities> encoders = encodersFor(mime);
        List<VideoFormat> formats = new ArrayList<>();
        TreeSet<Integer> aeRates = new TreeSet<>();
        for (Range<Integer> range : Caps.fpsRanges(camera)) {
            if (range.getUpper() > 0) aeRates.add(range.getUpper());
        }
        List<Size> highSpeed = Arrays.asList(map.getHighSpeedVideoSizes());
        long previewNs = previewDuration(map, preview);
        boolean hasMatchingProfile = false;
        for (Size size : sizes) {
            if (sameAspect(size, preview) && profiles.containsKey(size)) hasMatchingProfile = true;
        }
        for (Size size : sizes) {
            if (!sameAspect(size, preview)) continue;
            Integer profileRate = profiles.get(size);
            // A PRIVATE/recorder surface size alone is not a camcorder profile.
            boolean missingProfile=hasMatchingProfile && profileRate==null;
            long videoNs = map.getOutputMinFrameDuration(MediaRecorder.class, size);
            long frameNs = Math.max(videoNs, previewNs);
            TreeSet<Integer> rates = new TreeSet<>(aeRates);
            if (rates.isEmpty() && profileRate != null) rates.add(profileRate);
            // A short frame duration warrants a normal-session probe, not a claim of support.
            if(videoNs>0 && frameNs*60.0<=1.002e9 && (!missingProfile ||
                    size.getHeight()==720 || size.getHeight()==1080 || size.getHeight()==2160))rates.add(60);
            boolean standard60 = false;
            for (int rate : rates) {
                if(rate>60 || (missingProfile && (rate!=60 || frameNs*60.0>1.002e9)))continue; // Constrained sessions need a separate output and audio contract.
                boolean cameraSupportsRate = (videoNs > 0 && frameNs * (double) rate <= 1.002e9)
                        || (videoNs == 0 && profileRate != null && rate <= profileRate
                        && previewNs * (double) rate <= 1.002e9);
                if (cameraSupportsRate && supportsEncoder(encoders, size, rate, bitrateFor(size, rate))) {
                    formats.add(new VideoFormat(size, rate, rate==60));
                    if (rate == 60) standard60 = true;
                }
            }
            // A constrained list does not prove normal-session support. Test the real preview before exposing 60.
            if (!missingProfile && !standard60 && highSpeed.contains(size)
                    && size.getWidth() <= preview.getWidth() && size.getHeight() <= preview.getHeight()
                    && supportsEncoder(encoders, size, 60, bitrateFor(size, 60))) {
                for (Range<Integer> range : map.getHighSpeedVideoFpsRangesFor(size)) {
                    if (range.contains(60)) {
                        formats.add(new VideoFormat(size, 60, true));
                        break;
                    }
                }
            }
        }
        // Feed the camera's advertised PRIVATE size into GLES. Crop only, never upscale.
        Size[] textures=map.getOutputSizes(SurfaceTexture.class);
        if(textures!=null)for(VideoFormat source:new ArrayList<>(formats)){
            int h=source.size.getHeight();
            if((h!=720 && h!=1080 && h!=2160) || source.size.getWidth()*9!=h*16 ||
                    !Arrays.asList(textures).contains(source.size) ||
                    previewDuration(map,source.size)* (double)source.fps>1.002e9)continue;
            for(int w:new int[]{h*4/3,h}){
                Size out=new Size(w,h);
                if(supportsEncoder(encoders,out,source.fps,bitrateFor(out,source.fps)))
                    formats.add(new VideoFormat(source.size,out,source.fps,source.needsPreviewProbe));
            }
        }
        return Collections.unmodifiableList(formats);
    }

    private static boolean sameAspect(Size a, Size b) {
        return Math.abs((double) a.getWidth() / a.getHeight()
                - (double) b.getWidth() / b.getHeight()) <= .02;
    }
}
