package com.fpt.locketchat.data.api;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.logging.HttpLoggingInterceptor;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;
import java.util.concurrent.TimeUnit;

public class ApiClient {
    // Với Android Emulator, localhost của máy tính được map thành 10.0.2.2
    // Nếu chạy trên điện thoại thật cắm cáp/WiFi, thay bằng địa chỉ IP LAN của máy tính (vd: 192.168.1.x)
    public static final String BASE_URL = "http://10.0.2.2:5000/api/";

    public static String getBaseHost() {
        return BASE_URL.endsWith("/api/") ? BASE_URL.substring(0, BASE_URL.length() - 5) : BASE_URL;
    }

    public static String getAuthToken() { return authToken; }

    public static String resolveUrl(String path) {
        if (path == null || path.isEmpty()) return null;
        return path.startsWith("http://") || path.startsWith("https://") ? path : getBaseHost() + (path.startsWith("/") ? path : "/" + path);
    }

    public static Object imageModel(String path) { return imageModel(path, authToken); }

    public static Object imageModel(String path, String token) {
        String url = resolveUrl(path);
        if (url != null && url.startsWith(getBaseHost() + "/") && token != null) {
            return new com.bumptech.glide.load.model.GlideUrl(url,
                    new com.bumptech.glide.load.model.LazyHeaders.Builder()
                            .addHeader("Authorization", "Bearer " + token).build());
        }
        return url;
    }

    public static java.util.Map<String,String> mediaHeaders(String url) {
        if (url != null && url.startsWith(getBaseHost() + "/") && authToken != null)
            return java.util.Collections.singletonMap("Authorization", "Bearer " + authToken);
        return java.util.Collections.emptyMap();
    }

    private static Retrofit retrofit = null;
    private static String authToken = null;

    public static void setAuthToken(String token) {
        authToken = token;
        retrofit = null; // Reset để tạo client mới kèm token header
    }

    public static ApiService getService() {
        if (retrofit == null) {
            HttpLoggingInterceptor logging = new HttpLoggingInterceptor();
            logging.setLevel(HttpLoggingInterceptor.Level.BASIC);

            OkHttpClient.Builder httpClient = new OkHttpClient.Builder()
                    .connectTimeout(15, TimeUnit.SECONDS)
                    .readTimeout(20, TimeUnit.SECONDS)
                    .addInterceptor(logging);

            // Gắn Authorization Bearer token nếu đã đăng nhập
            httpClient.addInterceptor(chain -> {
                Request original = chain.request();
                Request.Builder requestBuilder = original.newBuilder();
                if (original.header("Authorization") == null && authToken != null && !authToken.isEmpty()) {
                    requestBuilder.header("Authorization", "Bearer " + authToken);
                }
                Request request = requestBuilder.build();
                return chain.proceed(request);
            });

            retrofit = new Retrofit.Builder()
                    .baseUrl(BASE_URL)
                    .addConverterFactory(GsonConverterFactory.create())
                    .client(httpClient.build())
                    .build();
        }
        return retrofit.create(ApiService.class);
    }
}
