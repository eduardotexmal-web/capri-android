package com.capri.android;

import org.json.JSONArray;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONObject;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.IBinder;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.FrameLayout;
import android.view.View;
import android.webkit.WebView;
import android.webkit.WebSettings;
import android.webkit.WebViewClient;
import android.webkit.WebChromeClient;
import android.widget.TextView;
import android.widget.Toast;

public final class CapriOverlayService extends Service {

    private static final String CHANNEL_ID = "capri_overlay";
    private static final int NOTIFICATION_ID = 107;

    private WindowManager windowManager;
    private WindowManager.LayoutParams windowParams;
    private LinearLayout overlay;
    private WebView webView;
    private AndroidHost androidHost;
    private View touchSurface;
    private WindowManager.LayoutParams touchParams;
    private boolean capriTouchRequested = false;
    private boolean overlayFocused = false;
    private boolean keyboardVisible = false;
    private float capriLeft, capriTop, capriRight, capriBottom;
    private final List<float[]> touchZones = new ArrayList<>();
    private final List<View> touchWindows = new ArrayList<>();
    private final List<WindowManager.LayoutParams> touchWindowParams = new ArrayList<>();
    private boolean touchZonesRequested = false;
    private boolean touchWindowFocusState = false;

    @Override
    public void onCreate() {
        super.onCreate();
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        createNotificationChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Concede a Capri el permiso de superposición.", Toast.LENGTH_LONG).show();
            stopSelf();
            return START_NOT_STICKY;
        }

        startForeground(NOTIFICATION_ID, createNotification());
        showOverlay();
        return START_NOT_STICKY;
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                "Capri flotante",
                NotificationManager.IMPORTANCE_LOW
            );
            channel.setDescription("Mantiene visible a Capri sobre otras aplicaciones.");
            NotificationManager manager = getSystemService(NotificationManager.class);
            manager.createNotificationChannel(channel);
        }
    }

    private Notification createNotification() {
        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
            ? new Notification.Builder(this, CHANNEL_ID)
            : new Notification.Builder(this);

        return builder
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Capri está activa")
            .setContentText("La mascota flotante está funcionando.")
            .setOngoing(true)
            .build();
    }

    private void showOverlay() {
        if (overlay != null) return;

        FrameLayout container = new FrameLayout(this);
        container.setBackgroundColor(Color.TRANSPARENT);

        webView = new WebView(this);
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setAllowFileAccessFromFileURLs(true);
        settings.setAllowUniversalAccessFromFileURLs(false);

        webView.setBackgroundColor(Color.TRANSPARENT);
        webView.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        webView.setWebViewClient(new WebViewClient());
        webView.setWebChromeClient(new WebChromeClient());

        androidHost = new AndroidHost(this, new AndroidHost.ChatCallbacks() {
            @Override
            public void onChatDelta(long id, String text) {
                if (webView == null) return;
                webView.post(() -> webView.evaluateJavascript(
                    "window.__capriChatDelta(" + id + "," +
                    JSONObject.quote(text) + ")", null));
            }

            @Override
            public void onChatComplete(long id, boolean ok, String text,
                                       String error, String code) {
                if (webView == null) return;

                JSONObject result = new JSONObject();
                try {
                    result.put("ok", ok);
                    result.put("text", text);
                    if (error != null) result.put("error", error);
                    if (code != null) result.put("code", code);
                } catch (Exception ignored) {}

                webView.post(() -> webView.evaluateJavascript(
                    "window.__capriChatComplete(" + id + "," +
                    result.toString() + ")", null));
            }
        });

        webView.addJavascriptInterface(androidHost, "AndroidBridge");
        webView.loadUrl("file:///android_asset/renderer/index.html");

        container.addView(webView, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT));

        int windowType = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
            ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            : WindowManager.LayoutParams.TYPE_PHONE;

        windowParams = new WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        );

        windowParams.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        windowParams.alpha = 0.8f;
        windowParams.gravity = Gravity.TOP | Gravity.START;

        overlay = new LinearLayout(this);
        overlay.setOrientation(LinearLayout.VERTICAL);
        overlay.addView(container, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.MATCH_PARENT));

        try {
            windowManager.addView(overlay, windowParams);
        } catch (Exception error) {
            webView.destroy();
            webView = null;
            androidHost = null;
            overlay = null;
            stopSelf();
        }
    }

    public void setCapriTouchArea(float left, float top, float right, float bottom, boolean enabled) {
        capriTouchRequested = enabled && right > left && bottom > top;
        capriLeft = left;
        capriTop = top;
        capriRight = right;
        capriBottom = bottom;
        if (overlay != null) {
            overlay.post(this::updateCapriTouchWindow);
        }
    }

    public void setCapriTouchZones(String json) {
        touchZones.clear();

        try {
            JSONArray zones = new JSONArray(json);
            for (int i = 0; i < zones.length(); i++) {
                JSONObject zone = zones.getJSONObject(i);
                float left = (float) zone.optDouble("left", 0);
                float top = (float) zone.optDouble("top", 0);
                float right = (float) zone.optDouble("right", 0);
                float bottom = (float) zone.optDouble("bottom", 0);

                touchZones.add(new float[]{left, top, right, bottom});
            }
        } catch (Exception error) {
            android.util.Log.e("CAPRI_ANDROID", "Zonas táctiles no válidas", error);
            touchZones.clear();
        }

        touchZonesRequested = true;
        android.util.Log.i("CAPRI_ANDROID", "Zonas recibidas: " + touchZones.size()
                + ", overlay=" + (overlay != null)
                + ", webView=" + (webView != null));
        if (overlay != null) {
            overlay.post(this::updateTouchWindows);
        }
    }

    public void setKeyboardVisible(boolean visible) {
        if (keyboardVisible == visible) return;

        keyboardVisible = visible;
        if (overlay != null) {
            overlay.post(this::updateTouchWindows);
        }
    }

    private void updateCapriTouchWindow() {
        updateTouchWindows();
    }

    private void updateTouchWindows() {
    if (overlay == null || webView == null || !touchZonesRequested) return;

    int[] webLocation = new int[2];
    webView.getLocationOnScreen(webLocation);
    float density = getResources().getDisplayMetrics().density;

    if (touchWindowFocusState != keyboardVisible) {
        for (View surface : touchWindows) {
            try {
                windowManager.removeView(surface);
            } catch (Exception ignored) {}
        }
        touchWindows.clear();
        touchWindowParams.clear();
        touchWindowFocusState = keyboardVisible;
    }

    int firstZone = keyboardVisible ? 1 : 0;
    List<float[]> activeZones = new ArrayList<>();

    for (int i = firstZone; i < touchZones.size(); i++) {
        float[] zone = touchZones.get(i);
        if (zone[2] > zone[0] && zone[3] > zone[1]) {
            activeZones.add(zone);
        }
    }

    while (touchWindows.size() > activeZones.size()) {
        int last = touchWindows.size() - 1;
        try {
            windowManager.removeView(touchWindows.get(last));
        } catch (Exception ignored) {}
        touchWindows.remove(last);
        touchWindowParams.remove(last);
    }

    int windowType = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
            ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            : WindowManager.LayoutParams.TYPE_PHONE;

    for (int i = 0; i < activeZones.size(); i++) {
        float[] zone = activeZones.get(i);
        int left = webLocation[0] + Math.round(zone[0] * density);
        int top = webLocation[1] + Math.round(zone[1] * density);
        int width = Math.max(1, Math.round((zone[2] - zone[0]) * density));
        int height = Math.max(1, Math.round((zone[3] - zone[1]) * density));

        if (i < touchWindows.size()) {
            View surface = touchWindows.get(i);
            WindowManager.LayoutParams params = touchWindowParams.get(i);
            params.x = left;
            params.y = top;
            params.width = width;
            params.height = height;

            try {
                windowManager.updateViewLayout(surface, params);
            } catch (Exception error) {
                android.util.Log.e("CAPRI_ANDROID", "No se pudo mover una zona táctil", error);
            }
            continue;
        }

        View surface = new View(this);
        surface.setBackgroundColor(Color.TRANSPARENT);
        surface.setClickable(true);
        surface.setOnTouchListener((view, event) -> {
            if (webView == null) return false;

            int[] surfaceLocation = new int[2];
            int[] targetLocation = new int[2];
            view.getLocationOnScreen(surfaceLocation);
            webView.getLocationOnScreen(targetLocation);

            MotionEvent forwarded = MotionEvent.obtain(event);
            forwarded.offsetLocation(
                    surfaceLocation[0] - targetLocation[0],
                    surfaceLocation[1] - targetLocation[1]
            );
            boolean handled = webView.dispatchTouchEvent(forwarded);
            forwarded.recycle();
            return handled;
        });

        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                width,
                height,
                windowType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
        );
        params.gravity = Gravity.TOP | Gravity.START;
        params.x = left;
        params.y = top;

        try {
            windowManager.addView(surface, params);
            touchWindows.add(surface);
            touchWindowParams.add(params);
        } catch (Exception error) {
            android.util.Log.e("CAPRI_ANDROID", "No se pudo crear una zona táctil", error);
        }
    }
}

public void focusOverlay(boolean focused) {
        if (overlay == null || windowParams == null) return;
        overlay.post(() -> {
            if (overlay == null || windowParams == null) return;
            overlayFocused = focused;
            if (focused) {
                windowParams.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
                windowParams.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE;
            } else {
                windowParams.flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
                windowParams.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN;
            }
            try {
                windowManager.updateViewLayout(overlay, windowParams);
                updateTouchWindows();
            } catch (Exception error) {
                android.util.Log.e("CAPRI_ANDROID", "No se pudo actualizar el enfoque", error);
            }
        });
    }

    @Override
    public void onDestroy() {
        for (View surface : touchWindows) {
            try {
                windowManager.removeView(surface);
            } catch (Exception ignored) {}
        }
        touchWindows.clear();
        touchWindowParams.clear();

        if (overlay != null) {
            try {
                windowManager.removeView(overlay);
            } catch (Exception ignored) {}
            overlay = null;
        }

        if (webView != null) {
            webView.stopLoading();
            webView.removeJavascriptInterface("AndroidBridge");
            webView.destroy();
            webView = null;
        }

        androidHost = null;

        stopForeground(true);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
