package com.waveod.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.view.MotionEvent;
import android.view.View;

/** The pedal's 480 x 272 display, scaled to the width; touches go back as the pedal's touch panel. */
final class ScreenView extends View {
    interface Touch {
        /** state: 1 down / moving at x, y (the pedal's pixels), 0 up. */
        void onTouch(int state, int x, int y);
    }

    private final Bitmap bmp = Bitmap.createBitmap(Pedal.SCREEN_W, Pedal.SCREEN_H, Bitmap.Config.ARGB_8888);
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Rect src = new Rect(0, 0, Pedal.SCREEN_W, Pedal.SCREEN_H), dst = new Rect();
    private Touch listener;
    private boolean any;

    ScreenView(Context c) {
        super(c);
        setBackgroundColor(0xFF000000);
    }

    void setTouchListener(Touch t) { listener = t; }

    void setFrame(int[] px) {
        bmp.setPixels(px, 0, Pedal.SCREEN_W, 0, 0, Pedal.SCREEN_W, Pedal.SCREEN_H);
        any = true;
        invalidate();
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec);
        setMeasuredDimension(w, w * Pedal.SCREEN_H / Pedal.SCREEN_W);
    }

    @Override
    protected void onDraw(Canvas c) {
        dst.set(0, 0, getWidth(), getHeight());
        if (any) c.drawBitmap(bmp, src, dst, paint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (listener == null || getWidth() == 0) return false;
        int x = Math.max(0, Math.min(Pedal.SCREEN_W - 1, (int) (e.getX() * Pedal.SCREEN_W / getWidth())));
        int y = Math.max(0, Math.min(Pedal.SCREEN_H - 1, (int) (e.getY() * Pedal.SCREEN_H / getHeight())));
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_MOVE:
                listener.onTouch(1, x, y);
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                listener.onTouch(0, x, y);
                return true;
            default:
                return true;
        }
    }
}
