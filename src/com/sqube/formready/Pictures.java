package com.sqube.formready;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.ImageDecoder;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Build;
import android.text.TextPaint;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/** Opens, cuts, draws and packs pictures. */
final class Pictures {
    static final int LARGE = 16_000_000, HUGE = 26_000_000;

    private Pictures() {}

    /** Opens a picture the right way up, with at most so many pixels. */
    static Bitmap open(Context c, Uri uri, int most) throws IOException {
        if (Build.VERSION.SDK_INT >= 28) {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.getContentResolver(), uri), (decoder, info, source) -> {
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                double w = info.getSize().getWidth(), h = info.getSize().getHeight(), by = Math.sqrt(most / (w * h));
                if (by < 1) decoder.setTargetSize(Math.max(1, (int) (w * by)), Math.max(1, (int) (h * by)));
            });
        }
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        try (InputStream in = c.getContentResolver().openInputStream(uri)) {
            BitmapFactory.decodeStream(in, null, o);
        }
        o.inJustDecodeBounds = false;
        o.inSampleSize = 1;
        while (o.outWidth / o.inSampleSize * (long) (o.outHeight / o.inSampleSize) > most) o.inSampleSize *= 2;
        Bitmap b;
        try (InputStream in = c.getContentResolver().openInputStream(uri)) {
            b = BitmapFactory.decodeStream(in, null, o);
        }
        if (b == null) throw new IOException("not a picture");
        int way = ExifInterface.ORIENTATION_NORMAL;
        try (InputStream in = c.getContentResolver().openInputStream(uri)) {
            way = new ExifInterface(in).getAttributeInt(ExifInterface.TAG_ORIENTATION, way);
        } catch (IOException e) {
            // PNG and others have no such note
        }
        Matrix m = new Matrix();
        if (way == ExifInterface.ORIENTATION_FLIP_HORIZONTAL || way == ExifInterface.ORIENTATION_TRANSPOSE || way == ExifInterface.ORIENTATION_TRANSVERSE) m.postScale(-1, 1);
        if (way == ExifInterface.ORIENTATION_FLIP_VERTICAL) m.postScale(1, -1);
        if (way == ExifInterface.ORIENTATION_ROTATE_180) m.postRotate(180);
        if (way == ExifInterface.ORIENTATION_ROTATE_90 || way == ExifInterface.ORIENTATION_TRANSVERSE) m.postRotate(90);
        if (way == ExifInterface.ORIENTATION_ROTATE_270 || way == ExifInterface.ORIENTATION_TRANSPOSE) m.postRotate(270);
        return m.isIdentity() ? b : Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
    }

    static Bitmap turn(Bitmap b, int quarters) {
        if (quarters % 4 == 0) return b;
        Matrix m = new Matrix();
        m.postRotate(90 * (quarters % 4));
        return Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
    }

    /** The part of a picture, given as shares of its sides. */
    static Bitmap cut(Bitmap b, RectF part) {
        int l = Math.round(part.left * b.getWidth()), t = Math.round(part.top * b.getHeight());
        int w = Math.max(1, Math.min(b.getWidth() - l, Math.round(part.width() * b.getWidth()))), h = Math.max(1, Math.min(b.getHeight() - t, Math.round(part.height() * b.getHeight())));
        return Bitmap.createBitmap(b, l, t, w, h);
    }

    /** Another size, in steps of a half, so that small pictures stay sharp and calm. */
    static Bitmap size(Bitmap b, int w, int h) {
        while (b.getWidth() >= 2 * w && b.getHeight() >= 2 * h) b = Bitmap.createScaledBitmap(b, b.getWidth() / 2, b.getHeight() / 2, true);
        return b.getWidth() == w && b.getHeight() == h ? b : Bitmap.createScaledBitmap(b, w, h, true);
    }

    static Bitmap clean(Bitmap b, int ink) {
        int w = b.getWidth(), h = b.getHeight();
        int[] px = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);
        Ink.clean(px, w, h, ink);
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
    }

    /** Where a signature is, as shares of the sides, or null. */
    static RectF signature(Bitmap b) {
        double by = Math.min(1, 900.0 / Math.max(b.getWidth(), b.getHeight()));
        Bitmap small = clean(size(b, Math.max(1, (int) (b.getWidth() * by)), Math.max(1, (int) (b.getHeight() * by))), 0);
        int w = small.getWidth(), h = small.getHeight();
        int[] px = new int[w * h];
        small.getPixels(px, 0, w, 0, 0, w, h);
        int[] at = Ink.bounds(px, w, h);
        return at == null ? null : new RectF((float) at[0] / w, (float) at[1] / h, (float) at[2] / w, (float) at[3] / h);
    }

    /** The whole picture on white, in the middle, never cut. */
    static Bitmap within(Bitmap b, int w, int h) {
        double by = Math.min((double) w / b.getWidth(), (double) h / b.getHeight());
        Bitmap s = size(b, Math.max(1, (int) Math.round(b.getWidth() * by)), Math.max(1, (int) Math.round(b.getHeight() * by)));
        Bitmap out = white(w, h);
        new Canvas(out).drawBitmap(s, (w - s.getWidth()) / 2, (h - s.getHeight()) / 2, null);
        return out;
    }

    static Bitmap white(int w, int h) {
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        b.eraseColor(0xFFFFFFFF);
        return b;
    }

    /** On white where the picture is see-through, and without colours if wanted. */
    static Bitmap flat(Bitmap b, boolean gray) {
        if (!gray && !b.hasAlpha()) return b;
        Bitmap out = white(b.getWidth(), b.getHeight());
        Paint p = new Paint();
        if (gray) {
            ColorMatrix m = new ColorMatrix();
            m.setSaturation(0);
            p.setColorFilter(new ColorMatrixColorFilter(m));
        }
        new Canvas(out).drawBitmap(b, 0, 0, p);
        out.setHasAlpha(false);
        return out;
    }

    /** How high the white strip for the name and date is. */
    static int strip(int h) {
        return Math.round(h * 0.17f);
    }

    /** The photo with the name and the date under it, in so many pixels altogether. */
    static Bitmap named(Context c, Bitmap photo, int w, int h, String name, String date) {
        int strip = strip(h);
        Bitmap out = white(w, h);
        Canvas on = new Canvas(out);
        on.drawBitmap(size(photo, w, h - strip), 0, 0, null);
        TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        p.setColor(0xFF000000);
        p.setTypeface(Look.font(c, 600));
        p.setTextAlign(Paint.Align.CENTER);
        String[] lines = {name, date};
        float line = strip / 2f;
        for (int i = 0; i < 2; i++) {
            p.setTextSize(line * 0.86f);
            float wide = p.measureText(lines[i]);
            if (wide > w * 0.94f) p.setTextSize(p.getTextSize() * w * 0.94f / wide);
            Rect box = new Rect();
            p.getTextBounds("Ag8", 0, 3, box);
            on.drawText(lines[i], w / 2f, h - strip + line * (i + 0.5f) - box.exactCenterY(), p);
        }
        return out;
    }

    @SuppressWarnings("deprecation") // the newer names for WEBP came with Android 11
    static byte[] pack(Bitmap b, String kind, int quality) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(1 << 16);
        Bitmap.CompressFormat f = kind.equals("png") ? Bitmap.CompressFormat.PNG : kind.equals("webp") ? Build.VERSION.SDK_INT >= 30 ? Bitmap.CompressFormat.WEBP_LOSSY : Bitmap.CompressFormat.WEBP : Bitmap.CompressFormat.JPEG;
        if (!b.compress(f, quality, out)) throw new IOException("can't pack the picture");
        return out.toByteArray();
    }
}
