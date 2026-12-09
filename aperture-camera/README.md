# Aperture — PRO (preview geometriyasi tuzatilgan)

Paket: com.aperture.camera · minSdk 24 · targetSdk 34 · Java 17 · 0 kutubxona

## ASOSIY TUZATISHLAR (skrinshotdagi muammolar)
1. YONBOSH PREVIEW: TextureView o'rniga SurfaceView.
   Burilishni tizim (setDisplayOrientation) to'g'ri bajaradi.
2. CHO'ZILGAN EKRAN: Cam.layout() preview o'lchamini sensor
   nisbatiga moslaydi — 4:3 fit (qora hoshiya), 16:9 fit, FULL crop.
3. UI KESILISHI: fokus quyoshchasi va boshqaruvlar ekran/preview
   ichida clamp qilinadi; pastki 172dp zona ajratilgan.
4. Zoom pill formati: butun sonlar "10" (10.0 emas).
5. Professional ikonka: 8 parrak, metall halqa, specular,
   barcha zichliklar + adaptive + monochrome + Play Store + feature.

## IMKONIYATLAR
5 rejim: TUN/PORTRET (scene-mode), FOTO, VIDEO (MediaRecorder+MediaStore),
PRO dialog: EV, WB, ISO (qurilma ochsa), nozik zoom slayderi.
5 uslub: STD/MONO/ILIQ/SOVUQ/VIN (saqlashda ColorMatrix).
Zoom pill (qurilma zoomRatios), tap-fokus + quyoshcha EV,
gorizontal daraja (akselerometr), flash off/on/auto/torch,
taymer 3/10s, seriya 3, sana muhri, old kamera oynasi,
barcha kameralar orasida almashish, galereya, ovoz tugmasi = shutter,
immersive to'liq ekran, sozlamalar bottom-sheet.

## QURISH (oldingi muvaffaqiyatli yo'l)
A) Builder: ZIP'ni yuklang. dependencies bo'sh — build tez.
B) GitHub: ZIP'ni oching (.github bilan) -> repo'ga yuklang ->
   Settings -> Actions -> Allow all -> Actions -> "APK yigish" -> Run.
   1-2 daqiqada "aperture-apk" artifact.
C) Android Studio: File -> Open -> Sync -> Build APK(s).

## IMZO
app/debug.keystore — haqiqiy kalit (androiddebugkey / android).
Gradle standart debug imzoni ham qiladi. Eski versiya ustiga
o'rnatiladi (paket bir xil bo'lsa).

## HALOL CHEKLOVLAR
- Legacy Camera API: bokeh/nightsight kengaytmalari yo'q (scene-mode).
- ISO faqat qurilma "iso-values" ochgan bo'lsa.
- 0.5x alohida kamera ID (flip aylanadi).
- Kod turli qurilmalarda sinovdan o'tkazilmagan — logcat kuzating.
