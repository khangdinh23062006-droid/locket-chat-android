package com.fpt.locketchat.ui.chat;

import android.Manifest;
import com.fpt.locketchat.data.api.ApiClient;
import android.content.pm.PackageManager;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.MotionEvent;
import android.view.View;
import android.widget.*;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.*;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.fpt.locketchat.R;
import com.fpt.locketchat.data.chat.ChatRepository;
import com.fpt.locketchat.utils.FileUtils;
import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ChatActivity extends AppCompatActivity {
    private ChatTheme chatTheme;
    private ChatViewModel model;
    private LocationSharing locationSharing;
    private EditText input;
    private TextView status, error;
    private ProgressBar progress;
    private Button send;
    private ImageButton attach, mic;
    private MessageAdapter adapter;
    private RecyclerView recycler;
    private MediaRecorder recorder;
    private final android.os.Handler recordingHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private long recordingStarted;
    private final Runnable updateWave = new Runnable() {
        @Override public void run() {
            if (recorder == null) return;
            int amplitude;
            try { amplitude = recorder.getMaxAmplitude(); } catch (IllegalStateException ignored) { return; }
            ((RecordingWaveView) findViewById(R.id.recordingWave)).sample(amplitude);
            long seconds = (android.os.SystemClock.elapsedRealtime() - recordingStarted) / 1000;
            ((TextView) findViewById(R.id.recordingTimer)).setText(String.format(java.util.Locale.ROOT,"● %02d:%02d",seconds/60,seconds%60));
            recordingHandler.postDelayed(this, 80);
        }
    };
    private File recording;
    private boolean copying;
    private final ExecutorService files = Executors.newSingleThreadExecutor();
    private final ActivityResultLauncher<String[]> picker =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> { if (uri != null) importFile(uri); });
    private final ActivityResultLauncher<String> audioPermission =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted ->
                    Toast.makeText(this, granted ? "Nhấn giữ micro để ghi âm" : "Cần quyền micro để ghi âm", Toast.LENGTH_SHORT).show());

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_chat);
        setVolumeControlStream(android.media.AudioManager.STREAM_MUSIC);
        findViewById(R.id.btnChatBack).setOnClickListener(v -> getOnBackPressedDispatcher().onBackPressed());
        int conversationId = getIntent().getIntExtra("conversation_id", 0);
        if (conversationId <= 0) { finish(); return; }
        android.widget.LinearLayout callBar = new android.widget.LinearLayout(this);
        callBar.setGravity(android.view.Gravity.END);
        for (boolean videoCall : new boolean[]{false, true}) {
            android.widget.ImageButton callButton = new android.widget.ImageButton(this);
            callButton.setImageResource(videoCall ? R.drawable.ic_chat_video : R.drawable.ic_chat_call);
            boolean english="en".equals(getResources().getConfiguration().getLocales().get(0).getLanguage());
            callButton.setContentDescription(videoCall ? (english?"Video call":"Gọi video") : (english?"Voice call":"Gọi thoại"));
            callButton.setTooltipText(callButton.getContentDescription());
            int size=Math.round(48*getResources().getDisplayMetrics().density);
            callButton.setLayoutParams(new android.widget.LinearLayout.LayoutParams(size,size));
            int padding=Math.round(12*getResources().getDisplayMetrics().density);
            callButton.setPadding(padding,padding,padding,padding);
            callButton.setBackgroundResource(R.drawable.bg_chat_action);

            callButton.setOnClickListener(v -> startActivity(new android.content.Intent(this,
                com.fpt.locketchat.calls.CallActivity.class).putExtra("conversation_id", conversationId).putExtra("video",videoCall)));
            callBar.addView(callButton);
        }
        android.view.ViewGroup chatHeader = findViewById(R.id.chatHeader);
        chatHeader.addView(callBar, chatHeader.indexOfChild(findViewById(R.id.btnGroupSettings)));
        int userId = getSharedPreferences("locket_prefs", MODE_PRIVATE).getInt("user_id", 0);
        if (getIntent().hasExtra("push_owner")) {
            String token = getSharedPreferences("locket_prefs", MODE_PRIVATE).getString("token", null);
            if (userId != getIntent().getIntExtra("push_owner", -1) || token == null) { finish(); return; }
            ApiClient.setAuthToken(token);
        }
        model = new ViewModelProvider(this, new AbstractSavedStateViewModelFactory(this, state) {
            @NonNull @Override protected <T extends ViewModel> T create(@NonNull String key, @NonNull Class<T> cls,
                                                                         @NonNull SavedStateHandle handle) {
                return cls.cast(new ChatViewModel(new ChatRepository(getApplicationContext(), userId), handle));
            }
        }).get(ChatViewModel.class);
        ((TextView) findViewById(R.id.tvChatTitle)).setText(getIntent().getStringExtra("display_name"));
        if (getIntent().getBooleanExtra("is_group", false)) {
            View settings = findViewById(R.id.btnGroupSettings);
            settings.setVisibility(View.VISIBLE);
            settings.setOnClickListener(v -> new GroupSettings(this, conversationId).show());
        } else if (!getIntent().hasExtra("is_group")) {
            // Notification links do not include the conversation type.
            com.fpt.locketchat.data.api.ApiClient.getService().groupSettings(conversationId)
                    .enqueue(new retrofit2.Callback<com.google.gson.JsonObject>() {
                public void onResponse(retrofit2.Call<com.google.gson.JsonObject> call,
                                       retrofit2.Response<com.google.gson.JsonObject> response) {
                    if (isFinishing() || isDestroyed() || !response.isSuccessful() || response.body() == null) return;
                    View settings = findViewById(R.id.btnGroupSettings);
                    settings.setVisibility(View.VISIBLE);
                    settings.setOnClickListener(v -> new GroupSettings(ChatActivity.this, conversationId).show());
                    ((TextView) findViewById(R.id.tvChatTitle)).setText(
                            response.body().getAsJsonObject("data").get("title").getAsString());
                }
                public void onFailure(retrofit2.Call<com.google.gson.JsonObject> call, Throwable error) {}
            });
        }
        input = findViewById(R.id.etMessage);
        send = findViewById(R.id.btnSend);
        attach = findViewById(R.id.btnAttach);
        mic = findViewById(R.id.btnMic);
        progress = findViewById(R.id.uploadProgress);
        status = findViewById(R.id.tvConnection);
        error = findViewById(R.id.tvChatError);
        recycler = findViewById(R.id.rvMessages);
        adapter = new MessageAdapter(this, userId);
        chatTheme = new ChatTheme(this, conversationId, adapter);
        LinearLayoutManager layout = new LinearLayoutManager(this);
        layout.setStackFromEnd(true);
        recycler.setLayoutManager(layout);
        recycler.setAdapter(adapter);
        input.setText(model.draft());
        input.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) { model.setDraft(s.toString()); }
            public void afterTextChanged(Editable e) {}
        });
        model.messages().observe(this, messages -> {
            int previous = adapter.getItemCount();
            adapter.setMessages(messages);
            if (previous == 0 || messages.size() > previous) recycler.scrollToPosition(Math.max(0, messages.size() - 1));
        });
        model.sending().observe(this, sending -> {
            progress.setVisibility(sending ? View.VISIBLE : View.GONE);
            updateButtons(sending);
            if (!sending && !input.getText().toString().equals(model.draft())) input.setText(model.draft());
        });
        model.progress().observe(this, value -> progress.setProgress(value));
        model.connected().observe(this, connected -> status.setText(connected ? "Đã kết nối" : "Offline • đang xem tin đã lưu"));
        model.error().observe(this, message -> {
            error.setText(message);
            error.setVisibility(message == null || message.isEmpty() ? View.GONE : View.VISIBLE);
        });
        send.setOnClickListener(v -> model.sendText());
        attach.setOnClickListener(v -> {
            boolean en="en".equals(getResources().getConfiguration().getLocales().get(0).getLanguage());
            android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this)
                .setTitle(en?"Attachments":"Đính kèm")
                .setItems(en?new String[]{"▧   Photos","▷   Video","▤   Documents (PDF, DOCX, ZIP)"}
                    :new String[]{"▧   Hình ảnh","▷   Video","▤   Tài liệu (PDF, DOCX, ZIP)"},(d,which)->
                    picker.launch(which==0?new String[]{"image/*"}:which==1?new String[]{"video/*"}:
                        new String[]{"application/pdf","application/msword","application/vnd.openxmlformats-officedocument.wordprocessingml.document","application/zip","application/octet-stream"}))
                .setNegativeButton(android.R.string.cancel,null).create();
            dialog.show();com.fpt.locketchat.ui.OrbitDialogs.style(dialog,this);
        });
        findViewById(R.id.btnRetry).setOnClickListener(v -> model.retry());
        mic.setOnTouchListener((v, event) -> {
            if (event.getAction() == MotionEvent.ACTION_DOWN) {
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
                    audioPermission.launch(Manifest.permission.RECORD_AUDIO);
                else startRecording();
                return true;
            }
            if (event.getAction() == MotionEvent.ACTION_UP || event.getAction() == MotionEvent.ACTION_CANCEL) {
                stopRecording(event.getAction() == MotionEvent.ACTION_UP);
                v.performClick();
                return true;
            }
            return true;
        });
        locationSharing = new LocationSharing(this, conversationId, userId);
        findViewById(R.id.btnLocation).setOnClickListener(v -> locationSharing.show());
        model.start(conversationId);
    }
    private void updateButtons(boolean sending) {
        send.setEnabled(!sending && !copying && recorder == null);
        attach.setEnabled(!sending && !copying && recorder == null);
        mic.setEnabled(!sending && !copying);
    }
    private void importFile(Uri uri) {
        if (Boolean.TRUE.equals(model.sending().getValue()) || copying) return;
        copying = true; updateButtons(false);
        String mime = getContentResolver().getType(uri);
        files.execute(() -> {
            File file = FileUtils.getFileFromUri(this, uri);
            runOnUiThread(() -> {
                copying = false;
                if (isDestroyed()) { if (file != null) file.delete(); return; }
                updateButtons(Boolean.TRUE.equals(model.sending().getValue()));
                if (file == null) { Toast.makeText(this, "Không đọc được tệp (tối đa 50 MB)", Toast.LENGTH_LONG).show(); return; }
                String type = mime != null && mime.startsWith("image/") ? "IMAGE"
                        : mime != null && mime.startsWith("video/") ? "VIDEO"
                        : mime != null && mime.startsWith("audio/") ? "AUDIO" : "FILE";
                model.sendFile(file, type, mime);
            });
        });
    }
    @SuppressWarnings("deprecation")
    private void startRecording() {
        if (recorder != null || copying || Boolean.TRUE.equals(model.sending().getValue())) return;
        try {
            recording = File.createTempFile("voice_", ".aac", getCacheDir());
            recorder = new MediaRecorder();
            recorder.setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.AAC_ADTS);
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            recorder.setAudioEncodingBitRate(64000);
            recorder.setAudioSamplingRate(44100);
            recorder.setOutputFile(recording.getAbsolutePath());
            recorder.setMaxDuration(120000);
            recorder.setOnInfoListener((r, what, extra) -> {
                if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) stopRecording(true);
            });
            recorder.prepare(); recorder.start();
            recordingStarted = android.os.SystemClock.elapsedRealtime();
            ((RecordingWaveView) findViewById(R.id.recordingWave)).reset();
            findViewById(R.id.recordingPanel).setVisibility(View.VISIBLE);
            recordingHandler.post(updateWave);
            status.setText("Đang ghi âm • thả để gửi (tối đa 2 phút)");
            updateButtons(false);
        } catch (Exception e) {
            stopRecording(false);
            Toast.makeText(this, "Không thể ghi âm", Toast.LENGTH_SHORT).show();
        }
    }
    private void stopRecording(boolean sendAudio) {
        recordingHandler.removeCallbacks(updateWave);
        findViewById(R.id.recordingPanel).setVisibility(View.GONE);
        if (recorder == null) return;
        try { recorder.stop(); } catch (RuntimeException e) { sendAudio = false; }
        recorder.release(); recorder = null;
        status.setText(Boolean.TRUE.equals(model.connected().getValue()) ? "Đã kết nối" : "Offline");
        updateButtons(Boolean.TRUE.equals(model.sending().getValue()));
        if (recording != null) {
            if (sendAudio && recording.length() > 0) model.sendFile(recording, "AUDIO", "audio/aac");
            else recording.delete();
        }
        recording = null;
    }
    @Override protected void onResume() { super.onResume(); if (model != null) model.setActive(true); if (locationSharing != null) locationSharing.resume(); }
    @Override protected void onPause() {
        if (model != null) model.setActive(false);
        if (locationSharing != null) locationSharing.pause();
        stopRecording(false);
        if (adapter != null) adapter.releasePlayer();
        super.onPause();
    }
    @Override protected void onDestroy() {
        if(chatTheme!=null)chatTheme.close();
        files.shutdown();
        if (adapter != null) adapter.releasePlayer();
        super.onDestroy();
    }
}
