package com.fpt.locketchat.ui.main;

import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.app.Dialog;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.widget.ViewPager2;
import android.widget.*;
import androidx.appcompat.app.AppCompatActivity;
import com.bumptech.glide.Glide;
import com.fpt.locketchat.R;
import com.fpt.locketchat.data.api.ApiClient;
import com.fpt.locketchat.data.model.Moment;
import com.google.gson.*;
import retrofit2.*;
import java.time.*;
import java.util.*;

public class PhotoCalendarActivity extends AppCompatActivity {
    private LinearLayout root;
    private YearMonth month;
    private int requestVersion;
    private final Map<Integer, List<Moment>> days = new HashMap<>();
    private int dp(int n) { return (int)(n * getResources().getDisplayMetrics().density); }
    private TextView text(String value, int size) {
        TextView view = new TextView(this); view.setText(value); view.setTextSize(size);
        view.setTextColor(0xFF203C34); view.setPadding(dp(8),dp(10),dp(8),dp(10)); return view;
    }
    @Override public void onCreate(Bundle state) { super.onCreate(state); }
    @Override public void onResume() { super.onResume(); load(); }
    private void load() {
        YearMonth now = YearMonth.now();
        if (month == null || month.isBefore(now) || month.isAfter(now)) month = now;
        final YearMonth requestedMonth = month;
        final int version = ++requestVersion;
        days.clear(); render();
        int me = getSharedPreferences("locket_prefs", MODE_PRIVATE).getInt("user_id", 0);
        ApiClient.getService().getCalendarMoments(month.toString()).enqueue(new Callback<JsonObject>() {
            public void onResponse(Call<JsonObject> call, Response<JsonObject> response) {
                if (isDestroyed() || version != requestVersion) return;
                if (!response.isSuccessful() || response.body() == null) {
                    root.addView(text(getString(R.string.calendar_retry),14));
                    root.getChildAt(root.getChildCount()-1).setOnClickListener(v -> load()); return;
                }
                Moment[] photos = new Gson().fromJson(response.body().get("data"), Moment[].class);
                if (photos != null) for (Moment photo : photos) {
                    if (photo.getSenderId() != me) continue;
                    try {
                        String raw = photo.getCreatedAt().replace(' ', 'T');
                        LocalDate date;
                        try { date = Instant.parse(raw).atZone(ZoneId.systemDefault()).toLocalDate(); }
                        catch (Exception ignored) { date = LocalDateTime.parse(raw).toLocalDate(); }
                        if (YearMonth.from(date).equals(requestedMonth)) days.computeIfAbsent(date.getDayOfMonth(), k -> new ArrayList<>()).add(photo);
                    } catch (Exception ignored) {}
                }
                render();
            }
            public void onFailure(Call<JsonObject> call, Throwable error) {
                if (!isDestroyed() && version == requestVersion) root.addView(text(getString(R.string.calendar_retry),14));
            }
        });
    }
    private void render() {
        ScrollView scroll = new ScrollView(this); scroll.setBackgroundColor(0xFFF6F5EF);
        root = new LinearLayout(this); root.setOrientation(1); root.setPadding(dp(16),dp(16),dp(16),dp(24)); scroll.addView(root); setContentView(scroll);
        TextView back = text("‹   " + getString(R.string.calendar_memories),26); back.setTypeface(null,android.graphics.Typeface.BOLD); back.setOnClickListener(v -> finish()); root.addView(back);
        LinearLayout navigation = new LinearLayout(this); navigation.setGravity(16); navigation.setPadding(dp(8),dp(4),dp(8),dp(4)); GradientDrawable card=new GradientDrawable(); card.setColor(0xFFE6EDE5); card.setCornerRadius(dp(20)); navigation.setBackground(card); root.addView(navigation);
        TextView previous = text("‹",26); previous.setContentDescription(getString(R.string.calendar_previous));
        previous.setEnabled(month.isAfter(YearMonth.now()));
        previous.setAlpha(previous.isEnabled() ? 1f : 0.3f);
        previous.setOnClickListener(v -> { month = month.minusMonths(1); load(); });
        navigation.addView(previous);
        TextView title = text(month.format(java.time.format.DateTimeFormatter.ofPattern("MMMM · yyyy", getResources().getConfiguration().getLocales().get(0))),22);
        title.setGravity(17); navigation.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        TextView next = text("›",26); next.setContentDescription(getString(R.string.calendar_next));
        next.setEnabled(month.isBefore(YearMonth.now())); next.setAlpha(next.isEnabled() ? 1f : 0.3f);
        next.setOnClickListener(v -> { month = month.plusMonths(1); load(); }); navigation.addView(next);
        LinearLayout headings = new LinearLayout(this); root.addView(headings);
        for (String name : getResources().getStringArray(R.array.calendar_weekdays)) {
            TextView label = text(name,12); label.setGravity(17); headings.addView(label,new LinearLayout.LayoutParams(0,dp(40),1));
        }
        int offset = month.atDay(1).getDayOfWeek().getValue()-1;
        int total = ((offset + month.lengthOfMonth()+6)/7)*7;
        for (int start=0; start<total; start+=7) {
            LinearLayout row = new LinearLayout(this); root.addView(row);
            for(int col=0; col<7; col++) {
                int day = start+col-offset+1;
                FrameLayout cell = new FrameLayout(this);
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0,dp(66),1); params.setMargins(dp(2),dp(3),dp(2),dp(3)); row.addView(cell,params);
                if(day<1 || day>month.lengthOfMonth()) continue;
                cell.setBackgroundResource(R.drawable.bg_orbit_conversation); cell.setClipToOutline(true);
                List<Moment> photos=days.get(day);
                if(photos!=null) {
                    ImageView image=new ImageView(this); cell.addView(image,new FrameLayout.LayoutParams(-1,-1));
                    Glide.with(this).load(ApiClient.resolveUrl(photos.get(0).getImageUrl())).centerCrop().into(image);
                    cell.setOnClickListener(v -> showPhotos(day,photos));
                }
                TextView label=text(String.valueOf(day),12); label.setPadding(dp(5),dp(2),dp(5),dp(2));
                if(photos!=null) { label.setTextColor(0xFFFFFFFF); label.setBackgroundColor(0xAA16342E); }
                cell.addView(label,new FrameLayout.LayoutParams(-2,-2));
            }
        }
    }
    private void showPhotos(int day,List<Moment> photos) {
        int selectedId = photos.get(0).getId();
        List<Moment> history = new ArrayList<>();
        int[] pending = {1}; boolean[] failed = {false};
        android.app.ProgressDialog loading = android.app.ProgressDialog.show(this,"",getString(R.string.calendar_loading),true,true);
        YearMonth latest = YearMonth.now();
        for (int i=0;i<1;i++) {
            ApiClient.getService().getCalendarMoments(latest.minusMonths(i).toString()).enqueue(new Callback<JsonObject>() {
                private void complete() {
                    if (--pending[0] != 0 || isDestroyed()) return;
                    boolean open = loading.isShowing(); loading.dismiss();
                    if (!open) return;
                    if (failed[0]) { Toast.makeText(PhotoCalendarActivity.this,getString(R.string.calendar_failed),Toast.LENGTH_LONG).show(); return; }
                    history.sort((a,b) -> Integer.compare(a.getId(),b.getId()));
                    int start=0;
                    for(int index=0;index<history.size();index++) if(history.get(index).getId()==selectedId) {start=index;break;}
                    if (!history.isEmpty()) showHistory(history,start);
                }
                public void onResponse(Call<JsonObject> call,Response<JsonObject> response) {
                    if(response.isSuccessful() && response.body()!=null) {
                        Moment[] items=new Gson().fromJson(response.body().get("data"),Moment[].class);
                        if(items!=null) history.addAll(Arrays.asList(items));
                    } else failed[0]=true;
                    complete();
                }
                public void onFailure(Call<JsonObject> call,Throwable error) { failed[0]=true; complete(); }
            });
        }
    }
    private String photoDate(Moment photo) {
        try {
            String value=photo.getCreatedAt().replace(' ','T'); LocalDate date;
            try { date=Instant.parse(value).atZone(ZoneId.systemDefault()).toLocalDate(); }
            catch(Exception ignored) {date=LocalDateTime.parse(value).toLocalDate();}
            return date.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"));
        } catch(Exception ignored) {return getString(R.string.calendar_memories);}
    }
    private void showHistory(List<Moment> photos,int start) {
        Dialog dialog = new Dialog(this);
        LinearLayout panel = new LinearLayout(this); panel.setOrientation(1); panel.setPadding(dp(16),dp(12),dp(16),dp(16));
        GradientDrawable background = new GradientDrawable(); background.setColor(0xFF16342E); background.setCornerRadius(dp(24));
        panel.setBackground(background);
        LinearLayout header = new LinearLayout(this); header.setGravity(16); panel.addView(header);
        TextView date = text(photoDate(photos.get(start)),20); date.setTextColor(Color.WHITE);
        header.addView(date,new LinearLayout.LayoutParams(0,-2,1));
        TextView close = text("✕",24); close.setTextColor(0xFFD9BD88); close.setContentDescription(getString(R.string.calendar_close));
        header.addView(close); close.setOnClickListener(v -> dialog.dismiss());
        TextView counter = text("1 / " + photos.size(),14); counter.setTextColor(0xFFD9BD88); counter.setGravity(17);
        ViewPager2 pager = new ViewPager2(this);
        panel.addView(pager,new LinearLayout.LayoutParams(-1,0,1));
        TextView caption = text("",15); caption.setTextColor(Color.WHITE); caption.setMaxLines(3); panel.addView(caption);
        panel.addView(counter);
        pager.setAdapter(new RecyclerView.Adapter<PhotoHolder>() {
            @NonNull public PhotoHolder onCreateViewHolder(@NonNull ViewGroup parent,int type) {
                ImageView image=new ImageView(parent.getContext()); image.setLayoutParams(new ViewGroup.LayoutParams(-1,-1));
                image.setScaleType(ImageView.ScaleType.FIT_CENTER); return new PhotoHolder(image);
            }
            public void onBindViewHolder(@NonNull PhotoHolder holder,int position) {
                Glide.with(holder.image).load(ApiClient.resolveUrl(photos.get(position).getImageUrl()))
                        .placeholder(R.drawable.ic_orbit).error(R.drawable.ic_orbit).fitCenter().into(holder.image);
                holder.image.setContentDescription(getString(R.string.calendar_photo_description, position+1, photoDate(photos.get(position))));
            }
            public int getItemCount() { return photos.size(); }
        });
        pager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override public void onPageSelected(int position) {
                counter.setText((position+1) + " / " + photos.size()); caption.setText(photos.get(position).getCaption());
                date.setText(photoDate(photos.get(position)));
                caption.setVisibility(photos.get(position).getCaption().isEmpty() ? View.GONE : View.VISIBLE);
            }
        });
        pager.setCurrentItem(start,false);
        counter.setText((start+1) + " / " + photos.size());
        caption.setText(photos.get(start).getCaption());
        caption.setVisibility(photos.get(start).getCaption().isEmpty() ? View.GONE : View.VISIBLE);
        dialog.setContentView(panel); dialog.show();
        dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        dialog.getWindow().setLayout((int)(getResources().getDisplayMetrics().widthPixels*0.94f),
                (int)(getResources().getDisplayMetrics().heightPixels*0.82f));
    }
    private static class PhotoHolder extends RecyclerView.ViewHolder {
        final ImageView image;
        PhotoHolder(ImageView image) { super(image); this.image=image; }
    }
}
