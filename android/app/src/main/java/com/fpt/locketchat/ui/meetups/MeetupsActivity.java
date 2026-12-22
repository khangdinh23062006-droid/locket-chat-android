package com.fpt.locketchat.ui.meetups;

import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.*;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import com.bumptech.glide.Glide;
import com.fpt.locketchat.R;
import com.fpt.locketchat.data.api.ApiClient;
import com.fpt.locketchat.data.model.Conversation;
import com.fpt.locketchat.utils.FileUtils;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.File;
import java.text.DateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.RequestBody;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class MeetupsActivity extends AppCompatActivity {
    private LinearLayout content;
    private TextView status;
    private File image;
    private File cameraPhoto;
    private TextView photoStatus;
    private ImageView photoPreview;
    private long startsAt;
    private boolean copyingImage;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final ActivityResultLauncher<String[]> picker = registerForActivityResult(
            new ActivityResultContracts.OpenDocument(), uri -> { if (uri != null) copyImage(uri); });

    private final ActivityResultLauncher<Uri> camera = registerForActivityResult(
            new ActivityResultContracts.TakePicture(), success -> {
                if (success && cameraPhoto != null && cameraPhoto.length() > 0) {
                    if (image != null) image.delete();
                    image = cameraPhoto;
                    updatePhotoPreview();
                } else if (cameraPhoto != null) cameraPhoto.delete();
                cameraPhoto = null;
            });

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        String token = getSharedPreferences("locket_prefs", MODE_PRIVATE).getString("token", null);
        if (token == null) { startActivity(new android.content.Intent(this, com.fpt.locketchat.ui.auth.LoginActivity.class)); finish(); return; }
        ApiClient.setAuthToken(token);
        setContentView(R.layout.activity_meetups);
        content = findViewById(R.id.meetupList);
        status = findViewById(R.id.meetupStatus);
        findViewById(R.id.meetupBack).setOnClickListener(v -> finish());
        findViewById(R.id.meetupCreate).setOnClickListener(v -> createForm());
        load();
    }

    private void copyImage(Uri uri) {
        copyingImage = true;
        worker.execute(() -> {
            File copied = FileUtils.getFileFromUri(this, uri);
            runOnUiThread(() -> {
                copyingImage = false;
                if (isFinishing() || isDestroyed()) { if (copied != null) copied.delete(); return; }
                if (image != null) image.delete();
                image = copied;
                updatePhotoPreview();
            });
        });
    }

    private void updatePhotoPreview() {
        if (photoStatus == null || photoPreview == null) return;
        photoStatus.setText(image == null ? R.string.meetup_photo_empty : R.string.meetup_photo_selected);
        photoPreview.setVisibility(image == null ? View.GONE : View.VISIBLE);
        if (image != null) Glide.with(this).load(image).centerCrop().into(photoPreview);
    }

    private void load() {
        ApiClient.getService().getMeetups().enqueue(new Callback<JsonObject>() {
            @Override public void onResponse(Call<JsonObject> call, Response<JsonObject> response) {
                if (isFinishing() || isDestroyed()) return;
                if (!response.isSuccessful() || response.body() == null) { status.setText(R.string.meetup_load_error); return; }
                content.removeAllViews();
                JsonArray data = response.body().getAsJsonArray("data");
                if (data.size() == 0) status.setText(R.string.meetup_empty);
                else status.setText("");
                for (com.google.gson.JsonElement entry : data) addCard(entry.getAsJsonObject());
            }
            @Override public void onFailure(Call<JsonObject> call, Throwable error) {
                if (!isFinishing() && !isDestroyed()) status.setText(R.string.meetup_load_error);
            }
        });
    }

    private void addCard(JsonObject meetup) {
        View card = getLayoutInflater().inflate(R.layout.item_meetup, content, false);
        ((TextView)card.findViewById(R.id.meetupCardTitle)).setText(meetup.get("title").getAsString());
        String date = meetup.get("starts_at").getAsString();
        try {
            date = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                    .format(Date.from(java.time.Instant.parse(date)));
        } catch (java.time.DateTimeException ignored) {}
        ((TextView)card.findViewById(R.id.meetupCardDetails)).setText(meetup.get("place").getAsString() + "\n" + date.replace("T", " ").replace(".000Z", ""));
        ((TextView)card.findViewById(R.id.meetupCardCreator)).setText(getString(R.string.meetup_creator) + " · " + meetup.get("creator_name").getAsString()
                + "  •  " + meetup.get("going_count").getAsInt() + " " + getString(R.string.meetup_going)
                + "  •  " + meetup.get("arrived_count").getAsInt() + " " + getString(R.string.meetup_arrived));
        TextView response = card.findViewById(R.id.meetupCardResponse);
        if (meetup.has("my_response") && !meetup.get("my_response").isJsonNull())
            response.setText("GOING".equals(meetup.get("my_response").getAsString()) ? R.string.meetup_going : R.string.meetup_arrived);
        Glide.with(this).load(ApiClient.imageModel(meetup.get("image_url").getAsString())).centerCrop()
                .placeholder(R.drawable.ic_orbit).error(R.drawable.ic_orbit).into((ImageView)card.findViewById(R.id.meetupCardImage));
        card.findViewById(R.id.meetupGoing).setOnClickListener(v -> respond(meetup.get("id").getAsInt(), "GOING"));
        card.findViewById(R.id.meetupArrived).setOnClickListener(v -> respond(meetup.get("id").getAsInt(), "ARRIVED"));
        content.addView(card);
    }

    private void respond(int id, String answer) {
        JsonObject body = new JsonObject(); body.addProperty("response", answer);
        ApiClient.getService().respondMeetup(id, body).enqueue(new Callback<Void>() {
            @Override public void onResponse(Call<Void> call, Response<Void> response) {
                if (isFinishing() || isDestroyed()) return;
                if (response.isSuccessful()) { Toast.makeText(MeetupsActivity.this, R.string.meetup_response_saved, Toast.LENGTH_SHORT).show(); load(); }
                else Toast.makeText(MeetupsActivity.this, R.string.meetup_error, Toast.LENGTH_LONG).show();
            }
            @Override public void onFailure(Call<Void> call, Throwable error) {
                if (!isFinishing() && !isDestroyed()) Toast.makeText(MeetupsActivity.this, R.string.meetup_error, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void createForm() {
        startsAt = 0;
        final String requestId = java.util.UUID.randomUUID().toString();
        View form = getLayoutInflater().inflate(R.layout.dialog_meetup, null);
        EditText title = form.findViewById(R.id.meetupFormTitle);
        EditText place = form.findViewById(R.id.meetupFormPlace);
        Spinner groups = form.findViewById(R.id.meetupFormConversation);
        TextView date = form.findViewById(R.id.meetupFormTime);
        photoStatus = form.findViewById(R.id.meetupFormPhotoStatus);
        photoPreview = form.findViewById(R.id.meetupFormPreview);
        if (image != null) { image.delete(); image = null; }
        photoStatus.setText(R.string.meetup_photo_empty);
        form.findViewById(R.id.meetupFormPhoto).setOnClickListener(v -> picker.launch(new String[]{"image/*"}));
        form.findViewById(R.id.meetupFormCamera).setOnClickListener(v -> {
            try {
                cameraPhoto = File.createTempFile("meetup_", ".jpg", getCacheDir());
                Uri uri = androidx.core.content.FileProvider.getUriForFile(this,
                        getPackageName() + ".meetupfiles", cameraPhoto);
                camera.launch(uri);
            } catch (Exception error) {
                Toast.makeText(this, R.string.meetup_error, Toast.LENGTH_LONG).show();
            }
        });
        form.findViewById(R.id.meetupFormDate).setOnClickListener(v -> {
            Calendar calendar = Calendar.getInstance();
            new DatePickerDialog(this, (dp, year, month, day) -> {
                calendar.set(year, month, day);
                new TimePickerDialog(this, (tp, hour, minute) -> {
                    calendar.set(Calendar.HOUR_OF_DAY, hour); calendar.set(Calendar.MINUTE, minute);
                    calendar.set(Calendar.SECOND, 0); calendar.set(Calendar.MILLISECOND, 0);
                    startsAt = calendar.getTimeInMillis();
                    date.setText(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(new Date(startsAt)));
                }, calendar.get(Calendar.HOUR_OF_DAY), calendar.get(Calendar.MINUTE), true).show();
            }, calendar.get(Calendar.YEAR), calendar.get(Calendar.MONTH), calendar.get(Calendar.DAY_OF_MONTH)).show();
        });
        com.google.android.material.dialog.MaterialAlertDialogBuilder builder =
                new com.google.android.material.dialog.MaterialAlertDialogBuilder(this, R.style.ThemeOverlay_Orbit_Dialog);
        androidx.appcompat.app.AlertDialog dialog = builder.setTitle(R.string.meetup_create).setView(form)
                .setNegativeButton(android.R.string.cancel, null).setPositiveButton(R.string.meetup_save, null).create();
        dialog.setOnDismissListener(d -> { photoStatus = null; photoPreview = null; });
        dialog.setOnShowListener(d -> {
            Button save = dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE);
            save.setEnabled(false);
            ApiClient.getService().getConversations().enqueue(new Callback<JsonObject>() {
                @Override public void onResponse(Call<JsonObject> call, Response<JsonObject> response) {
                    if (!dialog.isShowing()) return;
                    if (!response.isSuccessful() || response.body() == null) { Toast.makeText(MeetupsActivity.this, R.string.meetup_error, Toast.LENGTH_LONG).show(); return; }
                    Conversation[] conversations = new Gson().fromJson(response.body().get("data"), Conversation[].class);
                    String[] names = new String[conversations.length];
                    for (int i=0; i<names.length; i++) names[i] = conversations[i].getDisplayName();
                    groups.setAdapter(new ArrayAdapter<>(MeetupsActivity.this, android.R.layout.simple_spinner_dropdown_item, names));
                    save.setEnabled(conversations.length > 0);
                    if (conversations.length == 0) Toast.makeText(MeetupsActivity.this, R.string.friend_none, Toast.LENGTH_LONG).show();
                    save.setOnClickListener(v -> {
                        String text = title.getText().toString().trim(), address = place.getText().toString().trim();
                        if (text.isEmpty() || address.isEmpty() || image == null || copyingImage || startsAt <= System.currentTimeMillis()) {
                            Toast.makeText(MeetupsActivity.this, R.string.meetup_required, Toast.LENGTH_LONG).show(); return;
                        }
                        save.setEnabled(false);
                        dialog.setCancelable(false);
                        title.setEnabled(false);
                        place.setEnabled(false);
                        groups.setEnabled(false);
                        form.findViewById(R.id.meetupFormPhoto).setEnabled(false);
                        form.findViewById(R.id.meetupFormCamera).setEnabled(false);
                        form.findViewById(R.id.meetupFormDate).setEnabled(false);
                        dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_NEGATIVE).setEnabled(false);
                        File selected = image;
                        MultipartBody.Part part = MultipartBody.Part.createFormData("image", selected.getName(), RequestBody.create(MediaType.parse("image/jpeg"), selected));
                        ApiClient.getService().createMeetup(part, text(String.valueOf(conversations[groups.getSelectedItemPosition()].getId())),
                                text(text), text(address), text(String.valueOf(startsAt)), text(requestId)).enqueue(new Callback<JsonObject>() {
                            @Override public void onResponse(Call<JsonObject> call, Response<JsonObject> response) {
                                if (!dialog.isShowing()) return;
                                save.setEnabled(true);
                                dialog.setCancelable(true);
                                title.setEnabled(true); place.setEnabled(true); groups.setEnabled(true);
                                form.findViewById(R.id.meetupFormPhoto).setEnabled(true);
                                form.findViewById(R.id.meetupFormCamera).setEnabled(true);
                                form.findViewById(R.id.meetupFormDate).setEnabled(true);
                                dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_NEGATIVE).setEnabled(true);
                                if (response.isSuccessful()) { dialog.dismiss(); MeetupWidget.refresh(getApplicationContext()); load(); }
                                else Toast.makeText(MeetupsActivity.this, R.string.meetup_error, Toast.LENGTH_LONG).show();
                            }
                            @Override public void onFailure(Call<JsonObject> call, Throwable error) {
                                if (dialog.isShowing()) { save.setEnabled(true); dialog.setCancelable(true);
                                    title.setEnabled(true); place.setEnabled(true); groups.setEnabled(true);
                                    form.findViewById(R.id.meetupFormPhoto).setEnabled(true);
                                    form.findViewById(R.id.meetupFormCamera).setEnabled(true);
                                    form.findViewById(R.id.meetupFormDate).setEnabled(true);
                                    dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_NEGATIVE).setEnabled(true); Toast.makeText(MeetupsActivity.this, R.string.meetup_error, Toast.LENGTH_LONG).show(); }
                            }
                        });
                    });
                }
                @Override public void onFailure(Call<JsonObject> call, Throwable error) {
                    if (dialog.isShowing()) Toast.makeText(MeetupsActivity.this, R.string.meetup_load_error, Toast.LENGTH_LONG).show();
                }
            });
        });
        dialog.show();
    }

    private RequestBody text(String value) { return RequestBody.create(MediaType.parse("text/plain"), value); }
    @Override protected void onDestroy() { worker.shutdown(); super.onDestroy(); }
}
