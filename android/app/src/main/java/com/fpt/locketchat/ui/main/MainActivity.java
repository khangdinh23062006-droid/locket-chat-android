package com.fpt.locketchat.ui.main;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.graphics.Outline;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.MotionEvent;
import android.view.LayoutInflater;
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
    private List<Moment> visibleMoments = new java.util.ArrayList<>();
    private boolean openUnseenOnLoad;
    private boolean browsingUnseen;
    private int unseenPosition;
    private float unseenTouchY;
    private int unseenTouchPosition;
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
    private float cameraSwipeStartX, cameraSwipeStartY;
    private File capturedFile = null;

    // Permission Launcher
    private final ActivityResultLauncher<String> cameraPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), isGranted -> {
                if (isGranted) {
                    startCamera();
                } else {
                    Toast.makeText(this, "Cần cấp quyền Camera để chụp ảnh Locket", Toast.LENGTH_SHORT).show();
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
                        ivCapturedPhoto.setImageBitmap(normalizeMomentPhoto(tempFile));
                        ivCapturedPhoto.setVisibility(View.VISIBLE);
                        cameraPreview.setVisibility(View.GONE);
                        layoutCaption.setVisibility(View.VISIBLE);
                        findViewById(R.id.btnRetakeMoment).setVisibility(View.VISIBLE);
                        etMomentCaption.setText("");
                    } catch (Exception e) {
                        Toast.makeText(this, "Không thể đọc ảnh: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                    }
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        selectedFilterName = getString(R.string.calendar_everyone);
        setContentView(R.layout.activity_main);

        initViews();
        com.fpt.locketchat.push.OrbitMessaging.onSignedIn(this);
        if (savedInstanceState == null) {
            getSupportFragmentManager().beginTransaction()
                    .replace(R.id.recentChatsContainer, new RecentChatsFragment(), "recent_chats").commit();
        }
        loadFriendsCount();
        loadLatestHistoryThumbnail();
        loadLatestHistoryThumbnail();
        setupNavigationTabs();
        findViewById(R.id.tvUnseenMoments).setOnClickListener(v -> {
            selectedFilterUserId = null;
            selectedFilterName = getString(R.string.calendar_everyone);
            openUnseenOnLoad = true;
            loadFeedMoments(true);
        });
        simplifyBottomNavigation();
        setupCamera();
        showCameraMode();
        openUnseenOnLoad = true;
        loadFeedMoments(true);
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
        vpMomentsFeed.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override public void onPageSelected(int position) {
                if (browsingUnseen) {
                    if (position > unseenPosition) rememberVisibleMoment(unseenPosition);
                    unseenPosition = position;
                } else rememberVisibleMoment(position);
            }
        });

        // Lắng nghe bình luận và thả cảm xúc React trên khoảnh khắc
        momentAdapter.setListener(new MomentFeedAdapter.OnMomentActionListener() {
            @Override
            public void onSendComment(Moment moment, String comment, String clientId, java.util.function.Consumer<Boolean> complete) {
                sendMomentMessage(moment, comment, clientId, complete);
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
        findViewById(R.id.btnTabProfile).setOnClickListener(v -> openProfile());

        findViewById(R.id.btnTabHome).setOnClickListener(v -> showHomeMode());
        findViewById(R.id.homeCamera).setOnClickListener(v -> showCameraMode());
        findViewById(R.id.homeMoment).setOnClickListener(v -> showMomentsMode());
        findViewById(R.id.homeChats).setOnClickListener(v -> showChatMode());
        findViewById(R.id.homeMeetups).setOnClickListener(v ->
                startActivity(new Intent(this, com.fpt.locketchat.ui.meetups.MeetupsActivity.class)));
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

    private void simplifyBottomNavigation() {
        ((View) findViewById(R.id.btnTabProfile).getParent()).setVisibility(View.GONE);
        ((View) findViewById(R.id.btnTabHome).getParent()).setVisibility(View.GONE);
        ((View) btnTabHistory.getParent()).setVisibility(View.GONE);
        LinearLayout dock = findViewById(R.id.bottomDock);
        View chatTab = (View) btnTabChat.getParent().getParent();
        dock.removeView(chatTab);
        dock.addView(chatTab);
        LinearLayout calendarTab = new LinearLayout(this);
        calendarTab.setOrientation(LinearLayout.VERTICAL);
        calendarTab.setGravity(android.view.Gravity.CENTER);
        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.ic_calendar_dots);
        icon.setColorFilter(0xFFB2C7BC);
        int iconSize = (int) (24 * getResources().getDisplayMetrics().density);
        calendarTab.addView(icon, new LinearLayout.LayoutParams(iconSize,iconSize));
        TextView label = new TextView(this);
        label.setText(getString(R.string.calendar_tab)); label.setTextColor(0xFFB2C7BC); label.setTextSize(11);
        calendarTab.setContentDescription(getString(R.string.calendar_tab));
        dock.addView(calendarTab, 0, new LinearLayout.LayoutParams(0,-1,1));
        calendarTab.setOnClickListener(v -> startActivity(new Intent(this, PhotoCalendarActivity.class)));
        findViewById(R.id.labelCamera).setVisibility(View.GONE);
        findViewById(R.id.labelChat).setVisibility(View.GONE);
        btnTabCamera.setImageResource(R.drawable.ic_home);
        btnTabCamera.setContentDescription(getString(R.string.calendar_camera));
        RelativeLayout.LayoutParams dockParams = (RelativeLayout.LayoutParams) dock.getLayoutParams();
        dockParams.width = (int) (210 * getResources().getDisplayMetrics().density);
        dockParams.height = (int) (62 * getResources().getDisplayMetrics().density);
        dockParams.addRule(RelativeLayout.CENTER_HORIZONTAL);
        dockParams.bottomMargin = (int) (10 * getResources().getDisplayMetrics().density);
        dock.setLayoutParams(dockParams);
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        if (browsingUnseen && layoutMomentsMode.getVisibility() == View.VISIBLE) {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                unseenTouchY = event.getY(); unseenTouchPosition = unseenPosition;
            }
            if (event.getActionMasked() == MotionEvent.ACTION_UP &&
                    unseenTouchPosition == visibleMoments.size() - 1 &&
                    unseenTouchY - event.getY() > 60 * getResources().getDisplayMetrics().density) {
                rememberVisibleMoment(unseenPosition);
                browsingUnseen = false;
                showCameraMode();
                return true;
            }
        }
        if (layoutCameraMode != null && layoutCameraMode.getVisibility() == View.VISIBLE && capturedFile == null) {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                cameraSwipeStartX = event.getX(); cameraSwipeStartY = event.getY();
            } else if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
                float distance = 65 * getResources().getDisplayMetrics().density;
                float dy = event.getY() - cameraSwipeStartY;
                if (dy > distance && Math.abs(event.getX() - cameraSwipeStartX) < dy * 0.7f) {
                    MotionEvent cancel = MotionEvent.obtain(event);
                    cancel.setAction(MotionEvent.ACTION_CANCEL);
                    super.dispatchTouchEvent(cancel);
                    cancel.recycle();
                    showMomentsMode();
                    return true;
                }
            }
        }
        return super.dispatchTouchEvent(event);
    }

    private void showHomeMode() {
        if (cameraProvider != null) cameraProvider.unbindAll();
        findViewById(R.id.layoutHomeMode).setVisibility(View.VISIBLE);
        layoutCameraMode.setVisibility(View.GONE);
        layoutMomentsMode.setVisibility(View.GONE);
        layoutChatMode.setVisibility(View.GONE);
        btnTabCameraWrapper.setBackground(null);
        updateNavigation(R.id.labelHome);
        String name = getSharedPreferences("locket_prefs", MODE_PRIVATE).getString("user_name", "");
        ((TextView) findViewById(R.id.homeGreeting)).setText(getString(R.string.home_greeting, name));
        loadHomeMoment();
    }

    private void loadHomeMoment() {
        TextView title = findViewById(R.id.homeMomentTitle);
        TextView caption = findViewById(R.id.homeMomentCaption);
        ImageView image = findViewById(R.id.homeMomentImage);
        TextView time = findViewById(R.id.homeMomentTime);
        ApiClient.getService().getLatestWidgetMoment().enqueue(new Callback<JsonObject>() {
            @Override public void onResponse(Call<JsonObject> call, Response<JsonObject> response) {
                if (isFinishing() || isDestroyed()) return;
                if (!response.isSuccessful() || response.body() == null || !response.body().has("data")
                        || response.body().get("data").isJsonNull()) {
                    title.setText(R.string.home_moment_unavailable); return;
                }
                JsonObject data = response.body().getAsJsonObject("data");
                if (!data.has("id") || !data.has("image_url")) {
                    title.setText(R.string.home_moment_empty); caption.setText(""); time.setText("");
                    image.setImageResource(R.drawable.ic_orbit); return;
                }
                title.setText(data.has("sender_name") ? data.get("sender_name").getAsString() : getString(R.string.home_recent));
                caption.setText(data.has("caption") && !data.get("caption").isJsonNull()
                        ? data.get("caption").getAsString() : "");
                time.setText("");
                if (data.has("created_at") && !data.get("created_at").isJsonNull()) {
                    try {
                        long timestamp = java.time.Instant.parse(data.get("created_at").getAsString()).toEpochMilli();
                        time.setText(android.text.format.DateUtils.getRelativeTimeSpanString(timestamp,
                                System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS));
                    } catch (java.time.DateTimeException ignored) {}
                }
                Glide.with(MainActivity.this).load(ApiClient.resolveUrl(data.get("image_url").getAsString()))
                        .placeholder(R.drawable.ic_orbit).error(R.drawable.ic_orbit).centerCrop().into(image);
            }
            @Override public void onFailure(Call<JsonObject> call, Throwable error) {
                if (!isFinishing() && !isDestroyed()) title.setText(R.string.home_moment_unavailable);
            }
        });
    }

    private void showCameraMode() {
        browsingUnseen = false;
        findViewById(R.id.layoutHomeMode).setVisibility(View.GONE);
        layoutCameraMode.setVisibility(View.VISIBLE);
        layoutMomentsMode.setVisibility(View.GONE);
        layoutChatMode.setVisibility(View.GONE);
        if (btnTabCameraWrapper != null) {
            btnTabCameraWrapper.setBackgroundResource(R.drawable.bg_dock_active_circle);
        }
        updateNavigation(R.id.labelCamera);
        loadFriendsCount();
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startCamera();
        else cameraPermissionLauncher.launch(Manifest.permission.CAMERA);
    }

    private void showMomentsMode() {
        browsingUnseen = false;
        findViewById(R.id.layoutHomeMode).setVisibility(View.GONE);
        if (cameraProvider != null) {
            cameraProvider.unbindAll();
        }
        layoutCameraMode.setVisibility(View.GONE);
        layoutMomentsMode.setVisibility(View.VISIBLE);
        layoutChatMode.setVisibility(View.GONE);
        updateNavigation(R.id.labelCamera);
        if (btnTabCameraWrapper != null) {
            btnTabCameraWrapper.setBackground(null);
        }
        // Hiển thị nhãn lọc getString(R.string.calendar_everyone) + " ⌄"
        tvFriendsCount.setText(selectedFilterName + " ⌄");

        loadFeedMoments(true);
    }

    private void showChatMode() {
        findViewById(R.id.layoutHomeMode).setVisibility(View.GONE);
        if (cameraProvider != null) {
            cameraProvider.unbindAll();
        }
        layoutCameraMode.setVisibility(View.GONE);
        layoutMomentsMode.setVisibility(View.GONE);
        layoutChatMode.setVisibility(View.VISIBLE);
        if (btnTabCameraWrapper != null) {
            btnTabCameraWrapper.setBackground(null);
        }
        updateNavigation(R.id.labelChat);
        loadConversations();
    }

    private void updateNavigation(int selectedLabel) {
        int active = getColor(R.color.orbit_surface);
        int inactive = 0xFFB2C7BC;
        int[] labels = {R.id.labelHome, R.id.labelHistory, R.id.labelCamera, R.id.labelChat};
        ImageButton[] icons = {findViewById(R.id.btnTabHome), btnTabHistory, btnTabCamera, btnTabChat};
        for (int i = 0; i < labels.length; i++) {
            boolean selected = labels[i] == selectedLabel;
            TextView label = findViewById(labels[i]);
            label.setTextColor(selected ? active : inactive);
            label.setTypeface(null, selected ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
            icons[i].setColorFilter(selected ? active : inactive);
        }
    }

    private void openProfile() {
        startActivity(new Intent(MainActivity.this, ProfileActivity.class));
    }

    private void showFriendsDialog() {
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.friends_title)
                .setMessage(R.string.friends_loading)
                .setPositiveButton(R.string.friend_find, (d, which) -> showFriendSearch())
                .setNegativeButton(android.R.string.cancel, null)
                .show();
        Call<JsonObject> request = ApiClient.getService().getFriends();
        dialog.setOnDismissListener(d -> request.cancel());
        request.enqueue(new Callback<JsonObject>() {
            @Override
            public void onResponse(Call<JsonObject> call, Response<JsonObject> response) {
                if (!dialog.isShowing()) return;
                if (!response.isSuccessful() || response.body() == null) {
                    dialog.setMessage(getString(friendError(response.code())));
                    return;
                }
                JsonArray friends = response.body().getAsJsonArray("data");
                if (friends == null || friends.size() == 0) {
                    dialog.setMessage(getString(R.string.friends_empty));
                    return;
                }
                dialog.dismiss();
                View content = LayoutInflater.from(MainActivity.this).inflate(R.layout.dialog_friends, null);
                LinearLayout list = content.findViewById(R.id.friendsDialogList);
                AlertDialog friendsDialog = new AlertDialog.Builder(MainActivity.this).setView(content).create();
                for (int i = 0; i < friends.size(); i++) {
                    JsonObject friend = friends.get(i).getAsJsonObject();
                    View row = LayoutInflater.from(MainActivity.this).inflate(R.layout.item_friend_picker, list, false);
                    row.setBackgroundResource(R.drawable.bg_friend_row);
                    LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                    params.bottomMargin = (int) (10 * getResources().getDisplayMetrics().density);
                    list.addView(row, params);
                    ((TextView) row.findViewById(R.id.tvFriendPickerName)).setText(friend.get("full_name").getAsString());
                    ((TextView) row.findViewById(R.id.tvFriendPickerName)).setTextColor(0xFFFFFFFF);
                    String avatar = friend.has("avatar_url") && !friend.get("avatar_url").isJsonNull()
                            ? friend.get("avatar_url").getAsString() : null;
                    Glide.with(row).load(ApiClient.resolveUrl(avatar))
                            .placeholder(R.drawable.ic_orbit).error(R.drawable.ic_orbit)
                            .circleCrop().into((ImageView) row.findViewById(R.id.ivFriendPickerAvatar));
                    row.setOnClickListener(v -> {
                        friendsDialog.dismiss();
                        openDirectChat(friend.get("id").getAsInt(), friend.get("full_name").getAsString());
                    });
                }
                content.findViewById(R.id.btnDialogFindFriend).setOnClickListener(v -> {
                    friendsDialog.dismiss(); showFriendSearch();
                });
                content.findViewById(R.id.btnDialogClose).setOnClickListener(v -> friendsDialog.dismiss());
                friendsDialog.show();
                friendsDialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
                friendsDialog.getWindow().setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.9f),
                        android.view.WindowManager.LayoutParams.WRAP_CONTENT);
            }

            @Override
            public void onFailure(Call<JsonObject> call, Throwable error) {
                if (dialog.isShowing()) dialog.setMessage(getString(R.string.orbit_error_connection));
            }
        });
    }

    private void openDirectChat(int friendId, String name) {
        JsonObject body = new JsonObject();
        body.addProperty("targetUserId", friendId);
        ApiClient.getService().getOrCreateDirectChat(body).enqueue(new Callback<JsonObject>() {
            @Override public void onResponse(Call<JsonObject> call, Response<JsonObject> response) {
                if (isFinishing() || isDestroyed()) return;
                if (!response.isSuccessful() || response.body() == null) {
                    Toast.makeText(MainActivity.this, friendError(response.code()), Toast.LENGTH_LONG).show();
                    return;
                }
                int id = response.body().getAsJsonObject("data").get("conversationId").getAsInt();
                startActivity(new Intent(MainActivity.this, com.fpt.locketchat.ui.chat.ChatActivity.class)
                        .putExtra("conversation_id", id).putExtra("display_name", name));
            }
            @Override public void onFailure(Call<JsonObject> call, Throwable error) {
                if (!isFinishing() && !isDestroyed())
                    Toast.makeText(MainActivity.this, R.string.orbit_error_connection, Toast.LENGTH_LONG).show();
            }
        });
    }

    private int friendError(int status) {
        return status == 401 || status == 403 ? R.string.friend_session : R.string.orbit_error_server;
    }

    private void showFriendSearch() {
        View content = LayoutInflater.from(this).inflate(R.layout.dialog_friend_search, null);
        EditText phone = content.findViewById(R.id.etFriendSearchPhone);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setView(content)
                .show();
        dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        dialog.getWindow().setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.9f),
                android.view.WindowManager.LayoutParams.WRAP_CONTENT);
        content.findViewById(R.id.btnFriendSearchCancel).setOnClickListener(v -> dialog.dismiss());
        Button search = content.findViewById(R.id.btnFriendSearchSubmit);
        search.setOnClickListener(v -> {
            String number = phone.getText().toString().trim();
            if (!com.fpt.locketchat.utils.ValidationUtils.isValidPhoneNumber(number)) {
                phone.setError(getString(R.string.error_invalid_phone));
                return;
            }
            if (number.equals(getSharedPreferences("locket_prefs", MODE_PRIVATE).getString("user_phone", ""))) {
                phone.setError(getString(R.string.friend_self));
                return;
            }
            phone.setEnabled(false);
            search.setEnabled(false);
            Call<JsonObject> request = ApiClient.getService().searchByPhone(number);
            dialog.setOnDismissListener(d -> request.cancel());
            request.enqueue(new Callback<JsonObject>() {
                private void retry(int message) {
                    if (!dialog.isShowing()) return;
                    phone.setEnabled(true);
                    search.setEnabled(true);
                    phone.setError(getString(message));
                    phone.requestFocus();
                }

                @Override
                public void onResponse(Call<JsonObject> call, Response<JsonObject> response) {
                    if (!dialog.isShowing()) return;
                    if (!response.isSuccessful() || response.body() == null) {
                        retry(friendError(response.code()));
                        return;
                    }
                    for (com.google.gson.JsonElement item : response.body().getAsJsonArray("data")) {
                        JsonObject user = item.getAsJsonObject();
                        if (number.equals(user.get("phone_number").getAsString())) {
                            dialog.dismiss();
                            showFriendResult(user);
                            return;
                        }
                    }
                    retry(R.string.friend_missing);
                }

                @Override
                public void onFailure(Call<JsonObject> call, Throwable error) {
                    retry(R.string.orbit_error_connection);
                }
            });
        });
    }

    private void showFriendResult(JsonObject user) {
        String status = user.get("friendship_status").getAsString();
        boolean canAdd = "NONE".equals(status);
        String details = user.get("full_name").getAsString() + "\n" + user.get("phone_number").getAsString();
        if (!canAdd) details += "\n\n" + getString("ACCEPTED".equals(status)
                ? R.string.friend_already : R.string.friend_unavailable);
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle(R.string.friend_result).setMessage(details)
                .setNegativeButton(android.R.string.cancel, null);
        if (canAdd) builder.setPositiveButton(R.string.btn_add_friend, null);
        else if ("ACCEPTED".equals(status)) builder.setPositiveButton(R.string.friend_chat, (d, which) ->
                openDirectChat(user.get("id").getAsInt(), user.get("full_name").getAsString()));
        AlertDialog dialog = builder.show();
        if (!canAdd) return;
        Button add = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        add.setOnClickListener(v -> {
            add.setEnabled(false);
            JsonObject body = new JsonObject();
            body.addProperty("friendId", user.get("id").getAsInt());
            ApiClient.getService().addFriend(body).enqueue(new Callback<JsonObject>() {
                @Override
                public void onResponse(Call<JsonObject> call, Response<JsonObject> response) {
                    if (response.isSuccessful()) {
                        com.fpt.locketchat.widget.LocketWidgetProvider.refresh(getApplicationContext());
                        if (isDestroyed() || isFinishing()) return;
                        dialog.dismiss();
                        if (layoutCameraMode.getVisibility() == View.VISIBLE) loadFriendsCount();
                        Toast.makeText(MainActivity.this, R.string.friend_added, Toast.LENGTH_SHORT).show();
                    } else {
                        retry(friendError(response.code()));
                    }
                }

                private void retry(int message) {
                    if (!dialog.isShowing()) return;
                    add.setEnabled(true);
                    Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show();
                }

                @Override
                public void onFailure(Call<JsonObject> call, Throwable error) {
                    retry(R.string.orbit_error_connection);
                }
            });
        });
    }

    // Dropdown chọn người để lọc xem khoảnh khắc (Chuẩn hình ảnh Locket)
    private void showFilterDialog() {
        ApiClient.getService().getFriends().enqueue(new Callback<JsonObject>() {
            @Override
            public void onResponse(Call<JsonObject> call, Response<JsonObject> response) {
                if (response.isSuccessful() && response.body() != null) {
                    JsonArray friends = response.body().getAsJsonArray("data");
                    int friendCount = friends != null ? friends.size() : 0;

                    // Danh sách lựa chọn lọc: 1. Mọi người, 2. Bạn, 3..N: Từng người bạn
                    String[] filterItems = new String[2 + friendCount];
                    filterItems[0] = "👥 " + getString(R.string.calendar_everyone);
                    filterItems[1] = "👤 Bạn (Chỉ khoảnh khắc của tôi)";

                    for (int i = 0; i < friendCount; i++) {
                        JsonObject f = friends.get(i).getAsJsonObject();
                        String name = f.has("full_name") ? f.get("full_name").getAsString() : "Bạn bè";
                        filterItems[i + 2] = "👤 " + name;
                    }

                    View content = LayoutInflater.from(MainActivity.this).inflate(R.layout.dialog_moment_filter, null);
                    LinearLayout list = content.findViewById(R.id.filterPeopleList);
                    AlertDialog filterDialog = new AlertDialog.Builder(MainActivity.this).setView(content).create();
                    for (int i = 0; i < filterItems.length; i++) {
                        final int which = i;
                        View row = LayoutInflater.from(MainActivity.this).inflate(R.layout.item_friend_picker, list, false);
                        row.setBackgroundResource(R.drawable.bg_friend_row);
                        TextView name = row.findViewById(R.id.tvFriendPickerName);
                        name.setText(i == 0 ? getString(R.string.calendar_everyone) : i == 1 ? getString(R.string.calendar_only_me) : filterItems[i].substring(3));
                        name.setTextColor(0xFFFFFFFF);
                        String avatar = null;
                        if (i >= 2) {
                            JsonObject f = friends.get(i - 2).getAsJsonObject();
                            if (f.has("avatar_url") && !f.get("avatar_url").isJsonNull()) avatar = f.get("avatar_url").getAsString();
                        }
                        Glide.with(row).load(ApiClient.resolveUrl(avatar)).placeholder(i == 0 ? R.drawable.ic_orbit : R.drawable.ic_orbit_profile)
                                .error(R.drawable.ic_orbit_profile).circleCrop().into((ImageView) row.findViewById(R.id.ivFriendPickerAvatar));
                        if (i == 1) {
                            ImageView ownAvatar = row.findViewById(R.id.ivFriendPickerAvatar);
                            ApiClient.getService().getMe().enqueue(new Callback<JsonObject>() {
                                @Override public void onResponse(Call<JsonObject> call, Response<JsonObject> response) {
                                    if (!response.isSuccessful() || response.body() == null || isDestroyed()) return;
                                    JsonObject me = response.body().getAsJsonObject("data");
                                    if (me != null && me.has("avatar_url") && !me.get("avatar_url").isJsonNull())
                                        Glide.with(ownAvatar).load(ApiClient.resolveUrl(me.get("avatar_url").getAsString()))
                                                .placeholder(R.drawable.ic_orbit_profile).circleCrop().into(ownAvatar);
                                }
                                @Override public void onFailure(Call<JsonObject> call, Throwable error) {}
                            });
                        }
                        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
                        lp.bottomMargin = (int) (10 * getResources().getDisplayMetrics().density);
                        list.addView(row, lp);
                        row.setOnClickListener(v -> {
                                filterDialog.dismiss();
                                if (which == 0) {
                                    selectedFilterUserId = null;
                                    selectedFilterName = getString(R.string.calendar_everyone);
                                } else if (which == 1) {
                                    int myId = getSharedPreferences("locket_prefs", MODE_PRIVATE).getInt("user_id", -1);
                                    selectedFilterUserId = myId;
                                    selectedFilterName = "Bạn";
                                } else {
                                    JsonObject f = friends.get(which - 2).getAsJsonObject();
                                    selectedFilterUserId = f.has("id") ? f.get("id").getAsInt() : null;
                                    selectedFilterName = f.has("full_name") ? f.get("full_name").getAsString() : "Bạn bè";
                                }
                                tvFriendsCount.setText(selectedFilterName + " ⌄");
                                loadFeedMoments(true);
                        });
                    }
                    content.findViewById(R.id.btnFilterCancel).setOnClickListener(v -> filterDialog.dismiss());
                    filterDialog.show();
                    filterDialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
                    filterDialog.getWindow().setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.9f), -2);
                }
            }

            @Override
            public void onFailure(Call<JsonObject> call, Throwable t) {}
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
                        visibleMoments = moments != null ? moments : new java.util.ArrayList<>();
                        if (openUnseenOnLoad) {
                            openUnseenOnLoad = false;
                            int userId = getSharedPreferences("locket_prefs", MODE_PRIVATE).getInt("user_id", 0);
                            android.content.SharedPreferences seen = getSharedPreferences("seen_moments_" + userId, MODE_PRIVATE);
                            List<Moment> unseen = new java.util.ArrayList<>();
                            for (Moment candidate : visibleMoments)
                                if (candidate.getSenderId() != userId && !seen.getBoolean("moment_" + candidate.getId(), false)) unseen.add(candidate);
                            visibleMoments = unseen.isEmpty() ? visibleMoments : unseen;
                            momentAdapter.setData(visibleMoments);
                            browsingUnseen = !unseen.isEmpty();
                            unseenPosition = 0;
                            updateUnseenBadge();
                            for (int i = 0; i < visibleMoments.size(); i++) {
                                Moment moment = visibleMoments.get(i);
                                if (moment.getSenderId() != userId && !seen.getBoolean("moment_" + moment.getId(), false)) {
                                    if (cameraProvider != null) cameraProvider.unbindAll();
                                    layoutCameraMode.setVisibility(View.GONE);
                                    layoutChatMode.setVisibility(View.GONE);
                                    layoutMomentsMode.setVisibility(View.VISIBLE);
                                    layoutEmptyMoments.setVisibility(View.GONE);
                                    tvFriendsCount.setText(getString(R.string.calendar_everyone) + " ⌄");
                                    updateNavigation(R.id.labelCamera);
                                    vpMomentsFeed.setCurrentItem(i, false);
                                    return;
                                }
                            }
                        }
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
                                rememberVisibleMoment(vpMomentsFeed.getCurrentItem());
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
    private void rememberVisibleMoment(int position) {
        if (layoutMomentsMode.getVisibility() != View.VISIBLE || position < 0 || position >= visibleMoments.size()) return;
        int userId = getSharedPreferences("locket_prefs", MODE_PRIVATE).getInt("user_id", 0);
        Moment moment = visibleMoments.get(position);
        getSharedPreferences("seen_moments_" + userId, MODE_PRIVATE).edit()
                .putBoolean("moment_" + moment.getId(), true).apply();
        updateUnseenBadge();
    }

    private void updateUnseenBadge() {
        int userId = getSharedPreferences("locket_prefs", MODE_PRIVATE).getInt("user_id", 0);
        android.content.SharedPreferences seen = getSharedPreferences("seen_moments_" + userId, MODE_PRIVATE);
        int count = 0;
        for (Moment moment : visibleMoments)
            if (moment.getSenderId() != userId && !seen.getBoolean("moment_" + moment.getId(), false)) count++;
        TextView badge = findViewById(R.id.tvUnseenMoments);
        badge.setText(String.valueOf(count));
        badge.setVisibility(count > 0 ? View.VISIBLE : View.GONE);
        badge.setContentDescription(count + " ảnh mới chưa xem");
    }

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
    private void sendMomentMessage(Moment moment, String messageText, String clientId, java.util.function.Consumer<Boolean> complete) {
        int targetUserId = moment.getSenderId();
        int myUserId = getSharedPreferences("locket_prefs", MODE_PRIVATE).getInt("user_id", -1);

        if (targetUserId == myUserId || targetUserId <= 0) {
            Toast.makeText(this, "Đây là khoảnh khắc của chính bạn!", Toast.LENGTH_SHORT).show();
            complete.accept(false);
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
                        msgBody.addProperty("clientMessageId", clientId);
                        msgBody.addProperty("fileUrl", moment.getImageUrl());
                        msgBody.addProperty("fileName", moment.getSenderId() + "|" + moment.getSenderName());

                        ApiClient.getService().sendMessageJson(msgBody).enqueue(new Callback<JsonObject>() {
                            @Override
                            public void onResponse(Call<JsonObject> c, Response<JsonObject> r) {
                                boolean success = r.isSuccessful();
                                complete.accept(success);
                                Toast.makeText(MainActivity.this, success ? R.string.moment_reply_sent : R.string.moment_reply_failed, Toast.LENGTH_SHORT).show();
                            }

                            @Override
                            public void onFailure(Call<JsonObject> c, Throwable t) {
                                complete.accept(false);
                                Toast.makeText(MainActivity.this, R.string.moment_reply_failed, Toast.LENGTH_SHORT).show();
                            }
                        });
                    } else {
                        complete.accept(false);
                        Toast.makeText(MainActivity.this, R.string.moment_reply_failed, Toast.LENGTH_SHORT).show();
                    }
                } else {
                    complete.accept(false);
                    Toast.makeText(MainActivity.this, R.string.moment_reply_failed, Toast.LENGTH_SHORT).show();
                }
            }

            @Override
            public void onFailure(Call<JsonObject> call, Throwable t) {
                complete.accept(false);
                Toast.makeText(MainActivity.this, R.string.moment_reply_failed, Toast.LENGTH_SHORT).show();
            }
        });
    }

    // Thả biểu cảm cảm xúc (React) vào khoảnh khắc Locket (Lưu vào hoạt động, KHÔNG gửi vào tin nhắn)
    private void sendMomentReaction(Moment moment, String reactionEmoji) {
        int targetUserId = moment.getSenderId();
        int myUserId = getSharedPreferences("locket_prefs", MODE_PRIVATE).getInt("user_id", -1);

        if (targetUserId == myUserId || targetUserId <= 0) {
            Toast.makeText(this, "Bạn không thể tự thả biểu cảm cho khoảnh khắc của mình!", Toast.LENGTH_SHORT).show();
            return;
        }

        JsonObject body = new JsonObject();
        body.addProperty("momentId", moment.getId());
        body.addProperty("emoji", reactionEmoji);

        ApiClient.getService().reactMoment(body).enqueue(new Callback<JsonObject>() {
            @Override
            public void onResponse(Call<JsonObject> call, Response<JsonObject> response) {
                if (response.isSuccessful()) {
                    Toast.makeText(MainActivity.this, "Đã thả " + reactionEmoji + " vào khoảnh khắc!", Toast.LENGTH_SHORT).show();
                    loadFeedMoments();
                } else {
                    Toast.makeText(MainActivity.this, "Không thể thả biểu cảm, vui lòng thử lại!", Toast.LENGTH_SHORT).show();
                }
            }

            @Override
            public void onFailure(Call<JsonObject> call, Throwable t) {
                Toast.makeText(MainActivity.this, "Lỗi kết nối khi thả biểu cảm!", Toast.LENGTH_SHORT).show();
            }
        });
    }

    // Hiển thị danh sách hoạt động tương tác / thả biểu cảm cho khoảnh khắc này
    private void showMomentActivityDialog(Moment moment) {
        List<Moment.Reaction> reactions = moment.getReactions();
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("✨ Hoạt động khoảnh khắc");

        if (reactions == null || reactions.isEmpty()) {
            builder.setMessage("Chưa có bạn bè nào thả biểu cảm cho khoảnh khắc này.");
        } else {
            StringBuilder sb = new StringBuilder();
            for (Moment.Reaction r : reactions) {
                String name = (r.getUserName() != null && !r.getUserName().isEmpty()) ? r.getUserName() : "Bạn bè";
                sb.append("• ").append(name).append(" đã thả ").append(r.getEmoji()).append("\n");
            }
            builder.setMessage(sb.toString().trim());
        }

        builder.setPositiveButton("Đóng", (dialog, which) -> dialog.dismiss());
        builder.create().show();
    }

    // ==========================================
    // CAMERAX & LOCKET PHOTO CAPTURE
    // ==========================================
    private void setupCamera() {
        findViewById(R.id.btnRetakeMoment).setOnClickListener(v -> clearCapturedPhoto());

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
        if (cameraPreview == null) return;
        // The viewport needs the measured preview dimensions.
        if (cameraPreview.getWidth() == 0 || cameraPreview.getHeight() == 0) {
            cameraPreview.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
                @Override public void onLayoutChange(View view, int left, int top, int right, int bottom,
                                                      int oldLeft, int oldTop, int oldRight, int oldBottom) {
                    if (right <= left || bottom <= top) return;
                    view.removeOnLayoutChangeListener(this);
                    startCamera();
                }
            });
            return;
        }
        ListenableFuture<ProcessCameraProvider> cameraProviderFuture = ProcessCameraProvider.getInstance(this);
        cameraProviderFuture.addListener(() -> {
            try {
                if (isFinishing() || isDestroyed() || cameraPreview.getDisplay() == null) return;
                cameraProvider = cameraProviderFuture.get();
                int rotation = cameraPreview.getDisplay().getRotation();
                androidx.camera.core.ViewPort viewport = cameraPreview.getViewPort();
                if (viewport == null) return;
                Preview preview = new Preview.Builder()
                        .setTargetRotation(rotation)
                        .build();
                preview.setSurfaceProvider(cameraPreview.getSurfaceProvider());

                imageCapture = new ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                        .setTargetRotation(rotation)
                        .build();

                CameraSelector cameraSelector = isBackCamera
                        ? CameraSelector.DEFAULT_BACK_CAMERA
                        : CameraSelector.DEFAULT_FRONT_CAMERA;

                cameraProvider.unbindAll();
                androidx.camera.core.UseCaseGroup useCases = new androidx.camera.core.UseCaseGroup.Builder()
                        .setViewPort(viewport)
                        .addUseCase(preview)
                        .addUseCase(imageCapture)
                        .build();
                cameraProvider.bindToLifecycle(this, cameraSelector, useCases);

            } catch (ExecutionException | InterruptedException e) {
                e.printStackTrace();
            }
        }, ContextCompat.getMainExecutor(this));
    }

    private void takePhoto() {
        if (imageCapture == null) return;
        if (cameraPreview.getDisplay() != null) {
            imageCapture.setTargetRotation(cameraPreview.getDisplay().getRotation());
        }

        capturedFile = new File(getCacheDir(), "locket_moment_" + System.currentTimeMillis() + ".jpg");
        ImageCapture.OutputFileOptions outputOptions = new ImageCapture.OutputFileOptions.Builder(capturedFile).build();

        imageCapture.takePicture(outputOptions, ContextCompat.getMainExecutor(this), new ImageCapture.OnImageSavedCallback() {
            @Override
            public void onImageSaved(@NonNull ImageCapture.OutputFileResults outputFileResults) {
                // Hiển thị ảnh vừa chụp lên khung xem trước
                Bitmap bitmap = normalizeMomentPhoto(capturedFile);
                ivCapturedPhoto.setImageBitmap(bitmap);
                ivCapturedPhoto.setVisibility(View.VISIBLE);
                layoutCaption.setVisibility(View.VISIBLE);
                findViewById(R.id.btnRetakeMoment).setVisibility(View.VISIBLE);
                Toast.makeText(MainActivity.this, "Đã chụp ảnh! Thêm ghi chú và bấm Gửi", Toast.LENGTH_SHORT).show();
            }

            @Override
            public void onError(@NonNull ImageCaptureException exception) {
                Toast.makeText(MainActivity.this, "Chụp ảnh lỗi: " + exception.getMessage(), Toast.LENGTH_SHORT).show();
            }
        });
    }

    @Override
    public void onConfigurationChanged(@NonNull android.content.res.Configuration configuration) {
        super.onConfigurationChanged(configuration);
        if (cameraPreview != null && layoutCameraMode != null && layoutCameraMode.getVisibility() == View.VISIBLE
                && ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            cameraPreview.post(this::startCamera);
        }
    }

    private Bitmap normalizeMomentPhoto(File file) {
        Bitmap source = BitmapFactory.decodeFile(file.getAbsolutePath());
        if (source == null) return null;
        try {
            int orientation = new ExifInterface(file.getAbsolutePath()).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            Matrix matrix = new Matrix();
            switch (orientation) {
                case ExifInterface.ORIENTATION_FLIP_HORIZONTAL: matrix.setScale(-1, 1); break;
                case ExifInterface.ORIENTATION_ROTATE_180: matrix.setRotate(180); break;
                case ExifInterface.ORIENTATION_FLIP_VERTICAL: matrix.setScale(1, -1); break;
                case ExifInterface.ORIENTATION_TRANSPOSE: matrix.setRotate(90); matrix.postScale(-1, 1); break;
                case ExifInterface.ORIENTATION_ROTATE_90: matrix.setRotate(90); break;
                case ExifInterface.ORIENTATION_TRANSVERSE: matrix.setRotate(270); matrix.postScale(-1, 1); break;
                case ExifInterface.ORIENTATION_ROTATE_270: matrix.setRotate(270); break;
                default: return source;
            }
            Bitmap upright = Bitmap.createBitmap(source, 0, 0, source.getWidth(), source.getHeight(), matrix, true);
            try (FileOutputStream output = new FileOutputStream(file)) {
                upright.compress(Bitmap.CompressFormat.JPEG, 95, output);
            }
            if (upright != source) source.recycle();
            return upright;
        } catch (Exception error) {
            return source;
        }
    }

    private void clearCapturedPhoto() {
        capturedFile = null;
        ivCapturedPhoto.setImageDrawable(null);
        ivCapturedPhoto.setVisibility(View.GONE);
        cameraPreview.setVisibility(View.VISIBLE);
        layoutCaption.setVisibility(View.GONE);
        findViewById(R.id.btnRetakeMoment).setVisibility(View.GONE);
        etMomentCaption.setText("");
    }

    private void setMomentSending(boolean sending) {
        btnSendMoment.setEnabled(!sending);
        btnGalleryPicker.setEnabled(!sending);
        btnShutter.setEnabled(!sending);
        btnFlipCamera.setEnabled(!sending);
        findViewById(R.id.btnRetakeMoment).setEnabled(!sending);
        etMomentCaption.setEnabled(!sending);
        btnSendMoment.setText(sending ? R.string.camera_sending : R.string.btn_send);
    }

    private void sendMoment() {
        if (capturedFile == null || !capturedFile.exists()) {
            Toast.makeText(this, "Vui lòng chụp ảnh trước khi gửi", Toast.LENGTH_SHORT).show();
            return;
        }

        String caption = etMomentCaption.getText().toString().trim();
        RequestBody reqImage = RequestBody.create(MediaType.parse("image/jpeg"), capturedFile);
        MultipartBody.Part imagePart = MultipartBody.Part.createFormData("image", capturedFile.getName(), reqImage);
        RequestBody captionPart = RequestBody.create(MediaType.parse("text/plain"), caption);

        setMomentSending(true);

        ApiClient.getService().postMoment(imagePart, captionPart).enqueue(new Callback<JsonObject>() {
            @Override
            public void onResponse(Call<JsonObject> call, Response<JsonObject> response) {
                if (isFinishing() || isDestroyed()) return;
                setMomentSending(false);
                if (response.isSuccessful()) {
                    Toast.makeText(MainActivity.this, R.string.camera_sent, Toast.LENGTH_SHORT).show();
                    clearCapturedPhoto();
                    loadFeedMoments();
                } else {
                    Toast.makeText(MainActivity.this, response.code() == 401 || response.code() == 403
                            ? R.string.friend_session : R.string.camera_send_error, Toast.LENGTH_LONG).show();
                }
            }

            @Override
            public void onFailure(Call<JsonObject> call, Throwable t) {
                if (isFinishing() || isDestroyed()) return;
                setMomentSending(false);
                Toast.makeText(MainActivity.this, R.string.camera_send_error, Toast.LENGTH_LONG).show();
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
        ApiClient.getService().getFriends().enqueue(new Callback<JsonObject>() {
            @Override
            public void onResponse(Call<JsonObject> call, Response<JsonObject> response) {
                if (response.isSuccessful() && response.body() != null) {
                    JsonArray friends = response.body().getAsJsonArray("data");
                    int count = friends != null ? friends.size() : 0;
                    tvFriendsCount.setText(getResources().getQuantityString(R.plurals.friends_count, count, count));
                }
            }

            @Override
            public void onFailure(Call<JsonObject> call, Throwable t) {}
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadProfileAvatar();
        loadConversations();
        loadFriendsCount();
        loadLatestHistoryThumbnail();
        if (findViewById(R.id.layoutHomeMode).getVisibility() == View.VISIBLE) loadHomeMoment();
        if (layoutCameraMode != null && layoutCameraMode.getVisibility() == View.VISIBLE) {
            startCamera();
        }
    }

    private void loadProfileAvatar() {
        ApiClient.getService().getMe().enqueue(new Callback<JsonObject>() {
            @Override public void onResponse(Call<JsonObject> call, Response<JsonObject> response) {
                if (!response.isSuccessful() || response.body() == null || isFinishing() || isDestroyed()) return;
                JsonObject user = response.body().getAsJsonObject("data");
                if (user == null || !user.has("avatar_url") || user.get("avatar_url").isJsonNull()) return;
                String url = user.get("avatar_url").getAsString();
                if (url.isEmpty() || "default_avatar.png".equals(url)) return;
                btnTopProfile.setPadding(0, 0, 0, 0);
                Glide.with(MainActivity.this).load(ApiClient.resolveUrl(url))
                        .circleCrop().placeholder(R.drawable.ic_orbit_profile)
                        .error(R.drawable.ic_orbit_profile).into(btnTopProfile);
            }
            @Override public void onFailure(Call<JsonObject> call, Throwable error) {}
        });
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (cameraProvider != null) {
            cameraProvider.unbindAll();
        }
    }
}
