package com.pax.demo;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.support.v7.app.AppCompatActivity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.ImageView;
import android.widget.Toast;

import com.pax.dal.IPrinter;
import com.pax.neptunelite.api.NeptuneLiteUser;

/** Desenhar com o dedo (cor, espessura, borracha); segurar embaixo gera a prévia e imprime. */
public class DrawActivity extends AppCompatActivity {

    private DrawView draw;
    private View groupDraw, groupPreview;
    private ImageView previewImg;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private volatile boolean busy;
    private boolean holdScheduled;
    private Runnable holdRunnable;
    private Bitmap previewBmp;

    private static final int[] COLORS = {
            0xFF000000, 0xFF1565C0, 0xFFE53935, 0xFF43A047, 0xFFFB8C00, 0xFFFDD835
    };
    private static final int[] SWATCH_IDS = {
            R.id.color0, R.id.color1, R.id.color2, R.id.color3, R.id.color4, R.id.color5
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_draw);

        draw = (DrawView) findViewById(R.id.draw_view);
        groupDraw = findViewById(R.id.group_draw);
        groupPreview = findViewById(R.id.group_draw_preview);
        previewImg = (ImageView) findViewById(R.id.draw_preview_img);

        View back = findViewById(R.id.draw_back);
        if (back != null) back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });

        for (int i = 0; i < SWATCH_IDS.length; i++) {
            final int col = COLORS[i];
            findViewById(SWATCH_IDS[i]).setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { draw.setColor(col); }
            });
        }
        findViewById(R.id.draw_thin).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { draw.setWidth(8f); }
        });
        findViewById(R.id.draw_med).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { draw.setWidth(18f); }
        });
        findViewById(R.id.draw_thick).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { draw.setWidth(30f); }
        });
        findViewById(R.id.draw_eraser).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { draw.setEraser(); }
        });
        findViewById(R.id.draw_clear).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { confirmClear(); }
        });

        // segurar a barra embaixo -> prévia
        findViewById(R.id.draw_print).setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, MotionEvent e) {
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN: schedulePrintHold(); return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL: cancelPrintHold(); return true;
                }
                return false;
            }
        });
        findViewById(R.id.draw_cancel).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { hidePreview(); }
        });
        findViewById(R.id.draw_confirm).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { doPrint(); }
        });
    }

    private void confirmClear() {
        new AlertDialog.Builder(this)
                .setMessage("Apagar tudo?")
                .setNegativeButton("Não", null)
                .setPositiveButton("Sim", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { draw.clear(); }
                })
                .show();
    }

    private void schedulePrintHold() {
        if (holdScheduled) return;
        holdScheduled = true;
        holdRunnable = new Runnable() {
            @Override public void run() { holdScheduled = false; showPreview(); }
        };
        ui.postDelayed(holdRunnable, 1500);
    }

    private void cancelPrintHold() {
        if (holdRunnable != null) ui.removeCallbacks(holdRunnable);
        holdScheduled = false;
    }

    /** Monta a prévia (como vai sair: tons de cinza, largura da impressora, cortada até o traço). */
    private void showPreview() {
        Bitmap full = draw.exportBitmap();
        if (full == null) return;
        Bitmap src = cropToContent(full);   // corta o branco (não gasta papel à toa)
        int tw = 384;
        int th = Math.max(1, (int) ((long) src.getHeight() * tw / src.getWidth()));
        if (th > 800) th = 800;
        Bitmap scaled = Bitmap.createScaledBitmap(src, tw, th, true);
        // tons de cinza para refletir a impressão
        int[] px = new int[tw * th];
        scaled.getPixels(px, 0, tw, 0, 0, tw, th);
        for (int i = 0; i < px.length; i++) {
            int c = px[i];
            int g = (int) (0.299f * ((c >> 16) & 0xFF) + 0.587f * ((c >> 8) & 0xFF) + 0.114f * (c & 0xFF));
            px[i] = 0xFF000000 | (g << 16) | (g << 8) | g;
        }
        scaled.setPixels(px, 0, tw, 0, 0, tw, th);
        if (previewBmp != null && !previewBmp.isRecycled()) previewBmp.recycle();
        previewBmp = scaled;
        previewImg.setImageBitmap(previewBmp);
        groupDraw.setVisibility(View.GONE);
        groupPreview.setVisibility(View.VISIBLE);
    }

    private void hidePreview() {
        groupPreview.setVisibility(View.GONE);
        groupDraw.setVisibility(View.VISIBLE);
    }

    /** Corta verticalmente o desenho até onde há traço (remove o branco em cima/embaixo). */
    private Bitmap cropToContent(Bitmap src) {
        int w = src.getWidth(), h = src.getHeight();
        int[] px = new int[w * h];
        src.getPixels(px, 0, w, 0, 0, w, h);
        int minY = -1, maxY = -1;
        for (int y = 0; y < h; y++) {
            boolean ink = false;
            int row = y * w;
            for (int x = 0; x < w; x++) {
                if ((px[row + x] & 0x00FFFFFF) != 0x00FFFFFF) { ink = true; break; }
            }
            if (ink) { if (minY < 0) minY = y; maxY = y; }
        }
        if (minY < 0) return src;  // nada desenhado
        int margin = Math.max(8, h / 60);
        int top = Math.max(0, minY - margin);
        int bottom = Math.min(h - 1, maxY + margin);
        int nh = bottom - top + 1;
        if (nh >= h) return src;
        return Bitmap.createBitmap(src, 0, top, w, nh);
    }

    private void doPrint() {
        if (busy) return;
        if (!getSharedPreferences("loja", MODE_PRIVATE).getBoolean("imprimir", true)) {
            Toast.makeText(this, "Impressão desligada", Toast.LENGTH_SHORT).show();
            return;
        }
        final Bitmap toPrint = previewBmp;
        if (toPrint == null) return;
        busy = true;
        new Thread(new Runnable() {
            @Override public void run() {
                String error = null;
                try {
                    IPrinter printer = NeptuneLiteUser.getInstance().getDal(getApplicationContext()).getPrinter();
                    printer.init();
                    printer.printStr("\n", null);
                    printer.printBitmap(toPrint);   // halftone (tons de cinza)
                    printer.printStr("\n\n\n", null);
                    int ret = printer.start();
                    if (ret != 0) error = "codigo " + ret;
                } catch (Throwable t) {
                    error = t.getMessage();
                }
                final String fe = error;
                ui.post(new Runnable() {
                    @Override public void run() {
                        busy = false;
                        Toast.makeText(DrawActivity.this,
                                fe == null ? "Desenho impresso!" : ("Falha: " + fe), Toast.LENGTH_SHORT).show();
                        hidePreview();  // volta pro desenho (mantém o traço)
                    }
                });
            }
        }, "PrintDraw").start();
    }

    @Override public void onBackPressed() {
        if (groupPreview.getVisibility() == View.VISIBLE) { hidePreview(); return; }
        super.onBackPressed();
    }
}
