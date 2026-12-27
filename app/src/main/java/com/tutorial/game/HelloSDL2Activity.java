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

    // See-through controller that pretends to be a keyboard.
    static class TouchPad extends View {
        // left, top, right, bottom (0 to 1 of the screen), key
        private final float[][] areas = {
            {0.00f, 0.55f, 0.25f, 0.82f}, {0.25f, 0.55f, 0.50f, 0.82f},
            {0.50f, 0.55f, 0.75f, 0.82f}, {0.75f, 0.55f, 1.00f, 0.82f},
            {0.00f, 0.82f, 0.50f, 1.00f}, {0.50f, 0.82f, 1.00f, 1.00f},
            {0.42f, 0.00f, 0.58f, 0.10f}, {0.00f, 0.00f, 0.12f, 0.10f}
        };
        private final int[] keys = {
            KeyEvent.KEYCODE_D, KeyEvent.KEYCODE_F, KeyEvent.KEYCODE_J, KeyEvent.KEYCODE_K,
            KeyEvent.KEYCODE_C, KeyEvent.KEYCODE_M,
            KeyEvent.KEYCODE_1, KeyEvent.KEYCODE_ESCAPE
        };
        private final Paint paint = new Paint();
        private HashSet<Integer> held = new HashSet<>();
        // Laser swipes, one per side
        private final float[] lastX = new float[32];
        private final int[] laser = {0, 0};
        private final Runnable[] stop = { () -> setLaser(0, 0), () -> setLaser(1, 0) };

        TouchPad(Context context) {
            super(context);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(3);
            paint.setColor(0x55FFFFFF);
        }

        @Override
        protected void onDraw(Canvas c) {
            for (float[] a : areas)
                c.drawRect(a[0] * getWidth(), a[1] * getHeight(),
                           a[2] * getWidth(), a[3] * getHeight(), paint);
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
            HashSet<Integer> now = new HashSet<>();
            for (int i = 0; i < e.getPointerCount(); i++) {
                boolean lifted = action == MotionEvent.ACTION_CANCEL
                    || ((action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP)
                        && i == e.getActionIndex());
                if (lifted) continue;
                float x = e.getX(i) / getWidth(), y = e.getY(i) / getHeight();
                for (int k = 0; k < areas.length; k++) {
                    float[] a = areas[k];
                    if (x >= a[0] && x < a[2] && y >= a[1] && y < a[3]) now.add(keys[k]);
                }
                int id = e.getPointerId(i) % 32;
                boolean fresh = (action == MotionEvent.ACTION_DOWN
                    || action == MotionEvent.ACTION_POINTER_DOWN) && i == e.getActionIndex();
                // Upper half: swipe left or right to turn a laser
                if (!fresh && y >= 0.10f && y < 0.55f) {
                    float dx = x - lastX[id];
                    if (Math.abs(dx) > 0.004f) {
                        int side = x < 0.5f ? 0 : 1;
                        int left = side == 0 ? KeyEvent.KEYCODE_W : KeyEvent.KEYCODE_O;
                        int right = side == 0 ? KeyEvent.KEYCODE_E : KeyEvent.KEYCODE_P;
                        setLaser(side, dx < 0 ? left : right);
                        removeCallbacks(stop[side]);
                        postDelayed(stop[side], 80);
                        lastX[id] = x;
                    }
                } else {
                    lastX[id] = x;
                }
            }
            for (int key : held) if (!now.contains(key)) SDLActivity.onNativeKeyUp(key);
            for (int key : now) if (!held.contains(key)) SDLActivity.onNativeKeyDown(key);
            held = now;
            return true;
        }
    }
}
