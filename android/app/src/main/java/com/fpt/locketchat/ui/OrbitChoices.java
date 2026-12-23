package com.fpt.locketchat.ui;
import android.app.*;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.widget.*;
import android.view.*;
public final class OrbitChoices {
 private final Activity activity;
 private final LinearLayout panel;
 private final AlertDialog dialog;
 private int dp(int n){return Math.round(n*activity.getResources().getDisplayMetrics().density);}
 public OrbitChoices(Activity a,String title,String subtitle){
  activity=a;panel=new LinearLayout(a);panel.setOrientation(1);panel.setPadding(dp(24),dp(24),dp(24),dp(12));
  GradientDrawable surface=new GradientDrawable();surface.setColor(0xFF183D35);surface.setCornerRadius(dp(28));panel.setBackground(surface);
  TextView brand=new TextView(a);brand.setText("ORBIT");brand.setTextSize(11);brand.setLetterSpacing(.16f);brand.setTextColor(0xFFD9BD88);panel.addView(brand);
  TextView heading=new TextView(a);heading.setText(title);heading.setTextSize(23);heading.setTypeface(null,1);heading.setTextColor(Color.WHITE);heading.setPadding(0,dp(10),0,dp(8));panel.addView(heading);
  TextView note=new TextView(a);note.setText(subtitle);note.setTextSize(13);note.setTextColor(0xFFC8DED2);note.setPadding(0,0,0,dp(20));panel.addView(note);
  dialog=new AlertDialog.Builder(a).setView(panel).create();
 }
 public void add(String title,int color,Runnable action){
  LinearLayout row=new LinearLayout(activity);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(dp(14),dp(8),dp(14),dp(8));
  GradientDrawable shape=new GradientDrawable();shape.setColor(0xFF2B5147);shape.setCornerRadius(dp(16));
  row.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x30FFFFFF),shape,null));
  TextView dot=new TextView(activity);dot.setText("●");dot.setTextSize(26);dot.setTextColor(color);row.addView(dot,new LinearLayout.LayoutParams(dp(38),-2));
  TextView label=new TextView(activity);label.setText(title);label.setTextSize(15);label.setTextColor(Color.WHITE);row.addView(label,new LinearLayout.LayoutParams(0,-2,1));
  TextView arrow=new TextView(activity);arrow.setText("›");arrow.setTextSize(23);arrow.setTextColor(0xFFC8DED2);row.addView(arrow);
  LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,dp(54));params.bottomMargin=dp(8);panel.addView(row,params);
  row.setOnClickListener(v->{dialog.dismiss();action.run();});
 }
 public void show(){
  TextView cancel=new TextView(activity);cancel.setText(android.R.string.cancel);cancel.setTextColor(0xFFD9BD88);cancel.setGravity(Gravity.CENTER);cancel.setTextSize(14);panel.addView(cancel,new LinearLayout.LayoutParams(-1,dp(48)));cancel.setOnClickListener(v->dialog.dismiss());
  ScrollView scroll=new ScrollView(activity);scroll.setFillViewport(false);scroll.addView(panel);dialog.setView(scroll);dialog.show();
  dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
  int height=activity.getResources().getDisplayMetrics().heightPixels;
  dialog.getWindow().setLayout(Math.min(activity.getResources().getDisplayMetrics().widthPixels-dp(40),dp(400)),-2);

 }
}
