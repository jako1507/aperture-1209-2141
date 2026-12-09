package com.aperture.camera;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity implements Cam.Cb, SensorEventListener {

    private Cam cam;
    private Prefs prefs;
    private SurfaceView sv;
    private Overlay overlay;
    private ShutterBtn shutter;
    private ModeStrip strip;
    private ZoomPills pills;
    private ImageView thumb;
    private ImageButton flashBtn;
    private TextView recTimer, countdown, errView, timerPill, aspectPill, gridPill;
    private LinearLayout proRow;
    private TextView proEv, proWb, proIso;
    private View flashFx;
    private SensorManager sm;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private int accent;
    private int timerSec, timerLeft;
    private boolean audioOk, busy, camOk;
    private long recStart;
    private Uri lastUri;
    private boolean lastVideo;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        prefs = new Prefs(this);
        accent = getResources().getColor(R.color.accent);
        sm = (SensorManager) getSystemService(SENSOR_SERVICE);
        cam = new Cam(this, this);
        cam.mode = prefs.getInt(Prefs.MODE, 2);
        cam.aspect = prefs.getInt(Prefs.ASPECT, 0);
        cam.style = prefs.getInt(Prefs.STYLE, 0);
        cam.mirror = prefs.getBool(Prefs.MIRROR, true);
        cam.stamp = prefs.getBool(Prefs.STAMP, false);
        cam.accent = accent;
        timerSec = prefs.getInt(Prefs.TIMER, 0);
        buildUi();
        immersive();
        askPerms();
    }

    private int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density); }

    @SuppressWarnings("deprecation")
    private void immersive() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    @Override public void onWindowFocusChanged(boolean has) {
        super.onWindowFocusChanged(has);
        if (has) immersive();
    }

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.parseColor("#05070A"));

        FrameLayout previewBox = new FrameLayout(this);
        sv = new SurfaceView(this);
        previewBox.addView(sv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(previewBox, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        cam.attach(sv);

        overlay = new Overlay(this, accent);
        overlay.showGrid = prefs.getBool(Prefs.GRID, true);
        overlay.showLevel = prefs.getBool(Prefs.LEVEL, false);
        overlay.setL(new Overlay.L() {
            @Override public void tap(float x, float y) { cam.tapFocus(x, y); }
            @Override public void ev(float norm) { cam.setEvNorm(norm); refreshPro(); }
        });
        root.addView(overlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        View scrimT = new View(this);
        scrimT.setBackgroundResource(R.drawable.bg_scrim_top);
        FrameLayout.LayoutParams stl = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(96));
        stl.gravity = Gravity.TOP;
        root.addView(scrimT, stl);

        View scrimB = new View(this);
        scrimB.setBackgroundResource(R.drawable.bg_scrim_bot);
        FrameLayout.LayoutParams sbl = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(224));
        sbl.gravity = Gravity.BOTTOM;
        root.addView(scrimB, sbl);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(14), 0, dp(14), 0);
        flashBtn = iconBtn(R.drawable.ic_flash_off);
        flashBtn.setOnClickListener(v -> { cam.cycleFlash(); syncTop(); });
        top.addView(flashBtn);
        top.addView(space());
        timerPill = pillText(timerSec == 0 ? "0s" : timerSec + "s");
        timerPill.setOnClickListener(v -> {
            timerSec = timerSec == 0 ? 3 : timerSec == 3 ? 10 : 0;
            prefs.put(Prefs.TIMER, timerSec);
            syncTop();
        });
        top.addView(timerPill);
        top.addView(space());
        aspectPill = pillText(aspectLabel());
        aspectPill.setOnClickListener(v -> {
            cam.setAspect((cam.aspect + 1) % 3);
            prefs.put(Prefs.ASPECT, cam.aspect);
            syncTop();
        });
        top.addView(aspectPill);
        top.addView(space());
        gridPill = pillText("GRID");
        gridPill.setOnClickListener(v -> {
            overlay.showGrid = !overlay.showGrid;
            prefs.put(Prefs.GRID, overlay.showGrid);
            overlay.invalidate();
            syncTop();
        });
        top.addView(gridPill);
        top.addView(space());
        ImageButton gear = iconBtn(R.drawable.ic_gear);
        gear.setOnClickListener(v -> settingsSheet());
        top.addView(gear);
        FrameLayout.LayoutParams tl = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        tl.gravity = Gravity.TOP;
        tl.topMargin = dp(12);
        root.addView(top, tl);

        proRow = new LinearLayout(this);
        proRow.setOrientation(LinearLayout.HORIZONTAL);
        proRow.setGravity(Gravity.CENTER);
        proRow.setBackgroundColor(Color.parseColor("#B3080B0E"));
        proRow.setPadding(dp(10), dp(7), dp(10), dp(7));
        proEv = proCell(); proWb = proCell(); proIso = proCell();
        proRow.addView(proEv); proRow.addView(proWb); proRow.addView(proIso);
        proRow.setOnClickListener(v -> proDialog());
        FrameLayout.LayoutParams prl = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        prl.gravity = Gravity.BOTTOM;
        prl.bottomMargin = dp(192);
        root.addView(proRow, prl);
        proRow.setVisibility(cam.mode == 4 ? View.VISIBLE : View.GONE);

        pills = new ZoomPills(this, accent);
        pills.setL(r -> cam.setZoom(r));
        FrameLayout.LayoutParams pl = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(42));
        pl.gravity = Gravity.BOTTOM;
        pl.bottomMargin = dp(146);
        root.addView(pills, pl);

        strip = new ModeStrip(this, accent);
        strip.setIndex(cam.mode);
        strip.setL(i -> {
            cam.mode = i;
            prefs.put(Prefs.MODE, i);
            shutter.video = i == 3;
            shutter.invalidate();
            proRow.setVisibility(i == 4 ? View.VISIBLE : View.GONE);
            cam.applyMode();
            refreshPro();
            if (i == 4) proDialog();
        });
        FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(34));
        sl.gravity = Gravity.BOTTOM;
        sl.bottomMargin = dp(112);
        root.addView(strip, sl);

        FrameLayout bottom = new FrameLayout(this);
        bottom.setPadding(dp(28), 0, dp(28), dp(22));
        thumb = new ImageView(this);
        thumb.setBackgroundColor(Color.parseColor("#141A20"));
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumb.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(10));
            }
        });
        thumb.setClipToOutline(true);
        thumb.setOnClickListener(v -> startActivity(new Intent(this, GalleryActivity.class)));
        FrameLayout.LayoutParams thl = new FrameLayout.LayoutParams(dp(46), dp(46));
        thl.gravity = Gravity.START | Gravity.CENTER_VERTICAL;
        bottom.addView(thumb, thl);

        shutter = new ShutterBtn(this);
        shutter.video = cam.mode == 3;
        shutter.setOnClickListener(v -> onShutter());
        FrameLayout.LayoutParams shl = new FrameLayout.LayoutParams(dp(74), dp(74));
        shl.gravity = Gravity.CENTER;
        bottom.addView(shutter, shl);

        ImageButton flip = iconBtn(R.drawable.ic_flip);
        flip.setLayoutParams(new LinearLayout.LayoutParams(dp(46), dp(46)));
        flip.setPadding(dp(11), dp(11), dp(11), dp(11));
        flip.setOnClickListener(v -> {
            cam.nextCamera();
            toast("Kamera " + (cam.camIndex() + 1) + "/" + Cam.count());
        });
        FrameLayout.LayoutParams fl = new FrameLayout.LayoutParams(dp(46), dp(46));
        fl.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
        bottom.addView(flip, fl);

        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(106));
        bl.gravity = Gravity.BOTTOM;
        root.addView(bottom, bl);

        recTimer = new TextView(this);
        recTimer.setBackgroundResource(R.drawable.bg_rec);
        recTimer.setTextColor(Color.WHITE);
        recTimer.setTextSize(12);
        recTimer.setPadding(dp(12), dp(4), dp(12), dp(4));
        recTimer.setText("00:00");
        recTimer.setVisibility(View.GONE);
        FrameLayout.LayoutParams rl = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rl.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        rl.topMargin = dp(20);
        root.addView(recTimer, rl);

        countdown = new TextView(this);
        countdown.setTextColor(accent);
        countdown.setTextSize(84);
        countdown.setTypeface(Typeface.DEFAULT_BOLD);
        countdown.setVisibility(View.GONE);
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cl.gravity = Gravity.CENTER;
        root.addView(countdown, cl);

        flashFx = new View(this);
        flashFx.setBackgroundColor(Color.WHITE);
        flashFx.setAlpha(0f);
        root.addView(flashFx, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        errView = new TextView(this);
        errView.setText("Kamera ochilmadi.\nQayta urinish uchun bosing.");
        errView.setTextColor(Color.WHITE);
        errView.setTextSize(15);
        errView.setGravity(Gravity.CENTER);
        errView.setBackgroundColor(Color.parseColor("#E605070A"));
        errView.setVisibility(View.GONE);
        errView.setOnClickListener(v -> {
            errView.setVisibility(View.GONE);
            cam.stop();
            cam.start();
        });
        root.addView(errView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(root);
        syncTop();
        refreshPro();
    }

    private View space() {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1f));
        return v;
    }

    private ImageButton iconBtn(int icon) {
        ImageButton b = new ImageButton(this);
        b.setImageResource(icon);
        b.setBackgroundResource(R.drawable.bg_pill);
        b.setPadding(dp(8), dp(8), dp(8), dp(8));
        b.setScaleType(ImageView.ScaleType.FIT_CENTER);
        b.setLayoutParams(new LinearLayout.LayoutParams(dp(36), dp(36)));
        return b;
    }

    private TextView pillText(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(Color.WHITE);
        t.setTextSize(11);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        t.setBackgroundResource(R.drawable.bg_pill);
        t.setPadding(dp(11), dp(8), dp(11), dp(8));
        return t;
    }

    private TextView proCell() {
        TextView t = new TextView(this);
        t.setTextColor(accent);
        t.setTextSize(12);
        t.setTypeface(Typeface.MONOSPACE);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(14), 0, dp(14), 0);
        t.setLayoutParams(new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return t;
    }

    private String aspectLabel() {
        return cam.aspect == 0 ? "4:3" : cam.aspect == 1 ? "16:9" : "FULL";
    }

    private void syncTop() {
        int i = cam.flashIdx();
        flashBtn.setImageResource(i == 1 ? R.drawable.ic_flash_on
                : i == 2 ? R.drawable.ic_flash_auto
                : i == 3 ? R.drawable.ic_torch : R.drawable.ic_flash_off);
        flashBtn.setAlpha(i == 0 ? 0.7f : 1f);
        timerPill.setText(timerSec == 0 ? "0s" : timerSec + "s");
        timerPill.setTextColor(timerSec == 0 ? Color.WHITE : accent);
        aspectPill.setText(aspectLabel());
        aspectPill.setTextColor(cam.aspect == 0 ? Color.WHITE : accent);
        gridPill.setTextColor(overlay.showGrid ? accent : Color.WHITE);
    }

    private void refreshPro() {
        proEv.setText("EV " + cam.evIdx());
        List<String> wb = cam.wbList();
        proWb.setText(wb.isEmpty() ? "WB —" : "WB " + wb.get(cam.wbIdx()).toUpperCase(Locale.US));
        List<String> iso = cam.isoList();
        proIso.setText(iso.isEmpty() ? "ISO —" : "ISO " + iso.get(cam.isoIdx()));
    }

    /* ---- sozlamalar sheet ---- */
    private void settingsSheet() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundResource(R.drawable.bg_sheet);
        box.setPadding(dp(20), dp(18), dp(20), dp(22));

        TextView title = new TextView(this);
        title.setText("Sozlamalar");
        title.setTextColor(accent);
        title.setTextSize(13);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPadding(0, 0, 0, dp(12));
        box.addView(title);

        TextView styTitle = new TextView(this);
        styTitle.setText("USLUB");
        styTitle.setTextColor(Color.parseColor("#98A1AA"));
        styTitle.setTextSize(10);
        box.addView(styTitle);

        LinearLayout styRow = new LinearLayout(this);
        styRow.setPadding(0, dp(8), 0, dp(12));
        final List<TextView> chips = new ArrayList<>();
        for (int i = 0; i < Store.STYLE_NAMES.length; i++) {
            final int idx = i;
            TextView c = pillText(Store.STYLE_NAMES[i]);
            c.setTextSize(10);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(6);
            c.setLayoutParams(lp);
            c.setOnClickListener(v -> {
                cam.style = idx;
                prefs.put(Prefs.STYLE, idx);
                for (int k = 0; k < chips.size(); k++)
                    chips.get(k).setTextColor(k == idx ? accent : Color.WHITE);
                toast("Uslub: " + Store.STYLE_NAMES[idx]);
            });
            chips.add(c);
            styRow.addView(c);
        }
        chips.get(cam.style).setTextColor(accent);
        box.addView(styRow);

        addToggle(box, "To'r", prefs.getBool(Prefs.GRID, true), v -> {
            overlay.showGrid = v;
            prefs.put(Prefs.GRID, v);
            overlay.invalidate();
            syncTop();
        });
        addToggle(box, "Gorizontal daraja", prefs.getBool(Prefs.LEVEL, false), v -> {
            overlay.showLevel = v;
            prefs.put(Prefs.LEVEL, v);
            overlay.invalidate();
        });
        addToggle(box, "Old kamera oynasi", prefs.getBool(Prefs.MIRROR, true), v -> {
            cam.mirror = v;
            prefs.put(Prefs.MIRROR, v);
        });
        addToggle(box, "Sana muhri", prefs.getBool(Prefs.STAMP, false), v -> {
            cam.stamp = v;
            prefs.put(Prefs.STAMP, v);
        });
        addToggle(box, "Jonli kadr (3 seriya)", prefs.getBool(Prefs.BURST, false), v ->
                prefs.put(Prefs.BURST, v));

        Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setContentView(box);
        Window w = d.getWindow();
        if (w != null) {
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.BOTTOM);
        }
        d.show();
    }

    private interface BoolSetter { void set(boolean v); }

    @SuppressWarnings("UseSwitchCompatOrMaterialCode")
    private void addToggle(LinearLayout box, String label, boolean init, BoolSetter setter) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(7), 0, dp(7));
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(Color.WHITE);
        t.setTextSize(13.5f);
        row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Switch sw = new Switch(this);
        sw.setChecked(init);
        sw.setOnCheckedChangeListener((v, checked) -> setter.set(checked));
        row.addView(sw);
        box.addView(row);
    }

    /* ---- PRO dialog ---- */
    private void proDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundResource(R.drawable.bg_sheet);
        box.setPadding(dp(22), dp(18), dp(22), dp(16));

        TextView title = new TextView(this);
        title.setText("PRO — qo'lda boshqaruv");
        title.setTextColor(accent);
        title.setTextSize(13);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        box.addView(title);

        int evMax = Math.max(1, cam.evMax());
        final TextView evL = label("EV " + cam.evIdx());
        SeekBar ev = new SeekBar(this);
        ev.setMax(evMax * 2);
        ev.setProgress(evMax + cam.evIdx());
        ev.setOnSeekBarChangeListener(new Seek() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean u) {
                cam.setEvIdx(p - evMax);
                evL.setText("EV " + cam.evIdx());
                refreshPro();
            }
        });
        box.addView(evL); box.addView(ev);

        final List<String> wbs = cam.wbList();
        final TextView wbL = label(wbs.isEmpty() ? "WB — qo'llanmaydi" : "WB " + wbs.get(cam.wbIdx()));
        SeekBar wb = new SeekBar(this);
        wb.setMax(Math.max(1, wbs.size() - 1));
        wb.setProgress(cam.wbIdx());
        wb.setEnabled(!wbs.isEmpty());
        wb.setOnSeekBarChangeListener(new Seek() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean u) {
                cam.setWbIdx(p);
                if (!wbs.isEmpty()) wbL.setText("WB " + wbs.get(cam.wbIdx()));
                refreshPro();
            }
        });
        box.addView(wbL); box.addView(wb);

        final List<String> isos = cam.isoList();
        final TextView isoL = label(isos.isEmpty() ? "ISO — qurilma ochmagan" : "ISO " + isos.get(cam.isoIdx()));
        SeekBar iso = new SeekBar(this);
        iso.setMax(Math.max(1, isos.size() - 1));
        iso.setProgress(cam.isoIdx());
        iso.setEnabled(!isos.isEmpty());
        iso.setOnSeekBarChangeListener(new Seek() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean u) {
                cam.setIsoIdx(p);
                if (!isos.isEmpty()) isoL.setText("ISO " + isos.get(cam.isoIdx()));
                refreshPro();
            }
        });
        box.addView(isoL); box.addView(iso);

        int zMax = cam.zoomMaxIdx();
        final TextView zL = label(String.format(Locale.US, "Zoom %.1f×", cam.zoomRatioAt(cam.zoomIdx())));
        SeekBar z = new SeekBar(this);
        z.setMax(Math.max(1, zMax));
        z.setProgress(cam.zoomIdx());
        z.setEnabled(zMax > 0);
        z.setOnSeekBarChangeListener(new Seek() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean u) {
                cam.setZoomIdx(p);
                zL.setText(String.format(Locale.US, "Zoom %.1f×", cam.zoomRatioAt(cam.zoomIdx())));
            }
        });
        box.addView(zL); box.addView(z);

        Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setContentView(box);
        Window w = d.getWindow();
        if (w != null) {
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.BOTTOM);
        }
        d.setOnDismissListener(x -> refreshPro());
        d.show();
    }

    private TextView label(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(Color.WHITE);
        t.setTextSize(13);
        t.setPadding(0, dp(10), 0, 0);
        return t;
    }

    private abstract static class Seek implements SeekBar.OnSeekBarChangeListener {
        @Override public void onStartTrackingTouch(SeekBar s) { }
        @Override public void onStopTrackingTouch(SeekBar s) { }
    }

    /* ---- ruxsatlar ---- */
    private void askPerms() {
        String[] list = Build.VERSION.SDK_INT >= 33
                ? new String[]{Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO,
                    Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO}
                : Build.VERSION.SDK_INT >= 29
                ? new String[]{Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO}
                : new String[]{Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE};
        boolean all = true;
        for (String p : list)
            if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) all = false;
        if (all) { audioOk = true; grant(); }
        else requestPermissions(list, 7);
    }


    @Override public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        super.onRequestPermissionsResult(code, p, r);
        boolean camGranted = false;
        audioOk = false;
        for (int i = 0; i < p.length; i++) {
            if ("android.permission.CAMERA".equals(p[i]) && r[i] == PackageManager.PERMISSION_GRANTED)
                camGranted = true;
            if ("android.permission.RECORD_AUDIO".equals(p[i]) && r[i] == PackageManager.PERMISSION_GRANTED)
                audioOk = true;
        }
        if (camGranted) grant();
        else { toast("Kamera ruxsati kerak"); finish(); }
    }

    private void grant() { camOk = true; cam.start(); }

    /* ---- shutter ---- */
    private void onShutter() {
        if (cam.mode == 3) { toggleVideo(); return; }
        if (busy) return;
        if (timerSec > 0) runTimer();
        else capture();
    }

    private void runTimer() {
        timerLeft = timerSec;
        countdown.setVisibility(View.VISIBLE);
        countdown.setText(String.valueOf(timerLeft));
        ui.postDelayed(new Runnable() {
            @Override public void run() {
                timerLeft--;
                if (timerLeft <= 0) {
                    countdown.setVisibility(View.GONE);
                    capture();
                } else {
                    countdown.setText(String.valueOf(timerLeft));
                    ui.postDelayed(this, 1000);
                }
            }
        }, 1000);
    }

    private void capture() {
        busy = true;
        flashFx.setAlpha(0.85f);
        flashFx.animate().alpha(0f).setDuration(300).start();
        cam.takePhoto();
        if (prefs.getBool(Prefs.BURST, false)) {
            ui.postDelayed(() -> cam.takePhoto(), 350);
            ui.postDelayed(() -> cam.takePhoto(), 700);
        }
        ui.postDelayed(() -> busy = false, 800);
    }

    private void toggleVideo() {
        if (cam.recording) {
            cam.stopVideo();
            shutter.recording = false;
            shutter.invalidate();
            recTimer.setVisibility(View.GONE);
            ui.removeCallbacks(recTick);
        } else {
            cam.startVideo(audioOk);
            if (cam.recording) {
                shutter.recording = true;
                shutter.invalidate();
                recStart = System.currentTimeMillis();
                recTimer.setVisibility(View.VISIBLE);
                ui.post(recTick);
                if (!audioOk) toast("Audio ruxsati yo'q — ovozsiz yozilmoqda");
            }
        }
    }

    private final Runnable recTick = new Runnable() {
        @Override public void run() {
            recTimer.setText(Store.duration(System.currentTimeMillis() - recStart));
            ui.postDelayed(this, 500);
        }
    };

    private void refreshThumb() {
        if (lastUri == null) return;
        final Uri u = lastUri;
        final boolean v = lastVideo;
        new Thread(() -> {
            final Bitmap b = Store.thumb(this, u, v, 160);
            if (b != null) ui.post(() -> thumb.setImageBitmap(b));
        }).start();
    }

    /* ---- Cam.Cb ---- */
    @Override public void onPhoto(Uri uri) {
        lastUri = uri; lastVideo = false;
        refreshThumb();
        toast("Saqlandi");
    }

    @Override public void onVideo(Uri uri, long ms) {
        lastUri = uri; lastVideo = true;
        refreshThumb();
        toast("Video saqlandi · " + Store.duration(ms));
    }

    @Override public void onError(String msg) {
        ui.post(() -> {
            toast(msg);
            if (!cam.recording && msg != null && msg.startsWith("Kamera ochilmadi"))
                errView.setVisibility(View.VISIBLE);
        });
    }

    @Override public void onFocus(boolean ok) { }

    @Override public void onReady(List<Float> zooms) { ui.post(() -> pills.set(zooms)); }

    @Override public void onLayout(Rect preview) { ui.post(() -> overlay.setPreviewRect(preview)); }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    @Override public boolean onKeyDown(int code, KeyEvent e) {
        if (code == KeyEvent.KEYCODE_VOLUME_DOWN || code == KeyEvent.KEYCODE_VOLUME_UP) {
            onShutter();
            return true;
        }
        return super.onKeyDown(code, e);
    }

    /* ---- sensor / lifecycle ---- */
    @Override public void onSensorChanged(SensorEvent e) {
        float roll = (float) Math.toDegrees(Math.atan2(e.values[0], e.values[1]));
        overlay.setRoll(roll);
    }

    @Override public void onAccuracyChanged(Sensor s, int a) { }

    @Override protected void onResume() {
        super.onResume();
        immersive();
        if (camOk) cam.start();
        refreshThumb();
        Sensor a = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        if (a != null) sm.registerListener(this, a, SensorManager.SENSOR_DELAY_UI);
    }

    @Override protected void onPause() {
        sm.unregisterListener(this);
        if (cam.recording) toggleVideo();
        cam.stop();
        super.onPause();
    }

    @Override protected void onDestroy() {
        cam.destroy();
        super.onDestroy();
    }
}
