package com.capri.android;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.StatFs;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ModelImportService {

    private static final long RESERVED_BYTES = 256L * 1024 * 1024;
    private static final int BUFFER_SIZE = 1024 * 1024;

    public interface Listener {
        void onProgress(long copied, long total);
        void onComplete(File model, String displayName);
        void onError(String message);
    }

    private final Context context;
    private final ExecutorService executor =
        Executors.newSingleThreadExecutor();

    public ModelImportService(Context context) {
        this.context = context.getApplicationContext();
    }

    public void start(Uri uri, Listener listener) {
        executor.execute(() -> importModel(uri, listener));
    }

    private void importModel(Uri uri, Listener listener) {
        File part = null;

        try {
            ContentResolver resolver = context.getContentResolver();

            String displayName = null;
            long expectedSize = -1;

            try (Cursor cursor = resolver.query(
                uri,
                null,
                null,
                null,
                null
            )) {
                if (cursor != null && cursor.moveToFirst()) {
                    int nameIndex = cursor.getColumnIndex(
                        OpenableColumns.DISPLAY_NAME
                    );
                    int sizeIndex = cursor.getColumnIndex(
                        OpenableColumns.SIZE
                    );

                    if (nameIndex >= 0) {
                        displayName = cursor.getString(nameIndex);
                    }

                    if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                        expectedSize = cursor.getLong(sizeIndex);
                    }
                }
            }

            if (displayName == null ||
                !displayName.toLowerCase(Locale.ROOT)
                    .endsWith(".litertlm")) {
                throw new Exception(
                    "Selecciona un archivo de modelo con extensión .litertlm."
                );
            }

            File directory = new File(context.getFilesDir(), "models");

            if (!directory.exists() && !directory.mkdirs()) {
                throw new Exception(
                    "No se pudo crear el directorio privado de modelos."
                );
            }

            StatFs storage = new StatFs(directory.getAbsolutePath());
            long available = storage.getAvailableBytes();

            if (expectedSize > 0 &&
                available < expectedSize + RESERVED_BYTES) {
                throw new Exception(
                    "Espacio insuficiente en el almacenamiento de Capri."
                );
            }

            String safeName = displayName
                .replace('\\', '_')
                .replace('/', '_')
                .replaceAll("[^A-Za-z0-9._() -]", "_")
                .trim();

            safeName = safeName.substring(
                0, safeName.length() - ".litertlm".length()
            ).trim();

            if (safeName.isEmpty() || safeName.equals(".") || safeName.equals("..")) {
                safeName = "modelo";
            }

            File target = new File(directory, safeName + ".litertlm");
            int suffix = 2;

            while (target.exists()) {
                target = new File(
                    directory,
                    safeName + " (" + suffix++ + ").litertlm"
                );
            }

            part = new File(directory, target.getName() + ".part");

            if (part.exists() && !part.delete()) {
                throw new Exception(
                    "No se pudo limpiar una importación anterior."
                );
            }

            long copied = 0;
            long lastReport = 0;

            try (
                InputStream input = resolver.openInputStream(uri);
                FileOutputStream output = new FileOutputStream(part)
            ) {
                if (input == null) {
                    throw new Exception(
                        "Android no pudo abrir el archivo seleccionado."
                    );
                }

                byte[] buffer = new byte[BUFFER_SIZE];
                int count;

                if (listener != null) {
                    listener.onProgress(0, expectedSize);
                }

                while ((count = input.read(buffer)) != -1) {
                    long remaining = new StatFs(
                        directory.getAbsolutePath()
                    ).getAvailableBytes();

                    if (remaining < count + RESERVED_BYTES) {
                        throw new Exception(
                            "Se agotó el espacio disponible durante la copia."
                        );
                    }

                    output.write(buffer, 0, count);
                    copied += count;

                    if (copied - lastReport >= 16L * 1024 * 1024) {
                        lastReport = copied;

                        if (listener != null) {
                            listener.onProgress(copied, expectedSize);
                        }
                    }
                }

                output.flush();
            }

            if (copied <= 0 ||
                (expectedSize > 0 && copied != expectedSize)) {
                throw new Exception(
                    "La copia está incompleta. El modelo original se conserva."
                );
            }

            if (target.exists()) {
                throw new Exception(
                    "Ya existe un modelo con ese nombre. El modelo anterior se conserva."
                );
            }

            if (!part.renameTo(target)) {
                throw new Exception(
                    "No se pudo finalizar la instalación del modelo."
                );
            }

            if (listener != null) {
                listener.onProgress(copied, expectedSize);
                listener.onComplete(target, displayName);
            }

        } catch (Exception error) {
            if (part != null && part.exists()) {
                part.delete();
            }

            if (listener != null) {
                String message = error.getMessage();

                listener.onError(
                    message == null
                        ? "Error desconocido al importar el modelo."
                        : message
                );
            }
        }
    }

    public void shutdown() {
        executor.shutdownNow();
    }
}
