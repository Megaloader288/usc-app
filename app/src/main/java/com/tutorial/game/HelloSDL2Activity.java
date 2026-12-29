package com.tutorial.game;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Bundle;
import android.os.Environment;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import org.libsdl.app.SDLActivity;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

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

    private volatile boolean preparing = false;

    // SDL calls this on its own thread, right before the game starts.
    // The game must not start until it can read and write its files.
    @Override
    protected String[] getArguments() {
        preparing = true;
        try {
            int waited = 0;
            while (!(Environment.isExternalStorageManager() && mIsResumedCalled && mHasFocus)) {
                if (!Environment.isExternalStorageManager() && mHasFocus && waited++ % 25 == 0) {
                    showMessage("Allow \"All files access\" for this game to continue");
                }
                Thread.sleep(200);
            }
            long build = getPackageManager().getPackageInfo(getPackageName(), 0).lastUpdateTime;
            try (InputStream assets = getAssets().open("usc.zip")) {
                installGameFiles(assets, new File("/sdcard"), Long.toString(build));
            }
        } catch (Exception e) {
            android.util.Log.e("usc", "Could not install game files", e);
            showMessage("Could not install game files: " + e.getMessage());
        }
        preparing = false;
        return super.getArguments();
    }

    private void showMessage(String text) {
        runOnUiThread(() -> Toast.makeText(this, text, Toast.LENGTH_LONG).show());
    }

    @Override
    protected void onDestroy() {
        // Still waiting above: there is no game loop yet that could quit
        if (preparing) System.exit(0);
        super.onDestroy();
    }

    // Copies the bundled files to where the game reads them, once per installed build.
    // A file that differs is kept as *.bak. Saved skin settings are never replaced.
    static void installGameFiles(InputStream archive, File root, String build) throws IOException {
        File marker = new File(root, ".usc/installed_build");
        File check = new File(root, "skins/Default/config-definitions.json");
        if (check.exists() && marker.exists()
                && new String(Files.readAllBytes(marker.toPath())).equals(build)) return;

        ZipInputStream zip = new ZipInputStream(archive);
        byte[] buffer = new byte[65536];
        for (ZipEntry entry; (entry = zip.getNextEntry()) != null; ) {
            String name = entry.getName();
            if (entry.isDirectory() || !name.startsWith(".usc/") || name.equals(".usc/readme.txt")
                    || name.contains("..")) continue;
            File target = new File(root, name.substring(5));
            if (target.exists() && target.getName().equals("skin.cfg")) continue;

            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            for (int n; (n = zip.read(buffer)) > 0; ) bytes.write(buffer, 0, n);
            byte[] data = bytes.toByteArray();
            if (target.exists()) {
                if (target.length() == data.length
                        && Arrays.equals(Files.readAllBytes(target.toPath()), data)) continue;
                File backup = new File(target.getPath() + ".bak");
                if (!backup.exists() && !target.renameTo(backup)) {
                    throw new IOException("Cannot back up " + target);
                }
            }
            target.getParentFile().mkdirs();
            try (FileOutputStream out = new FileOutputStream(target)) {
                out.write(data);
            }
        }
        // The game skips its own unpacking when .usc exists
        marker.getParentFile().mkdirs();
        Files.write(marker.toPath(), build.getBytes());
    }

    // On-screen controller that pretends to be a keyboard.
    static class TouchPad extends View {
        // Order: BT-A, BT-B, BT-C, BT-D, FX-L, FX-R, START, BACK
        private final String[] names = {
            "BT-A", "BT-B", "BT-C", "BT-D", "FX-L", "FX-R", "START", "BACK"
        };
        private final int[] keys = {
            KeyEvent.KEYCODE_D, KeyEvent.KEYCODE_F, KeyEvent.KEYCODE_J, KeyEvent.KEYCODE_K,
            KeyEvent.KEYCODE_C, KeyEvent.KEYCODE_M,
            KeyEvent.KEYCODE_1, KeyEvent.KEYCODE_ESCAPE
        };
        private final int[] colors = {
            0xFFFFFF, 0xFFFFFF, 0xFFFFFF, 0xFFFFFF,
            0xFF9A1F, 0xFF9A1F, 0x44E07A, 0xFF5555
        };
        // left, top, right, bottom (0 to 1 of the screen)
        private final float[][] areas = new float[8][4];
        private final float[] adjustArea = {0.82f, 0.00f, 1.00f, 0.10f};
        // Knob slider bars: VOL-L and VOL-R
        private float barTop, barBottom;
        private final float[][] bars = {{0.03f, 0.47f}, {0.53f, 0.97f}};
        private final float[] knob = {0.25f, 0.75f};

        // Adjustable settings, all in percent
        private static final String[] SETTING_NAMES = {"VISIBILITY", "BUTTON SIZE", "HEIGHT", "KNOB SIZE"};
        private static final String[] SETTING_IDS = {"opacity", "buttonSize", "lift", "knobSize"};
        private static final int[] DEFAULTS = {70, 100, 0, 100};
        private static final int[] MIN = {20, 70, -8, 70};
        private static final int[] MAX = {100, 140, 15, 150};
        private static final int[] STEP = {10, 10, 1, 10};
        private final int[] value = new int[4];
        private final SharedPreferences prefs;
        private boolean adjusting = false;
        // Panel: 2 x 2 settings, then RESET and DONE
        private static final float PANEL_LEFT = 0.04f, PANEL_TOP = 0.11f,
            PANEL_RIGHT = 0.96f, PANEL_BOTTOM = 0.47f, ROW = 0.12f;

        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private HashSet<Integer> held = new HashSet<>();
        private final float[] lastX = new float[32];
        private final int[] owner = new int[32]; // 0 or 1 = that knob, -1 = buttons, -2 = menu
        private final int[] laser = {0, 0};
        private final Runnable[] stop = { () -> setLaser(0, 0), () -> setLaser(1, 0) };

        TouchPad(Context context) {
            super(context);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setFakeBoldText(true);
            prefs = context.getSharedPreferences("touchpad", Context.MODE_PRIVATE);
            for (int i = 0; i < value.length; i++) {
                value[i] = Math.max(MIN[i], Math.min(MAX[i], prefs.getInt(SETTING_IDS[i], DEFAULTS[i])));
            }
            layoutControls();
        }

        private void layoutControls() {
            float size = value[1] / 100f;
            float bottom = 0.92f - value[2] / 100f;
            float fxTop = bottom - 0.12f * size;
            float btBottom = fxTop - 0.02f;
            float btTop = btBottom - 0.14f * size;
            barBottom = btTop - 0.06f;
            barTop = barBottom - 0.12f * value[3] / 100f;
            for (int k = 0; k < 4; k++) setArea(k, k * 0.25f, btTop, (k + 1) * 0.25f, btBottom);
            setArea(4, 0.00f, fxTop, 0.50f, bottom);
            setArea(5, 0.50f, fxTop, 1.00f, bottom);
            setArea(6, 0.38f, 0.00f, 0.62f, 0.10f);
            setArea(7, 0.00f, 0.00f, 0.18f, 0.10f);
        }

        private void setArea(int k, float left, float top, float right, float bottom) {
            areas[k][0] = left;
            areas[k][1] = top;
            areas[k][2] = right;
            areas[k][3] = bottom;
        }

        private static int alpha(int rgb, float a) {
            return (Math.round(Math.max(0, Math.min(1, a)) * 255) << 24) | (rgb & 0xFFFFFF);
        }

        // Text with a dark edge, readable on any background
        private void label(Canvas c, String text, float x, float y, float size, int color) {
            paint.setTextSize(size);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(size * 0.18f);
            paint.setColor(color & 0xFF000000);
            float base = y - (paint.ascent() + paint.descent()) / 2;
            c.drawText(text, x, base, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(color);
            c.drawText(text, x, base, paint);
        }

        // Rounded box: fill, black edge, then colored border
        private void box(Canvas c, float l, float t, float r, float b, int fill, int border) {
            float unit = Math.min(getWidth(), getHeight()) * 0.006f;
            float round = unit * 3;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(fill);
            c.drawRoundRect(l + unit, t + unit, r - unit, b - unit, round, round, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(unit * 1.8f);
            paint.setColor(alpha(0, (border >>> 24) / 255f));
            c.drawRoundRect(l + unit, t + unit, r - unit, b - unit, round, round, paint);
            paint.setStrokeWidth(unit);
            paint.setColor(border);
            c.drawRoundRect(l + unit, t + unit, r - unit, b - unit, round, round, paint);
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            float text = Math.min(w, h) * 0.05f;
            float o = value[0] / 100f;
            for (int k = 0; k < areas.length; k++) {
                float[] a = areas[k];
                boolean down = held.contains(keys[k]);
                box(c, a[0] * w, a[1] * h, a[2] * w, a[3] * h,
                    alpha(colors[k], down ? 0.55f + 0.4f * o : 0.35f * o), alpha(colors[k], o));
                label(c, names[k], (a[0] + a[2]) / 2 * w, (a[1] + a[3]) / 2 * h, text,
                    alpha(0xFFFFFF, 0.3f + 0.7f * o));
            }
            float mid = (barTop + barBottom) / 2 * h;
            float radius = (barBottom - barTop) * h * 0.42f;
            for (int side = 0; side < 2; side++) {
                int color = side == 0 ? 0x33CCFF : 0xFF3399;
                box(c, bars[side][0] * w, barTop * h, bars[side][1] * w, barBottom * h,
                    alpha(color, 0.3f * o), alpha(color, o));
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(alpha(color, 0.4f + 0.6f * o));
                c.drawCircle(knob[side] * w, mid, radius, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(radius * 0.16f);
                paint.setColor(alpha(0xFFFFFF, 0.3f + 0.7f * o));
                c.drawCircle(knob[side] * w, mid, radius, paint);
                label(c, side == 0 ? "VOL-L" : "VOL-R",
                    (bars[side][0] + bars[side][1]) / 2 * w, barTop * h - text * 0.6f, text * 0.8f,
                    alpha(0xFFFFFF, 0.3f + 0.7f * o));
            }
            // ADJUST stays clearly visible even at low visibility
            box(c, adjustArea[0] * w, adjustArea[1] * h, adjustArea[2] * w, adjustArea[3] * h,
                adjusting ? 0xEEFFD633 : 0x88000000, 0xDDFFD633);
            label(c, "ADJUST", (adjustArea[0] + adjustArea[2]) / 2 * w,
                (adjustArea[1] + adjustArea[3]) / 2 * h, text * 0.8f, 0xFFFFFFFF);
            if (adjusting) drawPanel(c, w, h, text);
        }

        private void drawPanel(Canvas c, float w, float h, float text) {
            box(c, PANEL_LEFT * w, PANEL_TOP * h, PANEL_RIGHT * w, PANEL_BOTTOM * h, 0xEE101018, 0xFFFFD633);
            float cellWidth = (PANEL_RIGHT - PANEL_LEFT) / 2;
            for (int i = 0; i < value.length; i++) {
                float left = PANEL_LEFT + (i % 2) * cellWidth;
                float top = PANEL_TOP + (i / 2) * ROW;
                float x = (left + cellWidth / 2) * w;
                float buttonWidth = cellWidth * 0.24f;
                box(c, left * w, top * h, (left + buttonWidth) * w, (top + ROW) * h, 0x55FFFFFF, 0xFFFFFFFF);
                box(c, (left + cellWidth - buttonWidth) * w, top * h, (left + cellWidth) * w, (top + ROW) * h,
                    0x55FFFFFF, 0xFFFFFFFF);
                label(c, "-", (left + buttonWidth / 2) * w, (top + ROW / 2) * h, text * 1.6f, 0xFFFFFFFF);
                label(c, "+", (left + cellWidth - buttonWidth / 2) * w, (top + ROW / 2) * h, text * 1.6f, 0xFFFFFFFF);
                label(c, SETTING_NAMES[i], x, (top + ROW * 0.3f) * h, text * 0.6f, 0xFFFFFFFF);
                String shown = i == 2 ? (value[i] > 0 ? "+" : "") + value[i] : value[i] + "%";
                label(c, shown, x, (top + ROW * 0.7f) * h, text * 0.9f, 0xFFFFD633);
            }
            float top = PANEL_TOP + 2 * ROW;
            box(c, PANEL_LEFT * w, top * h, 0.5f * w, PANEL_BOTTOM * h, 0x55FF5555, 0xFFFF5555);
            box(c, 0.5f * w, top * h, PANEL_RIGHT * w, PANEL_BOTTOM * h, 0x5544E07A, 0xFF44E07A);
            float y = (top + PANEL_BOTTOM) / 2 * h;
            label(c, "RESET", (PANEL_LEFT + 0.5f) / 2 * w, y, text, 0xFFFFFFFF);
            label(c, "DONE", (0.5f + PANEL_RIGHT) / 2 * w, y, text, 0xFFFFFFFF);
        }

        // One tap inside the adjustment panel
        private void tapPanel(float x, float y) {
            if (x < PANEL_LEFT || x >= PANEL_RIGHT || y < PANEL_TOP || y >= PANEL_BOTTOM) return;
            int row = (int) ((y - PANEL_TOP) / ROW);
            if (row >= 2) {
                if (x < 0.5f) System.arraycopy(DEFAULTS, 0, value, 0, value.length);
                else adjusting = false;
            } else {
                float cellWidth = (PANEL_RIGHT - PANEL_LEFT) / 2;
                int column = x < 0.5f ? 0 : 1;
                float inCell = (x - PANEL_LEFT - column * cellWidth) / cellWidth;
                int i = row * 2 + column;
                int direction = inCell < 0.24f ? -1 : inCell >= 0.76f ? 1 : 0;
                value[i] = Math.max(MIN[i], Math.min(MAX[i], value[i] + direction * STEP[i]));
            }
            SharedPreferences.Editor editor = prefs.edit();
            for (int i = 0; i < value.length; i++) editor.putInt(SETTING_IDS[i], value[i]);
            editor.apply();
            layoutControls();
        }

        // Let go of everything, so no key stays stuck while adjusting
        private void releaseAll() {
            for (int key : held) SDLActivity.onNativeKeyUp(key);
            held = new HashSet<>();
            for (int side = 0; side < 2; side++) {
                removeCallbacks(stop[side]);
                setLaser(side, 0);
                knob[side] = side == 0 ? 0.25f : 0.75f;
            }
            java.util.Arrays.fill(owner, -2);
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
                    boolean onAdjust = x >= adjustArea[0] && y < adjustArea[3];
                    if (onAdjust) {
                        releaseAll();
                        adjusting = !adjusting;
                        owner[id] = -2;
                    } else if (adjusting) {
                        owner[id] = -2;
                        tapPanel(x, y);
                    } else {
                        owner[id] = (y >= barTop && y < barBottom) ? (x < 0.5f ? 0 : 1) : -1;
                    }
                    lastX[id] = x;
                }
                boolean lifted = action == MotionEvent.ACTION_CANCEL
                    || ((action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP)
                        && i == e.getActionIndex());
                if (adjusting || owner[id] == -2) continue;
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
            // A finger read before ADJUST in this same event must not stay pressed
            if (adjusting) now.clear();
            for (int key : held) if (!now.contains(key)) SDLActivity.onNativeKeyUp(key);
            for (int key : now) if (!held.contains(key)) SDLActivity.onNativeKeyDown(key);
            held = now;
            invalidate();
            return true;
        }
    }
}
