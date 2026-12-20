package com.fpt.locketchat.ui.chat;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;
import androidx.core.content.FileProvider;
import com.fpt.locketchat.data.api.ApiClient;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.URLConnection;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/** Downloads protected documents before sharing a temporary read-only content URI. */
final class AttachmentViewer {
    static void open(Activity activity, String url, String name) {
        if (url == null || !url.startsWith(ApiClient.getBaseHost() + "/")) return;
        final String session = ApiClient.getAuthToken();
        if (session == null) return;
        Toast.makeText(activity, "Đang tải tệp…", Toast.LENGTH_SHORT).show();
        String extension = name != null && name.matches(".*\\.[A-Za-z0-9]{1,12}$")
                ? name.substring(name.lastIndexOf('.')) : ".bin";
        new Thread(() -> {
            File file = null;
            try {
                Request.Builder request = new Request.Builder().url(url);
                for (java.util.Map.Entry<String,String> header : ApiClient.mediaHeaders(url).entrySet()) request.header(header.getKey(), header.getValue());
                OkHttpClient client = new OkHttpClient.Builder().followRedirects(false).build();
                try (Response response = client.newCall(request.build()).execute()) {
                    if (!response.isSuccessful() || response.body() == null) throw new java.io.IOException("Download refused");
                    file = File.createTempFile("chat_document_", extension, activity.getCacheDir());
                    try (InputStream in = response.body().byteStream(); FileOutputStream out = new FileOutputStream(file)) {
                        byte[] buffer = new byte[8192]; int read; long size = 0;
                        while ((read = in.read(buffer)) != -1) {
                            size += read; if (size > 50L * 1024 * 1024) throw new java.io.IOException("File too large");
                            out.write(buffer, 0, read);
                        }
                    }
                }
                File ready = file;
                activity.runOnUiThread(() -> {
                    if (activity.isDestroyed() || !session.equals(ApiClient.getAuthToken())) { ready.delete(); return; }
                    Uri uri = FileProvider.getUriForFile(activity, activity.getPackageName() + ".meetupfiles", ready);
                    String mime = URLConnection.guessContentTypeFromName(name == null ? ready.getName() : name);
                    Intent view = new Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime == null ? "application/octet-stream" : mime)
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    try { activity.startActivity(view); }
                    catch (android.content.ActivityNotFoundException e) { Toast.makeText(activity, "Chưa có ứng dụng mở loại tệp này", Toast.LENGTH_SHORT).show(); }
                });
            } catch (Exception e) {
                if (file != null) file.delete();
                activity.runOnUiThread(() -> { if (!activity.isDestroyed()) Toast.makeText(activity, "Không tải được tệp; kiểm tra mạng hoặc đăng nhập lại", Toast.LENGTH_LONG).show(); });
            }
        }, "chat-document").start();
    }
}
