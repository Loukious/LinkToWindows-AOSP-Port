package dev.loukios.link2windowsremote;

import android.content.Context;
import android.database.ContentObserver;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

final class MirrorSettings {
    static final String AUTHORITY =
            "dev.loukios.link2windowsremote.settings";
    static final Uri URI = Uri.parse("content://" + AUTHORITY);
    static final String METHOD_GET = "getSettings";
    static final String PREFERENCES = "mirror_quality";

    static final String KEY_FPS_OVERRIDE = "fps_override";
    static final String KEY_FPS = "fps";
    static final String KEY_RESOLUTION_OVERRIDE = "resolution_override";
    static final String KEY_RESOLUTION_PERCENT = "resolution_percent";
    static final String KEY_BITRATE_MODE = "bitrate_mode";
    static final String KEY_BITRATE_MBPS = "bitrate_mbps";
    static final String KEY_MAX_BITRATE_MBPS = "max_bitrate_mbps";

    static final int MIN_FPS = 5;
    static final int MAX_FPS = 240;
    static final int DEFAULT_FPS = 30;
    static final int MIN_RESOLUTION_PERCENT = 50;
    static final int MAX_RESOLUTION_PERCENT = 100;
    static final int DEFAULT_RESOLUTION_PERCENT = 100;
    static final int MIN_BITRATE_MBPS = 1;
    static final int HARD_MAX_BITRATE_MBPS = 500;
    static final int DEFAULT_BITRATE_MBPS = 8;

    static final int BITRATE_ADAPTIVE = 0;
    static final int BITRATE_MAXIMUM = 1;
    static final int BITRATE_FIXED = 2;

    private static final long CACHE_MAX_AGE_MS = 2000;
    private static final Object CACHE_LOCK = new Object();
    private static final Snapshot DEFAULTS = new Snapshot(
            false,
            DEFAULT_FPS,
            false,
            DEFAULT_RESOLUTION_PERCENT,
            BITRATE_ADAPTIVE,
            DEFAULT_BITRATE_MBPS);
    private static volatile Snapshot cached;
    private static volatile long cacheTimestamp;
    private static volatile boolean observerRegistered;
    private static volatile int maxSupportedAvcBitrateMbps;

    private MirrorSettings() {
    }

    static Snapshot read(Context context) {
        if (context == null) {
            return DEFAULTS;
        }

        long now = SystemClock.elapsedRealtime();
        Snapshot current = cached;
        if (current != null && now - cacheTimestamp < CACHE_MAX_AGE_MS) {
            return current;
        }

        synchronized (CACHE_LOCK) {
            now = SystemClock.elapsedRealtime();
            current = cached;
            if (current != null && now - cacheTimestamp < CACHE_MAX_AGE_MS) {
                return current;
            }

            Context applicationContext = context.getApplicationContext();
            if (applicationContext == null) {
                applicationContext = context;
            }
            registerObserver(applicationContext);

            Snapshot loaded = DEFAULTS;
            try {
                Bundle values = applicationContext.getContentResolver().call(
                        URI,
                        METHOD_GET,
                        null,
                        null);
                if (values != null) {
                    loaded = Snapshot.fromBundle(values)
                            .withSupportedBitrateLimit();
                }
            } catch (Throwable ignored) {
            }

            cached = loaded;
            cacheTimestamp = now;
            return loaded;
        }
    }

    static Snapshot readLocal(Context context) {
        return Snapshot.fromPreferences(context).withSupportedBitrateLimit();
    }

    static Bundle readLocalBundle(Context context) {
        return Snapshot.fromPreferences(context).toBundle();
    }

    static void notifyChanged(Context context) {
        invalidate();
        context.getContentResolver().notifyChange(URI, null);
    }

    static void invalidate() {
        cached = null;
        cacheTimestamp = 0;
    }

    private static void registerObserver(Context context) {
        if (observerRegistered) {
            return;
        }
        synchronized (CACHE_LOCK) {
            if (observerRegistered) {
                return;
            }
            try {
                context.getContentResolver().registerContentObserver(
                        URI,
                        false,
                        new ContentObserver(new Handler(Looper.getMainLooper())) {
                            @Override
                            public void onChange(boolean selfChange) {
                                invalidate();
                            }
                        });
                observerRegistered = true;
            } catch (Throwable ignored) {
            }
        }
    }

    static int clamp(int value, int minimum, int maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    static int getMaxSupportedAvcBitrateMbps() {
        int cachedMaximum = maxSupportedAvcBitrateMbps;
        if (cachedMaximum > 0) {
            return cachedMaximum;
        }

        int detectedMaximum = findMaxAvcBitrateMbps(true);
        if (detectedMaximum <= 0) {
            detectedMaximum = findMaxAvcBitrateMbps(false);
        }
        if (detectedMaximum <= 0) {
            detectedMaximum = 200;
        }
        detectedMaximum = clamp(
                detectedMaximum,
                MIN_BITRATE_MBPS,
                HARD_MAX_BITRATE_MBPS);
        maxSupportedAvcBitrateMbps = detectedMaximum;
        return detectedMaximum;
    }

    private static int findMaxAvcBitrateMbps(boolean hardwareOnly) {
        int maximum = 0;
        try {
            MediaCodecInfo[] codecInfos = new MediaCodecList(
                    MediaCodecList.ALL_CODECS).getCodecInfos();
            for (MediaCodecInfo codecInfo : codecInfos) {
                if (!codecInfo.isEncoder()
                        || codecInfo.isAlias()
                        || (hardwareOnly
                                && !codecInfo.isHardwareAccelerated())) {
                    continue;
                }
                for (String supportedType : codecInfo.getSupportedTypes()) {
                    if (!"video/avc".equalsIgnoreCase(supportedType)) {
                        continue;
                    }
                    MediaCodecInfo.CodecCapabilities capabilities =
                            codecInfo.getCapabilitiesForType(supportedType);
                    MediaCodecInfo.VideoCapabilities videoCapabilities =
                            capabilities.getVideoCapabilities();
                    if (videoCapabilities == null) {
                        continue;
                    }
                    int upperBitsPerSecond = ((Integer) videoCapabilities
                            .getBitrateRange()
                            .getUpper()).intValue();
                    maximum = Math.max(
                            maximum,
                            upperBitsPerSecond / 1000000);
                }
            }
        } catch (Throwable ignored) {
        }
        return maximum;
    }

    static final class Snapshot {
        final boolean fpsOverride;
        final int fps;
        final boolean resolutionOverride;
        final int resolutionPercent;
        final int bitrateMode;
        final int bitrateMbps;

        Snapshot(
                boolean fpsOverride,
                int fps,
                boolean resolutionOverride,
                int resolutionPercent,
                int bitrateMode,
                int bitrateMbps) {
            this.fpsOverride = fpsOverride;
            this.fps = clamp(fps, MIN_FPS, MAX_FPS);
            this.resolutionOverride = resolutionOverride;
            this.resolutionPercent = clamp(
                    resolutionPercent,
                    MIN_RESOLUTION_PERCENT,
                    MAX_RESOLUTION_PERCENT);
            this.bitrateMode = clamp(
                    bitrateMode,
                    BITRATE_ADAPTIVE,
                    BITRATE_FIXED);
            this.bitrateMbps = clamp(
                    bitrateMbps,
                    MIN_BITRATE_MBPS,
                    HARD_MAX_BITRATE_MBPS);
        }

        static Snapshot fromPreferences(Context context) {
            android.content.SharedPreferences preferences =
                    context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
            return new Snapshot(
                    preferences.getBoolean(KEY_FPS_OVERRIDE, false),
                    preferences.getInt(KEY_FPS, DEFAULT_FPS),
                    preferences.getBoolean(KEY_RESOLUTION_OVERRIDE, false),
                    preferences.getInt(
                            KEY_RESOLUTION_PERCENT,
                            DEFAULT_RESOLUTION_PERCENT),
                    preferences.getInt(KEY_BITRATE_MODE, BITRATE_ADAPTIVE),
                    preferences.getInt(
                            KEY_BITRATE_MBPS,
                            DEFAULT_BITRATE_MBPS));
        }

        static Snapshot fromBundle(Bundle values) {
            return new Snapshot(
                    values.getBoolean(KEY_FPS_OVERRIDE, false),
                    values.getInt(KEY_FPS, DEFAULT_FPS),
                    values.getBoolean(KEY_RESOLUTION_OVERRIDE, false),
                    values.getInt(
                            KEY_RESOLUTION_PERCENT,
                            DEFAULT_RESOLUTION_PERCENT),
                    values.getInt(KEY_BITRATE_MODE, BITRATE_ADAPTIVE),
                    values.getInt(
                            KEY_BITRATE_MBPS,
                            DEFAULT_BITRATE_MBPS));
        }

        Bundle toBundle() {
            Bundle values = new Bundle();
            values.putBoolean(KEY_FPS_OVERRIDE, fpsOverride);
            values.putInt(KEY_FPS, fps);
            values.putBoolean(KEY_RESOLUTION_OVERRIDE, resolutionOverride);
            values.putInt(KEY_RESOLUTION_PERCENT, resolutionPercent);
            values.putInt(KEY_BITRATE_MODE, bitrateMode);
            values.putInt(KEY_BITRATE_MBPS, bitrateMbps);
            values.putInt(
                    KEY_MAX_BITRATE_MBPS,
                    getMaxSupportedAvcBitrateMbps());
            return values;
        }

        Snapshot withSupportedBitrateLimit() {
            int supportedMaximum = getMaxSupportedAvcBitrateMbps();
            if (bitrateMbps <= supportedMaximum) {
                return this;
            }
            return new Snapshot(
                    fpsOverride,
                    fps,
                    resolutionOverride,
                    resolutionPercent,
                    bitrateMode,
                    supportedMaximum);
        }

        String describe() {
            String fpsDescription = fpsOverride
                    ? Integer.toString(fps)
                    : "default";
            String resolutionDescription = resolutionOverride
                    ? resolutionPercent + "%"
                    : "default";
            String bitrateDescription;
            if (bitrateMode == BITRATE_MAXIMUM) {
                bitrateDescription = "max " + bitrateMbps + " Mbps";
            } else if (bitrateMode == BITRATE_FIXED) {
                bitrateDescription = "fixed " + bitrateMbps + " Mbps";
            } else {
                bitrateDescription = "adaptive";
            }
            return "fps=" + fpsDescription
                    + " resolution=" + resolutionDescription
                    + " bitrate=" + bitrateDescription;
        }
    }
}
