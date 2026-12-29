package com.sqube.formready;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/** A picture with a frame around the part that is used. The corners change the frame, the middle moves it. */
final class CropView extends View {
    private final Bitmap picture;
    /** The frame, as shares of the sides of the picture. The page keeps it. */
    private final RectF part;
    private final RectF place = new RectF(); // where the picture is on the screen
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private float shape; // width by height in pixels, 0 when free
    private int held; // 0 nothing, 1 the middle, 2 a corner
    private float fromX, fromY, fixedX, fixedY;

    CropView(Context c, Bitmap picture, RectF part) {
        super(c);
        this.picture = picture;
        this.part = part;
    }

    /** The whole picture, or the largest frame of this shape in the middle of the old one. */
    void shape(float wanted) {
        shape = wanted;
        if (wanted > 0) {
            float bw = picture.getWidth(), bh = picture.getHeight(), w = part.width() * bw, h = part.height() * bh;
            if (Math.abs(w / h / wanted - 1) > 0.004) {
                float area = (float) Math.sqrt(w * h * wanted); // about as large as before
                w = Math.min(Math.min(Math.max(area, Math.min(w, h * wanted)), bw), bh * wanted);
                h = w / wanted;
                float x = Math.max(0, Math.min(bw - w, part.centerX() * bw - w / 2)), y = Math.max(0, Math.min(bh - h, part.centerY() * bh - h / 2));
                part.set(x / bw, y / bh, (x + w) / bw, (y + h) / bh);
            }
        }
        invalidate();
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        float edge = dp(14), by = Math.min((w - 2 * edge) / picture.getWidth(), (h - 2 * edge) / picture.getHeight());
        float pw = picture.getWidth() * by, ph = picture.getHeight() * by;
        place.set((w - pw) / 2, (h - ph) / 2, (w + pw) / 2, (h + ph) / 2);
    }

    private RectF frame() {
        return new RectF(place.left + part.left * place.width(), place.top + part.top * place.height(), place.left + part.right * place.width(), place.top + part.bottom * place.height());
    }

    @Override protected void onDraw(Canvas c) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF000000);
        c.drawBitmap(picture, null, place, paint);
        RectF f = frame();
        paint.setColor(0x99000000);
        c.drawRect(place.left, place.top, place.right, f.top, paint);
        c.drawRect(place.left, f.bottom, place.right, place.bottom, paint);
        c.drawRect(place.left, f.top, f.left, f.bottom, paint);
        c.drawRect(f.right, f.top, place.right, f.bottom, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(0x66FFFFFF);
        paint.setStrokeWidth(dp(1));
        for (int i = 1; i < 3; i++) {
            float x = f.left + f.width() * i / 3, y = f.top + f.height() * i / 3;
            c.drawLine(x, f.top, x, f.bottom, paint);
            c.drawLine(f.left, y, f.right, y, paint);
        }
        paint.setColor(0xFFFFFFFF);
        paint.setStrokeWidth(dp(2));
        c.drawRect(f, paint);
        paint.setStyle(Paint.Style.FILL);
        for (int i = 0; i < 4; i++) {
            float x = i % 2 == 0 ? f.left : f.right, y = i < 2 ? f.top : f.bottom;
            paint.setColor(0xFFFFFFFF);
            c.drawCircle(x, y, dp(9), paint);
            paint.setColor(0xFF0A6464);
            c.drawCircle(x, y, dp(6.5f), paint);
        }
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX(), y = e.getY();
        RectF f = frame();
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            float cx = Math.abs(x - f.left) < Math.abs(x - f.right) ? f.left : f.right, cy = Math.abs(y - f.top) < Math.abs(y - f.bottom) ? f.top : f.bottom;
            held = Math.hypot(x - cx, y - cy) < dp(34) ? 2 : f.contains(x, y) ? 1 : 0;
            if (held == 0) return false; // so that the page can be moved here
            fixedX = cx == f.left ? f.right : f.left;
            fixedY = cy == f.top ? f.bottom : f.top;
            fromX = held == 2 ? x - cx : x;
            fromY = held == 2 ? y - cy : y;
            getParent().requestDisallowInterceptTouchEvent(true);
        } else if (e.getActionMasked() == MotionEvent.ACTION_MOVE && held == 1) {
            float mx = Math.max(place.left - f.left, Math.min(place.right - f.right, x - fromX)), my = Math.max(place.top - f.top, Math.min(place.bottom - f.bottom, y - fromY));
            f.offset(mx, my);
            fromX = x;
            fromY = y;
            keep(f);
        } else if (e.getActionMasked() == MotionEvent.ACTION_MOVE && held == 2) {
            x = Math.max(place.left, Math.min(place.right, x - fromX));
            y = Math.max(place.top, Math.min(place.bottom, y - fromY));
            boolean right = x >= fixedX, low = y >= fixedY;
            float roomX = right ? place.right - fixedX : fixedX - place.left, roomY = low ? place.bottom - fixedY : fixedY - place.top, least = dp(24);
            float w = Math.min(roomX, Math.max(least, Math.abs(x - fixedX))), h = Math.min(roomY, Math.max(least, Math.abs(y - fixedY)));
            if (shape > 0) {
                w = Math.min(Math.max(w, h * shape), Math.min(roomX, roomY * shape));
                h = w / shape;
            }
            keep(new RectF(right ? fixedX : fixedX - w, low ? fixedY : fixedY - h, right ? fixedX + w : fixedX, low ? fixedY + h : fixedY));
        } else if (e.getActionMasked() == MotionEvent.ACTION_UP) {
            held = 0;
            performClick();
        }
        return true;
    }

    @Override public boolean performClick() {
        return super.performClick();
    }

    private void keep(RectF f) {
        part.set((f.left - place.left) / place.width(), (f.top - place.top) / place.height(), (f.right - place.left) / place.width(), (f.bottom - place.top) / place.height());
        invalidate();
    }
}
