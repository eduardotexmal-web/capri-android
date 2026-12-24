package com.capri.android;

import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import java.net.HttpURLConnection;

public final class ChatService {

    public interface Listener {
        void onDelta(long id, String text);
        void onComplete(long id, boolean ok, String text, String error, String code);
    }

    private final ExecutorService executor =
        Executors.newCachedThreadPool();

    private final ConcurrentHashMap<Long, Call> calls =
        new ConcurrentHashMap<>();

    private static final class Call {
        volatile HttpURLConnection connection;
        volatile Future<?> future;
        volatile boolean cancelled;
    }

    public void send(
        long id,
        String endpoint,
        String model,
        JSONArray messages,
        String token,
        Listener listener
    ) {
        Call call = new Call();
        Call previous = calls.put(id, call);

        if (previous != null) {
            cancelCall(previous);
        }

        call.future = executor.submit(() -> {
            StringBuilder answer = new StringBuilder();

            try {
                if (token == null || token.trim().isEmpty()) {
                    throw new IllegalStateException(
                        "Falta la clave de API del proveedor."
                    );
                }

                if (model == null || model.trim().isEmpty()) {
                    throw new IllegalStateException(
                        "No hay un modelo seleccionado."
                    );
                }

                JSONObject body = new JSONObject();
                body.put("model", model);
                body.put("messages", messages);
                body.put("stream", true);

                HttpURLConnection connection =
                    (HttpURLConnection) new URL(endpoint).openConnection();

                call.connection = connection;

                if (call.cancelled) {
                    connection.disconnect();
                    return;
                }

                connection.setRequestMethod("POST");
                connection.setConnectTimeout(20000);
                connection.setReadTimeout(90000);
                connection.setDoOutput(true);
                connection.setRequestProperty(
                    "Authorization", "Bearer " + token
                );
                connection.setRequestProperty(
                    "Content-Type", "application/json; charset=UTF-8"
                );
                connection.setRequestProperty(
                    "Accept", "text/event-stream"
                );

                byte[] payload =
                    body.toString().getBytes(StandardCharsets.UTF_8);

                try (OutputStream output = connection.getOutputStream()) {
                    output.write(payload);
                    output.flush();
                }

                if (call.cancelled) return;

                int status = connection.getResponseCode();

                if (status < 200 || status >= 300) {
                    InputStream errorStream = connection.getErrorStream();
                    StringBuilder errorBody = new StringBuilder();

                    if (errorStream != null) {
                        try (BufferedReader reader = new BufferedReader(
                            new InputStreamReader(
                                errorStream, StandardCharsets.UTF_8
                            )
                        )) {
                            String line;
                            while ((line = reader.readLine()) != null) {
                                errorBody.append(line);
                            }
                        }
                    }

                    String code = status == 429 || status == 503
                        ? "busy"
                        : status == 404 ? "gone" : null;

                    listener.onComplete(
                        id, false, "", 
                        errorBody.length() > 0
                            ? errorBody.toString()
                            : "Error HTTP " + status,
                        code
                    );
                    return;
                }

                try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(
                        connection.getInputStream(),
                        StandardCharsets.UTF_8
                    )
                )) {
                    String line;

                    while ((line = reader.readLine()) != null) {
                        if (call.cancelled) return;
                        if (!line.startsWith("data:")) continue;

                        String data = line.substring(5).trim();

                        if ("[DONE]".equals(data)) break;
                        if (data.isEmpty()) continue;

                        JSONObject chunk = new JSONObject(data);
                        JSONArray choices = chunk.optJSONArray("choices");

                        if (choices == null || choices.length() == 0) {
                            continue;
                        }

                        JSONObject choice = choices.optJSONObject(0);
                        if (choice == null) continue;

                        JSONObject delta = choice.optJSONObject("delta");
                        if (delta == null) continue;

                        Object content = delta.opt("content");

                        if (content instanceof String) {
                            String piece = (String) content;

                            if (!piece.isEmpty()) {
                                answer.append(piece);
                                listener.onDelta(id, piece);
                            }
                        }
                    }
                }

                if (!call.cancelled) {
                    listener.onComplete(
                        id, true, answer.toString(), null, null
                    );
                }

            } catch (Exception error) {
                if (!call.cancelled) {
                    Log.e("CAPRI_CHAT", "HTTPS chat error", error);

                    listener.onComplete(
                        id, false, "",
                        error.getMessage() != null
                            ? error.getMessage()
                            : "Error de conexión",
                        null
                    );
                }
            } finally {
                if (call.connection != null) {
                    call.connection.disconnect();
                }
                calls.remove(id, call);
            }
        });
    }

    public void stop(long id) {
        Call call = calls.remove(id);
        if (call != null) cancelCall(call);
    }

    private void cancelCall(Call call) {
        call.cancelled = true;

        if (call.connection != null) {
            call.connection.disconnect();
        }

        if (call.future != null) {
            call.future.cancel(true);
        }
    }

    public void shutdown() {
        for (Call call : calls.values()) {
            cancelCall(call);
        }

        calls.clear();
        executor.shutdownNow();
    }
}
