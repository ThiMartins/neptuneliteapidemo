package com.pax.demo;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.media.AudioTrack;
import android.media.MediaPlayer;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.support.v7.app.AppCompatActivity;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.ImageView;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import com.pax.dal.IPrinter;
import com.pax.dal.entity.EPiccRemoveMode;
import com.pax.dal.entity.EPiccType;
import com.pax.dal.entity.TrackData;

import com.pax.demo.base.DALTestActivity;
import com.pax.demo.modules.icc.IccTester;
import com.pax.demo.modules.mag.MagTester;
import com.pax.demo.modules.picc.PiccTester;

import com.pax.demo.util.Convert;
import com.pax.demo.util.Packer;
import com.pax.neptunelite.api.NeptuneLiteUser;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class ReaderActivity extends AppCompatActivity {

    private static final String TAG = "Loja";

    // UI
    private TextView tvTitle, tvStatus, tvResult;
    private ScrollView scrollView;
    private ImageView imgMascot;
    private View statusCard;
    private Button btnStart, btnDal, btnCalc, btnText, btnPhoto;
    private CheckBox cbBeep, cbPrint;

    // Toggles
    private volatile boolean beepEnabled = true;
    private volatile boolean printEnabled = true;

    // Infra
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private long lastApprovedAt = 0L;
    private volatile boolean printing = false;  // leitores pausam o DAL enquanto imprime

    // PICC flags
    private volatile boolean piccFirstLineSeen = false;
    private static final EPiccType PICC_TYPE = EPiccType.INTERNAL;

    // Handler de logs do PICC — na primeira saída do ciclo, aprova a compra
    private final Handler piccHandler = new Handler(Looper.getMainLooper()) {
        @Override public void handleMessage(android.os.Message msg) {
            if (msg == null || msg.obj == null) return;
            if (!piccFirstLineSeen) {
                piccFirstLineSeen = true;
                appendLine("PICC: aproximacao detectada");
                onCardApproved();
            }
        }
    };

    // Threads e estado
    private volatile boolean runningMag, runningIcc, runningPicc;
    private Thread thMag, thIcc, thPicc;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_reader_base);

        try { Convert.getInstance().setContext(getApplicationContext()); } catch (Throwable ignored) {}
        try { Packer.getInstance().setContext(getApplicationContext()); } catch (Throwable ignored) {}

        tvTitle  = (TextView) findViewById(R.id.tv_title);
        tvStatus = (TextView) findViewById(R.id.tv_status);
        imgMascot = (ImageView) findViewById(R.id.img_mascot);
        statusCard = findViewById(R.id.status_card);
        btnStart = (Button) findViewById(R.id.btn_start);
        btnDal   = (Button) findViewById(R.id.btn_open_dal);
        btnCalc  = (Button) findViewById(R.id.btn_calc);
        btnText  = (Button) findViewById(R.id.btn_text);
        btnPhoto = (Button) findViewById(R.id.btn_photo);
        cbBeep   = (CheckBox) findViewById(R.id.cb_beep);
        cbPrint  = (CheckBox) findViewById(R.id.cb_print);

        beepEnabled = getSharedPreferences("loja", MODE_PRIVATE).getBoolean("som", true);
        if (cbBeep != null) {
            cbBeep.setChecked(beepEnabled);
            cbBeep.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                @Override public void onCheckedChanged(CompoundButton b, boolean isChecked) {
                    beepEnabled = isChecked;
                    getSharedPreferences("loja", MODE_PRIVATE).edit().putBoolean("som", isChecked).apply();
                }
            });
        }
        printEnabled = getSharedPreferences("loja", MODE_PRIVATE).getBoolean("imprimir", true);
        if (cbPrint != null) {
            cbPrint.setChecked(printEnabled);
            cbPrint.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                @Override public void onCheckedChanged(CompoundButton b, boolean isChecked) {
                    printEnabled = isChecked;
                    getSharedPreferences("loja", MODE_PRIVATE).edit().putBoolean("imprimir", isChecked).apply();
                }
            });
        }

        if (btnStart != null) btnStart.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { if (isAnyRunning()) stopAll(); else startAll(); }
        });
        if (btnText != null) btnText.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openTextPad(); }
        });
        if (btnPhoto != null) btnPhoto.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openPhoto(); }
        });
        if (btnCalc != null) btnCalc.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openCalculator(); }
        });
        View btnPrice = findViewById(R.id.btn_price);
        if (btnPrice != null) btnPrice.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { startActivity(new Intent(ReaderActivity.this, PriceActivity.class)); } catch (Throwable ignored) {}
            }
        });
        View btnDraw = findViewById(R.id.btn_draw);
        if (btnDraw != null) btnDraw.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { startActivity(new Intent(ReaderActivity.this, DrawActivity.class)); } catch (Throwable ignored) {}
            }
        });
        // DAL escondido: toque longo no título
        if (tvTitle != null) tvTitle.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) { safeOpenDal(); return true; }
        });

        applyButtonsState();   // começa com a loja fechada
    }

    @Override protected void onPause() { super.onPause(); stopAll(); }
    @Override protected void onStop()  { super.onStop();  stopAll(); }
    @Override protected void onDestroy() {
        stopAll();
        try { mainHandler.removeCallbacksAndMessages(null); } catch (Throwable ignored) {}
        try { piccHandler.removeCallbacksAndMessages(null); } catch (Throwable ignored) {}
        super.onDestroy();
    }

    /* =========================== Estado geral =========================== */
    private boolean isAnyRunning() { return runningMag || runningIcc || runningPicc; }
    private void startAll() { appendLine("== Abrindo loja =="); startMag(); startIcc(); startPicc(); applyButtonsState(); }
    private void stopAll()  { stopMag(); stopIcc(); stopPicc(); applyButtonsState(); appendLine("== Loja fechada =="); }

    private void safeOpenDal() {
        stopAll();
        try { startActivity(new Intent(ReaderActivity.this, DALTestActivity.class)); } catch (Throwable ignored) {}
    }

    private void openTextPad() {
        try { startActivity(new Intent(ReaderActivity.this, TextPadActivity.class)); } catch (Throwable ignored) {}
    }
    private void openPhoto() {
        try { startActivity(new Intent(ReaderActivity.this, PhotoActivity.class)); } catch (Throwable ignored) {}
    }
    private void openCalculator() {
        try { startActivity(new Intent(ReaderActivity.this, CalcActivity.class)); } catch (Throwable ignored) {}
    }

    /* =========================== Status (sem log) =========================== */
    private void applyButtonsState() {
        final boolean aberto = isAnyRunning();
        mainHandler.post(new Runnable() {
            @Override public void run() {
                if (btnStart != null) {
                    btnStart.setText(aberto ? R.string.reader_start_close : R.string.reader_start_open);
                    try { btnStart.setBackgroundResource(aberto ? R.drawable.btn_berry : R.drawable.btn_grass); } catch (Throwable ignored) {}
                }
                showStatus(aberto ? getString(R.string.status_open) : getString(R.string.status_closed),
                        aberto ? R.drawable.ic_happy : R.drawable.ic_store,
                        aberto ? R.color.kid_grass_dark : R.color.kid_grey);
            }
        });
    }

    private void showStatus(final String text, final int mascotRes, final int tintColorRes) {
        mainHandler.post(new Runnable() {
            @Override public void run() {
                if (tvStatus != null) tvStatus.setText(text);
                if (imgMascot != null) {
                    imgMascot.setImageResource(mascotRes);
                    try { imgMascot.setColorFilter(getResources().getColor(tintColorRes)); } catch (Throwable ignored) {}
                }
            }
        });
    }

    private void appendLine(final String line) {
        Log.d(TAG, line);
        mainHandler.post(new Runnable() {
            @Override public void run() {
                if (tvResult == null) return;
                CharSequence prev = tvResult.getText();
                String s = (prev == null || prev.length() == 0) ? line : prev + "\n" + line;
                if (s.length() > 4000) s = s.substring(s.length() - 4000);
                tvResult.setText(s);
                if (scrollView != null) scrollView.post(new Runnable() {
                    @Override public void run() { scrollView.fullScroll(View.FOCUS_DOWN); }
                });
            }
        });
    }

    /** Chamado quando um cartão é lido (MAG/ICC/PICC). Mostra "Aprovado!", bipa e imprime um cupom. */
    private void onCardApproved() {
        long now = System.currentTimeMillis();
        if (printing || now - lastApprovedAt < 2500) return; // uma compra por vez
        lastApprovedAt = now;
        printing = true;  // leitores param de tocar no DAL enquanto imprime
        mainHandler.post(new Runnable() {
            @Override public void run() {
                appendLine(">>> CARTAO APROVADO <<<");
                showStatus(getString(R.string.status_approved), R.drawable.ic_happy, R.color.kid_grass_dark);
                showConfetti();
                if (beepEnabled) kaChing();
                blinkThenPrint();
            }
        });
    }

    /** Chuva de confete na tela ao aprovar a compra. */
    private void showConfetti() {
        try {
            final ViewGroup root = (ViewGroup) findViewById(android.R.id.content);
            if (root == null) return;
            final ConfettiView cv = new ConfettiView(this);
            root.addView(cv, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            mainHandler.postDelayed(new Runnable() {
                @Override public void run() { try { root.removeView(cv); } catch (Throwable ignored) {} }
            }, 2200);
        } catch (Throwable ignored) {}
    }

    /** View simples que anima confete caindo por ~2s. */
    static class ConfettiView extends View {
        private final List<float[]> parts = new ArrayList<>(); // x,y,vx,vy,size,rot,vrot,color
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int[] colors = {0xFFEF5350, 0xFF42A5F5, 0xFF66BB6A, 0xFFFFCA28, 0xFFAB47BC, 0xFFFF8A65};
        private long start;

        ConfettiView(Context c) { super(c); setWillNotDraw(false); }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            parts.clear();
            Random r = new Random();
            for (int i = 0; i < 90; i++) {
                parts.add(new float[]{
                        r.nextInt(Math.max(1, w)), -r.nextInt(Math.max(1, h / 2)) - 20,
                        (r.nextFloat() - 0.5f) * 7f, 7f + r.nextFloat() * 11f,
                        12f + r.nextFloat() * 16f, r.nextFloat() * 360f, (r.nextFloat() - 0.5f) * 22f,
                        r.nextInt(colors.length)
                });
            }
            start = System.currentTimeMillis();
            postInvalidateOnAnimation();
        }

        @Override protected void onDraw(Canvas c) {
            for (float[] q : parts) {
                q[0] += q[2]; q[1] += q[3]; q[5] += q[6];
                paint.setColor(colors[(int) q[7]]);
                c.save();
                c.rotate(q[5], q[0], q[1]);
                c.drawRect(q[0] - q[4] / 2, q[1] - q[4] / 3, q[0] + q[4] / 2, q[1] + q[4] / 3, paint);
                c.restore();
            }
            if (System.currentTimeMillis() - start < 2000) postInvalidateOnAnimation();
        }
    }

    /** Pisca o contorno do card da lojinha e então imprime o cupom. */
    private void blinkThenPrint() {
        blinkStep(0, 6);
    }

    private void blinkStep(final int i, final int total) {
        if (statusCard == null || i >= total) {
            if (statusCard != null) statusCard.setBackgroundResource(R.drawable.card_cream);
            if (printEnabled) {
                printReceipt();
            } else {
                printing = false;
                scheduleStatusRevert();
            }
            return;
        }
        statusCard.setBackgroundResource((i % 2 == 0) ? R.drawable.card_cream_hl : R.drawable.card_cream);
        mainHandler.postDelayed(new Runnable() {
            @Override public void run() { blinkStep(i + 1, total); }
        }, 140);
    }

    private void scheduleStatusRevert() {
        mainHandler.postDelayed(new Runnable() {
            @Override public void run() {
                if (isAnyRunning()) showStatus(getString(R.string.status_open), R.drawable.ic_happy, R.color.kid_grass_dark);
            }
        }, 1800);
    }

    /* =========================== MAG =========================== */
    private void startMag() {
        if (runningMag) return;
        try {
            MagTester.getInstance().open();
            MagTester.getInstance().reset();
            appendLine("MAG pronto");
        } catch (Exception e) { appendLine("MAG ERRO open: " + e.getMessage()); return; }
        runningMag = true;
        thMag = new Thread(new Runnable() {
            @Override public void run() {
                while (runningMag) {
                    try {
                        if (printing) { Thread.sleep(120); continue; }
                        if (MagTester.getInstance().isSwiped()) {
                            appendLine("MAG: cartao passado");
                            try { MagTester.getInstance().read(); } catch (Exception ignored) {}
                            MagTester.getInstance().reset();
                            onCardApproved();
                        }
                        Thread.sleep(100);
                    } catch (Exception ex) {
                        appendLine("MAG falha: " + ex.getMessage());
                        try { Thread.sleep(300); } catch (InterruptedException ignored) {}
                    }
                }
                try { MagTester.getInstance().close(); } catch (Exception ignored) {}
            }
        }, "MAG");
        thMag.start();
    }

    private void stopMag() {
        runningMag = false;
        if (thMag != null) { try { thMag.interrupt(); } catch (Throwable ignored) {} thMag = null; }
        try { MagTester.getInstance().close(); } catch (Throwable ignored) {}
    }

    /* =========================== ICC =========================== */
    private void startIcc() {
        if (runningIcc) return;
        runningIcc = true;
        appendLine("ICC pronto");
        thIcc = new Thread(new Runnable() {
            @Override public void run() {
                boolean sessionActive = false;
                while (runningIcc) {
                    try {
                        if (printing) { Thread.sleep(120); continue; }
                        boolean present = IccTester.getInstance().detect((byte)0);
                        if (present && !sessionActive) {
                            sessionActive = true;
                            appendLine("ICC: chip detectado");
                            try { IccTester.getInstance().init((byte)0); } catch (Exception ignored) {}
                            try { IccTester.getInstance().close((byte)0); } catch (Exception ignored) {}
                            onCardApproved();
                            waitForIccRemoval();
                            sessionActive = false;
                        }
                        Thread.sleep(200);
                    } catch (Exception ex) {
                        appendLine("ICC falha: " + ex.getMessage());
                        try { Thread.sleep(400); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); break; }
                    }
                }
                try { IccTester.getInstance().close((byte)0); } catch (Exception ignored) {}
            }
        }, "ICC");
        thIcc.start();
    }

    private void waitForIccRemoval() {
        try {
            while (runningIcc) {
                boolean stillPresent;
                try { stillPresent = IccTester.getInstance().detect((byte)0); }
                catch (Exception e) { stillPresent = true; }
                if (!stillPresent) break;
                Thread.sleep(250);
            }
        } catch (InterruptedException ie) { Thread.currentThread().interrupt(); }
    }

    private void stopIcc() {
        runningIcc = false;
        if (thIcc != null) { try { thIcc.interrupt(); } catch (Throwable ignored) {} thIcc = null; }
        try { IccTester.getInstance().close((byte)0); } catch (Throwable ignored) {}
    }

    /* =========================== PICC =========================== */
    private void startPicc() {
        if (runningPicc) return;
        piccFirstLineSeen = false;
        try { PiccTester.getInstance(PICC_TYPE).open(); appendLine("PICC pronto"); } catch (Exception e) {
            appendLine("PICC ERRO open: " + e.getMessage());
            return;
        }
        runningPicc = true;
        thPicc = new Thread(new Runnable() {
            @Override public void run() {
                while (runningPicc) {
                    try {
                        if (printing) { Thread.sleep(120); continue; }
                        PiccTester.getInstance(PICC_TYPE).detectAorBandCommand(piccHandler);
                        try { PiccTester.getInstance(PICC_TYPE).remove(EPiccRemoveMode.REMOVE, (byte)0); } catch (Exception ignore) {}
                        piccFirstLineSeen = false;
                        Thread.sleep(1000);
                    } catch (Exception ex) {
                        appendLine("PICC falha: " + ex.getMessage());
                        try { Thread.sleep(300); } catch (InterruptedException ignored) {}
                    }
                }
                try { PiccTester.getInstance(PICC_TYPE).close(); } catch (Exception ignored) {}
            }
        }, "PICC");
        thPicc.start();
    }

    private void stopPicc() {
        runningPicc = false;
        if (thPicc != null) { try { thPicc.interrupt(); } catch (Throwable ignored) {} thPicc = null; }
        try { PiccTester.getInstance(PICC_TYPE).close(); } catch (Throwable ignored) {}
        piccFirstLineSeen = false;
    }

    /* =========================== Beep =========================== */
    private void beep() {
        new Thread(new Runnable() {
            @Override public void run() {
                try { playTone(800, 250); } catch (Exception e) { Log.e(TAG, "beep: " + e.getMessage()); }
            }
        }, "Beep").start();
    }

    /** Som de caixa registradora "ka-ching" (arquivo em res/raw). */
    private void kaChing() {
        try {
            final MediaPlayer mp = MediaPlayer.create(this, R.raw.kaching);
            if (mp == null) return;
            mp.setVolume(0.55f, 0.55f);
            mp.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override public void onCompletion(MediaPlayer m) { m.release(); }
            });
            mp.start();
        } catch (Throwable t) { Log.e(TAG, "kaching: " + t.getMessage()); }
    }

    private void playTone(int freqHz, int durationMs) throws InterruptedException {
        final int sampleRate = 16000;
        final int numSamples = (int) ((durationMs / 1000.0) * sampleRate);
        final short[] buffer = new short[numSamples];
        final double twoPiF = 2 * Math.PI * freqHz;
        for (int i = 0; i < numSamples; i++) {
            double t = (double) i / sampleRate;
            buffer[i] = (short) (Math.sin(twoPiF * t) * Short.MAX_VALUE);
        }
        AudioTrack track = new AudioTrack(AudioManager.STREAM_MUSIC, sampleRate,
                AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT,
                buffer.length * 2, AudioTrack.MODE_STREAM);
        try {
            track.play();
            track.write(buffer, 0, buffer.length);
            Thread.sleep(durationMs + 50);
        } finally {
            try { track.stop(); } catch (Throwable ignore) {}
            try { track.release(); } catch (Throwable ignore) {}
        }
    }

    /* =========================== Impressão do cupom =========================== */
    private void printReceipt() {
        new Thread(new Runnable() {
            @Override public void run() {
                String err = null;
                int ret = -999;
                try {
                    IPrinter printer = NeptuneLiteUser.getInstance().getDal(getApplicationContext()).getPrinter();
                    printer.init();
                    String when = new SimpleDateFormat("dd/MM/yyyy  HH:mm", new Locale("pt", "BR")).format(new Date());
                    String header = getString(R.string.reader_receipt_header);
                    StringBuilder sb = new StringBuilder();
                    sb.append("\n     * LOJA DA BIA *\n\n");
                    sb.append("   COMPRA APROVADA!\n\n");
                    sb.append("   ").append(header).append("\n\n");
                    sb.append("   ").append(when).append("\n\n\n");
                    printer.printStr(sb.toString(), null);
                    ret = printer.start();
                } catch (Throwable t) {
                    err = (t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
                    Log.e(TAG, "print: " + err, t);
                }
                final String fErr = err; final int fRet = ret;
                mainHandler.post(new Runnable() {
                    @Override public void run() {
                        if (fErr != null) showStatus("Erro impr.: " + fErr, R.drawable.ic_store, R.color.kid_berry_dark);
                        else if (fRet != 0 && fRet != -999) showStatus("Impr. retornou " + fRet, R.drawable.ic_store, R.color.kid_berry_dark);
                    }
                });
                printing = false;
                scheduleStatusRevert();
            }
        }, "Receipt").start();
    }
}
