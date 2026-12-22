package com.fpt.locketchat.calls;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

public class CallApplication extends Application implements Application.ActivityLifecycleCallbacks {
    private int started;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable background = () -> { if (started == 0) CallController.get(this).foreground(false); };
    @Override public void onCreate() { super.onCreate(); registerActivityLifecycleCallbacks(this); }
    @Override public void onActivityStarted(Activity activity) { started++; handler.removeCallbacks(background); }
    @Override public void onActivityResumed(Activity activity) { CallController.get(this).foreground(true); }
    @Override public void onActivityStopped(Activity activity) { started--; if (started == 0) handler.postDelayed(background, 1000); }
    @Override public void onActivityCreated(Activity a, Bundle b) {}
    @Override public void onActivityPaused(Activity a) {}
    @Override public void onActivitySaveInstanceState(Activity a, Bundle b) {}
    @Override public void onActivityDestroyed(Activity a) {}
}
