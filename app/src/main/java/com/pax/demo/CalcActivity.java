package com.pax.demo;

import android.media.MediaPlayer;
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

    /** Som de caixa registradora ao calcular (arquivo em res/raw). */
    private void playCash() {
        if (!getSharedPreferences("loja", MODE_PRIVATE).getBoolean("som", true)) return;
        try {
            final MediaPlayer mp = MediaPlayer.create(this, R.raw.kaching);
            if (mp == null) return;
            mp.setVolume(0.55f, 0.55f);
            mp.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override public void onCompletion(MediaPlayer m) { m.release(); }
            });
            mp.start();
        } catch (Throwable ignored) {}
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
