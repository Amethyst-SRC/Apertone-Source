package com.miuicam.recorder.engine;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.SystemClock;

/** Collects optional foreground fixes for photo and video metadata. */
public final class CaptureLocation implements LocationListener {
    private static final long MAX_AGE_NANOS = 120_000_000_000L;
    private final Context context;
    private final LocationManager manager;
    private Location fix;
    private boolean listening;

    public CaptureLocation(Context context) {
        this.context = context.getApplicationContext();
        manager = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
    }

    public static boolean hasPermission(Context context) {
        return context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    public void start() {
        if (manager == null || listening || !hasPermission(context)) return;
        for (String provider : manager.getProviders(true)) {
            try {
                onLocationChanged(manager.getLastKnownLocation(provider));
                if (!LocationManager.PASSIVE_PROVIDER.equals(provider)) {
                    manager.requestLocationUpdates(provider, 10_000L, 5f, this);
                    listening = true;
                }
            } catch (IllegalArgumentException | SecurityException ignored) {
                // The selected permission may not cover this provider.
            }
        }
    }

    public Location latest() {
        if (fix == null || !hasPermission(context)) return null;
        long age = SystemClock.elapsedRealtimeNanos() - fix.getElapsedRealtimeNanos();
        return age >= 0 && age <= MAX_AGE_NANOS ? new Location(fix) : null;
    }

    public void stop() {
        if (listening) manager.removeUpdates(this);
        listening = false;
        fix = null;
    }

    @Override public void onLocationChanged(Location location) {
        if (location != null && (fix == null || location.getElapsedRealtimeNanos() >= fix.getElapsedRealtimeNanos())) {
            fix = location;
        }
    }

    @Override public void onProviderEnabled(String provider) {}
    @Override public void onProviderDisabled(String provider) {}
    @Override public void onStatusChanged(String provider, int status, Bundle extras) {}
}
