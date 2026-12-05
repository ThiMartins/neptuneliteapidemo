package com.pax.demo;

import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.support.v7.app.AppCompatActivity;
import android.view.View;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.TextView;
import android.widget.Toast;

import com.pax.dal.entity.EScannerType;
import com.pax.demo.modules.scanner.ScannerTester;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;

/**
 * Consultar preço: aponta a câmera para um código de barras ou QR, dá um bip de
 * supermercado e mostra um preço aleatório (R$1 a R$50) por número e por extenso.
 * O preço fica consistente por código enquanto o app está aberto (memória).
 */
public class PriceActivity extends AppCompatActivity {

    // mesmo código -> mesmo preço (só em memória; some ao fechar o app)
    private static final Map<String, Integer> PRICES = new HashMap<>();
    private static final Random RND = new Random();

    private TextView priceView, extensoView, hintView;
    private View againButton;
    private boolean scanning;
    private boolean autoStarted;  // inicia o scan só uma vez (evita loop ao voltar do PAX scan)

    private final Handler scanHandler = new Handler(Looper.getMainLooper()) {
        @Override public void handleMessage(Message msg) {
            if (msg.what == 0 && msg.obj != null) {
                onCodeRead(String.valueOf(msg.obj));
            } else if (msg.what == ScannerTester.MSG_SCAN_FINISHED) {
                scanning = false;
                if (priceView.getVisibility() != View.VISIBLE) {
                    // terminou sem ler: mostra o botão de ler outro
                    hintView.setVisibility(View.GONE);
                    againButton.setVisibility(View.VISIBLE);
                }
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_price);

        priceView = (TextView) findViewById(R.id.price_value);
        extensoView = (TextView) findViewById(R.id.price_extenso);
        hintView = (TextView) findViewById(R.id.price_hint);
        againButton = findViewById(R.id.price_again);

        View back = findViewById(R.id.price_back);
        if (back != null) back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        againButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { startScan(); }
        });
    }

    @Override protected void onResume() {
        super.onResume();
        if (!autoStarted) { autoStarted = true; startScan(); }  // só na 1ª vez
    }

    @Override protected void onDestroy() {
        try { ScannerTester.getInstance(EScannerType.REAR).close(); } catch (Throwable ignored) {}
        scanning = false;
        super.onDestroy();
    }

    private void startScan() {
        if (scanning) return;
        scanning = true;
        priceView.setVisibility(View.GONE);
        extensoView.setVisibility(View.GONE);
        againButton.setVisibility(View.GONE);
        hintView.setVisibility(View.VISIBLE);
        // leitor em thread de fundo para NÃO travar a tela
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    try { ScannerTester.getInstance(EScannerType.REAR).close(); } catch (Throwable ignored) {}
                    ScannerTester.getInstance(EScannerType.REAR).scan(scanHandler, 60000);
                } catch (final Throwable t) {
                    scanning = false;
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            hintView.setVisibility(View.GONE);
                            againButton.setVisibility(View.VISIBLE);
                            Toast.makeText(PriceActivity.this,
                                    "Não foi possível abrir a câmera: " + t.getMessage(), Toast.LENGTH_LONG).show();
                        }
                    });
                }
            }
        }, "Scan").start();
    }

    private void onCodeRead(String code) {
        scanning = false;
        // libera o leitor para a próxima leitura ficar limpa
        new Thread(new Runnable() {
            @Override public void run() { try { ScannerTester.getInstance(EScannerType.REAR).close(); } catch (Throwable ignored) {} }
        }, "ScanClose").start();
        beepSupermarket();
        int price;
        if (PRICES.containsKey(code)) {
            price = PRICES.get(code);
        } else {
            price = 1 + RND.nextInt(50);  // 1..50
            PRICES.put(code, price);
        }
        hintView.setVisibility(View.GONE);
        priceView.setText("R$ " + price + ",00");
        priceView.setVisibility(View.VISIBLE);
        extensoView.setText(extenso(price) + (price == 1 ? " real" : " reais"));
        extensoView.setVisibility(View.VISIBLE);
        againButton.setVisibility(View.VISIBLE);
    }

    /** Número por extenso de 1 a 50. */
    private String extenso(int n) {
        String[] u = {"", "um", "dois", "três", "quatro", "cinco", "seis", "sete", "oito", "nove",
                "dez", "onze", "doze", "treze", "catorze", "quinze", "dezesseis", "dezessete", "dezoito", "dezenove"};
        String[] d = {"", "", "vinte", "trinta", "quarenta", "cinquenta"};
        if (n < 20) return u[n];
        int t = n / 10, o = n % 10;
        return d[t] + (o > 0 ? " e " + u[o] : "");
    }

    /** Bip curto de leitor de supermercado (respeita o toggle de Som). */
    private void beepSupermarket() {
        if (!getSharedPreferences("loja", MODE_PRIVATE).getBoolean("som", true)) return;
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    int sr = 22050;
                    int n = (int) (0.09 * sr);
                    short[] buf = new short[n];
                    for (int i = 0; i < n; i++) {
                        double t = i / (double) sr;
                        double env = Math.min(1, (n - i) / (0.02 * sr));  // corte seco no fim
                        buf[i] = (short) (Math.sin(2 * Math.PI * 2700 * t) * env * Short.MAX_VALUE * 0.6);
                    }
                    AudioTrack tr = new AudioTrack(AudioManager.STREAM_MUSIC, sr,
                            AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT,
                            buf.length * 2, AudioTrack.MODE_STATIC);
                    tr.write(buf, 0, buf.length);
                    tr.play();
                    Thread.sleep(160);
                    try { tr.stop(); } catch (Throwable ignore) {}
                    try { tr.release(); } catch (Throwable ignore) {}
                } catch (Throwable ignored) {}
            }
        }, "BeepScan").start();
    }
}
