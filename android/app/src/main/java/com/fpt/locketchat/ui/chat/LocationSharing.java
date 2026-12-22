package com.fpt.locketchat.ui.chat;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import androidx.core.content.ContextCompat;
import com.fpt.locketchat.R;
import com.fpt.locketchat.data.api.ApiClient;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

final class LocationSharing {
    private final ChatActivity activity;
    private final int conversationId;
    private final int userId;
    private final LocationManager manager;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ActivityResultLauncher<String[]> permission;
    private boolean visible, waitingForFix, busy, updating, startAfterPermission;
    private int shareVersion;
    private long shareId;
    private final LocationListener listener = new LocationListener() {
        @Override public void onLocationChanged(Location location) { sendFix(location); }
        @Override public void onStatusChanged(String provider, int status, Bundle extras) {}
        @Override public void onProviderEnabled(String provider) {}
        @Override public void onProviderDisabled(String provider) {}
    };
    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            if (!visible) return;
            refreshShares(null);
            handler.postDelayed(this, 15000);
        }
    };
    private final Runnable timeout = () -> {
        if (waitingForFix) {
            waitingForFix = false;
            removeUpdates();
            toast(R.string.location_no_fix);
        }
    };

    LocationSharing(ChatActivity activity, int conversationId, int userId) {
        this.activity = activity;
        this.conversationId = conversationId;
        this.userId = userId;
        manager = (LocationManager) activity.getSystemService(android.content.Context.LOCATION_SERVICE);
        permission = activity.registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), result -> {
            if (hasPermission()) {
                startAfterPermission = true;
                if (visible) { startAfterPermission = false; requestFix(true); }
            } else toast(R.string.location_permission);
        });
    }

    void resume() {
        visible = true;
        handler.removeCallbacks(refresh);
        refresh.run();
        if (startAfterPermission) { startAfterPermission = false; requestFix(true); }
    }

    void pause() {
        visible = false;
        waitingForFix = false;
        handler.removeCallbacks(refresh);
        handler.removeCallbacks(timeout);
        removeUpdates();
    }

    void show() {
        if (busy) return;
        refreshShares(shares -> {
            if (!visible) return;
            boolean active = shareId != 0;
            View content = LayoutInflater.from(activity).inflate(R.layout.dialog_location, null);
            ((TextView) content.findViewById(R.id.locationDialogStatus))
                    .setText(active ? R.string.location_active : R.string.location_inactive);
            com.google.android.material.button.MaterialButton action = content.findViewById(R.id.locationDialogAction);
            action.setText(active ? R.string.location_stop : R.string.location_start);
            AlertDialog dialog = new MaterialAlertDialogBuilder(activity).setView(content).create();
            action.setOnClickListener(v -> {
                dialog.dismiss();
                if (active) stop(); else consent();
            });
            content.findViewById(R.id.locationDialogView).setOnClickListener(v -> {
                dialog.dismiss();
                showShares(shares);
            });
            content.findViewById(R.id.locationDialogClose).setOnClickListener(v -> dialog.dismiss());
            dialog.show();
        });
    }

    private void consent() {
        new MaterialAlertDialogBuilder(activity).setTitle(R.string.location_consent_title)
                .setMessage(R.string.location_consent)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.location_start, (dialog, which) -> {
                    if (hasPermission()) requestFix(true);
                    else permission.launch(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION});
                }).show();
    }

    private boolean hasPermission() {
        return ContextCompat.checkSelfPermission(activity, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || ContextCompat.checkSelfPermission(activity, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestFix(boolean starting) {
        if (!visible || !hasPermission() || busy || waitingForFix) return;
        String provider = manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER) ? LocationManager.NETWORK_PROVIDER
                : manager.isProviderEnabled(LocationManager.GPS_PROVIDER) ? LocationManager.GPS_PROVIDER : null;
        if (provider == null) { if (starting) toast(R.string.location_no_fix); return; }
        waitingForFix = true;
        if (starting) toast(R.string.location_wait);
        try {
            manager.requestLocationUpdates(provider, 0, 0, listener, Looper.getMainLooper());
            handler.postDelayed(timeout, 30000);
        } catch (SecurityException | IllegalArgumentException e) {
            waitingForFix = false;
            if (starting) toast(R.string.location_no_fix);
        }
    }

    private void removeUpdates() {
        try { manager.removeUpdates(listener); } catch (SecurityException ignored) {}
    }

    private void sendFix(Location location) {
        if (!waitingForFix) return;
        waitingForFix = false;
        handler.removeCallbacks(timeout);
        removeUpdates();
        if (!visible) return;
        JsonObject body = new JsonObject();
        body.addProperty("latitude", location.getLatitude());
        body.addProperty("longitude", location.getLongitude());
        if (shareId == 0) {
            busy = true;
            ApiClient.getService().startLocation(conversationId, body).enqueue(new Callback<JsonObject>() {
                @Override public void onResponse(Call<JsonObject> call, Response<JsonObject> response) {
                    busy = false;
                    if (response.isSuccessful() && response.body() != null) {
                        shareId = response.body().get("id").getAsLong();
                        shareVersion++;
                        toast(R.string.location_active);
                        refreshShares(null);
                    } else toast(R.string.location_error);
                }
                @Override public void onFailure(Call<JsonObject> call, Throwable error) {
                    busy = false;
                    toast(R.string.location_error);
                }
            });
        } else {
            long updatingId = shareId;
            updating = true;
            ApiClient.getService().updateLocation(updatingId, body).enqueue(new Callback<Void>() {
                @Override public void onResponse(Call<Void> call, Response<Void> response) {
                    updating = false;
                    if (response.code() == 404 && shareId == updatingId) shareId = 0;
                }
                @Override public void onFailure(Call<Void> call, Throwable error) { updating = false; }
            });
        }
    }

    private interface SharesCallback { void done(JsonArray shares); }

    private void refreshShares(SharesCallback callback) {
        final int requestVersion = shareVersion;
        ApiClient.getService().getLocations(conversationId).enqueue(new Callback<JsonObject>() {
            @Override public void onResponse(Call<JsonObject> call, Response<JsonObject> response) {
                if (!visible) return;
                if (requestVersion != shareVersion) {
                    if (callback != null) refreshShares(callback);
                    return;
                }
                if (!response.isSuccessful() || response.body() == null) {
                    if (callback != null) toast(R.string.location_error);
                    return;
                }
                JsonArray shares = response.body().getAsJsonArray("data");
                renderShares(shares);
                long own = 0;
                for (com.google.gson.JsonElement item : shares) {
                    JsonObject share = item.getAsJsonObject();
                    if (share.get("owner_id").getAsInt() == userId) own = share.get("id").getAsLong();
                }
                if (!busy) shareId = own;
                if (callback != null) callback.done(shares);
                else if (shareId != 0 && !updating) requestFix(false);
            }
            @Override public void onFailure(Call<JsonObject> call, Throwable error) {
                if (callback != null && visible) toast(R.string.location_error);
            }
        });
    }

    private void stop() {
        if (shareId == 0 || busy) return;
        busy = true;
        long stoppingId = shareId;
        waitingForFix = false;
        handler.removeCallbacks(timeout);
        removeUpdates();
        ApiClient.getService().stopLocation(stoppingId).enqueue(new Callback<Void>() {
            @Override public void onResponse(Call<Void> call, Response<Void> response) {
                busy = false;
                if (response.isSuccessful() || response.code() == 404) {
                    shareId = 0;
                    shareVersion++;
                    toast(R.string.location_stopped);
                    refreshShares(null);
                } else toast(R.string.location_error);
            }
            @Override public void onFailure(Call<Void> call, Throwable error) {
                busy = false;
                toast(R.string.location_error);
            }
        });
    }

    private void renderShares(JsonArray shares) {
        View panel = activity.findViewById(R.id.locationSharesPanel);
        android.widget.LinearLayout rows = activity.findViewById(R.id.locationSharesRows);
        rows.removeAllViews();
        panel.setVisibility(shares.size() == 0 ? View.GONE : View.VISIBLE);
        for (com.google.gson.JsonElement item : shares) {
            JsonObject share = item.getAsJsonObject();
            boolean own = share.get("owner_id").getAsInt() == userId;
            String name = own ? "Bạn" : share.has("owner_name") && !share.get("owner_name").isJsonNull()
                    ? share.get("owner_name").getAsString() : "Thành viên";
            com.google.android.material.button.MaterialButton button = new com.google.android.material.button.MaterialButton(activity);
            button.setText(name + " · Xem trên bản đồ ↗");
            button.setAllCaps(false);
            button.setOnClickListener(v -> openMap(share));
            rows.addView(button);
            if (own) {
                TextView stop = new TextView(activity);
                stop.setText("Dừng chia sẻ vị trí"); stop.setTextColor(activity.getColor(R.color.orbit_primary));
                int padding = (int)(12 * activity.getResources().getDisplayMetrics().density);
                stop.setPadding(padding,padding,padding,padding);
                stop.setOnClickListener(v -> stop()); rows.addView(stop);
            }
        }
    }

    private void showShares(JsonArray shares) {
        if (shares.size() == 0) {
            new MaterialAlertDialogBuilder(activity).setTitle(R.string.location_list).setMessage(R.string.location_empty)
                    .setPositiveButton(android.R.string.ok, null).show();
            return;
        }
        List<JsonObject> entries = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        for (com.google.gson.JsonElement item : shares) {
            JsonObject share = item.getAsJsonObject();
            entries.add(share);
            String name = share.get("owner_id").getAsInt() == userId ? activity.getString(R.string.location_yours)
                    : activity.getString(R.string.location_user) + " #" + share.get("owner_id").getAsInt();
            labels.add(name + "\n" + activity.getString(R.string.location_updated) + ": "
                    + share.get("updated_at").getAsString() + "\n" + activity.getString(R.string.location_expires)
                    + ": " + share.get("expires_at").getAsString());
        }
        new MaterialAlertDialogBuilder(activity).setTitle(R.string.location_list)
                .setItems(labels.toArray(new String[0]), (dialog, index) -> openMap(entries.get(index)))
                .setNegativeButton(android.R.string.cancel, null).show();
    }

    private void openMap(JsonObject share) {
        double lat = share.get("latitude").getAsDouble();
        double lon = share.get("longitude").getAsDouble();
        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse("geo:" + lat + "," + lon + "?q=" + lat + "," + lon));
        try {
            activity.startActivity(intent);
        } catch (android.content.ActivityNotFoundException noMap) {
            try {
                activity.startActivity(new Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://www.google.com/maps/search/?api=1&query=" + lat + "," + lon)));
            } catch (android.content.ActivityNotFoundException noBrowser) {
                toast(R.string.location_no_map);
            }
        }
    }

    private void toast(int text) {
        if (!activity.isFinishing() && !activity.isDestroyed()) Toast.makeText(activity, text, Toast.LENGTH_LONG).show();
    }
}
