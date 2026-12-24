package com.capri.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.provider.Settings;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.ConsoleMessage;
import android.webkit.WebResourceResponse;

import org.json.JSONObject;

public class MainActivity extends Activity {
    private static final int REQUEST_MODEL = 4107;
    private static final int REQUEST_BACKGROUND = 4108;
    private WebView webView;
    private AndroidHost androidHost;
    private ModelImportService modelImportService;
    private boolean pendingOverlayPermission = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Log.e("CAPRI_ANDROID", "MainActivity onCreate iniciado");

        webView = new WebView(this);

        modelImportService = new ModelImportService(this);

        androidHost = new AndroidHost(this, new AndroidHost.ChatCallbacks() {
            @Override
            public void onChatDelta(long id, String text) {
                runOnUiThread(() -> {
                    if (webView == null) return;

                    String script = "window.__capriChatDelta && window.__capriChatDelta("
                        + id + "," + JSONObject.quote(text) + ")";
                    webView.evaluateJavascript(script, null);
                });
            }

            @Override
            public void onChatComplete(
                long id, boolean ok, String text, String error, String code
            ) {
                runOnUiThread(() -> {
                    if (webView == null) return;

                    try {
                        JSONObject result = new JSONObject();
                        result.put("ok", ok);
                        result.put("text", text == null ? "" : text);

                        if (error != null) result.put("error", error);
                        if (code != null) result.put("code", code);

                        String script = "window.__capriChatComplete && window.__capriChatComplete("
                            + id + "," + JSONObject.quote(result.toString()) + ")";
                        webView.evaluateJavascript(script, null);
                    } catch (Exception e) {
                        Log.e("CAPRI_ANDROID", "Chat callback error", e);
                    }
                });
            }
        });

        webView.addJavascriptInterface(androidHost, "AndroidBridge");

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setAllowFileAccessFromFileURLs(true);
        settings.setAllowUniversalAccessFromFileURLs(false);

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(
                    WebView view,
                    android.webkit.WebResourceRequest request
            ) {
                if ("https://capri.local/background".equals(request.getUrl().toString())) {
                    try {
                        java.io.File image = new java.io.File(
                                getFilesDir(), "background/custom-background.img"
                        );
                        if (image.isFile() && androidHost != null) {
                            JSONObject config = new JSONObject(androidHost.getConfig());
                            String mime = config.optString("customBackgroundMime", "image/jpeg");
                            return new WebResourceResponse(
                                    mime, null, new java.io.FileInputStream(image)
                            );
                        }
                    } catch (Exception e) {
                        Log.e("CAPRI_ANDROID", "No se pudo servir el fondo personalizado", e);
                    }
                }
                return super.shouldInterceptRequest(view, request);
            }

            @Override
            public void onPageStarted(
                WebView view, String url, android.graphics.Bitmap favicon
            ) {
                Log.e("CAPRI_ANDROID", "Página iniciando: " + url);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                Log.e("CAPRI_ANDROID", "Página terminada: " + url);
            }

            @Override
            public void onReceivedError(
                WebView view,
                android.webkit.WebResourceRequest request,
                android.webkit.WebResourceError error
            ) {
                Log.e("CAPRI_ANDROID",
                    "Error WebView: " + error.getDescription()
                    + " URL: " + request.getUrl());
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onConsoleMessage(ConsoleMessage message) {
                Log.e("CAPRI_WEB", message.message()
                    + " -- línea " + message.lineNumber()
                    + " (" + message.sourceId() + ")");
                return true;
            }
        });

        setContentView(webView);
        webView.loadUrl("file:///android_asset/renderer/index.html");
    }

    @Override
    protected void onResume() {
        super.onResume();

        if (pendingOverlayPermission && Settings.canDrawOverlays(this)) {
            pendingOverlayPermission = false;
            Intent serviceIntent = new Intent(this, CapriOverlayService.class);
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                startForegroundService(serviceIntent);
            } else {
                startService(serviceIntent);
            }
            moveTaskToBack(true);
            return;
        }

        stopService(new Intent(this, CapriOverlayService.class));
    }

    public void startCapriOverlay() {
        if (!Settings.canDrawOverlays(this)) {
            pendingOverlayPermission = true;
            Intent permissionIntent = new Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + getPackageName())
            );
            startActivity(permissionIntent);
            return;
        }

        Intent serviceIntent = new Intent(this, CapriOverlayService.class);
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            startForegroundService(serviceIntent);
        } else {
            startService(serviceIntent);
        }
        moveTaskToBack(true);
    }

    public void stopCapriOverlay() {
        stopService(new Intent(this, CapriOverlayService.class));
    }

    public void focusOverlay(boolean focused) {
        runOnUiThread(() -> {
            if (webView == null) return;

            android.view.inputmethod.InputMethodManager imm =
                (android.view.inputmethod.InputMethodManager)
                    getSystemService(INPUT_METHOD_SERVICE);

            if (imm == null) return;

            if (focused) {
                webView.requestFocusFromTouch();
                webView.postDelayed(() -> {
                    if (webView == null) return;
                    imm.showSoftInput(
                        webView,
                        android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT
                    );
                }, 300);
            } else {
                imm.hideSoftInputFromWindow(webView.getWindowToken(), 0);
            }
        });
    }

    public void openBackgroundPicker() {
        runOnUiThread(() -> {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("image/*");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivityForResult(intent, REQUEST_BACKGROUND);
        });
    }

    public void resetBackground() {
        runOnUiThread(() -> {
            try {
                java.io.File image = new java.io.File(
                        getFilesDir(), "background/custom-background.img"
                );
                if (image.exists() && !image.delete()) {
                    Log.e("CAPRI_ANDROID", "No se pudo borrar el fondo personalizado");
                    return;
                }
                if (androidHost != null) {
                    JSONObject patch = new JSONObject();
                    patch.put("customBackground", false);
                    patch.put("customBackgroundMime", "");
                    androidHost.setConfig(patch.toString());
                }
                notifyBackgroundChanged(false);
            } catch (Exception e) {
                Log.e("CAPRI_ANDROID", "Error restaurando el fondo", e);
            }
        });
    }

    private void saveBackgroundImage(Uri uri) {
        new Thread(() -> {
            java.io.File temp = null;
            try {
                String mime = getContentResolver().getType(uri);
                if (mime == null || !mime.toLowerCase(java.util.Locale.ROOT).startsWith("image/")) {
                    throw new IllegalArgumentException("El archivo seleccionado no es una imagen");
                }

                java.io.File directory = new java.io.File(getFilesDir(), "background");
                if (!directory.exists() && !directory.mkdirs()) {
                    throw new java.io.IOException("No se pudo crear la carpeta del fondo");
                }

                temp = new java.io.File(directory, "custom-background.tmp");
                long total = 0;
                byte[] buffer = new byte[8192];

                try (java.io.InputStream input = getContentResolver().openInputStream(uri);
                     java.io.FileOutputStream output = new java.io.FileOutputStream(temp)) {
                    if (input == null) throw new java.io.IOException("No se pudo abrir la imagen");
                    int count;
                    while ((count = input.read(buffer)) != -1) {
                        total += count;
                        if (total > 20L * 1024L * 1024L) {
                            throw new java.io.IOException("La imagen supera el límite de 20 MB");
                        }
                        output.write(buffer, 0, count);
                    }
                }

                if (total == 0) throw new java.io.IOException("La imagen está vacía");

                java.io.File destination = new java.io.File(directory, "custom-background.img");
                java.io.File previous = new java.io.File(directory, "custom-background.previous");
                boolean hadPrevious = destination.exists();

                if (previous.exists() && !previous.delete()) {
                    throw new java.io.IOException("No se pudo limpiar el respaldo anterior");
                }

                if (hadPrevious && !destination.renameTo(previous)) {
                    throw new java.io.IOException("No se pudo proteger el fondo anterior");
                }

                if (!temp.renameTo(destination)) {
                    if (hadPrevious && !previous.renameTo(destination)) {
                        Log.e("CAPRI_ANDROID", "No se pudo restaurar el fondo anterior");
                    }
                    throw new java.io.IOException("No se pudo guardar la imagen");
                }

                temp = null;
                if (previous.exists() && !previous.delete()) {
                    Log.w("CAPRI_ANDROID", "No se pudo eliminar el respaldo temporal");
                }

                runOnUiThread(() -> {
                    try {
                        if (androidHost == null) throw new IllegalStateException("Puente Android no disponible");
                        JSONObject patch = new JSONObject();
                        patch.put("customBackground", true);
                        patch.put("customBackgroundMime", mime);
                        androidHost.setConfig(patch.toString());
                        notifyBackgroundChanged(true);
                        Log.i("CAPRI_ANDROID", "Fondo personalizado guardado: " + mime);
                    } catch (Exception e) {
                        Log.e("CAPRI_ANDROID", "No se pudo activar el fondo", e);
                    }
                });
            } catch (Exception e) {
                if (temp != null && temp.exists()) temp.delete();
                Log.e("CAPRI_ANDROID", "Error guardando el fondo personalizado", e);
            }
        }, "CapriBackgroundImport").start();
    }

    private void notifyBackgroundChanged(boolean enabled) {
        if (webView == null) return;
        webView.evaluateJavascript(
                "window.__capriBackgroundChanged && window.__capriBackgroundChanged("
                        + enabled + ")",
                null
        );
    }

    public void openModelPicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.addFlags(
            Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
        );
        startActivityForResult(intent, REQUEST_MODEL);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (requestCode == REQUEST_BACKGROUND) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                saveBackgroundImage(data.getData());
            }
            return;
        }

        if (requestCode == REQUEST_MODEL) {
            if (resultCode != RESULT_OK || data == null || data.getData() == null) {
                notifyModelImportComplete(false, "Importación cancelada");
                return;
            }

            Uri selectedUri = data.getData();
            Log.i("CAPRI_ANDROID", "Iniciando importación del modelo: " + selectedUri);

            if (modelImportService == null) {
                notifyModelImportComplete(false, "El servicio de importación no está disponible");
                return;
            }

            modelImportService.start(selectedUri, new ModelImportService.Listener() {
                @Override
                public void onProgress(long copied, long total) {
                    runOnUiThread(() -> {
                        if (webView == null) return;
                        String script = "window.__capriModelImportProgress && window.__capriModelImportProgress("
                                + copied + "," + total + ")";
                        webView.evaluateJavascript(script, null);
                    });
                }

                @Override
                public void onComplete(java.io.File model, String displayName) {
                    runOnUiThread(() -> {
                        try {
                            if (androidHost == null) {
                                notifyModelImportComplete(false, "No se pudo guardar la configuración del modelo");
                                return;
                            }

                            JSONObject config = new JSONObject(androidHost.getConfig());
                            org.json.JSONArray models = config.optJSONArray("localModels");

                            if (models == null) {
                                models = new org.json.JSONArray();
                            }

                            String activePath = config.optString("localModelPath", "");
                            String activeName = config.optString("chatModel", "");

                            if (!activePath.isEmpty() && new java.io.File(activePath).isFile()) {
                                boolean activeRegistered = false;

                                for (int i = 0; i < models.length(); i++) {
                                    JSONObject entry = models.optJSONObject(i);
                                    if (entry != null &&
                                        activePath.equals(entry.optString("path", ""))) {
                                        activeRegistered = true;
                                        break;
                                    }
                                }

                                if (!activeRegistered) {
                                    JSONObject active = new JSONObject();
                                    active.put("name", activeName.isEmpty() ? "Modelo local" : activeName);
                                    active.put("path", activePath);
                                    models.put(active);
                                }
                            }

                            String modelName = displayName;
                            if (modelName != null &&
                                modelName.toLowerCase(java.util.Locale.ROOT).endsWith(".litertlm")) {
                                modelName = modelName.substring(0, modelName.length() - 8);
                            }

                            boolean alreadyRegistered = false;
                            for (int i = 0; i < models.length(); i++) {
                                JSONObject entry = models.optJSONObject(i);
                                if (entry != null &&
                                    model.getAbsolutePath().equals(entry.optString("path", ""))) {
                                    alreadyRegistered = true;
                                    break;
                                }
                            }

                            if (!alreadyRegistered) {
                                JSONObject imported = new JSONObject();
                                imported.put("name", modelName);
                                imported.put("path", model.getAbsolutePath());
                                models.put(imported);
                            }

                            JSONObject patch = new JSONObject();
                            patch.put("localModels", models);

                            boolean activeAvailable =
                                !activePath.isEmpty() && new java.io.File(activePath).isFile();

                            if (!activeAvailable) {
                                patch.put("localModelPath", model.getAbsolutePath());
                                patch.put("provider", "local");
                                patch.put("chatModel", modelName);
                            }

                            androidHost.setConfig(patch.toString());
                            notifyModelImportComplete(true, "Modelo añadido: " + modelName);
                            Log.i("CAPRI_ANDROID", "Modelo importado: " + model.getAbsolutePath());
                        } catch (Exception e) {
                            Log.e("CAPRI_ANDROID", "Error guardando el modelo importado", e);
                            notifyModelImportComplete(false, "No se pudo guardar la configuración del modelo");
                        }
                    });
                }

                @Override
                public void onError(String message) {
                    runOnUiThread(() -> notifyModelImportComplete(false, message));
                }
            });
        }
    }

    private void notifyModelImportComplete(boolean ok, String message) {
        if (webView == null) return;
        String script = "window.__capriModelImportComplete && window.__capriModelImportComplete("
                + ok + "," + JSONObject.quote(message == null ? "" : message) + ")";
        webView.evaluateJavascript(script, null);
    }

    @Override
    protected void onDestroy() {
        if (modelImportService != null) {
            modelImportService.shutdown();
            modelImportService = null;
        }

        if (androidHost != null) {
            androidHost.shutdown();
            androidHost = null;
        }

        if (webView != null) {
            webView.destroy();
            webView = null;
        }

        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }
}
