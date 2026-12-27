package com.tutorial.game;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

import org.libsdl.app.SDLActivity;

import java.util.HashSet;

public class HelloSDL2Activity extends SDLActivity
{
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (mLayout != null) {
            mLayout.addView(new TouchPad(this), new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
    }

    @Override
    public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        // Hide the status and navigation bars
        if (focus) getWindow().getDecorView().setSystemUiVisibility(5894);
    }

    // See-through controller that pretends to be a keyboard.
    static class TouchPad extends View {
        // left, top, right, bottom (0 to 1 of the screen)
        private final float[][] areas = {
            {0.00f, 0.54f, 0.25f, 0.78f}, {0.25f, 0.54f, 0.50f, 0.78f},
            {0.50f, 0.54f, 0.75f, 0.78f}, {0.75f, 0.54f, 1.00f, 0.78f},
            {0.00f, 0.38f, 0.50f, 0.58f}, {0.50f, 0.38f, 1.00f, 0.58f},
            {0.38f, 0.00f, 0.62f, 0.10f}, {0.00f, 0.00f, 0.18f, 0.10f}
        };
        private final String[] names = {
            "BT-A", "BT-B", "BT-C", "BT-D", "FX-L", "FX-R", "START", "BACK"
        };
        private final int[] keys = {
            KeyEvent.KEYCODE_D, KeyEvent.KEYCODE_F, KeyEvent.KEYCODE_J, KeyEvent.KEYCODE_K,
            KeyEvent.KEYCODE_C, KeyEvent.KEYCODE_M,
            KeyEvent.KEYCODE_1, KeyEvent.KEYCODE_ESCAPE
        };
        // Knob slider bars: VOL-L and VOL-R
        private static final float TOP = 0.82f, BOTTOM = 1.00f;
        private final float[][] bars = {{0.03f, 0.47f}, {0.53f, 0.97f}};
        private final float[] knob = {0.25f, 0.75f};
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private HashSet<Integer> held = new HashSet<>();
        private final float[] lastX = new float[32];
        private final int[] owner = new int[32]; // 0 or 1 = that knob, -1 = buttons
        private final int[] laser = {0, 0};
        private final Runnable[] stop = { () -> setLaser(0, 0), () -> setLaser(1, 0) };

        TouchPad(Context context) {
            super(context);
            paint.setStrokeWidth(3);
            paint.setTextAlign(Paint.Align.CENTER);
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            paint.setTextSize(Math.min(w, h) * 0.045f);
            for (int k = 0; k < areas.length; k++) {
                float[] a = areas[k];
                paint.setStyle(held.contains(keys[k]) ? Paint.Style.FILL : Paint.Style.STROKE);
                paint.setColor(0x66FFFFFF);
                c.drawRect(a[0] * w, a[1] * h, a[2] * w, a[3] * h, paint);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0xCCFFFFFF);
                c.drawText(names[k], (a[0] + a[2]) / 2 * w, (a[1] + a[3]) / 2 * h, paint);
            }
            float mid = (TOP + BOTTOM) / 2 * h;
            for (int side = 0; side < 2; side++) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setColor(side == 0 ? 0xAA33CCFF : 0xAAFF3399);
                c.drawRect(bars[side][0] * w, TOP * h, bars[side][1] * w, BOTTOM * h, paint);
                paint.setStyle(Paint.Style.FILL);
                c.drawCircle(knob[side] * w, mid, (BOTTOM - TOP) * h * 0.3f, paint);
                paint.setColor(0xCCFFFFFF);
                c.drawText(side == 0 ? "VOL-L" : "VOL-R",
                    (bars[side][0] + bars[side][1]) / 2 * w, TOP * h - paint.getTextSize() / 2, paint);
            }
        }

        private void setLaser(int side, int key) {
            if (laser[side] == key) return;
            if (laser[side] != 0) SDLActivity.onNativeKeyUp(laser[side]);
            if (key != 0) SDLActivity.onNativeKeyDown(key);
            laser[side] = key;
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            int action = e.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) requestUnbufferedDispatch(e);
            HashSet<Integer> now = new HashSet<>();
            for (int i = 0; i < e.getPointerCount(); i++) {
                float x = e.getX(i) / getWidth(), y = e.getY(i) / getHeight();
                int id = e.getPointerId(i) % 32;
                if ((action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN)
                        && i == e.getActionIndex()) {
                    owner[id] = (y >= TOP && y < BOTTOM) ? (x < 0.5f ? 0 : 1) : -1;
                    lastX[id] = x;
                }
                boolean lifted = action == MotionEvent.ACTION_CANCEL
                    || ((action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP)
                        && i == e.getActionIndex());
                if (lifted) { if (owner[id] >= 0) knob[owner[id]] = owner[id] == 0 ? 0.25f : 0.75f; continue; }
                int side = owner[id];
                if (side >= 0) {
                    knob[side] = Math.max(bars[side][0], Math.min(bars[side][1], x));
                    float dx = x - lastX[id];
                    if (Math.abs(dx) > 0.002f) {
                        int left = side == 0 ? KeyEvent.KEYCODE_W : KeyEvent.KEYCODE_O;
                        int right = side == 0 ? KeyEvent.KEYCODE_E : KeyEvent.KEYCODE_P;
                        setLaser(side, dx < 0 ? left : right);
                        removeCallbacks(stop[side]);
                        postDelayed(stop[side], 150);
                        lastX[id] = x;
                    }
                    continue;
                }
                for (int k = 0; k < areas.length; k++) {
                    float[] a = areas[k];
                    if (x >= a[0] && x < a[2] && y >= a[1] && y < a[3]) now.add(keys[k]);
                }
            }
            for (int key : held) if (!now.contains(key)) SDLActivity.onNativeKeyUp(key);
            for (int key : now) if (!held.contains(key)) SDLActivity.onNativeKeyDown(key);
            held = now;
            invalidate();
            return true;
        }
    }
}
