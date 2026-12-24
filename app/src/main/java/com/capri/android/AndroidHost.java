package com.capri.android;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.Intent;
import android.net.Uri;
import android.webkit.JavascriptInterface;
import android.util.Log;

import org.json.JSONObject;
import org.json.JSONArray;
import java.io.File;

public class AndroidHost {

    public interface ChatCallbacks {
        void onChatDelta(long id, String text);
        void onChatComplete(long id, boolean ok, String text, String error, String code);
    }

    private final Context appContext;
    private final SharedPreferences prefs;
    private final SecureKeyStore secureKeyStore;
    private final MainActivity activity;
    private final CapriOverlayService overlayService;
    private final boolean floatingMode;
    private final CapriRuntime runtime = CapriRuntime.getInstance();
    private final ChatService chatService = runtime.chatService;
    private final LocalGemmaService localGemmaService = runtime.localGemmaService;
    private final ChatCallbacks chatCallbacks;
    private volatile String chatToken = "";

    private static final String DEFAULT_CONFIG =
        "{\"scale\":0.6,\"muted\":false,\"volume\":0.7," +
        "\"lang\":\"auto\",\"displayId\":null,\"wander\":true," +
        "\"possess\":true,\"visible\":true,\"welcomed\":false," +
        "\"assistant\":\"auto\",\"linked\":false,\"chatModel\":null," +
        "\"provider\":\"ollama\",\"apiKeys\":{},\"customUrl\":\"\"," +
        "\"claudeCwd\":null,\"userName\":\"\",\"persona\":\"\"," +
        "\"myLines\":[],\"memories\":[],\"claudeMode\":\"default\"," +
        "\"claude\":true,\"rest\":\"corner\",\"theme\":\"nightcity\"," +
        "\"motion\":\"auto\",\"motionAsked\":false,\"render\":\"auto\"," +
        "\"follow\":true,\"jealous\":true,\"closePages\":true," +
        "\"reminders\":[],\"bond\":null,\"pcReact\":true," +
        "\"watchScreen\":false,\"lookAsked\":false}";

    public AndroidHost(Context context, ChatCallbacks callbacks) {
        appContext = context.getApplicationContext();
        activity = context instanceof MainActivity ? (MainActivity) context : null;
        overlayService = context instanceof CapriOverlayService ? (CapriOverlayService) context : null;
        floatingMode = context instanceof CapriOverlayService;
        prefs = appContext.getSharedPreferences(
                "capri_config", Context.MODE_PRIVATE
        );
        secureKeyStore = new SecureKeyStore(appContext);
        chatCallbacks = callbacks;
    }

    @JavascriptInterface
    public String getConfig() {
        try {
            JSONObject config = new JSONObject(DEFAULT_CONFIG);

            // Migrate settings saved by the previous Android version.
            if (!prefs.contains("config")) {
                config.put("userName", prefs.getString("userName", ""));
                config.put("persona", prefs.getString("persona", ""));
                config.put("myLines", new JSONArray(
                    prefs.getString("myLines", "[]")
                ));
                config.put("memories", new JSONArray(
                    prefs.getString("memories", "[]")
                ));
                config.put("theme", prefs.getString("theme", "nightcity"));
                config.put("motion", prefs.getString("motion", "auto"));
                config.put("reminders", new JSONArray(
                    prefs.getString("reminders", "[]")
                ));

                prefs.edit()
                    .putString("config", config.toString())
                    .apply();
            }

            JSONObject saved = new JSONObject(
                prefs.getString("config", "{}")
            );

            JSONArray names = saved.names();
            if (names != null) {
                for (int i = 0; i < names.length(); i++) {
                    String key = names.getString(i);
                    config.put(key, saved.get(key));
                }
            }

            if ("auto".equals(config.optString("lang"))) {
                config.put("lang", "es");
            }



            // API credentials are deliberately not persisted yet.
            config.put("apiKeys", new JSONObject());

            return config.toString();
        } catch (Exception e) {
            Log.e("CAPRI_ANDROID", "Config read error", e);
            return DEFAULT_CONFIG;
        }
    }

    @JavascriptInterface
    public void setConfig(String patchText) {
        try {
            JSONObject config = new JSONObject(getConfig());
            JSONObject patch = new JSONObject(patchText);

            JSONArray names = patch.names();
            if (names != null) {
                for (int i = 0; i < names.length(); i++) {
                    String key = names.getString(i);

                    // Never save API credentials as plaintext.
                    if ("apiKeys".equals(key) || "keys".equals(key)) {
                        continue;
                    }

                    config.put(key, patch.get(key));
                }
            }

            config.remove("apiKeys");
            config.remove("keys");

            prefs.edit()
                .putString("config", config.toString())
                .apply();

        } catch (Exception e) {
            Log.e("CAPRI_ANDROID", "Config save error", e);
        }
    }

    @JavascriptInterface
    public String listSounds() {
        return "[]";
    }

    @JavascriptInterface
    public String hooksStatus() {
        return "{\"installed\":false}";
    }

    @JavascriptInterface
    public void setInteractive(boolean enabled) {
        // Android does not use the desktop click-through overlay.
    }

    @JavascriptInterface
    public void setCapriTouchArea(float left, float top, float right, float bottom, boolean enabled) {
        if (overlayService != null) {
            overlayService.setCapriTouchArea(left, top, right, bottom, enabled);
        }
    }

    @JavascriptInterface
    public void setCapriTouchZones(String json) {
        if (overlayService != null) {
            overlayService.setCapriTouchZones(json);
        }
    }

    @JavascriptInterface
    public void setKeyboardVisible(boolean visible) {
        if (overlayService != null) {
            overlayService.setKeyboardVisible(visible);
        }
    }

    @JavascriptInterface
    public void rearm() {
        // Not needed on Android.
    }

    @JavascriptInterface
    public String cursor() {
        return "null";
    }

    @JavascriptInterface
    public String useProvider(String optionsText) {
        JSONObject result = new JSONObject();

        try {
            JSONObject options = new JSONObject(optionsText);
            String provider = options.optString("provider", "");

            if (!"deepseek".equals(provider) && !"groq".equals(provider)) {
                result.put("ok", false);
                result.put("error", "Proveedor no compatible.");
                return result.toString();
            }

            String keyId = "api_" + provider;
            String key = options.optString("key", "").trim();

            if (!key.isEmpty()) {
                if (key.length() > 512 || key.chars().anyMatch(Character::isWhitespace)) {
                    result.put("ok", false);
                    result.put("error", "La clave no tiene un formato válido.");
                    return result.toString();
                }

                secureKeyStore.put(keyId, key);
            }

            String savedKey = secureKeyStore.get(keyId);
            if (savedKey == null || savedKey.isEmpty()) {
                result.put("ok", false);
                result.put("error", "Todavía no hay una clave de " +
                    ("groq".equals(provider) ? "Groq" : "DeepSeek") + " guardada.");
                return result.toString();
            }

            String selectedModel = "groq".equals(provider)
                ? "openai/gpt-oss-20b" : "deepseek-flash";

            JSONObject patch = new JSONObject();
            patch.put("provider", provider);
            patch.put("chatModel", selectedModel);
            setConfig(patch.toString());

            JSONObject savedConfig = new JSONObject(getConfig());
            if (!provider.equals(savedConfig.optString("provider", "")) ||
                !selectedModel.equals(savedConfig.optString("chatModel", ""))) {
                result.put("ok", false);
                result.put("error", "No se pudo verificar la configuración de " +
                    ("groq".equals(provider) ? "Groq" : "DeepSeek") + ".");
                return result.toString();
            }

            result.put("ok", true);
            return result.toString();

        } catch (Exception e) {
            Log.e("CAPRI_ANDROID", "Provider configuration failed", e);
            try {
                result.put("ok", false);
                result.put("error", "No se pudo guardar la configuración del proveedor.");
            } catch (Exception ignored) {
            }
            return result.toString();
        }
    }

    @JavascriptInterface
    public void keyPage(String provider) {
        String page;
        if ("deepseek".equals(provider)) {
            page = "https://platform.deepseek.com/api_keys";
        } else if ("groq".equals(provider)) {
            page = "https://console.groq.com/keys";
        } else {
            return;
        }

        try {
            Intent intent = new Intent(
                Intent.ACTION_VIEW,
                Uri.parse(page)
            );
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            appContext.startActivity(intent);
        } catch (Exception e) {
            Log.e("CAPRI_ANDROID", "Could not open provider key page", e);
        }
    }

    @JavascriptInterface
    public String chatStatus() {
        try {
            JSONObject config = new JSONObject(getConfig());
            JSONObject status = new JSONObject();

            String provider = config.optString("provider", "ollama");
            status.put("provider", provider);

            if ("local".equals(provider)) {
                status.put("local", true);
                status.put("model", config.optString("chatModel", "Gemma 4 E4B IT"));

                String modelPath = config.optString("localModelPath", "");
                File modelFile = new File(modelPath);
                boolean available = modelFile.isFile() && modelFile.length() > 0;

                status.put("ok", available);
                status.put("modelPath", available ? modelPath : JSONObject.NULL);
                status.put("error", available ? JSONObject.NULL :
                    "Selecciona un modelo Gemma local válido para Capri.");
                status.put("code", available ? JSONObject.NULL : "nomodel");
            } else if ("deepseek".equals(provider) || "groq".equals(provider)) {
            String keyId = "api_" + provider;
            String savedKey = secureKeyStore.get(keyId);
            boolean available = savedKey != null && !savedKey.isEmpty();
            String defaultModel = "groq".equals(provider)
                ? "openai/gpt-oss-20b" : "deepseek-flash";
            status.put("model", config.optString("chatModel", defaultModel));
            status.put("ok", available);
            status.put("error", available ? JSONObject.NULL :
                "Configura tu clave de " + ("groq".equals(provider) ? "Groq" : "DeepSeek") + " para usar el chat.");
            status.put("code", available ? JSONObject.NULL : "nokey");
        } else {
            status.put("ok", false);
            status.put("error", "Android todavía no tiene un proveedor de chat configurado.");
            status.put("code", "nomodel");
        }

            return status.toString();
        } catch (Exception e) {
            Log.e("CAPRI_ANDROID", "Chat status error", e);
            return "{\"ok\":false,\"error\":\"Error leyendo la configuración.\",\"code\":\"nomodel\"}";
        }
    }

    @JavascriptInterface
    public String chatMemory() {
        return prefs.getString("chatHistory", "[]");
    }

    @JavascriptInterface
    public void chatRemember(String historyText) {
        try {
            JSONArray history = new JSONArray(historyText);
            JSONArray limited = new JSONArray();
            int start = Math.max(0, history.length() - 60);

            for (int i = start; i < history.length(); i++) {
                limited.put(history.get(i));
            }

            prefs.edit()
                .putString("chatHistory", limited.toString())
                .apply();

        } catch (Exception e) {
            Log.e("CAPRI_ANDROID", "Chat memory error", e);
        }
    }

    @JavascriptInterface
    public boolean chatSend(long id, String messagesText) {
        try {
            JSONObject config = new JSONObject(getConfig());
            String model = config.optString("chatModel", "");
            String provider = config.optString("provider", "");

            if ("local".equals(provider)) {
                String modelPath = config.optString("localModelPath", "");
                if (modelPath.isEmpty()) return false;

                return localGemmaService.send(
                    id,
                    modelPath,
                    messagesText,
                    new LocalGemmaService.Listener() {
                        @Override
                        public void onComplete(
                            long turnId,
                            boolean ok,
                            String text,
                            String error,
                            String code
                        ) {
                            if (chatCallbacks != null) {
                                chatCallbacks.onChatComplete(
                                    turnId, ok, text, error, code
                                );
                            }
                        }
                    }
                );
            }

            if ((!"deepseek".equals(provider) && !"groq".equals(provider)) || model.isEmpty()) {
                return false;
            }

            String token = secureKeyStore.get("api_" + provider);
            if (token == null || token.isEmpty()) {
                return false;
            }

            String endpoint = "groq".equals(provider)
                ? "https://api.groq.com/openai/v1/chat/completions"
                : "https://api.deepseek.com/chat/completions";
            JSONArray messages = new JSONArray(messagesText);

            chatService.send(
                    id,
                    endpoint,
                    model,
                    messages,
                    token,
                new ChatService.Listener() {
                    @Override
                    public void onDelta(long turnId, String text) {
                        if (chatCallbacks != null) {
                            chatCallbacks.onChatDelta(turnId, text);
                        }
                    }

                    @Override
                    public void onComplete(
                        long turnId,
                        boolean ok,
                        String text,
                        String error,
                        String code
                    ) {
                        if (chatCallbacks != null) {
                            chatCallbacks.onChatComplete(
                                turnId, ok, text, error, code
                            );
                        }
                    }
                }
            );

            return true;
        } catch (Exception e) {
            Log.e("CAPRI_ANDROID", "Chat send error", e);
            return false;
        }
    }

    @JavascriptInterface
    public void chatStop(long id) {
        chatService.stop(id);
        localGemmaService.stop(id);
    }

    public void shutdown() {
        // Los motores pertenecen a CapriRuntime y no a esta interfaz.
    }

    @JavascriptInterface
    public void focusOverlay(boolean focused) {
        if (activity != null) activity.focusOverlay(focused); else if (overlayService != null) overlayService.focusOverlay(focused);
    }

    @JavascriptInterface
    public boolean isFloatingMode() {
        return floatingMode;
    }

    @JavascriptInterface
    public void startCapriOverlay() {
        if (activity != null) activity.startCapriOverlay();
    }

    @JavascriptInterface
    public void stopCapriOverlay() {
        if (activity != null) {
            activity.stopCapriOverlay();
        } else {
            appContext.stopService(
                new android.content.Intent(appContext, CapriOverlayService.class)
            );
        }
    }

    @JavascriptInterface
    public void openBackgroundPicker() {
        if (activity != null) activity.openBackgroundPicker();
    }

    @JavascriptInterface
    public void resetBackground() {
        if (activity != null) activity.resetBackground();
    }

    @JavascriptInterface
    public void openModelPicker() {
        if (activity != null) activity.openModelPicker();
    }

    @JavascriptInterface
    public String phoneState(long since) {
        return CapriNotificationsService.state(appContext, since).toString();
    }

    @JavascriptInterface
    public boolean notificationAccessAllowed() {
        return CapriNotificationsService.allowed(appContext);
    }

    @JavascriptInterface
    public void openNotificationSettings() {
        try {
            Intent intent = new Intent(
                android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS
            );
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            appContext.startActivity(intent);
        } catch (Exception e) {
            Log.e("CAPRI_ANDROID", "Cannot open notification settings", e);
        }
    }

    @JavascriptInterface
    public boolean openPhoneNotification(String key) {
        return CapriNotificationsService.openNotification(key);
    }

    @JavascriptInterface
    public boolean mediaControl(String action) {
        return CapriNotificationsService.controlMedia(action);
    }

    @JavascriptInterface
    public boolean openMediaPlayer() {
        return CapriNotificationsService.openPlayer(appContext);
    }

    @JavascriptInterface
    public void openMenu() {
        // The Android menu will be implemented separately.
    }
}
