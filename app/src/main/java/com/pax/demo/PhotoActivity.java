package com.pax.demo;

import android.Manifest;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.hardware.Camera;
import android.os.Bundle;
import android.support.v4.app.ActivityCompat;
import android.support.v4.content.ContextCompat;
import android.support.v7.app.AppCompatActivity;
import android.view.MenuItem;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.Toast;

import com.pax.dal.IPrinter;
import com.pax.neptunelite.api.NeptuneLiteUser;

import java.util.List;

/**
 * Tira uma foto com a câmera, mostra a foto real e como vai sair na impressora
 * (preto e branco), e deixa o usuário imprimir ou tirar outra.
 * A foto fica só na memória — nada é salvo no disco.
 * Usa a API legada android.hardware.Camera (A930 roda API 25).
 */
public class PhotoActivity extends AppCompatActivity implements SurfaceHolder.Callback {

    private static final int REQ_CAMERA = 101;
    private static final int PRINTER_DOTS = 384; // largura imprimível da A930
    private static final int MAX_PRINT_HEIGHT = 640; // não desperdiçar papel

    // Preview
    private View groupPreview, groupReview;
    private SurfaceView surfaceView;
    private Button shootButton, flipButton, flashButton;
    // Review
    private ImageView imgReal, imgPrint;
    private Button printButton, retakeButton;

    private Camera camera;
    private int cameraId = Camera.CameraInfo.CAMERA_FACING_BACK;
    private boolean previewRunning;
    private boolean flashOn;
    private volatile boolean busy;

    // Imagens em memória (não salvas)
    private Bitmap realBitmap;   // foto rotacionada/escalada (cor/cinza) para visualização
    private Bitmap printBitmap;  // versão 1-bit (preto e branco) que vai para a impressora

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_photo);

        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            getSupportActionBar().setTitle(R.string.photo_title);
        }

        groupPreview = findViewById(R.id.group_preview);
        groupReview = findViewById(R.id.group_review);
        surfaceView = (SurfaceView) findViewById(R.id.photo_preview);
        shootButton = (Button) findViewById(R.id.photo_shoot);
        flipButton = (Button) findViewById(R.id.photo_flip);
        flashButton = (Button) findViewById(R.id.photo_flash);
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

        if (Camera.getNumberOfCameras() > 1) {
            flipButton.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { flipCamera(); }
            });
        } else {
            flipButton.setVisibility(View.GONE);
        }

        flashButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { toggleFlash(); }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this,
                    new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
        } else if (groupReview.getVisibility() != View.VISIBLE) {
            openCameraIfReady();
        }
    }

    @Override
    protected void onPause() {
        releaseCamera();
        super.onPause();
    }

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

    /* =========================== Estados da tela =========================== */

    private void showPreview() {
        groupReview.setVisibility(View.GONE);
        groupPreview.setVisibility(View.VISIBLE);
        recycle(realBitmap); realBitmap = null;
        recycle(printBitmap); printBitmap = null;
        imgReal.setImageBitmap(null);
        imgPrint.setImageBitmap(null);
        openCameraIfReady();
        try {
            if (camera != null && !previewRunning) { camera.startPreview(); previewRunning = true; }
        } catch (Exception ignored) {}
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
            camera.setDisplayOrientation(90);
            applyFlashParam();
            camera.setPreviewDisplay(holder);
            camera.startPreview();
            previewRunning = true;
            updateFlashButton();
        } catch (Exception e) {
            Toast.makeText(this, getString(R.string.photo_camera_error) + " " + e.getMessage(),
                    Toast.LENGTH_LONG).show();
            releaseCamera();
        }
    }

    private void releaseCamera() {
        previewRunning = false;
        if (camera != null) {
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
            Camera.Parameters p = camera.getParameters();
            List<String> modes = p.getSupportedFlashModes();
            return modes != null && modes.contains(Camera.Parameters.FLASH_MODE_TORCH);
        } catch (Exception e) {
            return false;
        }
    }

    private void toggleFlash() {
        if (camera == null) return;
        if (!cameraHasFlash()) {
            Toast.makeText(this, R.string.photo_no_flash, Toast.LENGTH_SHORT).show();
            return;
        }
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
            if (modes.contains(want)) {
                p.setFlashMode(want);
                camera.setParameters(p);
            }
        } catch (Exception ignored) {}
    }

    private void updateFlashButton() {
        boolean has = cameraHasFlash();
        flashButton.setEnabled(has);
        flashButton.setText(flashOn ? R.string.photo_flash_on : R.string.photo_flash_off);
    }

    /* =========================== Captura =========================== */

    private void takePicture() {
        if (busy || camera == null || !previewRunning) return;
        busy = true;
        shootButton.setEnabled(false);
        try {
            camera.takePicture(null, null, new Camera.PictureCallback() {
                @Override
                public void onPictureTaken(final byte[] data, Camera cam) {
                    processPicture(data);
                }
            });
        } catch (Exception e) {
            busy = false;
            shootButton.setEnabled(true);
            Toast.makeText(this, R.string.photo_camera_error, Toast.LENGTH_SHORT).show();
        }
    }

    private void processPicture(final byte[] jpeg) {
        new Thread(new Runnable() {
            @Override public void run() {
                Bitmap real = null, print = null;
                try {
                    real = decodeAndScale(jpeg);
                    print = toMonochrome(real);
                } catch (Throwable ignored) {}
                final Bitmap fReal = real, fPrint = print;
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        busy = false;
                        shootButton.setEnabled(true);
                        if (fReal == null || fPrint == null) {
                            Toast.makeText(PhotoActivity.this, R.string.photo_camera_error,
                                    Toast.LENGTH_SHORT).show();
                            showPreview();
                            return;
                        }
                        recycle(realBitmap); recycle(printBitmap);
                        realBitmap = fReal;
                        printBitmap = fPrint;
                        showReview();
                    }
                });
            }
        }, "ProcessPhoto").start();
    }

    /** Decodifica o JPEG, corrige rotação/espelho e escala para a largura da impressora. */
    private Bitmap decodeAndScale(byte[] jpeg) {
        Bitmap raw = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length);

        int rotation = (cameraId == Camera.CameraInfo.CAMERA_FACING_FRONT) ? 270 : 90;
        Matrix matrix = new Matrix();
        matrix.postRotate(rotation);
        if (cameraId == Camera.CameraInfo.CAMERA_FACING_FRONT) {
            matrix.postScale(-1, 1);
        }
        Bitmap rotated = Bitmap.createBitmap(raw, 0, 0, raw.getWidth(), raw.getHeight(), matrix, true);
        if (rotated != raw) raw.recycle();

        int targetW = PRINTER_DOTS;
        int targetH = Math.max(1, (int) ((long) rotated.getHeight() * targetW / rotated.getWidth()));
        if (targetH > MAX_PRINT_HEIGHT) targetH = MAX_PRINT_HEIGHT;
        Bitmap scaled = Bitmap.createScaledBitmap(rotated, targetW, targetH, true);
        if (scaled != rotated) rotated.recycle();
        return scaled;
    }

    /** Converte para preto e branco (1-bit) com dithering Floyd-Steinberg — igual ao que a impressora produz. */
    private Bitmap toMonochrome(Bitmap src) {
        int w = src.getWidth();
        int h = src.getHeight();
        int[] px = new int[w * h];
        src.getPixels(px, 0, w, 0, 0, w, h);

        // luminância em float para difundir o erro
        float[] lum = new float[w * h];
        for (int i = 0; i < px.length; i++) {
            int c = px[i];
            int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
            lum[i] = 0.299f * r + 0.587f * g + 0.114f * b;
        }

        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int i = y * w + x;
                float oldv = lum[i];
                float newv = oldv < 128 ? 0 : 255;
                float err = oldv - newv;
                px[i] = newv < 128 ? 0xFF000000 : 0xFFFFFFFF;
                if (x + 1 < w) lum[i + 1] += err * 7 / 16f;
                if (y + 1 < h) {
                    if (x > 0) lum[i + w - 1] += err * 3 / 16f;
                    lum[i + w] += err * 5 / 16f;
                    if (x + 1 < w) lum[i + w + 1] += err * 1 / 16f;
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
                    String header = getString(R.string.reader_receipt_header);
                    printer.printStr("\n" + header + "\n\n", null);
                    // já é 1-bit: threshold 128 imprime exatamente o preview
                    printer.printBitmapWithMonoThreshold(toPrint, 128);
                    printer.printStr("\n\n\n", null);
                    int ret = printer.start();
                    if (ret != 0) error = getString(R.string.text_pad_print_status_error, ret);
                } catch (Throwable t) {
                    error = t.getMessage();
                }
                final String finalError = error;
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        busy = false;
                        printButton.setEnabled(true);
                        retakeButton.setEnabled(true);
                        if (finalError == null) {
                            Toast.makeText(PhotoActivity.this, R.string.photo_print_success,
                                    Toast.LENGTH_SHORT).show();
                            showPreview();
                        } else {
                            Toast.makeText(PhotoActivity.this,
                                    getString(R.string.photo_print_failed) + " " + finalError,
                                    Toast.LENGTH_LONG).show();
                        }
                    }
                });
            }
        }, "PrintPhoto").start();
    }

    private void recycle(Bitmap b) {
        if (b != null && !b.isRecycled()) {
            try { b.recycle(); } catch (Exception ignored) {}
        }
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
        } catch (Exception ignored) {}
    }

    @Override public void surfaceDestroyed(SurfaceHolder holder) { releaseCamera(); }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) { finish(); return true; }
        return super.onOptionsItemSelected(item);
    }

    @Override
    public void onBackPressed() {
        if (groupReview.getVisibility() == View.VISIBLE) {
            showPreview();
            return;
        }
        super.onBackPressed();
    }
}
