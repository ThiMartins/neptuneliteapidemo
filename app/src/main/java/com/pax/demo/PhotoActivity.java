package com.pax.demo;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.hardware.Camera;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.MediaScannerConnection;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.support.v4.app.ActivityCompat;
import android.support.v4.content.ContextCompat;
import android.support.v7.app.AppCompatActivity;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import com.pax.dal.IPrinter;
import com.pax.neptunelite.api.NeptuneLiteUser;

import java.io.File;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Câmera que tira foto e imprime no papel (bitmap de alta qualidade).
 * Recursos: flash, timer de 5s, modo térmico (infravermelho fake inferido da
 * imagem real), e tema de impressão (Natal 2026 / sem tema). A foto fica só na
 * memória — nada é salvo no disco.
 */
public class PhotoActivity extends AppCompatActivity implements SurfaceHolder.Callback {

    private static final int REQ_CAMERA = 101;
    private static final int PRINTER_DOTS = 384;   // largura imprimível da A930
    private static final int MAX_PRINT_HEIGHT = 1000;

    // Decorações (figurinhas / molduras)
    static final int DECOR_NONE = 0, DECOR_XMAS = 1, DECOR_HEART = 2, DECOR_STAR = 3, DECOR_BIA = 4;

    // Preview
    private View groupPreview, groupReview;
    private SurfaceView surfaceView;
    private ImageView thermalOverlay, decorOverlay;
    private TextView tempView, countdownView;
    private Button shootButton, flipButton, flashButton, thermalButton, timerButton;
    private Button[] decorButtons;
    // Review
    private ImageView imgReal, imgPrint;
    private Button printButton, retakeButton;

    private Camera camera;
    private int cameraId = Camera.CameraInfo.CAMERA_FACING_FRONT;
    private boolean previewRunning;
    private boolean flashOn;
    private boolean thermalOn;
    private int decor = DECOR_XMAS;        // Natal é o padrão
    private volatile boolean busy;
    private volatile boolean processingFrame;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private Runnable countdownRunnable;

    private Bitmap realBitmap;
    private Bitmap printBitmap;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_photo);

        groupPreview = findViewById(R.id.group_preview);
        groupReview = findViewById(R.id.group_review);
        surfaceView = (SurfaceView) findViewById(R.id.photo_preview);
        thermalOverlay = (ImageView) findViewById(R.id.photo_thermal_overlay);
        decorOverlay = (ImageView) findViewById(R.id.photo_decor_overlay);
        tempView = (TextView) findViewById(R.id.photo_temp);
        countdownView = (TextView) findViewById(R.id.photo_countdown);
        shootButton = (Button) findViewById(R.id.photo_shoot);
        flipButton = (Button) findViewById(R.id.photo_flip);
        flashButton = (Button) findViewById(R.id.photo_flash);
        thermalButton = (Button) findViewById(R.id.photo_thermal);
        timerButton = (Button) findViewById(R.id.photo_timer);
        imgReal = (ImageView) findViewById(R.id.photo_img_real);
        imgPrint = (ImageView) findViewById(R.id.photo_img_print);
        printButton = (Button) findViewById(R.id.photo_print);
        retakeButton = (Button) findViewById(R.id.photo_retake);

        surfaceView.getHolder().addCallback(this);

        shootButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { takePicture(); }
        });
        retakeButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showPreview(); }
        });
        printButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { printCurrent(); }
        });
        timerButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { startCountdown(); }
        });
        thermalButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { toggleThermal(); }
        });
        flashButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { toggleFlash(); }
        });
        if (Camera.getNumberOfCameras() > 1) {
            flipButton.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { flipCamera(); }
            });
        } else {
            flipButton.setVisibility(View.GONE);
        }

        decorButtons = new Button[] {
                (Button) findViewById(R.id.decor_none),
                (Button) findViewById(R.id.decor_xmas),
                (Button) findViewById(R.id.decor_heart),
                (Button) findViewById(R.id.decor_star),
                (Button) findViewById(R.id.decor_bia)
        };
        for (int i = 0; i < decorButtons.length; i++) {
            final int d = i;
            decorButtons[i].setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { selectDecor(d); }
            });
        }
        updateDecorButtons();
    }

    private void selectDecor(int d) {
        decor = d;
        updateDecorButtons();
        renderDecorOverlay();
    }

    private void updateDecorButtons() {
        if (decorButtons == null) return;
        for (int i = 0; i < decorButtons.length; i++) {
            if (decorButtons[i] != null) {
                decorButtons[i].setBackgroundResource(i == decor ? R.drawable.btn_sun : R.drawable.btn_grape);
            }
        }
    }

    private void renderDecorOverlay() {
        if (decorOverlay == null) return;
        final int w = decorOverlay.getWidth(), h = decorOverlay.getHeight();
        if (w == 0 || h == 0) {
            decorOverlay.post(new Runnable() { @Override public void run() { renderDecorOverlay(); } });
            return;
        }
        if (decor == DECOR_NONE) { decorOverlay.setImageDrawable(null); return; }
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        drawDecor(new android.graphics.Canvas(b), w, h, decor, false);
        decorOverlay.setImageBitmap(b);
    }

    @Override
    protected void onResume() {
        super.onResume();
        boolean cam = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED;
        boolean wr = ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE)
                == PackageManager.PERMISSION_GRANTED;
        if (!cam || !wr) {
            ActivityCompat.requestPermissions(this,
                    new String[]{Manifest.permission.CAMERA, Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_CAMERA);
        } else if (groupReview.getVisibility() != View.VISIBLE) {
            openCameraIfReady();
        }
    }

    @Override
    protected void onPause() { cancelCountdown(); releaseCamera(); super.onPause(); }

    @Override
    protected void onDestroy() {
        recycle(realBitmap); realBitmap = null;
        recycle(printBitmap); printBitmap = null;
        super.onDestroy();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_CAMERA) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                openCameraIfReady();
            } else {
                Toast.makeText(this, R.string.photo_no_permission, Toast.LENGTH_LONG).show();
                finish();
            }
        }
    }

    /* =========================== Estados =========================== */

    private void showPreview() {
        groupReview.setVisibility(View.GONE);
        groupPreview.setVisibility(View.VISIBLE);
        recycle(realBitmap); realBitmap = null;
        recycle(printBitmap); printBitmap = null;
        imgReal.setImageBitmap(null);
        imgPrint.setImageBitmap(null);
        openCameraIfReady();
        try { if (camera != null && !previewRunning) { camera.startPreview(); previewRunning = true; } } catch (Exception ignored) {}
        renderDecorOverlay();
    }

    private void showReview() {
        releaseCamera();
        imgReal.setImageBitmap(realBitmap);
        imgPrint.setImageBitmap(printBitmap);
        groupPreview.setVisibility(View.GONE);
        groupReview.setVisibility(View.VISIBLE);
    }

    /* =========================== Câmera =========================== */

    private void openCameraIfReady() {
        if (camera != null) return;
        SurfaceHolder holder = surfaceView.getHolder();
        if (holder.getSurface() == null) return;
        try {
            camera = Camera.open(cameraId);
            configureForQuality();
            camera.setDisplayOrientation(90);
            applyFlashParam();
            camera.setPreviewDisplay(holder);
            camera.startPreview();
            previewRunning = true;
            if (thermalOn) camera.setPreviewCallback(thermalCallback);
            updateFlashButton();
            updateThermalButton();
            renderDecorOverlay();
        } catch (Exception e) {
            Toast.makeText(this, getString(R.string.photo_camera_error) + " " + e.getMessage(),
                    Toast.LENGTH_LONG).show();
            releaseCamera();
        }
    }

    private void configureForQuality() {
        try {
            Camera.Parameters p = camera.getParameters();
            // maior tamanho de foto para capturar com qualidade
            List<Camera.Size> sizes = p.getSupportedPictureSizes();
            if (sizes != null && !sizes.isEmpty()) {
                Collections.sort(sizes, new Comparator<Camera.Size>() {
                    @Override public int compare(Camera.Size a, Camera.Size b) {
                        return (b.width * b.height) - (a.width * a.height);
                    }
                });
                Camera.Size best = sizes.get(0);
                p.setPictureSize(best.width, best.height);
            }
            p.setJpegQuality(100);
            List<String> focus = p.getSupportedFocusModes();
            if (focus != null && focus.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE)) {
                p.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
            }
            camera.setParameters(p);
        } catch (Exception ignored) {}
    }

    private void releaseCamera() {
        previewRunning = false;
        if (camera != null) {
            try { camera.setPreviewCallback(null); } catch (Exception ignored) {}
            try { camera.stopPreview(); } catch (Exception ignored) {}
            try { camera.release(); } catch (Exception ignored) {}
            camera = null;
        }
    }

    private void flipCamera() {
        if (busy) return;
        releaseCamera();
        cameraId = (cameraId == Camera.CameraInfo.CAMERA_FACING_BACK)
                ? Camera.CameraInfo.CAMERA_FACING_FRONT
                : Camera.CameraInfo.CAMERA_FACING_BACK;
        flashOn = false;
        openCameraIfReady();
    }

    private boolean cameraHasFlash() {
        if (camera == null) return false;
        try {
            List<String> modes = camera.getParameters().getSupportedFlashModes();
            return modes != null && modes.contains(Camera.Parameters.FLASH_MODE_TORCH);
        } catch (Exception e) { return false; }
    }

    private void toggleFlash() {
        if (camera == null) return;
        if (!cameraHasFlash()) { Toast.makeText(this, R.string.photo_no_flash, Toast.LENGTH_SHORT).show(); return; }
        flashOn = !flashOn;
        applyFlashParam();
        updateFlashButton();
    }

    private void applyFlashParam() {
        if (camera == null) return;
        try {
            Camera.Parameters p = camera.getParameters();
            List<String> modes = p.getSupportedFlashModes();
            if (modes == null) return;
            String want = flashOn ? Camera.Parameters.FLASH_MODE_TORCH : Camera.Parameters.FLASH_MODE_OFF;
            if (modes.contains(want)) { p.setFlashMode(want); camera.setParameters(p); }
        } catch (Exception ignored) {}
    }

    private void updateFlashButton() {
        flashButton.setEnabled(cameraHasFlash());
        flashButton.setText(R.string.photo_flash_label);
        flashButton.setBackgroundResource(flashOn ? R.drawable.btn_sun : R.drawable.btn_grape);
    }

    private void toggleThermal() {
        thermalOn = !thermalOn;
        if (camera != null) {
            try { camera.setPreviewCallback(thermalOn ? thermalCallback : null); } catch (Exception ignored) {}
        }
        if (!thermalOn) {
            thermalOverlay.setVisibility(View.GONE);
            tempView.setVisibility(View.GONE);
        }
        updateThermalButton();
    }

    private void updateThermalButton() {
        thermalButton.setText(R.string.photo_thermal_label);
        thermalButton.setBackgroundResource(thermalOn ? R.drawable.btn_berry : R.drawable.btn_grape);
    }

    /* =========================== Timer 5s =========================== */

    private void startCountdown() {
        if (busy || camera == null || !previewRunning) return;
        cancelCountdown();
        countdownView.setVisibility(View.VISIBLE);
        countdownRunnable = new Runnable() {
            double t = 3.5;
            @Override public void run() {
                if (t <= 0.049) {
                    countdownView.setVisibility(View.GONE);
                    takePicture();
                    return;
                }
                countdownView.setText(String.format(Locale.US, "%.1f", t));
                t -= 0.1;
                ui.postDelayed(this, 100);
            }
        };
        ui.post(countdownRunnable);
    }

    private void cancelCountdown() {
        if (countdownRunnable != null) { ui.removeCallbacks(countdownRunnable); countdownRunnable = null; }
        if (countdownView != null) countdownView.setVisibility(View.GONE);
    }

    /* =========================== Modo térmico (ao vivo) =========================== */

    private final Camera.PreviewCallback thermalCallback = new Camera.PreviewCallback() {
        @Override public void onPreviewFrame(final byte[] data, Camera cam) {
            if (!thermalOn || processingFrame || data == null) return;
            final Camera.Size sz;
            try { sz = cam.getParameters().getPreviewSize(); } catch (Exception e) { return; }
            processingFrame = true;
            new Thread(new Runnable() {
                @Override public void run() {
                    try {
                        final int[] out = new int[1];
                        final Bitmap bmp = thermalFromY(data, sz.width, sz.height, out);
                        final int temp = out[0];
                        ui.post(new Runnable() {
                            @Override public void run() {
                                if (thermalOn) {
                                    thermalOverlay.setImageBitmap(bmp);
                                    thermalOverlay.setVisibility(View.VISIBLE);
                                    tempView.setText(getString(R.string.photo_temp_fmt, temp));
                                    tempView.setVisibility(View.VISIBLE);
                                }
                                processingFrame = false;
                            }
                        });
                    } catch (Throwable t) {
                        processingFrame = false;
                    }
                }
            }, "Thermal").start();
        }
    };

    /** Constrói um bitmap térmico (retrato) a partir do plano Y do NV21 e devolve a temperatura central em out[0]. */
    private Bitmap thermalFromY(byte[] data, int w, int h, int[] outTemp) {
        int step = Math.max(1, w / 160);           // downsample p/ desempenho
        int ow = w / step, oh = h / step;
        int[] px = new int[ow * oh];
        for (int y = 0; y < oh; y++) {
            int sy = y * step;
            for (int x = 0; x < ow; x++) {
                int sx = x * step;
                int lum = data[sy * w + sx] & 0xFF;
                px[y * ow + x] = thermalColor(lum);
            }
        }
        // temperatura do centro
        int cx = w / 2, cy = h / 2, acc = 0, n = 0;
        for (int dy = -8; dy <= 8; dy += 4) for (int dx = -8; dx <= 8; dx += 4) {
            int yy = cy + dy, xx = cx + dx;
            if (yy >= 0 && yy < h && xx >= 0 && xx < w) { acc += data[yy * w + xx] & 0xFF; n++; }
        }
        outTemp[0] = lumToTemp(n > 0 ? acc / n : 128);

        Bitmap land = Bitmap.createBitmap(px, ow, oh, Bitmap.Config.ARGB_8888);
        Matrix m = new Matrix();
        m.postRotate(cameraId == Camera.CameraInfo.CAMERA_FACING_FRONT ? 270 : 90);
        if (cameraId == Camera.CameraInfo.CAMERA_FACING_FRONT) m.postScale(-1, 1);
        Bitmap rot = Bitmap.createBitmap(land, 0, 0, ow, oh, m, true);
        if (rot != land) land.recycle();
        return rot;
    }

    private int lumToTemp(int l) { return 16 + Math.round(l / 255f * 24f); } // 16..40 °C

    /** Paleta térmica: azul (frio) -> ciano -> verde -> amarelo -> vermelho (quente). */
    private int thermalColor(int l) {
        int r, g, b;
        if (l < 64)        { float t = l / 64f;        r = 0;                 g = (int)(255 * t);     b = 255; }
        else if (l < 128)  { float t = (l - 64) / 64f; r = 0;                 g = 255;                b = (int)(255 * (1 - t)); }
        else if (l < 192)  { float t = (l - 128) / 64f;r = (int)(255 * t);    g = 255;                b = 0; }
        else               { float t = (l - 192) / 63f;r = 255;               g = (int)(255 * (1 - t));b = 0; }
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    private Bitmap colorizeThermal(Bitmap src) {
        int w = src.getWidth(), h = src.getHeight();
        int[] px = new int[w * h];
        src.getPixels(px, 0, w, 0, 0, w, h);
        for (int i = 0; i < px.length; i++) {
            int c = px[i];
            int lum = (int)(0.299f*((c>>16)&0xFF) + 0.587f*((c>>8)&0xFF) + 0.114f*(c&0xFF));
            px[i] = thermalColor(lum);
        }
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        out.setPixels(px, 0, w, 0, 0, w, h);
        return out;
    }

    /* =========================== Captura =========================== */

    private void takePicture() {
        if (busy || camera == null || !previewRunning) return;
        busy = true;
        shootButton.setEnabled(false);
        if (decor == DECOR_XMAS) playHoHoHo();  // Natal: Papai Noel ao tirar a foto
        try {
            camera.takePicture(null, null, new Camera.PictureCallback() {
                @Override public void onPictureTaken(byte[] data, Camera cam) { processPicture(data); }
            });
        } catch (Exception e) {
            busy = false;
            shootButton.setEnabled(true);
            Toast.makeText(this, R.string.photo_camera_error, Toast.LENGTH_SHORT).show();
        }
    }

    private void processPicture(final byte[] jpeg) {
        final boolean thermal = thermalOn;
        final int decorNow = decor;
        new Thread(new Runnable() {
            @Override public void run() {
                Bitmap real = null, print = null;
                try {
                    Bitmap base = decodeAndScale(jpeg);
                    Bitmap photo;
                    if (thermal) { photo = colorizeThermal(base); base.recycle(); }
                    else { photo = base; }
                    if (!photo.isMutable()) {
                        Bitmap m = photo.copy(Bitmap.Config.ARGB_8888, true);
                        photo.recycle(); photo = m;
                    }
                    print = toMonochrome(photo);  // mono limpo (sem decoração)
                    // desenha a decoração: colorida na foto, preta no que vai imprimir
                    if (decorNow != DECOR_NONE) {
                        drawDecor(new Canvas(photo), photo.getWidth(), photo.getHeight(), decorNow, false);
                        drawDecor(new Canvas(print), print.getWidth(), print.getHeight(), decorNow, true);
                    }
                    real = photo;
                    saveToDcim(real);
                } catch (Throwable ignored) {}
                final Bitmap fReal = real, fPrint = print;
                ui.post(new Runnable() {
                    @Override public void run() {
                        busy = false;
                        shootButton.setEnabled(true);
                        if (fReal == null || fPrint == null) {
                            Toast.makeText(PhotoActivity.this, R.string.photo_camera_error, Toast.LENGTH_SHORT).show();
                            showPreview();
                            return;
                        }
                        recycle(realBitmap); recycle(printBitmap);
                        realBitmap = fReal; printBitmap = fPrint;
                        showReview();
                    }
                });
            }
        }, "ProcessPhoto").start();
    }

    private Bitmap decodeAndScale(byte[] jpeg) {
        Bitmap raw = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length);
        int rotation = (cameraId == Camera.CameraInfo.CAMERA_FACING_FRONT) ? 270 : 90;
        Matrix matrix = new Matrix();
        matrix.postRotate(rotation);
        if (cameraId == Camera.CameraInfo.CAMERA_FACING_FRONT) matrix.postScale(-1, 1);
        Bitmap rotated = Bitmap.createBitmap(raw, 0, 0, raw.getWidth(), raw.getHeight(), matrix, true);
        if (rotated != raw) raw.recycle();

        int targetW = PRINTER_DOTS;
        int targetH = Math.max(1, (int) ((long) rotated.getHeight() * targetW / rotated.getWidth()));
        if (targetH > MAX_PRINT_HEIGHT) targetH = MAX_PRINT_HEIGHT;
        Bitmap scaled = Bitmap.createScaledBitmap(rotated, targetW, targetH, true);
        if (scaled != rotated) rotated.recycle();
        return scaled;
    }

    /**
     * Converte para 1-bit em qualidade máxima: tons de cinza, realce de contraste
     * e Floyd-Steinberg em serpentina (alterna a direção das linhas p/ não listrar).
     */
    private Bitmap toMonochrome(Bitmap src) {
        int w = src.getWidth(), h = src.getHeight();
        int[] px = new int[w * h];
        src.getPixels(px, 0, w, 0, 0, w, h);

        final float contrast = 1.35f;  // realce — cabeças térmicas tendem a lavar
        float[] lum = new float[w * h];
        for (int i = 0; i < px.length; i++) {
            int c = px[i];
            float g = 0.299f*((c>>16)&0xFF) + 0.587f*((c>>8)&0xFF) + 0.114f*(c&0xFF);
            float v = (g - 128f) * contrast + 128f;
            if (v < 0) v = 0; else if (v > 255) v = 255;
            lum[i] = v;
        }

        for (int y = 0; y < h; y++) {
            boolean l2r = (y & 1) == 0;
            int xStart = l2r ? 0 : w - 1;
            int xEnd = l2r ? w : -1;
            int dir = l2r ? 1 : -1;
            for (int x = xStart; x != xEnd; x += dir) {
                int i = y * w + x;
                float oldv = lum[i];
                float newv = oldv < 128 ? 0 : 255;
                float err = oldv - newv;
                px[i] = newv < 128 ? 0xFF000000 : 0xFFFFFFFF;
                int fwd = x + dir;      // "frente" na direção da varredura
                int bwd = x - dir;      // "trás"
                if (fwd >= 0 && fwd < w) lum[i + dir] += err * 7 / 16f;
                if (y + 1 < h) {
                    if (bwd >= 0 && bwd < w) lum[i + w - dir] += err * 3 / 16f;
                    lum[i + w] += err * 5 / 16f;
                    if (fwd >= 0 && fwd < w) lum[i + w + dir] += err * 1 / 16f;
                }
            }
        }
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        out.setPixels(px, 0, w, 0, 0, w, h);
        return out;
    }

    /* =========================== Impressão =========================== */

    private void printCurrent() {
        if (busy || printBitmap == null) return;
        busy = true;
        printButton.setEnabled(false);
        retakeButton.setEnabled(false);
        final Bitmap toPrint = printBitmap;
        new Thread(new Runnable() {
            @Override public void run() {
                String error = null;
                try {
                    IPrinter printer = NeptuneLiteUser.getInstance()
                            .getDal(getApplicationContext()).getPrinter();
                    printer.init();
                    printer.printStr("\n", null);
                    printer.printBitmapWithMonoThreshold(toPrint, 128);
                    printer.printStr("\n\n\n", null);
                    int ret = printer.start();
                    if (ret != 0) error = getString(R.string.text_pad_print_status_error, ret);
                } catch (Throwable t) {
                    error = t.getMessage();
                }
                final String finalError = error;
                ui.post(new Runnable() {
                    @Override public void run() {
                        busy = false;
                        printButton.setEnabled(true);
                        retakeButton.setEnabled(true);
                        if (finalError == null) {
                            Toast.makeText(PhotoActivity.this, R.string.photo_print_success, Toast.LENGTH_SHORT).show();
                            showPreview();
                        } else {
                            Toast.makeText(PhotoActivity.this,
                                    getString(R.string.photo_print_failed) + " " + finalError, Toast.LENGTH_LONG).show();
                        }
                    }
                });
            }
        }, "PrintPhoto").start();
    }

    private void recycle(Bitmap b) {
        if (b != null && !b.isRecycled()) { try { b.recycle(); } catch (Exception ignored) {} }
    }

    /** Salva a foto (já com a decoração) em DCIM/LojaDaBia e registra na galeria. */
    private void saveToDcim(Bitmap bmp) {
        if (bmp == null) return;
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) return;
        try {
            File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM), "LojaDaBia");
            if (!dir.exists()) dir.mkdirs();
            final File f = new File(dir, "FOTO_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".jpg");
            FileOutputStream fos = new FileOutputStream(f);
            bmp.compress(Bitmap.CompressFormat.JPEG, 95, fos);
            fos.flush();
            fos.close();
            MediaScannerConnection.scanFile(getApplicationContext(),
                    new String[]{f.getAbsolutePath()}, new String[]{"image/jpeg"}, null);
            ui.post(new Runnable() {
                @Override public void run() {
                    Toast.makeText(PhotoActivity.this, "Salvo em DCIM/LojaDaBia", Toast.LENGTH_SHORT).show();
                }
            });
        } catch (Throwable ignored) {}
    }

    /** Som de Papai Noel "ho ho ho" sintetizado (três grunhidos graves descendentes). */
    private void playHoHoHo() {
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    int sr = 16000;
                    int burst = (int) (0.30 * sr);
                    int gap = (int) (0.12 * sr);
                    int total = (burst + gap) * 3;
                    short[] buf = new short[total];
                    int idx = 0;
                    for (int h = 0; h < 3; h++) {
                        double f0 = 190, f1 = 115; // pitch desce em cada "ho"
                        for (int i = 0; i < burst; i++) {
                            double t = i / (double) burst;
                            double f = f0 + (f1 - f0) * t;
                            double env = Math.sin(Math.PI * t); // fade suave
                            double ph = 2 * Math.PI * f * (i / (double) sr);
                            double s = 0.7 * Math.sin(ph) + 0.3 * Math.sin(2 * ph);
                            buf[idx++] = (short) (s * env * Short.MAX_VALUE * 0.95);
                        }
                        for (int i = 0; i < gap && idx < total; i++) buf[idx++] = 0;
                    }
                    AudioTrack tr = new AudioTrack(AudioManager.STREAM_MUSIC, sr,
                            AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT,
                            buf.length * 2, AudioTrack.MODE_STATIC);
                    tr.write(buf, 0, buf.length);
                    try {
                        AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
                        if (am != null) am.setStreamVolume(AudioManager.STREAM_MUSIC, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC), 0);
                    } catch (Throwable ignored) {}
                    try { tr.setStereoVolume(1.0f, 1.0f); } catch (Throwable ignored) {}
                    tr.play();
                    Thread.sleep((long) (total / (double) sr * 1000) + 200);
                    try { tr.stop(); } catch (Throwable ignore) {}
                    try { tr.release(); } catch (Throwable ignore) {}
                } catch (Throwable ignored) {}
            }
        }, "HoHoHo").start();
    }

    /* =========================== Decorações =========================== */

    private void drawDecor(Canvas c, int w, int h, int type, boolean print) {
        int main;
        switch (type) {
            case DECOR_XMAS:  main = print ? Color.BLACK : 0xFF2E7D32; break;
            case DECOR_HEART: main = print ? Color.BLACK : 0xFFD81B60; break;
            case DECOR_STAR:  main = print ? Color.BLACK : 0xFF1565C0; break;
            case DECOR_BIA:   main = print ? Color.BLACK : 0xFFF9A825; break;
            default: return;
        }
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        float sw = Math.max(4f, w * 0.028f);

        // moldura
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(sw);
        p.setColor(main);
        float in = sw;
        float rad = w * 0.06f;
        c.drawRoundRect(new RectF(in, in, w - in, h - in), rad, rad, p);

        // figurinhas nos cantos
        p.setStyle(Paint.Style.FILL);
        p.setColor(main);
        float cs = w * 0.085f;
        float m = sw + cs * 1.3f;
        float[][] corners = {{m, m}, {w - m, m}, {m, h - m}, {w - m, h - m}};
        for (int i = 0; i < 4; i++) {
            float cx = corners[i][0], cy = corners[i][1];
            switch (type) {
                case DECOR_XMAS:  if (i == 0 || i == 3) drawTree(c, cx, cy, cs, p); else drawStar(c, cx, cy, cs, p); break;
                case DECOR_HEART: drawHeart(c, cx, cy, cs, p); break;
                case DECOR_STAR:  drawStar(c, cx, cy, cs, p); break;
                case DECOR_BIA:   drawStar(c, cx, cy, cs * 0.8f, p); break;
            }
        }

        // texto / carimbo
        if (type == DECOR_XMAS) {
            drawLabel(c, w, h, new String[]{getString(R.string.photo_xmas_line1), getString(R.string.photo_xmas_line2)}, main);
        } else if (type == DECOR_BIA) {
            drawStamp(c, w, h, main);
        } else {
            drawLabel(c, w, h, new String[]{getString(R.string.decor_bia_text)}, main);
        }
    }

    private void drawLabel(Canvas c, int w, int h, String[] lines, int main) {
        Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        tp.setTypeface(Typeface.DEFAULT_BOLD);
        float ts = w * 0.065f;
        tp.setTextSize(ts);
        tp.setTextAlign(Paint.Align.CENTER);
        float pad = ts * 0.5f;
        float totalH = lines.length * ts * 1.25f + pad * 2;
        float cy = h - totalH - w * 0.04f;
        Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        bg.setColor(Color.WHITE);
        float bw = w * 0.80f;
        RectF rr = new RectF((w - bw) / 2, cy, (w + bw) / 2, cy + totalH);
        c.drawRoundRect(rr, ts * 0.4f, ts * 0.4f, bg);
        Paint ob = new Paint(Paint.ANTI_ALIAS_FLAG);
        ob.setStyle(Paint.Style.STROKE); ob.setStrokeWidth(Math.max(2f, w * 0.008f)); ob.setColor(main);
        c.drawRoundRect(rr, ts * 0.4f, ts * 0.4f, ob);
        tp.setColor(main);
        float ty = cy + pad + ts;
        for (String ln : lines) { c.drawText(ln, w / 2f, ty, tp); ty += ts * 1.25f; }
    }

    private void drawStamp(Canvas c, int w, int h, int main) {
        float r = w * 0.135f;
        float cx = w - r - w * 0.07f, cy = h - r - w * 0.07f;
        Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        bg.setColor(Color.WHITE);
        c.drawCircle(cx, cy, r, bg);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(3f, w * 0.015f)); p.setColor(main);
        c.drawCircle(cx, cy, r, p);
        c.drawCircle(cx, cy, r * 0.82f, p);
        Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        tp.setTypeface(Typeface.DEFAULT_BOLD); tp.setColor(main); tp.setTextAlign(Paint.Align.CENTER);
        tp.setTextSize(r * 0.42f);
        c.drawText(getString(R.string.decor_bia_text), cx, cy - r * 0.05f, tp);
        tp.setTextSize(r * 0.32f);
        c.drawText("2026", cx, cy + r * 0.38f, tp);
    }

    private void drawStar(Canvas c, float cx, float cy, float r, Paint p) {
        Path path = new Path();
        for (int i = 0; i < 10; i++) {
            double ang = Math.PI / 5 * i - Math.PI / 2;
            float rr = (i % 2 == 0) ? r : r * 0.45f;
            float x = cx + (float) (Math.cos(ang) * rr);
            float y = cy + (float) (Math.sin(ang) * rr);
            if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
        }
        path.close();
        c.drawPath(path, p);
    }

    private void drawHeart(Canvas c, float cx, float cy, float r, Paint p) {
        c.drawCircle(cx - r * 0.5f, cy - r * 0.2f, r * 0.55f, p);
        c.drawCircle(cx + r * 0.5f, cy - r * 0.2f, r * 0.55f, p);
        Path tri = new Path();
        tri.moveTo(cx - r * 1.02f, cy);
        tri.lineTo(cx + r * 1.02f, cy);
        tri.lineTo(cx, cy + r * 1.1f);
        tri.close();
        c.drawPath(tri, p);
    }

    private void drawTree(Canvas c, float cx, float cy, float r, Paint p) {
        Path t = new Path();
        t.moveTo(cx, cy - r);
        t.lineTo(cx - r * 0.8f, cy + r * 0.5f);
        t.lineTo(cx + r * 0.8f, cy + r * 0.5f);
        t.close();
        c.drawPath(t, p);
        c.drawRect(cx - r * 0.15f, cy + r * 0.5f, cx + r * 0.15f, cy + r * 0.85f, p);
    }

    /* =========================== SurfaceHolder =========================== */

    @Override public void surfaceCreated(SurfaceHolder holder) {
        if (groupReview.getVisibility() != View.VISIBLE) openCameraIfReady();
    }

    @Override public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        if (groupReview.getVisibility() == View.VISIBLE) return;
        if (camera == null) { openCameraIfReady(); return; }
        try { camera.stopPreview(); } catch (Exception ignored) {}
        try {
            camera.setPreviewDisplay(holder);
            camera.startPreview();
            previewRunning = true;
            if (thermalOn) camera.setPreviewCallback(thermalCallback);
        } catch (Exception ignored) {}
    }

    @Override public void surfaceDestroyed(SurfaceHolder holder) { releaseCamera(); }

    @Override
    public void onBackPressed() {
        if (groupReview.getVisibility() == View.VISIBLE) { showPreview(); return; }
        super.onBackPressed();
    }
}
