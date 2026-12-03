package com.shuttlevacation.drivertrip;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.webkit.GeolocationPermissions;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

public class MainActivity extends Activity {
    private static final int PERMISSIONS = 4102;
    private static final String DRIVER_URL = "https://drivertrip.shuttlevacation.com/";
    private WebView webView;
    private String pendingToken;

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        webView = new WebView(this);
        setContentView(webView);
        webView.getSettings().setJavaScriptEnabled(true);
        webView.getSettings().setDomStorageEnabled(true);
        webView.getSettings().setDatabaseEnabled(true);
        webView.addJavascriptInterface(new DriverBridge(), "ShuttleDriverAndroid");
        webView.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, String url) {
                Uri uri = Uri.parse(url);
                if ("https".equals(uri.getScheme()) && ("drivertrip.shuttlevacation.com".equals(uri.getHost()) || "www.drivertrip.shuttlevacation.com".equals(uri.getHost()))) return false;
                Toast.makeText(MainActivity.this, "Enlace externo bloqueado por seguridad", Toast.LENGTH_SHORT).show();
                return true;
            }
        });
        webView.setWebChromeClient(new WebChromeClient() {
            @Override public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback callback) {
                boolean allowed = origin.startsWith("https://drivertrip.shuttlevacation.com");
                callback.invoke(origin, allowed && hasLocationPermission(), false);
            }
        });
        webView.loadUrl(DRIVER_URL);
    }

    private boolean hasLocationPermission() {
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
               checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private void startTracking(String token) {
        if (token == null || token.trim().isEmpty()) {
            runJs(false, "No se recibió la sesión del conductor. Inicia sesión de nuevo.");
            return;
        }
        pendingToken = token;
        java.util.ArrayList<String> requested = new java.util.ArrayList<>();
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED)
            requested.add(Manifest.permission.ACCESS_FINE_LOCATION);
        if (checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED)
            requested.add(Manifest.permission.ACCESS_COARSE_LOCATION);
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requested.add(Manifest.permission.POST_NOTIFICATIONS);
        if (!requested.isEmpty()) {
            requestPermissions(requested.toArray(new String[0]), PERMISSIONS);
            return;
        }
        launchLocationService(token);
    }

    private void launchLocationService(String token) {
        Intent intent = new Intent(this, BackgroundLocationService.class);
        intent.putExtra(BackgroundLocationService.EXTRA_TOKEN, token);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent); else startService(intent);
        runJs(true, "Seguimiento GPS activo. Puedes cambiar de aplicación; Android mostrará una notificación permanente.");
    }

    private void runJs(boolean active, String message) {
        if (webView != null) webView.post(() -> webView.evaluateJavascript(
            "window.ShuttleDriverAndroidState && window.ShuttleDriverAndroidState(" + active + ", " +
            org.json.JSONObject.quote(message) + ");", null));
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != PERMISSIONS) return;
        if (!hasLocationPermission()) {
            runJs(false, "Debes permitir la ubicación para activar el seguimiento.");
            return;
        }
        launchLocationService(pendingToken);
    }

    @Override public void onBackPressed() {
        if (webView != null && webView.canGoBack()) webView.goBack(); else super.onBackPressed();
    }

    private class DriverBridge {
        @JavascriptInterface public void startLocationTracking(String token) {
            runOnUiThread(() -> startTracking(token));
        }
        @JavascriptInterface public void stopLocationTracking() {
            runOnUiThread(() -> {
                stopService(new Intent(MainActivity.this, BackgroundLocationService.class));
                runJs(false, "Seguimiento GPS detenido.");
            });
        }
    }
}
