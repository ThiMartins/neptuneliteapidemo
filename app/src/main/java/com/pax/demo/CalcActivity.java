package com.pax.demo;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Bundle;
import android.support.v7.app.AppCompatActivity;
import android.view.View;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.TextView;

import java.text.DecimalFormat;

/**
 * Calculadora didática para criança: mostra a conta completa (ex.: 3 + 4 = 7)
 * e o resultado grande. Soma, subtração, multiplicação e divisão.
 */
public class CalcActivity extends AppCompatActivity {

    private TextView exprTv, displayTv;

    private double acc = 0;
    private String pendingOp = null;   // + - × ÷
    private String current = "0";
    private boolean freshResult = false; // último valor veio de "="

    private final DecimalFormat fmt = new DecimalFormat("#.######");

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_calc);

        exprTv = (TextView) findViewById(R.id.calc_expr);
        displayTv = (TextView) findViewById(R.id.calc_display);

        ImageButton back = (ImageButton) findViewById(R.id.calc_back);
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });

        int[] digits = {R.id.k0, R.id.k1, R.id.k2, R.id.k3, R.id.k4,
                R.id.k5, R.id.k6, R.id.k7, R.id.k8, R.id.k9};
        for (int id : digits) {
            final Button b = (Button) findViewById(id);
            b.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { onDigit(b.getText().toString()); }
            });
        }

        setOp(R.id.kadd, "+");
        setOp(R.id.ksub, "−");
        setOp(R.id.kmul, "×");
        setOp(R.id.kdiv, "÷");

        findViewById(R.id.keq).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onEquals(); }
        });
        findViewById(R.id.kclear).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onClear(); }
        });

        render();
    }

    private void setOp(int id, final String op) {
        findViewById(id).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onOperator(op); }
        });
    }

    private void onDigit(String d) {
        if (freshResult) { current = "0"; pendingOp = null; acc = 0; freshResult = false; }
        if (current.equals("0")) current = d;
        else if (current.length() < 9) current += d;
        render();
    }

    private void onOperator(String op) {
        if (pendingOp != null && !freshResult) {
            compute();
        } else {
            acc = parse(current);
        }
        pendingOp = op;
        current = "0";
        freshResult = false;
        exprTv.setText(fmt.format(acc) + " " + op);
        displayTv.setText("0");
    }

    private void onEquals() {
        if (pendingOp == null) { freshResult = true; return; }
        String left = fmt.format(acc);
        String right = current;
        String op = pendingOp;
        compute();
        exprTv.setText(left + " " + op + " " + right + " =");
        pendingOp = null;
        freshResult = true;
        render();
        playCash();
    }

    /** Som de caixa registradora "ka-ching" ao calcular. */
    private void playCash() {
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    int sr = 22050;
                    int n1 = (int) (0.12 * sr), gap = (int) (0.04 * sr), n2 = (int) (0.45 * sr);
                    short[] buf = new short[n1 + gap + n2];
                    int idx = bell(buf, 0, sr, 1318.5, n1, 10);
                    for (int i = 0; i < gap && idx < buf.length; i++) buf[idx++] = 0;
                    bell(buf, idx, sr, 1760.0, n2, 6);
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
                    Thread.sleep((long) (buf.length / (double) sr * 1000) + 150);
                    try { tr.stop(); } catch (Throwable ignore) {}
                    try { tr.release(); } catch (Throwable ignore) {}
                } catch (Throwable ignored) {}
            }
        }, "CalcCash").start();
    }

    private int bell(short[] buf, int idx, int sr, double freq, int len, double decay) {
        for (int i = 0; i < len && idx < buf.length; i++) {
            double t = i / (double) sr;
            double env = Math.exp(-decay * t);
            double s = 0.7 * Math.sin(2 * Math.PI * freq * t) + 0.3 * Math.sin(2 * Math.PI * 2 * freq * t);
            buf[idx++] = (short) (s * env * Short.MAX_VALUE * 0.95);
        }
        return idx;
    }

    private void compute() {
        double b = parse(current);
        if ("+".equals(pendingOp)) acc = acc + b;
        else if ("−".equals(pendingOp)) acc = acc - b;
        else if ("×".equals(pendingOp)) acc = acc * b;
        else if ("÷".equals(pendingOp)) acc = (b == 0) ? 0 : acc / b;
        current = fmt.format(acc);
    }

    private void onClear() {
        acc = 0; pendingOp = null; current = "0"; freshResult = false;
        exprTv.setText("");
        render();
    }

    private double parse(String s) {
        try { return Double.parseDouble(s); } catch (Exception e) { return 0; }
    }

    private void render() {
        displayTv.setText(current);
    }
}
