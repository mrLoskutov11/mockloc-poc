package com.poc.mockloc;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.View;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Minimap built from an OSM tile grid, zero dependencies, no API keys.
 * Shows the resolved point centered; draws a pin at its exact position.
 */
public class MiniMapView extends View {

    private static final int TILE = 256;
    private static final int GRID_W = 3;   // tiles horizontally
    private static final int GRID_H = 3;   // tiles vertically
    private static final int ZOOM = 13;    // city level

    private final AtomicInteger seq = new AtomicInteger();

    private volatile Bitmap map;
    private volatile float pointBx;  // marker position in bitmap coords
    private volatile float pointBy;
    private volatile String error;
    private volatile boolean loading;

    private final Paint pinFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pinStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ph = new Paint(Paint.ANTI_ALIAS_FLAG);

    public MiniMapView(Context c) {
        super(c);
        pinFill.setColor(c.getColor(R.color.signal));
        pinFill.setStyle(Paint.Style.FILL);
        pinStroke.setColor(c.getColor(R.color.on_signal));
        pinStroke.setStyle(Paint.Style.STROKE);
        pinStroke.setStrokeWidth(4f);
        ph.setColor(c.getColor(R.color.card));
        ph.setStyle(Paint.Style.FILL);
        setBackgroundResource(R.drawable.bg_card);
        setClipToOutline(true);
        setForeground(c.getDrawable(R.drawable.map_frame));
    }

    /** lat/lon in decimal degrees; fetches tiles on a worker thread. */
    public void setTarget(double lat, double lon) {
        final int mySeq = seq.incrementAndGet();
        loading = true;
        map = null;
        error = null;
        invalidate();
        new Thread(() -> {
            Bitmap b = null;
            float px = 0;
            float py = 0;
            try {
                // slippy-map tile math
                double n = Math.pow(2, ZOOM);
                double xf = (lon + 180.0) / 360.0 * n;
                double latRad = Math.toRadians(lat);
                double yf = (1.0 - Math.log(Math.tan(latRad) + 1 / Math.cos(latRad)) / Math.PI) / 2.0 * n;

                int tx = (int) Math.floor(xf);
                int ty = (int) Math.floor(yf);
                // grid of whole tiles: left edge at tx-(GRID_W-1)/2; point inside its own tile
                double gx = ((GRID_W - 1) / 2.0 + (xf - tx)) * TILE;
                double gy = ((GRID_H - 1) / 2.0 + (yf - ty)) * TILE;
                px = (float) gx;
                py = (float) gy;

                Bitmap out = Bitmap.createBitmap(GRID_W * TILE, GRID_H * TILE, Bitmap.Config.ARGB_8888);
                Canvas cv = new Canvas(out);
                Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
                for (int i = 0; i < GRID_W; i++) {
                    for (int j = 0; j < GRID_H; j++) {
                        int x = tx - GRID_W / 2 + i;
                        int y = ty - GRID_H / 2 + j;
                        if (y < 0 || y >= n) continue;
                        Bitmap t = fetchTile(ZOOM, x, y);
                        if (t != null) {
                            cv.drawBitmap(t, i * TILE, j * TILE, p);
                            t.recycle();
                        }
                    }
                }
                b = out;
            } catch (Exception e) {
                b = null;
            }
            final Bitmap fb = b;
            final float fpx = px;
            final float fpy = py;
            post(() -> {
                if (seq.get() != mySeq) return;  // stale result
                loading = false;
                if (fb == null) {
                    error = "map unavailable";
                } else {
                    map = fb;
                    pointBx = fpx;
                    pointBy = fpy;
                }
                invalidate();
            });
        }, "minimap").start();
    }

    private static Bitmap fetchTile(int z, int x, int y) throws Exception {
        URL u = new URL(String.format(Locale.US,
                "https://tile.openstreetmap.org/%d/%d/%d.png", z, x, y));
        HttpURLConnection conn = (HttpURLConnection) u.openConnection();
        conn.setConnectTimeout(5000);
        conn.setReadTimeout(8000);
        conn.setRequestProperty("User-Agent", "MockLocPoc/1.0 (POC)");
        int code = conn.getResponseCode();
        if (code != 200) {
            conn.disconnect();
            return null;
        }
        InputStream is = conn.getInputStream();
        Bitmap b = BitmapFactory.decodeStream(is);
        is.close();
        conn.disconnect();
        return b;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.drawPaint(ph);
        float w = getWidth();
        float h = getHeight();

        if (map == null) {
            Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
            tp.setColor(getContext().getColor(R.color.mute));
            tp.setTextSize(36f);
            String msg = loading ? "loading map..." : (error != null ? error : "no target");
            canvas.drawText(msg, 24f, h / 2f, tp);
            return;
        }

        // scale bitmap to view width; pan so the point is centered (clamped)
        float scale = w / map.getWidth();
        float bh = map.getHeight() * scale;
        float px = pointBx * scale;
        float py = pointBy * scale;
        float top = clamp(py - h / 2f, 0, Math.max(0, bh - h));
        Rect src = new Rect(0,
                (int) (top / scale),
                map.getWidth(),
                (int) Math.min(map.getHeight(), (top + h) / scale));
        RectF dst = new RectF(0, 0, w, Math.min(h, bh));
        canvas.drawBitmap(map, src, dst, null);

        // pin
        float sy = py - top;
        canvas.drawCircle(px, sy, 14f, pinFill);
        canvas.drawCircle(px, sy, 14f, pinStroke);
        canvas.drawCircle(px, sy, 5f, pinStroke);
    }

    private static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }
}
