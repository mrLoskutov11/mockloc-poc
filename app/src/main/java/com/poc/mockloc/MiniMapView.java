package com.poc.mockloc;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.util.LruCache;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BiConsumer;

/**
 * Interactive minimap built from OSM tiles, zero dependencies, no API keys.
 * Tap picks a point, drag pans, pinch or double tap zooms.
 * Positions are Web Mercator fractions of the world: x and y in 0..1.
 */
public class MiniMapView extends View {

    private static final int TILE = 256;
    private static final int MIN_ZOOM = 3;
    private static final int MAX_ZOOM = 19;
    private static final double MAX_LAT = 85.0511;

    private final LruCache<String, Bitmap> tiles = new LruCache<>(64);
    private final Set<String> pending = new HashSet<>();
    private final Set<String> failed = new HashSet<>();
    private ExecutorService loader;

    private double centerX = 0.5;
    private double centerY = 0.5;
    private double pinX = 0.5;
    private double pinY = 0.5;
    private double zoom = 13;  // city level
    private BiConsumer<Double, Double> onPick;

    private final float density;
    private final Paint tilePaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint pinFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pinStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textBg = new Paint();
    private final GestureDetector gestures;
    private final ScaleGestureDetector pinch;

    public MiniMapView(Context c) {
        super(c);
        density = getResources().getDisplayMetrics().density;
        pinFill.setColor(c.getColor(R.color.signal));
        pinStroke.setColor(c.getColor(R.color.on_signal));
        pinStroke.setStyle(Paint.Style.STROKE);
        pinStroke.setStrokeWidth(4f);
        text.setColor(c.getColor(R.color.mute));
        textBg.setColor(c.getColor(R.color.card));
        setBackgroundResource(R.drawable.bg_card);
        setClipToOutline(true);
        setForeground(c.getDrawable(R.drawable.map_frame));
        setContentDescription("map, tap to pick a location");

        gestures = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                return true;
            }

            @Override
            public boolean onScroll(MotionEvent a, MotionEvent b, float dx, float dy) {
                moveCenter(centerX + dx / worldSize(), centerY + dy / worldSize());
                return true;
            }

            @Override
            public boolean onSingleTapConfirmed(MotionEvent e) {
                pick(e.getX(), e.getY());
                return true;
            }

            @Override
            public boolean onDoubleTap(MotionEvent e) {
                zoomAt(zoom + 1, e.getX(), e.getY());
                return true;
            }
        });
        pinch = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector d) {
                zoomAt(zoom + Math.log(d.getScaleFactor()) / Math.log(2), d.getFocusX(), d.getFocusY());
                return true;
            }
        });
        pinch.setQuickScaleEnabled(false);  // double tap already zooms
    }

    /** Called with lat/lon in decimal degrees when the user taps the map. */
    public void setOnPick(BiConsumer<Double, Double> listener) {
        onPick = listener;
    }

    /** lat/lon in decimal degrees; moves the pin there and centers the map on it. */
    public void setTarget(double lat, double lon) {
        double rad = Math.toRadians(Math.max(-MAX_LAT, Math.min(MAX_LAT, lat)));
        pinX = wrap((lon + 180) / 360);
        pinY = (1 - Math.log(Math.tan(rad) + 1 / Math.cos(rad)) / Math.PI) / 2;
        failed.clear();
        moveCenter(pinX, pinY);
    }

    private void pick(float sx, float sy) {
        pinX = wrap(centerX + (sx - getWidth() / 2f) / worldSize());
        pinY = clamp01(centerY + (sy - getHeight() / 2f) / worldSize());
        invalidate();
        if (onPick != null) {
            onPick.accept(Math.toDegrees(Math.atan(Math.sinh(Math.PI * (1 - 2 * pinY)))),
                    pinX * 360 - 180);
        }
    }

    private void moveCenter(double x, double y) {
        centerX = wrap(x);
        centerY = clamp01(y);
        invalidate();
    }

    /** Changes zoom while keeping the map point under (sx, sy) in place. */
    private void zoomAt(double newZoom, float sx, float sy) {
        double dx = sx - getWidth() / 2f;
        double dy = sy - getHeight() / 2f;
        double before = worldSize();
        zoom = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, newZoom));
        double after = worldSize();
        moveCenter(centerX + dx / before - dx / after, centerY + dy / before - dy / after);
    }

    /** Width of the whole world in screen pixels; half density keeps labels legible and tiles sharp. */
    private double worldSize() {
        return TILE * Math.max(1, density / 2) * Math.pow(2, zoom);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            getParent().requestDisallowInterceptTouchEvent(true);  // pan the map, not the page
            failed.clear();  // touching the map retries tiles that did not load
        }
        pinch.onTouchEvent(e);
        gestures.onTouchEvent(e);
        return true;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        loader = Executors.newFixedThreadPool(2);
    }

    @Override
    protected void onDetachedFromWindow() {
        loader.shutdownNow();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        int z = (int) Math.round(zoom);
        int n = 1 << z;
        double size = worldSize() / n;  // one tile on screen
        double left = centerX * n * size - w / 2;
        double top = centerY * n * size - h / 2;

        boolean drawn = false;
        for (int y = Math.max(0, (int) Math.floor(top / size)); y < n && y * size < top + h; y++) {
            for (int x = (int) Math.floor(left / size); x * size < left + w; x++) {
                RectF dst = new RectF((float) (x * size - left), (float) (y * size - top),
                        (float) ((x + 1) * size - left), (float) ((y + 1) * size - top));
                drawn |= drawTile(canvas, z, Math.floorMod(x, n), y, dst);
            }
        }
        if (!drawn) {
            text.setTextSize(36f);
            canvas.drawText(failed.isEmpty() ? "loading map..." : "map unavailable", 24f, h / 2f, text);
        }

        double dx = pinX - centerX;
        dx -= Math.rint(dx);  // nearest copy across the date line
        float px = (float) (w / 2 + dx * worldSize());
        float py = (float) (h / 2 + (pinY - centerY) * worldSize());
        canvas.drawCircle(px, py, 14f, pinFill);
        canvas.drawCircle(px, py, 14f, pinStroke);
        canvas.drawCircle(px, py, 5f, pinStroke);

        // attribution is required by the OSM tile usage policy
        String credit = "© OpenStreetMap";
        text.setTextSize(10 * density);
        float cw = text.measureText(credit);
        float inset = 16 * density;
        canvas.drawRect(w - cw - inset - 4 * density, h - 16 * density, w - inset + 4 * density, h, textBg);
        canvas.drawText(credit, w - cw - inset, h - 5 * density, text);
    }

    /** Draws the tile, or the matching part of a cached parent while it loads. */
    private boolean drawTile(Canvas canvas, int z, int x, int y, RectF dst) {
        request(z, x, y);
        for (int up = 0; up <= 4 && up <= z; up++) {
            Bitmap b = tiles.get(key(z - up, x >> up, y >> up));
            if (b != null) {
                int part = TILE >> up;
                int sx = (x & ((1 << up) - 1)) * part;
                int sy = (y & ((1 << up) - 1)) * part;
                canvas.drawBitmap(b, new Rect(sx, sy, sx + part, sy + part), dst, tilePaint);
                return true;
            }
        }
        return false;
    }

    private void request(int z, int x, int y) {
        String key = key(z, x, y);
        if (tiles.get(key) != null || failed.contains(key) || !pending.add(key)) return;
        loader.execute(() -> {
            Bitmap b = null;
            try {
                b = fetchTile(key);
            } catch (IOException ignored) {
                // reported below as a failed tile
            }
            final Bitmap tile = b;
            post(() -> {
                pending.remove(key);
                if (tile != null) {
                    tiles.put(key, tile);
                } else {
                    failed.add(key);
                }
                invalidate();
            });
        });
    }

    private static String key(int z, int x, int y) {
        return String.format(Locale.US, "%d/%d/%d", z, x, y);
    }

    private static Bitmap fetchTile(String key) throws IOException {
        URL u = new URL("https://tile.openstreetmap.org/" + key + ".png");
        HttpURLConnection conn = (HttpURLConnection) u.openConnection();
        conn.setConnectTimeout(5000);
        conn.setReadTimeout(8000);
        conn.setRequestProperty("User-Agent", "MockLocPoc/1.0 (POC)");
        try {
            if (conn.getResponseCode() != 200) return null;
            try (InputStream is = conn.getInputStream()) {
                return BitmapFactory.decodeStream(is);
            }
        } finally {
            conn.disconnect();
        }
    }

    private static double wrap(double v) {
        return v - Math.floor(v);
    }

    private static double clamp01(double v) {
        return Math.max(0, Math.min(1, v));
    }
}
