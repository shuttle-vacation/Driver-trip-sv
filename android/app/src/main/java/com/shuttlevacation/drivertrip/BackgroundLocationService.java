package com.shuttlevacation.drivertrip;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

import org.json.JSONObject;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class BackgroundLocationService extends Service implements LocationListener {
    public static final String EXTRA_TOKEN = "driver_token";
    private static final String CHANNEL = "driver_trip_location";
    private static final int NOTIFICATION_ID = 7412;
    private static final String LOCATION_ENDPOINT = "https://api.shuttlevacation.com/api/driver/location";
    private LocationManager locationManager;
    private String token;
    private final ExecutorService network = Executors.newSingleThreadExecutor();
    private long lastSentAt = 0L;
    private boolean requesting = false;

    @Override public void onCreate() {
        super.onCreate();
        createNotificationChannel();
        locationManager = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        token = intent == null ? null : intent.getStringExtra(EXTRA_TOKEN);
        if (token == null || token.isEmpty()) { stopSelf(); return START_NOT_STICKY; }
        startForeground(NOTIFICATION_ID, buildNotification("Compartiendo ubicación con Operaciones"));
        try {
            if (checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED &&
                checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                stopSelf();
                return START_NOT_STICKY;
            }
            locationManager.removeUpdates(this);
            if (checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED &&
                locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 30000L, 0f, this, Looper.getMainLooper());
            } else {
                locationManager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 30000L, 0f, this, Looper.getMainLooper());
            }
            Location last = locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER);
            if (last != null && System.currentTimeMillis() - last.getTime() < 20000L) onLocationChanged(last);
            return START_STICKY;
        } catch (SecurityException ex) {
            Log.e("SVDriverGPS", "Location permission missing", ex);
            stopSelf();
            return START_NOT_STICKY;
        } catch (Exception ex) {
            Log.e("SVDriverGPS", "Could not start location updates", ex);
            stopSelf();
            return START_NOT_STICKY;
        }
    }

    @Override public void onLocationChanged(Location location) {
        if (location == null || requesting || System.currentTimeMillis() - lastSentAt < 25000L) return;
        requesting = true;
        lastSentAt = System.currentTimeMillis();
        network.execute(() -> sendLocation(location));
    }

    private void sendLocation(Location location) {
        HttpURLConnection connection = null;
        try {
            JSONObject body = new JSONObject();
            body.put("latitude", location.getLatitude());
            body.put("longitude", location.getLongitude());
            connection = (HttpURLConnection) new URL(LOCATION_ENDPOINT).openConnection();
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(12000);
            connection.setReadTimeout(12000);
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setRequestProperty("Authorization", "Bearer " + token);
            byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
            try (OutputStream out = connection.getOutputStream()) { out.write(bytes); }
            int code = connection.getResponseCode();
            if (code == 401 || code == 409) {
                stopSelf();
            } else if (code < 200 || code >= 300) {
                Log.w("SVDriverGPS", "Location API returned HTTP " + code);
            }
        } catch (Exception ex) {
            Log.e("SVDriverGPS", "Location upload failed", ex);
        } finally {
            if (connection != null) connection.disconnect();
            requesting = false;
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(CHANNEL, "Seguimiento GPS Driver Trip", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("Indica cuándo Driver Trip comparte la ubicación del conductor");
            getSystemService(NotificationManager.class).createNotificationChannel(channel);
        }
    }

    private Notification buildNotification(String text) {
        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
            ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        return builder.setContentTitle("Shuttle Vacation · Driver Trip")
            .setContentText(text).setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setOngoing(true).setCategory(Notification.CATEGORY_SERVICE).build();
    }

    @Override public void onDestroy() {
        try { if (locationManager != null) locationManager.removeUpdates(this); } catch (Exception ignored) {}
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE); else stopForeground(true);
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
    @Override public void onStatusChanged(String provider, int status, Bundle extras) {}
    @Override public void onProviderEnabled(String provider) {}
    @Override public void onProviderDisabled(String provider) {}
}
