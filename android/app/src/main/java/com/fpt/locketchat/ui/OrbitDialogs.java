package com.fpt.locketchat.ui;
public final class OrbitDialogs {
 private OrbitDialogs(){}
 public static void style(android.app.Dialog dialog,android.content.Context context){
  if(dialog.getWindow()==null)return;
  float density=context.getResources().getDisplayMetrics().density;
  android.graphics.drawable.GradientDrawable background=new android.graphics.drawable.GradientDrawable();
  background.setColor(0xFF183D35);background.setCornerRadius(28*density);
  dialog.getWindow().setBackgroundDrawable(background);
  dialog.getWindow().setLayout(Math.min(context.getResources().getDisplayMetrics().widthPixels-(int)(40*density),(int)(400*density)),-2);
  tint(dialog.getWindow().getDecorView());
 }
 private static void tint(android.view.View view){
  if(view instanceof android.widget.TextView){
   android.widget.TextView text=(android.widget.TextView)view;
   text.setTextColor(view instanceof android.widget.Button?0xFFD9BD88:0xFFF3F7F2);
   if(view instanceof android.widget.Button)text.setAllCaps(false);
  }
  if(view instanceof android.view.ViewGroup){
   android.view.ViewGroup group=(android.view.ViewGroup)view;
   for(int i=0;i<group.getChildCount();i++)tint(group.getChildAt(i));
  }
 }
}
