package com.fpt.locketchat.ui.chat;

import android.content.Context;
import android.util.AttributeSet;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

public class RecordingWaveView extends View {
    private final float[] levels = new float[36];
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    public RecordingWaveView(Context context, AttributeSet attrs) { super(context, attrs); }
    public void reset() { java.util.Arrays.fill(levels, 0); invalidate(); }
    public void sample(int amplitude) {
        System.arraycopy(levels, 1, levels, 0, levels.length - 1);
        levels[levels.length - 1] = (float) Math.min(1, Math.log1p(amplitude) / Math.log1p(32767));
        invalidate();
    }
    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        paint.setColor(0xFFC49A4E);
        float spacing = getWidth() / (float) levels.length;
        for (int i = 0; i < levels.length; i++) {
            float height = Math.max(3 * getResources().getDisplayMetrics().density, levels[i] * getHeight() * 0.85f);
            float x = spacing * i + spacing * 0.2f;
            canvas.drawRoundRect(x, (getHeight()-height)/2, x+spacing*0.55f, (getHeight()+height)/2, spacing/2, spacing/2, paint);
        }
    }
}
