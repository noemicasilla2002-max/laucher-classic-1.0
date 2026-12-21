package com.zinwa.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

import java.util.Locale;

public final class IconPackModern {
    private IconPackModern() { }

    public static Drawable drawableFor(Context context, String packageName, String label) {
        String pkg = packageName == null ? "" : packageName.toLowerCase(Locale.US);
        String name = label == null ? "" : label.toLowerCase(Locale.US);
        if (pkg.contains("spotify") || name.equals("spotify")) return new SpotifyDrawable();
        int resource = resourceFor(packageName, label);
        return resource == 0 ? null : context.getResources().getDrawable(resource);
    }

    private static int resourceFor(String packageName, String label) {
        String pkg = packageName == null ? "" : packageName.toLowerCase(Locale.US);
        String name = label == null ? "" : label.toLowerCase(Locale.US);
        if (pkg.contains("whatsapp") || name.contains("whatsapp")) return R.drawable.ic_whatsapp_2025;
        if (pkg.contains("youtube") || name.equals("youtube")) return R.drawable.ic_youtube_2025;
        if (pkg.contains("telegram") || name.equals("telegram")) return R.drawable.ic_telegram_2025;
        if (pkg.contains("chrome") || name.equals("chrome")) return R.drawable.ic_chrome_2025;
        if (pkg.contains("maps") || name.contains("maps") || name.contains("mapas")) return R.drawable.ic_maps_2025;
        if (pkg.contains("google.android.gm") || name.equals("gmail")) return R.drawable.ic_gmail_2025;
        if (pkg.contains("calendar") || name.contains("calendar") ||
                name.contains("calendario") || name.equals("agenda")) return R.drawable.ic_calendar_2025;
        if (pkg.contains("googleassistant") || pkg.contains("bard") ||
                name.contains("assistant") || name.contains("gemini")) return R.drawable.ic_gemini_2025;
        if (pkg.contains("vending") || name.contains("play store")) return R.drawable.ic_play_store_2025;
        if (pkg.contains("dialer") || name.contains("phone") || name.contains("teléfono") ||
                name.contains("telefono") || name.equals("tel")) return R.drawable.ic_phone_2025;
        if (pkg.contains("messaging") || pkg.contains("messag") ||
                name.contains("messages") || name.contains("mensajes")) return R.drawable.ic_messages_2025;
        if (pkg.contains("camera") || name.contains("camera") || name.contains("cámara") ||
                name.contains("camara")) return R.drawable.ic_camera_2025;
        if (pkg.contains("photos") || name.equals("photos") || name.equals("fotos") ||
                name.contains("galería") || name.contains("galeria")) return R.drawable.ic_photos_2025;
        if (pkg.equals("com.android.settings") || name.equals("settings") ||
                name.equals("ajustes") || name.equals("configuración") || name.equals("configuracion"))
            return R.drawable.ic_settings_2025;
        if (pkg.contains("contacts") || name.equals("contacts") || name.equals("contactos"))
            return R.drawable.ic_contacts_2025;
        if (pkg.contains("deskclock") || pkg.contains("clock") ||
                name.equals("clock") || name.equals("reloj")) return R.drawable.ic_clock_2025;
        if (pkg.equals("com.google.android.googlequicksearchbox") ||
                (name.equals("google") && !pkg.contains("maps"))) return R.drawable.ic_google_2025;
        return 0;
    }

    private static final class SpotifyDrawable extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        @Override public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            float cx = bounds.exactCenterX();
            float cy = bounds.exactCenterY();
            float size = Math.min(bounds.width(), bounds.height());
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.WHITE);
            canvas.drawRect(bounds, paint);
            paint.setColor(0xFF1DB954);
            canvas.drawCircle(cx, cy, size * .36f, paint);
            paint.setColor(Color.BLACK);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(size * .055f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            RectF arc = new RectF(cx - size * .25f, cy - size * .17f,
                    cx + size * .25f, cy + size * .17f);
            canvas.drawArc(arc, 205, 130, false, paint);
            arc.inset(size * .025f, size * .035f);
            canvas.drawArc(arc, 205, 130, false, paint);
            arc.inset(size * .025f, size * .035f);
            canvas.drawArc(arc, 205, 130, false, paint);
            paint.setStyle(Paint.Style.FILL);
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(android.graphics.ColorFilter filter) { paint.setColorFilter(filter); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }
}
