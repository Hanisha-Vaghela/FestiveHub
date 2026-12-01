package com.example.festivehub;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Sends one JPEG to Cloudinary and returns its https link and file path.
 * It uses an UNSIGNED upload preset, so the app doesn't need an API key or API secret.
 * Never put the API secret in the app.
 */
public class CloudinaryUploader {

    // From the Cloudinary Console. These are not secrets, but never add the API secret here.
    private static final String CLOUD_NAME = "tllnlwpz";
    private static final String UPLOAD_PRESET = "festivehub_profile";

    private static final int CONNECT_TIMEOUT_MS = 20_000;
    private static final int READ_TIMEOUT_MS = 30_000;
    private static final int CHUNK = 8 * 1024;

    /** What Cloudinary saved: the link to show it, and its file path (public ID). */
    public static class Result {
        public final String url;
        public final String filePath;

        Result(String url, String filePath) {
            this.url = url;
            this.filePath = filePath;
        }
    }

    public interface ProgressListener {
        void onProgress(int percent);
    }

    /** Cloudinary answered with an error. The message explains the reason. */
    public static class CloudinaryException extends IOException {
        public CloudinaryException(String message) {
            super(message);
        }
    }

    private final String uploadUrl;
    private final String preset;
    private volatile HttpURLConnection connection;
    private volatile boolean cancelled;

    public CloudinaryUploader() {
        this("https://api.cloudinary.com/v1_1/" + CLOUD_NAME + "/image/upload", UPLOAD_PRESET);
    }

    CloudinaryUploader(String uploadUrl, String preset) {
        this.uploadUrl = uploadUrl;
        this.preset = preset;
    }

    public static boolean isConfigured() {
        return !CLOUD_NAME.startsWith("YOUR_") && !UPLOAD_PRESET.startsWith("YOUR_");
    }

    /** Stops the upload. Don't call this on the main thread. */
    public void cancel() {
        cancelled = true;
        HttpURLConnection current = connection;
        if (current != null) current.disconnect();
    }

    /** Runs the upload and returns the link. Call this on a background thread. */
    public String upload(byte[] jpeg, ProgressListener progress) throws IOException {
        return uploadFile(jpeg, progress).url;
    }

    /** Like upload(), but also returns the file path. Call this on a background thread. */
    public Result uploadFile(byte[] jpeg, ProgressListener progress) throws IOException {
        String boundary = "----FestiveHub" + UUID.randomUUID();

        // A "multipart" request: the preset name, then the image file
        byte[] start = ("--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"upload_preset\"\r\n\r\n"
                + preset + "\r\n"
                + "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"file\"; filename=\"photo.jpg\"\r\n"
                + "Content-Type: image/jpeg\r\n\r\n").getBytes(StandardCharsets.UTF_8);
        byte[] end = ("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8);

        HttpURLConnection http = (HttpURLConnection) new URL(uploadUrl).openConnection();
        connection = http;
        try {
            checkCancelled();
            http.setConnectTimeout(CONNECT_TIMEOUT_MS);
            http.setReadTimeout(READ_TIMEOUT_MS);
            http.setRequestMethod("POST");
            http.setDoOutput(true);
            http.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
            http.setFixedLengthStreamingMode(start.length + jpeg.length + end.length);

            try (OutputStream out = http.getOutputStream()) {
                out.write(start);
                for (int sent = 0; sent < jpeg.length; ) {
                    checkCancelled();
                    int count = Math.min(CHUNK, jpeg.length - sent);
                    out.write(jpeg, sent, count);
                    sent += count;
                    progress.onProgress((int) (100L * sent / jpeg.length));
                }
                out.write(end);
            }

            int code = http.getResponseCode();
            boolean ok = code >= 200 && code < 300;
            String body = read(ok ? http.getInputStream() : http.getErrorStream());
            checkCancelled();
            return parse(code, body);
        } finally {
            http.disconnect();
        }
    }

    private static Result parse(int code, String body) throws CloudinaryException {
        JSONObject json;
        try {
            json = new JSONObject(body);
        } catch (Exception e) {
            throw new CloudinaryException("Unexpected reply from the server (code " + code + ")");
        }
        if (code < 200 || code >= 300) {
            JSONObject error = json.optJSONObject("error");
            String reason = error != null ? error.optString("message") : "";
            throw new CloudinaryException(reason.isEmpty() ? "Error code " + code : reason);
        }
        String url = json.optString("secure_url");
        if (!url.startsWith("https://")) {
            throw new CloudinaryException("Cloudinary didn't return an image link");
        }
        return new Result(url, json.optString("public_id"));
    }

    private static String read(InputStream stream) throws IOException {
        if (stream == null) return "";
        try (InputStream in = stream; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[CHUNK];
            int count;
            while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private void checkCancelled() throws IOException {
        if (cancelled) throw new IOException("Upload cancelled");
    }
}
