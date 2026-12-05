package com.pax.demo;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

/** Tela de pintar com o dedo: cor, espessura e borracha. */
public class DrawView extends View {

    private Bitmap bmp;
    private Canvas bmpCanvas;
    private final Path path = new Path();
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float lastX, lastY;

    private int penColor = Color.BLACK;
    private float penWidth = 10f;
    private boolean eraser = false;

    public DrawView(Context c, AttributeSet a) {
        super(c, a);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        applyStroke();
    }

    private void applyStroke() {
        stroke.setColor(eraser ? Color.WHITE : penColor);
        stroke.setStrokeWidth(eraser ? Math.max(48f, penWidth * 4f) : penWidth);
    }

    public void setColor(int col) { eraser = false; penColor = col; applyStroke(); }
    public void setWidth(float w) { penWidth = w; applyStroke(); }
    public void setEraser() { eraser = true; applyStroke(); }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        Bitmap nb = Bitmap.createBitmap(Math.max(1, w), Math.max(1, h), Bitmap.Config.ARGB_8888);
        Canvas nc = new Canvas(nb);
        nc.drawColor(Color.WHITE);
        if (bmp != null) nc.drawBitmap(bmp, 0, 0, null);
        bmp = nb;
        bmpCanvas = nc;
    }

    @Override protected void onDraw(Canvas c) {
        if (bmp != null) c.drawBitmap(bmp, 0, 0, null);
        c.drawPath(path, stroke);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX(), y = e.getY();
        switch (e.getAction()) {
            case MotionEvent.ACTION_DOWN:
                path.reset(); path.moveTo(x, y); lastX = x; lastY = y; invalidate(); return true;
            case MotionEvent.ACTION_MOVE:
                path.quadTo(lastX, lastY, (x + lastX) / 2, (y + lastY) / 2);
                lastX = x; lastY = y; invalidate(); return true;
            case MotionEvent.ACTION_UP:
                if (bmpCanvas != null) bmpCanvas.drawPath(path, stroke);
                path.reset(); invalidate(); return true;
        }
        return super.onTouchEvent(e);
    }

    public void clear() {
        if (bmpCanvas != null) bmpCanvas.drawColor(Color.WHITE);
        path.reset();
        invalidate();
    }

    public Bitmap exportBitmap() {
        if (bmp == null) return null;
        if (bmpCanvas != null) bmpCanvas.drawPath(path, stroke);
        return bmp;
    }
}
