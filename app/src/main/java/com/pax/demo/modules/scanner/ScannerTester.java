package com.pax.demo.modules.scanner;

import android.icu.text.ScientificNumberFormatter;
import android.os.Handler;
import android.os.Message;

import com.pax.dal.IScanner;
import com.pax.dal.IScanner.IScanListener;
import com.pax.dal.entity.EScannerType;
import com.pax.dal.entity.EUartPort;
import com.pax.dal.entity.ScanResult;
import com.pax.demo.base.DemoApp;
import com.pax.demo.util.BaseTester;

import java.io.FileOutputStream;

public class ScannerTester extends BaseTester {
    public static final int MSG_SCAN_FINISHED = 1;
    private static ScannerTester cameraTester;

    private static EScannerType scannerType;

    private IScanner scanner;

    private ScannerTester(EScannerType type) {
        ScannerTester.scannerType = type;
        logTrue(scannerType.name());
        scanner = DemoApp.getDal().getScanner(scannerType);

    }

    public static ScannerTester getInstance(EScannerType type) {
        if (cameraTester == null || type != scannerType) {
            cameraTester = new ScannerTester(type);
        }
        return cameraTester;
    }

    public void scan(final Handler handler,int timeout) {
        scanner.setPort(EUartPort.COM1);
        scanner.open();
        logTrue("open");
        try { scanner.setFlashOn(true); } catch (Throwable ignored) {}  // luz ajuda a ler
        setTimeOut(timeout);
        scanner.setContinuousTimes(1);
        scanner.setContinuousInterval(1000);
        scanner.start(new IScanListener() {

            @Override
            public void onRead(ScanResult result) {
                logTrue("read:" + result.getContent());
                Message message = Message.obtain();
                message.what = 0;
                message.obj = result.getContent();
                handler.sendMessage(message);
            }

            @Override
            public void onFinish() {
                logTrue("onFinish");
                close();
                notifyFinished(handler);
            }

            @Override
            public void onCancel() {
                logTrue("onCancel");
                close();
                notifyFinished(handler);
            }
        });

        logTrue("start");
    }

    private void notifyFinished(Handler handler) {
        if (handler == null) {
            return;
        }
        handler.sendEmptyMessage(MSG_SCAN_FINISHED);
    }

    public void close() {
        scanner.close();
        logTrue("close");
    }
    
    public void setTimeOut(int timeout){
        scanner.setTimeOut(timeout);
        logTrue("setTimeOut");
    }

}
