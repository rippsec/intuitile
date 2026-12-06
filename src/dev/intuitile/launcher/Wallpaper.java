package dev.intuitile.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * An optional picture behind the launcher. A screen-sized copy is kept in the
 * app's own storage, so no storage permission is needed.
 */
final class Wallpaper {
    private Wallpaper() {}

    static File file(Context c) {
        return new File(c.getFilesDir(), "wallpaper.jpg");
    }

    /** Whether the picture is behind the launcher: there is one, and no theme was chosen since. */
    static boolean shown(Context c, Theme theme) {
        return file(c).exists() && theme.prefs.getBoolean("wallPicture", true);
    }

    /** The colour behind everything when there is no picture. */
    static int solid(Theme theme) {
        return theme.prefs.getInt("wallColour", theme.bg);
    }

    /** Theme colours taken from the stored picture, or null if there is none. */
    static int[] colours(Context c) {
        BitmapFactory.Options small = new BitmapFactory.Options();
        small.inSampleSize = 8;
        Bitmap picture = BitmapFactory.decodeFile(file(c).getPath(), small);
        if (picture == null) return null;
        int[] pixels = new int[picture.getWidth() * picture.getHeight()];
        picture.getPixels(pixels, 0, picture.getWidth(), 0, 0, picture.getWidth(), picture.getHeight());
        return Palette.fromPixels(pixels);
    }

    /** Slow: call off the UI thread. */
    static void save(Context c, Uri source) throws IOException {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        decode(c, source, options);
        int screen = c.getResources().getDisplayMetrics().heightPixels;
        options.inSampleSize = 1;
        while (Math.max(options.outWidth, options.outHeight) / (options.inSampleSize * 2) >= screen) {
            options.inSampleSize *= 2;
        }
        options.inJustDecodeBounds = false;
        Bitmap picture = decode(c, source, options);
        if (picture == null) throw new IOException("not a picture Android can read");
        File temporary = new File(c.getFilesDir(), "wallpaper.tmp");
        try (OutputStream out = new FileOutputStream(temporary)) {
            if (!picture.compress(Bitmap.CompressFormat.JPEG, 90, out)) {
                throw new IOException("could not write the copy");
            }
        }
        if (!temporary.renameTo(file(c))) throw new IOException("could not store the copy");
    }

    private static Bitmap decode(Context c, Uri source, BitmapFactory.Options options)
            throws IOException {
        try (InputStream in = c.getContentResolver().openInputStream(source)) {
            return BitmapFactory.decodeStream(in, null, options);
        }
    }

    /** The picture cropped to fill the screen and shaded with the background colour. */
    static Drawable background(Context c, Theme theme) {
        Bitmap picture = shown(c, theme) ? BitmapFactory.decodeFile(file(c).getPath()) : null;
        if (picture == null) return new ColorDrawable(solid(theme));
        int shade = (theme.bg & 0x00ffffff) | (theme.prefs.getInt("shade", 40) * 255 / 100) << 24;
        Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        return new Drawable() {
            @Override public void draw(Canvas canvas) {
                Rect to = getBounds();
                float scale = Math.max((float) to.width() / picture.getWidth(),
                        (float) to.height() / picture.getHeight());
                int w = Math.round(to.width() / scale), h = Math.round(to.height() / scale);
                int x = (picture.getWidth() - w) / 2, y = (picture.getHeight() - h) / 2;
                canvas.drawBitmap(picture, new Rect(x, y, x + w, y + h), to, paint);
                canvas.drawColor(shade);
            }
            @Override public void setAlpha(int alpha) {}
            @Override public void setColorFilter(ColorFilter filter) {}
            @Override public int getOpacity() { return PixelFormat.OPAQUE; }
        };
    }
}
