package com.fpt.locketchat.ui.main;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Outline;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageCapture;
import androidx.camera.core.ImageCaptureException;
import androidx.camera.core.Preview;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.cardview.widget.CardView;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.widget.ViewPager2;
import com.bumptech.glide.Glide;
import com.fpt.locketchat.R;
import com.fpt.locketchat.data.api.ApiClient;
import com.fpt.locketchat.data.model.Conversation;
import com.fpt.locketchat.data.model.Moment;
import com.fpt.locketchat.ui.profile.ProfileActivity;
import com.fpt.locketchat.utils.FileUtils;
import com.fpt.locketchat.utils.LocaleUtils;
import android.content.Context;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.lang.reflect.Type;
import java.util.List;
import java.util.concurrent.ExecutionException;
import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.RequestBody;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class MainActivity extends AppCompatActivity {
    private FriendViewModel friendsModel;
    private String displayedLanguage;

    @Override protected void attachBaseContext(Context base) { super.attachBaseContext(LocaleUtils.apply(base)); }

    // Views Container
    private RelativeLayout layoutCameraMode, layoutMomentsMode;
    private LinearLayout layoutChatMode;

    // Top Header Views
    private ImageView btnTopProfile;
    private LinearLayout pillFriendsCount;
    private TextView tvFriendsCount;

    // Camera Views
    private PreviewView cameraPreview;
    private ImageView ivCapturedPhoto;
    private LinearLayout layoutCaption;
    private EditText etMomentCaption;
    private Button btnSendMoment;
    private ImageView btnShutter;
    private ImageButton btnFlipCamera, btnGalleryPicker;
    private LinearLayout layoutHistoryPill;
    private ImageView ivHistoryThumb;

    // Moments Feed Views
    private ViewPager2 vpMomentsFeed;
    private MomentFeedAdapter momentAdapter;
    private LinearLayout layoutEmptyMoments;
    private Integer selectedFilterUserId = null;
    private String selectedFilterName;

    // Chat Views

    // Bottom Dock Views
    private ImageButton btnTabHistory, btnTabCamera, btnTabChat;
    private FrameLayout btnTabCameraWrapper;
    private TextView tvChatBadge;

    // CameraX Objects
    private ProcessCameraProvider cameraProvider;
    private ImageCapture imageCapture;
    private boolean isBackCamera = true;
    private File capturedFile = null;

    // Permission Launcher
    private final ActivityResultLauncher<String> cameraPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), isGranted -> {
                if (isGranted) {
                    startCamera();
                } else {
                    Toast.makeText(this, R.string.camera_permission_required, Toast.LENGTH_SHORT).show();
                }
            });

    // Gallery Picker Launcher (Hỗ trợ máy ảo không có Camera hoặc chọn ảnh từ thư viện)
    private final ActivityResultLauncher<String> galleryPickerLauncher =
            registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
                if (uri != null) {
                    try {
                        File tempFile = new File(getCacheDir(), "picked_moment_" + System.currentTimeMillis() + ".jpg");
                        InputStream inputStream = getContentResolver().openInputStream(uri);
                        FileOutputStream outputStream = new FileOutputStream(tempFile);
                        byte[] buffer = new byte[4096];
                        int bytesRead;
                        while ((bytesRead = inputStream.read(buffer)) != -1) {
                            outputStream.write(buffer, 0, bytesRead);
                        }
                        outputStream.close();
                        inputStream.close();

                        capturedFile = tempFile;
                        ivCapturedPhoto.setImageURI(uri);
                        ivCapturedPhoto.setVisibility(View.VISIBLE);
                        cameraPreview.setVisibility(View.GONE);
                        layoutCaption.setVisibility(View.VISIBLE);
                        etMomentCaption.setText("");
                    } catch (Exception e) {
                        Toast.makeText(this, getString(R.string.read_image_error, e.getMessage()), Toast.LENGTH_SHORT).show();
                    }
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        friendsModel = new androidx.lifecycle.ViewModelProvider(this).get(FriendViewModel.class);
        displayedLanguage = getSharedPreferences("locket_prefs", MODE_PRIVATE).getString("app_lang", "vi");
        setContentView(R.layout.activity_main);
        selectedFilterName = getString(R.string.filter_everyone);

        initViews();
        if (savedInstanceState == null) {
            getSupportFragmentManager().beginTransaction()
                    .replace(R.id.recentChatsContainer, new RecentChatsFragment(), "recent_chats").commit();
        }
        loadFriendsCount();
        loadLatestHistoryThumbnail();
        loadLatestHistoryThumbnail();
        setupNavigationTabs();
        setupCamera();
    }

    private void initViews() {
        layoutCameraMode = findViewById(R.id.layoutCameraMode);
        layoutMomentsMode = findViewById(R.id.layoutMomentsMode);
        layoutChatMode = findViewById(R.id.layoutChatMode);

        btnTopProfile = findViewById(R.id.btnTopProfile);
        pillFriendsCount = findViewById(R.id.pillFriendsCount);
        tvFriendsCount = findViewById(R.id.tvFriendsCount);

        cameraPreview = findViewById(R.id.cameraPreview);
        ivCapturedPhoto = findViewById(R.id.ivCapturedPhoto);
        layoutCaption = findViewById(R.id.layoutCaption);
        etMomentCaption = findViewById(R.id.etMomentCaption);
        btnSendMoment = findViewById(R.id.btnSendMoment);
        btnShutter = findViewById(R.id.btnShutter);
        btnFlipCamera = findViewById(R.id.btnFlipCamera);
        btnGalleryPicker = findViewById(R.id.btnGalleryPicker);
        layoutHistoryPill = findViewById(R.id.layoutHistoryPill);
        ivHistoryThumb = findViewById(R.id.ivHistoryThumb);

        // Bo tròn 4 góc 32dp cho khung máy ảnh PreviewView chuẩn Locket
        CardView cardViewfinder = findViewById(R.id.cardViewfinder);
        if (cardViewfinder != null) {
            cardViewfinder.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), 32 * getResources().getDisplayMetrics().density);
                }
            });
            cardViewfinder.setClipToOutline(true);
        }
        if (cameraPreview != null) {
            cameraPreview.setClipToOutline(true);
        }

        // Setup Moments Feed ViewPager2 (Vuốt dọc từng khoảnh khắc chuẩn Locket)
        vpMomentsFeed = findViewById(R.id.vpMomentsFeed);
        layoutEmptyMoments = findViewById(R.id.layoutEmptyMoments);
        int myUserId = getSharedPreferences("locket_prefs", MODE_PRIVATE).getInt("user_id", -1);
        momentAdapter = new MomentFeedAdapter(this, myUserId);
        vpMomentsFeed.setOrientation(ViewPager2.ORIENTATION_VERTICAL);
        vpMomentsFeed.setAdapter(momentAdapter);

        // Lắng nghe bình luận và thả cảm xúc React trên khoảnh khắc
        momentAdapter.setListener(new MomentFeedAdapter.OnMomentActionListener() {
            @Override
            public void onSendComment(Moment moment, String comment) {
                sendMomentMessage(moment, comment);
            }

            @Override
            public void onSendReaction(Moment moment, String reactionEmoji) {
                // Thả icon react: lưu vào hoạt động, KHÔNG gửi vào tin nhắn
                sendMomentReaction(moment, reactionEmoji);
            }

            @Override
            public void onOpenActivity(Moment moment) {
                showMomentActivityDialog(moment);
            }
        });


        btnTabHistory = findViewById(R.id.btnTabHistory);
        btnTabCamera = findViewById(R.id.btnTabCamera);
        btnTabCameraWrapper = findViewById(R.id.btnTabCameraWrapper);
        btnTabChat = findViewById(R.id.btnTabChat);
        tvChatBadge = findViewById(R.id.tvChatBadge);
        tvChatBadge.setVisibility(View.GONE);
    }

    private void setupNavigationTabs() {
        // Tab Camera (Chính)
        btnTabCamera.setOnClickListener(v -> showCameraMode());

        // Tab Chat (Nhắn tin - mục nhỏ phía dưới)
        btnTabChat.setOnClickListener(v -> showChatMode());

        // Tab Lịch sử / Khoảnh khắc (Trái) & Viên thuốc Lịch sử
        if (btnTabHistory != null) {
            btnTabHistory.setOnClickListener(v -> showMomentsMode());
        }
        if (layoutHistoryPill != null) {
            layoutHistoryPill.setOnClickListener(v -> showMomentsMode());
        }

        // Nút Profile (Góc phải trên)
        btnTopProfile.setOnClickListener(v -> openProfile());

        // Nút xem bạn bè / Lọc khoảnh khắc
        pillFriendsCount.setOnClickListener(v -> {
            if (layoutMomentsMode != null && layoutMomentsMode.getVisibility() == View.VISIBLE) {
                showFilterDialog();
            } else {
                showFriendsDialog();
            }
        });
    }

    private void showCameraMode() {
        layoutCameraMode.setVisibility(View.VISIBLE);
        layoutMomentsMode.setVisibility(View.GONE);
        layoutChatMode.setVisibility(View.GONE);
        if (btnTabCameraWrapper != null) {
            btnTabCameraWrapper.setBackgroundResource(R.drawable.bg_dock_active_circle);
        }
        btnTabChat.clearColorFilter();
        btnTabHistory.clearColorFilter();
        loadFriendsCount();
        startCamera();
    }

    private void showMomentsMode() {
        if (cameraProvider != null) {
            cameraProvider.unbindAll();
        }
        layoutCameraMode.setVisibility(View.GONE);
        layoutMomentsMode.setVisibility(View.VISIBLE);
        layoutChatMode.setVisibility(View.GONE);
        btnTabHistory.setColorFilter(getColor(R.color.primary));
        if (btnTabCameraWrapper != null) {
            btnTabCameraWrapper.setBackground(null);
        }
        btnTabChat.clearColorFilter();

        // Hiển thị nhãn lọc "Mọi người ⌄"
        tvFriendsCount.setText(getString(R.string.filter_selected, selectedFilterName));

        loadFeedMoments(true);
    }

    private void showChatMode() {
        if (cameraProvider != null) {
            cameraProvider.unbindAll();
        }
        layoutCameraMode.setVisibility(View.GONE);
        layoutMomentsMode.setVisibility(View.GONE);
        layoutChatMode.setVisibility(View.VISIBLE);
        if (btnTabCameraWrapper != null) {
            btnTabCameraWrapper.setBackground(null);
        }
        btnTabChat.setColorFilter(getColor(R.color.primary));
        btnTabHistory.clearColorFilter();
        loadConversations();
    }

    private void openProfile() {
        startActivity(new Intent(MainActivity.this, ProfileActivity.class));
    }

    private void showFriendsDialog() {
        friendsModel.friends().observe(this, response -> {
                if (response.success && response.body != null) {
                    JsonArray friends = response.body.getAsJsonArray("data");
                    if (friends == null || friends.size() == 0) {
                        new AlertDialog.Builder(MainActivity.this)
                                .setTitle(R.string.friends_empty_title)
                                .setMessage(R.string.friends_empty_message)
                                .setPositiveButton(R.string.dialog_close, null)
                                .show();
                        return;
                    }

                    String[] names = new String[friends.size()];
                    for (int i = 0; i < friends.size(); i++) {
                        JsonObject f = friends.get(i).getAsJsonObject();
                        String name = f.has("full_name") ? f.get("full_name").getAsString() : getString(R.string.recent_friend_placeholder);
                        String phone = f.has("phone_number") ? f.get("phone_number").getAsString() : "";
                        names[i] = "👤 " + name + " (" + phone + ")";
                    }

                    new AlertDialog.Builder(MainActivity.this)
                            .setTitle(getString(R.string.friends_count_title, friends.size()))
                            .setItems(names, null)
                            .setPositiveButton(R.string.dialog_close, null)
                            .show();
                }

        });
    }

    // Dropdown chọn người để lọc xem khoảnh khắc (Chuẩn hình ảnh Locket)
    private void showFilterDialog() {
        friendsModel.friends().observe(this, response -> {
                if (response.success && response.body != null) {
                    JsonArray friends = response.body.getAsJsonArray("data");
                    int friendCount = friends != null ? friends.size() : 0;

                    // Danh sách lựa chọn lọc: 1. Mọi người, 2. Bạn, 3..N: Từng người bạn
                    String[] filterItems = new String[2 + friendCount];
                    filterItems[0] = "👥 " + getString(R.string.filter_everyone);
                    filterItems[1] = "👤 " + getString(R.string.filter_mine);

                    for (int i = 0; i < friendCount; i++) {
                        JsonObject f = friends.get(i).getAsJsonObject();
                        String name = f.has("full_name") ? f.get("full_name").getAsString() : getString(R.string.recent_friend_placeholder);
                        filterItems[i + 2] = "👤 " + name;
                    }

                    new AlertDialog.Builder(MainActivity.this)
                            .setTitle(R.string.filter_moments_title)
                            .setItems(filterItems, (dialog, which) -> {
                                if (which == 0) {
                                    selectedFilterUserId = null;
                                    selectedFilterName = getString(R.string.filter_everyone);
                                } else if (which == 1) {
                                    int myId = getSharedPreferences("locket_prefs", MODE_PRIVATE).getInt("user_id", -1);
                                    selectedFilterUserId = myId;
                                    selectedFilterName = getString(R.string.filter_mine_short);
                                } else {
                                    JsonObject f = friends.get(which - 2).getAsJsonObject();
                                    selectedFilterUserId = f.has("id") ? f.get("id").getAsInt() : null;
                                    selectedFilterName = f.has("full_name") ? f.get("full_name").getAsString() : getString(R.string.recent_friend_placeholder);
                                }
                                tvFriendsCount.setText(getString(R.string.filter_selected, selectedFilterName));
                                loadFeedMoments(true);
                            })
                            .setNegativeButton(R.string.dialog_cancel, null)
                            .show();
                }

        });
    }

    private void loadFeedMoments() {
        loadFeedMoments(false);
    }

    private void loadFeedMoments(boolean resetToTop) {
        int currentPos = (vpMomentsFeed != null) ? vpMomentsFeed.getCurrentItem() : 0;
        ApiClient.getService().getFeedMoments(selectedFilterUserId).enqueue(new Callback<JsonObject>() {
            @Override
            public void onResponse(Call<JsonObject> call, Response<JsonObject> response) {
                if (response.isSuccessful() && response.body() != null) {
                    JsonObject body = response.body();
                    if (body.get("success").getAsBoolean()) {
                        JsonArray data = body.getAsJsonArray("data");
                        Type listType = new TypeToken<List<Moment>>() {}.getType();
                        List<Moment> moments = new Gson().fromJson(data, listType);
                        momentAdapter.setData(moments);

                        // Cập nhật ảnh đại diện khoảnh khắc mới nhất vào nút Lịch sử (Chuẩn Ảnh 2)
                        if (moments != null && !moments.isEmpty()) {
                            updateHistoryThumbnail(moments.get(0).getImageUrl());
                        }

                        if (moments == null || moments.isEmpty()) {
                            layoutEmptyMoments.setVisibility(View.VISIBLE);
                        } else {
                            layoutEmptyMoments.setVisibility(View.GONE);
                            if (vpMomentsFeed != null) {
                                if (resetToTop) {
                                    vpMomentsFeed.setCurrentItem(0, false);
                                } else {
                                    int safePos = Math.max(0, Math.min(currentPos, moments.size() - 1));
                                    vpMomentsFeed.setCurrentItem(safePos, false);
                                }
                            }
                        }
                    }
                }
            }

            @Override
            public void onFailure(Call<JsonObject> call, Throwable t) {
                layoutEmptyMoments.setVisibility(View.VISIBLE);
            }
        });
    }

    // Cập nhật ảnh khoảnh khắc mới nhất thu nhỏ vào nút Lịch sử (Chuẩn Ảnh 2)
    private void updateHistoryThumbnail(String imageUrl) {
        if (ivHistoryThumb == null || imageUrl == null || imageUrl.trim().isEmpty()) return;
        String fullUrl = imageUrl;
        if (!fullUrl.startsWith("http")) {
            fullUrl = ApiClient.BASE_URL.replace("/api/", "") + fullUrl;
        }
        Glide.with(MainActivity.this)
                .load(fullUrl)
                .placeholder(R.drawable.ic_launcher_foreground)
                .error(R.drawable.ic_launcher_foreground)
                .into(ivHistoryThumb);
    }

    private void loadLatestHistoryThumbnail() {
        ApiClient.getService().getLatestWidgetMoment().enqueue(new Callback<JsonObject>() {
            @Override
            public void onResponse(Call<JsonObject> call, Response<JsonObject> response) {
                if (response.isSuccessful() && response.body() != null) {
                    JsonObject body = response.body();
                    if (body.has("data") && !body.get("data").isJsonNull()) {
                        JsonObject data = body.getAsJsonObject("data");
                        if (data.has("image_url")) {
                            updateHistoryThumbnail(data.get("image_url").getAsString());
                        }
                    }
                }
            }

            @Override
            public void onFailure(Call<JsonObject> call, Throwable t) {}
        });
    }

    // Gửi bình luận hoặc cảm xúc React vào phòng chat của người đăng khoảnh khắc (Chuẩn Ảnh 1)
    private void sendMomentMessage(Moment moment, String messageText) {
        int targetUserId = moment.getSenderId();
        int myUserId = getSharedPreferences("locket_prefs", MODE_PRIVATE).getInt("user_id", -1);
        String senderName = moment.getSenderName().isEmpty() ? getString(R.string.recent_friend_placeholder) : moment.getSenderName();

        if (targetUserId == myUserId || targetUserId <= 0) {
            Toast.makeText(this, R.string.own_moment_notice, Toast.LENGTH_SHORT).show();
            return;
        }

        JsonObject directBody = new JsonObject();
        directBody.addProperty("targetUserId", targetUserId);

        ApiClient.getService().getOrCreateDirectChat(directBody).enqueue(new Callback<JsonObject>() {
            @Override
            public void onResponse(Call<JsonObject> call, Response<JsonObject> response) {
                if (response.isSuccessful() && response.body() != null) {
                    JsonObject resBody = response.body();
                    if (resBody.get("success").getAsBoolean()) {
                        int convId = resBody.getAsJsonObject("data").get("conversationId").getAsInt();

                        // Gửi tin nhắn dạng MOMENT đính kèm ảnh khoảnh khắc và lời bình luận
                        JsonObject msgBody = new JsonObject();
                        msgBody.addProperty("conversationId", convId);
                        msgBody.addProperty("content", messageText);
                        msgBody.addProperty("messageType", "MOMENT");
                        msgBody.addProperty("fileUrl", moment.getImageUrl());
                        msgBody.addProperty("fileName", moment.getSenderId() + "|" + senderName);

                        ApiClient.getService().sendMessageJson(msgBody).enqueue(new Callback<JsonObject>() {
                            @Override
                            public void onResponse(Call<JsonObject> c, Response<JsonObject> r) {
                                Toast.makeText(MainActivity.this, getString(R.string.moment_comment_sent, senderName, messageText), Toast.LENGTH_SHORT).show();
                            }

                            @Override
                            public void onFailure(Call<JsonObject> c, Throwable t) {}
                        });
                    }
                }
            }

            @Override
            public void onFailure(Call<JsonObject> call, Throwable t) {
                Toast.makeText(MainActivity.this, R.string.connection_error, Toast.LENGTH_SHORT).show();
            }
        });
    }

    // Thả biểu cảm cảm xúc (React) vào khoảnh khắc Locket (Lưu vào hoạt động, KHÔNG gửi vào tin nhắn)
    private void sendMomentReaction(Moment moment, String reactionEmoji) {
        int targetUserId = moment.getSenderId();
        int myUserId = getSharedPreferences("locket_prefs", MODE_PRIVATE).getInt("user_id", -1);

        if (targetUserId == myUserId || targetUserId <= 0) {
            Toast.makeText(this, R.string.own_reaction_notice, Toast.LENGTH_SHORT).show();
            return;
        }

        JsonObject body = new JsonObject();
        body.addProperty("momentId", moment.getId());
        body.addProperty("emoji", reactionEmoji);

        ApiClient.getService().reactMoment(body).enqueue(new Callback<JsonObject>() {
            @Override
            public void onResponse(Call<JsonObject> call, Response<JsonObject> response) {
                if (response.isSuccessful()) {
                    Toast.makeText(MainActivity.this, getString(R.string.moment_reaction_sent, reactionEmoji), Toast.LENGTH_SHORT).show();
                    loadFeedMoments();
                } else {
                    Toast.makeText(MainActivity.this, R.string.moment_reaction_failed, Toast.LENGTH_SHORT).show();
                }
            }

            @Override
            public void onFailure(Call<JsonObject> call, Throwable t) {
                Toast.makeText(MainActivity.this, R.string.moment_reaction_connection_error, Toast.LENGTH_SHORT).show();
            }
        });
    }

    // Hiển thị danh sách hoạt động tương tác / thả biểu cảm cho khoảnh khắc này
    private void showMomentActivityDialog(Moment moment) {
        List<Moment.Reaction> reactions = moment.getReactions();
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle(R.string.moment_activity_title);

        if (reactions == null || reactions.isEmpty()) {
            builder.setMessage(R.string.moment_no_reactions);
        } else {
            StringBuilder sb = new StringBuilder();
            for (Moment.Reaction r : reactions) {
                String name = (r.getUserName() != null && !r.getUserName().isEmpty()) ? r.getUserName() : getString(R.string.recent_friend_placeholder);
                sb.append(getString(R.string.moment_activity_reaction, name, r.getEmoji())).append("\n");
            }
            builder.setMessage(sb.toString().trim());
        }

        builder.setPositiveButton(R.string.dialog_close, (dialog, which) -> dialog.dismiss());
        builder.create().show();
    }

    // ==========================================
    // CAMERAX & LOCKET PHOTO CAPTURE
    // ==========================================
    private void setupCamera() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startCamera();
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA);
        }

        // Chuyển đổi Camera Trước / Sau
        btnFlipCamera.setOnClickListener(v -> {
            isBackCamera = !isBackCamera;
            startCamera();
        });

        // Chọn ảnh từ Thư viện (Hỗ trợ máy ảo không có Webcam hoặc muốn dùng ảnh có sẵn)
        btnGalleryPicker.setOnClickListener(v -> galleryPickerLauncher.launch("image/*"));

        // Bấm nút chụp Locket to tròn viền vàng
        btnShutter.setOnClickListener(v -> takePhoto());

        // Gửi khoảnh khắc Locket
        btnSendMoment.setOnClickListener(v -> sendMoment());
    }

    private void startCamera() {
        ListenableFuture<ProcessCameraProvider> cameraProviderFuture = ProcessCameraProvider.getInstance(this);
        cameraProviderFuture.addListener(() -> {
            try {
                cameraProvider = cameraProviderFuture.get();

                Preview preview = new Preview.Builder()
                        .setTargetResolution(new android.util.Size(720, 720))
                        .build();
                preview.setSurfaceProvider(cameraPreview.getSurfaceProvider());

                imageCapture = new ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                        .setTargetResolution(new android.util.Size(1080, 1080))
                        .build();

                CameraSelector cameraSelector = isBackCamera
                        ? CameraSelector.DEFAULT_BACK_CAMERA
                        : CameraSelector.DEFAULT_FRONT_CAMERA;

                cameraProvider.unbindAll();
                cameraProvider.bindToLifecycle(this, cameraSelector, preview, imageCapture);

            } catch (ExecutionException | InterruptedException e) {
                e.printStackTrace();
            }
        }, ContextCompat.getMainExecutor(this));
    }

    private void takePhoto() {
        if (imageCapture == null) return;

        capturedFile = new File(getCacheDir(), "locket_moment_" + System.currentTimeMillis() + ".jpg");
        ImageCapture.OutputFileOptions outputOptions = new ImageCapture.OutputFileOptions.Builder(capturedFile).build();

        imageCapture.takePicture(outputOptions, ContextCompat.getMainExecutor(this), new ImageCapture.OnImageSavedCallback() {
            @Override
            public void onImageSaved(@NonNull ImageCapture.OutputFileResults outputFileResults) {
                // Hiển thị ảnh vừa chụp lên khung xem trước
                Bitmap bitmap = BitmapFactory.decodeFile(capturedFile.getAbsolutePath());
                ivCapturedPhoto.setImageBitmap(bitmap);
                ivCapturedPhoto.setVisibility(View.VISIBLE);
                layoutCaption.setVisibility(View.VISIBLE);
                Toast.makeText(MainActivity.this, R.string.photo_captured_hint, Toast.LENGTH_SHORT).show();
            }

            @Override
            public void onError(@NonNull ImageCaptureException exception) {
                Toast.makeText(MainActivity.this, getString(R.string.photo_capture_error, exception.getMessage()), Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void sendMoment() {
        if (capturedFile == null || !capturedFile.exists()) {
            Toast.makeText(this, R.string.photo_required, Toast.LENGTH_SHORT).show();
            return;
        }

        String caption = etMomentCaption.getText().toString().trim();
        RequestBody reqImage = RequestBody.create(MediaType.parse("image/jpeg"), capturedFile);
        MultipartBody.Part imagePart = MultipartBody.Part.createFormData("image", capturedFile.getName(), reqImage);
        RequestBody captionPart = RequestBody.create(MediaType.parse("text/plain"), caption);

        Toast.makeText(this, R.string.moment_sending, Toast.LENGTH_SHORT).show();

        ApiClient.getService().postMoment(imagePart, captionPart).enqueue(new Callback<JsonObject>() {
            @Override
            public void onResponse(Call<JsonObject> call, Response<JsonObject> response) {
                if (response.isSuccessful()) {
                    Toast.makeText(MainActivity.this, R.string.moment_sent_success, Toast.LENGTH_SHORT).show();
                    // Reset về trạng thái Camera ban đầu
                    ivCapturedPhoto.setVisibility(View.GONE);
                    cameraPreview.setVisibility(View.VISIBLE);
                    layoutCaption.setVisibility(View.GONE);
                    etMomentCaption.setText("");
                    capturedFile = null;
                    loadFeedMoments();
                } else {
                    Toast.makeText(MainActivity.this, R.string.moment_send_failed, Toast.LENGTH_SHORT).show();
                }
            }

            @Override
            public void onFailure(Call<JsonObject> call, Throwable t) {
                Toast.makeText(MainActivity.this, getString(R.string.server_connection_error, t.getMessage()), Toast.LENGTH_SHORT).show();
            }
        });
    }

    // ==========================================
    // CHAT & CONVERSATIONS
    // ==========================================
    private void loadConversations() {
        androidx.fragment.app.Fragment fragment = getSupportFragmentManager().findFragmentByTag("recent_chats");
        if (fragment instanceof RecentChatsFragment) ((RecentChatsFragment) fragment).refresh();
    }

    private void loadFriendsCount() {
        friendsModel.friends().observe(this, response -> {
                if (response.success && response.body != null) {
                    JsonArray friends = response.body.getAsJsonArray("data");
                    int count = friends != null ? friends.size() : 0;
                    tvFriendsCount.setText(getResources().getQuantityString(R.plurals.friends_count, count, count));
                }

        });
    }

    public void refreshFriendsCount() { loadFriendsCount(); }

    @Override
    protected void onResume() {
        super.onResume();
        String language = getSharedPreferences("locket_prefs", MODE_PRIVATE).getString("app_lang", "vi");
        if (!language.equals(displayedLanguage)) {
            recreate();
            return;
        }
        loadConversations();
        loadFriendsCount();
        loadLatestHistoryThumbnail();
        if (layoutCameraMode != null && layoutCameraMode.getVisibility() == View.VISIBLE) {
            startCamera();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (cameraProvider != null) {
            cameraProvider.unbindAll();
        }
    }
}
