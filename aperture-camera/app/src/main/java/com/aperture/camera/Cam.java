package com.aperture.camera;

import android.app.Activity;
import android.graphics.Rect;
import android.hardware.Camera;
import android.media.CamcorderProfile;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.view.Gravity;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * TUZATILGAN DVIGATEL: SurfaceView + setDisplayOrientation.
 * Burilishni tizim bajaradi; cho'zilish layout() da sensor nisbatiga
 * mos o'lcham bilan yo'q qilinadi (4:3 fit / 16:9 fit / FULL crop).
 */
@SuppressWarnings("deprecation")
public final class Cam implements SurfaceHolder.Callback {

    public interface Cb {
        void onPhoto(Uri uri);
        void onVideo(Uri uri, long ms);
        void onError(String msg);
        void onFocus(boolean ok);
        void onReady(List<Float> zooms);
        void onLayout(Rect preview);
    }

    private final Activity act;
    private final Cb cb;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();

    private SurfaceView sv;
    private SurfaceHolder holder;
    private Camera cam;
    private int camId = 0;
    private Camera.Size pSize;
    private boolean surfaceReady, openWanted;
    private int dispRot = 90;
    private Rect previewRect = new Rect();

    public int aspect = 0;      // 0 = 4:3 fit, 1 = 16:9 fit, 2 = FULL crop
    public int mode = 2;        // 0 tun, 1 portret, 2 foto, 3 video, 4 pro
    public int flashIdx = 0;    // off, on, auto, torch
    public int style = 0;
    public boolean stamp = false, mirror = true;
    public int accent = 0xFFF2C14E;

    private MediaRecorder mr;
    private ParcelFileDescriptor pfd;
    private Uri pendingUri;
    private File legacyFile;
    private long recStart;
    public boolean recording;

    private int evIdx, wbIdx, isoIdx, zoomIdx;

    private static final String[] FLASH = {
            Camera.Parameters.FLASH_MODE_OFF, Camera.Parameters.FLASH_MODE_ON,
            Camera.Parameters.FLASH_MODE_AUTO, Camera.Parameters.FLASH_MODE_TORCH};

    public Cam(Activity a, Cb c) { act = a; cb = c; }

    public void attach(SurfaceView v) {
        sv = v;
        holder = v.getHolder();
        holder.addCallback(this);
    }

    public static int count() { return Camera.getNumberOfCameras(); }

    public boolean isFront() {
        Camera.CameraInfo i = new Camera.CameraInfo();
        Camera.getCameraInfo(camId, i);
        return i.facing == Camera.CameraInfo.CAMERA_FACING_FRONT;
    }

    public int camIndex() { return camId; }

    public void start() { openWanted = true; if (surfaceReady) open(); }

    public void stop() { openWanted = false; release(); }

    public void destroy() { stop(); io.shutdown(); }

    public void nextCamera() {
        int n = count();
        if (n < 2) { cb.onError("Boshqa kamera yo'q"); return; }
        boolean was = openWanted;
        release();
        camId = (camId + 1) % n;
        openWanted = was;
        if (was && surfaceReady) open();
    }

    public void setAspect(int a) {
        if (a == aspect) return;
        boolean reopen = (a == 1) != (aspect == 1);
        aspect = a;
        if (cam != null && reopen) { release(); if (surfaceReady) open(); }
        else layout();
    }

    /* ---- SurfaceHolder.Callback ---- */
    @Override public void surfaceCreated(SurfaceHolder h) {
        surfaceReady = true;
        if (openWanted) open();
    }

    @Override public void surfaceChanged(SurfaceHolder h, int f, int w, int hh) {
        if (cam == null && openWanted) open();
        else layout();
    }

    @Override public void surfaceDestroyed(SurfaceHolder h) {
        surfaceReady = false;
        release();
    }

    private int screenDeg() {
        int r = act.getWindowManager().getDefaultDisplay().getRotation();
        switch (r) {
            case Surface.ROTATION_90: return 90;
            case Surface.ROTATION_180: return 180;
            case Surface.ROTATION_270: return 270;
            default: return 0;
        }
    }

    private void open() {
        if (cam != null || !surfaceReady || sv == null) return;
        try { cam = Camera.open(camId); }
        catch (Throwable t) { cam = null; cb.onError("Kamera ochilmadi: " + t.getMessage()); return; }
        try {
            Camera.CameraInfo info = new Camera.CameraInfo();
            Camera.getCameraInfo(camId, info);
            int deg = screenDeg();
            dispRot = info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT
                    ? (360 - ((info.orientation + deg) % 360)) % 360
                    : (info.orientation - deg + 360) % 360;
            cam.setDisplayOrientation(dispRot);

            Camera.Parameters p = cam.getParameters();
            pSize = choosePreview(p);
            if (pSize != null) p.setPreviewSize(pSize.width, pSize.height);
            Camera.Size pic = choosePicture(p);
            if (pic != null) p.setPictureSize(pic.width, pic.height);

            List<String> fm = p.getSupportedFocusModes();
            if (fm != null && fm.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE))
                p.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
            else if (fm != null && fm.contains(Camera.Parameters.FOCUS_MODE_AUTO))
                p.setFocusMode(Camera.Parameters.FOCUS_MODE_AUTO);

            p.setJpegQuality(95);
            applyScene(p);
            applyFlash(p);
            cam.setParameters(p);
            cam.setPreviewDisplay(holder);
            cam.startPreview();
            layout();
            cb.onReady(zoomStops());
        } catch (Throwable t) {
            release();
            cb.onError("Kamera sozlash: " + t.getMessage());
        }
    }

    private Camera.Size choosePreview(Camera.Parameters p) {
        List<Camera.Size> list = p.getSupportedPreviewSizes();
        if (list == null || list.isEmpty()) return null;
        double target = aspect == 1 ? 16.0 / 9.0 : 4.0 / 3.0;
        Camera.Size best = null;
        double bestScore = Double.MAX_VALUE;
        for (Camera.Size s : list) {
            double ratio = (double) s.width / s.height;
            double score = Math.abs(ratio - target) * 1000 + Math.abs(s.width - 1920) / 100.0;
            if (score < bestScore) { bestScore = score; best = s; }
        }
        return best;
    }

    private Camera.Size choosePicture(Camera.Parameters p) {
        List<Camera.Size> list = p.getSupportedPictureSizes();
        if (list == null || list.isEmpty()) return null;
        double target = pSize != null ? (double) pSize.width / pSize.height : 4.0 / 3.0;
        Camera.Size best = null;
        for (Camera.Size s : list)
            if (Math.abs((double) s.width / s.height - target) < 0.03)
                if (best == null || s.width > best.width) best = s;
        if (best == null)
            for (Camera.Size s : list)
                if (best == null || s.width > best.width) best = s;
        return best;
    }

    /** ASOSIY TUZATISH: preview o'lchami sensor nisbatiga mos — cho'zilish yo'q. */
    public void layout() {
        if (sv == null || pSize == null) return;
        ViewGroup parent = (ViewGroup) sv.getParent();
        if (parent == null) return;
        int cw = parent.getWidth(), ch = parent.getHeight();
        if (cw == 0 || ch == 0) { sv.post(this::layout); return; }
        boolean swap = dispRot == 90 || dispRot == 270;
        float aw = swap ? pSize.height : pSize.width;
        float ah = swap ? pSize.width : pSize.height;
        float pa = aw / ah;
        int tw, th;
        if (aspect == 2) {
            if ((float) cw / ch < pa) { th = ch; tw = Math.round(ch * pa); }
            else { tw = cw; th = Math.round(cw / pa); }
        } else {
            if ((float) cw / ch > pa) { th = ch; tw = Math.round(ch * pa); }
            else { tw = cw; th = Math.round(cw / pa); }
        }
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) sv.getLayoutParams();
        if (lp == null) lp = new FrameLayout.LayoutParams(tw, th);
        if (lp.width != tw || lp.height != th || lp.gravity != Gravity.CENTER) {
            lp.width = tw; lp.height = th; lp.gravity = Gravity.CENTER;
            sv.setLayoutParams(lp);
        }
        previewRect = new Rect((cw - tw) / 2, (ch - th) / 2, (cw + tw) / 2, (ch + th) / 2);
        cb.onLayout(previewRect);
    }

    public Rect previewRect() { return previewRect; }

    public void release() {
        stopVideoInternal(false);
        if (cam != null) {
            try { cam.stopPreview(); } catch (Throwable ignored) { }
            try { cam.release(); } catch (Throwable ignored) { }
            cam = null;
        }
    }

    private void restartPreview() {
        if (cam != null) { try { cam.startPreview(); } catch (Throwable ignored) { } }
    }

    private Camera.Parameters params() {
        try { return cam != null ? cam.getParameters() : null; } catch (Throwable t) { return null; }
    }

    private void setParams(Camera.Parameters p) {
        try { if (cam != null && p != null) cam.setParameters(p); }
        catch (Throwable t) { cb.onError("Parametr: " + t.getMessage()); }
    }

    /* ---- zoom ---- */
    public List<Float> zoomStops() {
        List<Float> out = new ArrayList<>();
        out.add(1f);
        Camera.Parameters p = params();
        if (p != null && p.isZoomSupported()) {
            List<Integer> zr = p.getZoomRatios();
            if (zr != null && !zr.isEmpty()) {
                int max = zr.get(zr.size() - 1);
                if (max >= 200) out.add(2f);
                if (max >= 500) out.add(5f);
                if (max > 500) out.add(max / 100f);
            }
        }
        return out;
    }

    public void setZoom(float ratio) {
        if (recording) return;
        Camera.Parameters p = params();
        if (p == null || !p.isZoomSupported()) return;
        List<Integer> zr = p.getZoomRatios();
        if (zr == null || zr.isEmpty()) return;
        int want = Math.round(ratio * 100);
        int idx = 0, diff = Integer.MAX_VALUE;
        for (int i = 0; i < zr.size(); i++) {
            int d = Math.abs(zr.get(i) - want);
            if (d < diff) { diff = d; idx = i; }
        }
        zoomIdx = idx;
        p.setZoom(idx);
        setParams(p);
    }

    public int zoomMaxIdx() {
        Camera.Parameters p = params();
        return p != null && p.isZoomSupported() ? p.getMaxZoom() : 0;
    }

    public int zoomIdx() { return zoomIdx; }

    public void setZoomIdx(int i) {
        if (recording) return;
        Camera.Parameters p = params();
        if (p == null || !p.isZoomSupported()) return;
        zoomIdx = Math.max(0, Math.min(p.getMaxZoom(), i));
        p.setZoom(zoomIdx);
        setParams(p);
    }

    public float zoomRatioAt(int i) {
        Camera.Parameters p = params();
        if (p == null || !p.isZoomSupported()) return 1f;
        List<Integer> zr = p.getZoomRatios();
        if (zr == null || zr.isEmpty()) return 1f;
        return zr.get(Math.max(0, Math.min(zr.size() - 1, i))) / 100f;
    }

    /* ---- fokus / EV ---- */
    public void tapFocus(float x, float y) {
        if (cam == null || recording || previewRect.isEmpty()) return;
        Camera.Parameters p = params();
        if (p == null) return;
        try {
            float nx = (x - previewRect.left) / (float) previewRect.width();
            float ny = (y - previewRect.top) / (float) previewRect.height();
            float sx, sy;
            if (dispRot == 90) { sx = ny; sy = 1 - nx; }
            else if (dispRot == 270) { sx = 1 - ny; sy = nx; }
            else if (dispRot == 180) { sx = 1 - nx; sy = 1 - ny; }
            else { sx = nx; sy = ny; }
            int cx = (int) (sx * 2000 - 1000), cy = (int) (sy * 2000 - 1000);
            if (p.getMaxNumFocusAreas() > 0) {
                Rect r = new Rect(Math.max(-1000, cx - 130), Math.max(-1000, cy - 130),
                        Math.min(1000, cx + 130), Math.min(1000, cy + 130));
                List<Camera.Area> areas = new ArrayList<>();
                areas.add(new Camera.Area(r, 1000));
                p.setFocusAreas(areas);
                if (p.getMaxNumMeteringAreas() > 0) p.setMeteringAreas(areas);
                setParams(p);
            }
            cam.cancelAutoFocus();
            cam.autoFocus((ok, c) -> ui.post(() -> cb.onFocus(ok)));
        } catch (Throwable ignored) { }
    }

    public void setEvNorm(float norm) {
        Camera.Parameters p = params();
        if (p == null) return;
        int min = p.getMinExposureCompensation(), max = p.getMaxExposureCompensation();
        if (min == 0 && max == 0) return;
        int idx = Math.round(norm * Math.max(Math.abs(min), max));
        evIdx = Math.max(min, Math.min(max, idx));
        p.setExposureCompensation(evIdx);
        setParams(p);
    }

    public int evMax() {
        Camera.Parameters p = params();
        return p == null ? 0 : Math.max(Math.abs(p.getMinExposureCompensation()), p.getMaxExposureCompensation());
    }

    public int evIdx() { return evIdx; }

    public void setEvIdx(int i) {
        Camera.Parameters p = params();
        if (p == null) return;
        evIdx = Math.max(p.getMinExposureCompensation(), Math.min(p.getMaxExposureCompensation(), i));
        p.setExposureCompensation(evIdx);
        setParams(p);
    }

    /* ---- flash ---- */
    public int cycleFlash() {
        Camera.Parameters p = params();
        List<String> sup = p == null ? null : p.getSupportedFlashModes();
        for (int k = 0; k < 4; k++) {
            flashIdx = (flashIdx + 1) % 4;
            if (sup == null || sup.contains(FLASH[flashIdx])) break;
        }
        if (p != null) { applyFlash(p); setParams(p); }
        return flashIdx;
    }

    private void applyFlash(Camera.Parameters p) {
        List<String> sup = p.getSupportedFlashModes();
        if (sup != null && sup.contains(FLASH[flashIdx])) p.setFlashMode(FLASH[flashIdx]);
    }

    public int flashIdx() { return flashIdx; }

    /* ---- rejim / scene ---- */
    public void applyMode() {
        Camera.Parameters p = params();
        if (p == null) return;
        applyScene(p);
        setParams(p);
    }

    private void applyScene(Camera.Parameters p) {
        List<String> sc = p.getSupportedSceneModes();
        if (sc == null) return;
        String want = Camera.Parameters.SCENE_MODE_AUTO;
        if (mode == 0 && sc.contains(Camera.Parameters.SCENE_MODE_NIGHT))
            want = Camera.Parameters.SCENE_MODE_NIGHT;
        else if (mode == 1 && sc.contains(Camera.Parameters.SCENE_MODE_PORTRAIT))
            want = Camera.Parameters.SCENE_MODE_PORTRAIT;
        if (sc.contains(want)) p.setSceneMode(want);
    }

    /* ---- PRO: WB / ISO ---- */
    public List<String> wbList() {
        Camera.Parameters p = params();
        List<String> l = p == null ? null : p.getSupportedWhiteBalance();
        return l == null ? new ArrayList<>() : l;
    }

    public void setWbIdx(int i) {
        List<String> l = wbList();
        if (l.isEmpty()) return;
        wbIdx = Math.max(0, Math.min(l.size() - 1, i));
        Camera.Parameters p = params();
        if (p != null) { p.setWhiteBalance(l.get(wbIdx)); setParams(p); }
    }

    public int wbIdx() { return wbIdx; }

    public List<String> isoList() {
        List<String> out = new ArrayList<>();
        Camera.Parameters p = params();
        if (p == null) return out;
        String v = p.get("iso-values");
        if (v == null) v = p.get("iso-mode-values");
        if (v != null) for (String s : v.split(",")) out.add(s.trim());
        return out;
    }

    public void setIsoIdx(int i) {
        List<String> l = isoList();
        if (l.isEmpty()) return;
        isoIdx = Math.max(0, Math.min(l.size() - 1, i));
        Camera.Parameters p = params();
        if (p != null) { p.set("iso", l.get(isoIdx)); setParams(p); }
    }

    public int isoIdx() { return isoIdx; }

    /* ---- surat ---- */
    public void takePhoto() {
        if (cam == null || recording) { cb.onError("Kamera tayyor emas"); return; }
        try {
            Camera.Parameters p = cam.getParameters();
            Camera.CameraInfo info = new Camera.CameraInfo();
            Camera.getCameraInfo(camId, info);
            int deg = screenDeg();
            int rot = (info.orientation + deg) % 360;
            if (info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT) rot = (360 - rot) % 360;
            p.setRotation(rot);
            cam.setParameters(p);
            final boolean mir = isFront() && mirror;
            final int st = style;
            final boolean stmp = stamp;
            final int acc = accent;
            cam.takePicture(null, null, (data, camera) -> {
                restartPreview();
                io.execute(() -> {
                    Uri uri = null;
                    String err = null;
                    try { uri = Store.saveJpeg(act, data, Store.stamp("IMG_", ".jpg"), mir, st, stmp, acc); }
                    catch (Throwable t) { err = String.valueOf(t.getMessage()); }
                    final Uri u = uri;
                    final String e = err;
                    ui.post(() -> { if (u != null) cb.onPhoto(u); else cb.onError("Saqlash: " + e); });
                });
            });
        } catch (Throwable t) {
            cb.onError("Surat: " + t.getMessage());
            restartPreview();
        }
    }

    /* ---- video ---- */
    public void startVideo(boolean audio) {
        if (cam == null || recording) { cb.onError("Kamera tayyor emas"); return; }
        String name = Store.stamp("VID_", ".mp4");
        try {
            cam.unlock();
            mr = new MediaRecorder();
            mr.setCamera(cam);
            if (audio) mr.setAudioSource(MediaRecorder.AudioSource.MIC);
            mr.setVideoSource(MediaRecorder.VideoSource.CAMERA);

            CamcorderProfile prof = null;
            if (CamcorderProfile.hasProfile(camId, CamcorderProfile.QUALITY_1080P))
                prof = CamcorderProfile.get(camId, CamcorderProfile.QUALITY_1080P);
            else if (CamcorderProfile.hasProfile(camId, CamcorderProfile.QUALITY_HIGH))
                prof = CamcorderProfile.get(camId, CamcorderProfile.QUALITY_HIGH);
            else if (CamcorderProfile.hasProfile(camId, CamcorderProfile.QUALITY_720P))
                prof = CamcorderProfile.get(camId, CamcorderProfile.QUALITY_720P);
            else if (CamcorderProfile.hasProfile(camId, CamcorderProfile.QUALITY_LOW))
                prof = CamcorderProfile.get(camId, CamcorderProfile.QUALITY_LOW);
            if (prof == null) throw new IllegalStateException("Video profil topilmadi");
            if (!audio) {
                prof.fileFormat = MediaRecorder.OutputFormat.MPEG_4;
                prof.videoCodec = MediaRecorder.VideoEncoder.H264;
                prof.audioCodec = 0;
                prof.audioBitRate = 0;
                prof.audioChannels = 0;
                prof.audioSampleRate = 0;
            }
            mr.setProfile(prof);

            Camera.CameraInfo info = new Camera.CameraInfo();
            Camera.getCameraInfo(camId, info);
            int deg = screenDeg();
            int rot = (info.orientation + deg) % 360;
            if (info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT) rot = (360 - rot) % 360;
            mr.setOrientationHint(rot);
            mr.setPreviewDisplay(holder.getSurface());

            if (Build.VERSION.SDK_INT >= 29) {
                pendingUri = Store.insertVideo(act, name);
                if (pendingUri == null) throw new IllegalStateException("MediaStore rad etdi");
                pfd = Store.openFd(act, pendingUri);
                mr.setOutputFile(pfd.getFileDescriptor());
                legacyFile = null;
            } else {
                legacyFile = Store.legacyVideoFile(name);
                pendingUri = null;
                mr.setOutputFile(legacyFile.getAbsolutePath());
            }

            mr.prepare();
            mr.start();
            recording = true;
            recStart = System.currentTimeMillis();
        } catch (Throwable t) {
            stopVideoInternal(false);
            cb.onError("Video: " + t.getMessage());
        }
    }

    public void stopVideo() { stopVideoInternal(true); }

    private void stopVideoInternal(boolean report) {
        if (mr == null && !recording) { closeFd(); return; }
        long dur = System.currentTimeMillis() - recStart;
        boolean ok = true;
        String err = null;
        if (mr != null) {
            try { mr.stop(); } catch (Throwable t) { ok = false; err = String.valueOf(t.getMessage()); }
            try { mr.release(); } catch (Throwable ignored) { }
            mr = null;
        }
        recording = false;
        closeFd();
        if (cam != null) {
            try { cam.lock(); } catch (Throwable ignored) { }
            restartPreview();
        }
        Uri result = null;
        if (ok) {
            if (pendingUri != null) { Store.finalizeVideo(act, pendingUri); result = pendingUri; }
            else if (legacyFile != null) { Store.scanVideo(act, legacyFile); result = Uri.fromFile(legacyFile); }
        } else if (pendingUri != null) {
            try { act.getContentResolver().delete(pendingUri, null, null); } catch (Throwable ignored) { }
        }
        pendingUri = null;
        legacyFile = null;
        if (report) {
            final Uri u = result;
            final long d = dur;
            final String e = err;
            ui.post(() -> { if (u != null) cb.onVideo(u, d); else cb.onError("Video to'xtadi: " + e); });
        }
    }

    private void closeFd() {
        if (pfd != null) { try { pfd.close(); } catch (Throwable ignored) { } pfd = null; }
    }
}
