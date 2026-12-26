package com.poc.mockloc;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.Address;
import android.location.Geocoder;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {

    private static final int REQ_LOCATION = 1;
    private static final int REQ_NOTIF = 2;

    private EditText cityEdit;
    private EditText latEdit;
    private EditText lonEdit;
    private Button stop;
    private TextView status;
    private MiniMapView miniMap;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        setTheme(R.style.AppTheme);
        super.onCreate(savedInstanceState);

        float density = getResources().getDisplayMetrics().density;
        int pad = getResources().getDimensionPixelSize(R.dimen.pad);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this, null, 0, R.style.Title);
        title.setText("MockLoc POC");
        root.addView(title);

        LinearLayout searchCard = card();
        addSpaced(root, searchCard);

        cityEdit = new EditText(this, null, 0, R.style.Field);
        cityEdit.setHint("city or place");
        cityEdit.setText("Paris");
        searchCard.addView(cityEdit);

        Button go = new Button(this, null, 0, R.style.Button);
        go.setText("SEARCH & START");
        go.setOnClickListener(v -> startBySearch());
        addSpaced(searchCard, go);

        LinearLayout coordsCard = card();
        addSpaced(root, coordsCard);

        latEdit = new EditText(this, null, 0, R.style.Field);
        latEdit.setHint("latitude");
        latEdit.setInputType(InputType.TYPE_CLASS_NUMBER
                | InputType.TYPE_NUMBER_FLAG_DECIMAL
                | InputType.TYPE_NUMBER_FLAG_SIGNED);
        latEdit.setText("48.858370");
        coordsCard.addView(latEdit);

        lonEdit = new EditText(this, null, 0, R.style.Field);
        lonEdit.setHint("longitude");
        lonEdit.setInputType(InputType.TYPE_CLASS_NUMBER
                | InputType.TYPE_NUMBER_FLAG_DECIMAL
                | InputType.TYPE_NUMBER_FLAG_SIGNED);
        lonEdit.setText("2.294481");
        addSpaced(coordsCard, lonEdit);

        Button start = new Button(this, null, 0, R.style.Button);
        start.setText("START MOCK");
        start.setOnClickListener(v -> startFromFields());
        addSpaced(coordsCard, start);

        stop = new Button(this, null, 0, R.style.Button_Stop);
        stop.setText("STOP MOCK");
        stop.setOnClickListener(v -> {
            Intent i = new Intent(this, MockLocService.class);
            i.setAction(MockLocService.ACTION_STOP);
            startService(i);
            setStatus("stopped", R.color.mute);
            stop.setActivated(false);
        });
        addSpaced(coordsCard, stop);

        status = new TextView(this, null, 0, R.style.Status);
        status.setText("idle");
        addSpaced(root, status);

        miniMap = new MiniMapView(this);
        miniMap.setTarget(48.858370, 2.294481);
        miniMap.setOnPick((lat, lon) -> {
            latEdit.setText(String.format(Locale.US, "%.6f", lat));
            lonEdit.setText(String.format(Locale.US, "%.6f", lon));
            setStatus("selected on map, press START MOCK", R.color.mute);
        });
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, (int) (240 * density));
        mp.topMargin = getResources().getDimensionPixelSize(R.dimen.gap);
        root.addView(miniMap, mp);

        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        scroll.addView(root);
        setContentView(scroll);

        // adb-driven mode:
        //   am start ... --es city Paris --ez auto true
        //   am start ... --es lat 48.85 --es lon 2.29 --ez auto true
        handleIntent(getIntent());
    }

    private LinearLayout card() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_card);
        int pad = getResources().getDimensionPixelSize(R.dimen.pad);
        card.setPadding(pad, pad, pad, pad);
        return card;
    }

    private void addSpaced(LinearLayout parent, View child) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = getResources().getDimensionPixelSize(R.dimen.gap);
        parent.addView(child, lp);
    }

    private void setStatus(String text, int color) {
        status.setText(text);
        status.setTextColor(getColor(color));
    }

    @Override
    protected void onNewIntent(Intent in) {
        super.onNewIntent(in);
        setIntent(in);
        handleIntent(in);
    }

    private void handleIntent(Intent in) {
        Log.i("MockLoc", "handleIntent: " + in.getExtras());
        if (in.hasExtra("city")) {
            cityEdit.setText(in.getStringExtra("city"));
            startBySearch();
        } else {
            if (in.hasExtra("lat")) latEdit.setText(in.getStringExtra("lat"));
            if (in.hasExtra("lon")) lonEdit.setText(in.getStringExtra("lon"));
            if (in.getBooleanExtra("auto", false)) startFromFields();
        }
    }

    private void startBySearch() {
        final String query = cityEdit.getText().toString().trim();
        if (query.isEmpty()) {
            startFromFields();
            return;
        }
        if (!Geocoder.isPresent()) {
            setStatus("geocoder unavailable on this device", R.color.critical);
            return;
        }
        setStatus("searching: " + query + "...", R.color.warning);
        new Thread(() -> {
            String found = null;
            double lat = 0;
            double lon = 0;
            try {
                Geocoder gc = new Geocoder(this, Locale.getDefault());
                List<Address> res = gc.getFromLocationName(query, 1);
                if (res != null && !res.isEmpty()) {
                    Address a = res.get(0);
                    lat = a.getLatitude();
                    lon = a.getLongitude();
                    found = (a.getLocality() != null ? a.getLocality() + ", " : "")
                            + (a.getCountryName() != null ? a.getCountryName() : "");
                }
            } catch (IOException e) {
                Log.w("MockLoc", "geocode IOException", e);
                found = null;
            } catch (IllegalArgumentException e) {
                found = null;
            } catch (Exception e) {
                found = null;
            }
            final String f = found;
            final double flat = lat;
            final double flon = lon;
            runOnUiThread(() -> {
                if (f == null) {
                    setStatus("not found: " + query, R.color.critical);
                } else {
                    latEdit.setText(String.format(Locale.US, "%.6f", flat));
                    lonEdit.setText(String.format(Locale.US, "%.6f", flon));
                    setStatus("resolved: " + f, R.color.good);
                    startMock(flat, flon);
                }
            });
        }, "geocode").start();
    }

    private void startFromFields() {
        double lat;
        double lon;
        try {
            lat = Double.parseDouble(latEdit.getText().toString());
            lon = Double.parseDouble(lonEdit.getText().toString());
        } catch (NumberFormatException e) {
            Toast.makeText(this, "bad lat/lon", Toast.LENGTH_SHORT).show();
            return;
        }
        startMock(lat, lon);
    }

    private void startMock(double lat, double lon) {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOCATION);
            return;
        }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(
                Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF);
        }

        Intent i = new Intent(this, MockLocService.class);
        i.putExtra(MockLocService.EXTRA_LAT, lat);
        i.putExtra(MockLocService.EXTRA_LON, lon);
        startForegroundService(i);
        setStatus(String.format(Locale.US,
                "mock requested: %.5f, %.5f", lat, lon), R.color.good);
        stop.setActivated(true);
        miniMap.setTarget(lat, lon);
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] results) {
        super.onRequestPermissionsResult(req, perms, results);
        if (req == REQ_LOCATION && results.length > 0
                && results[0] == PackageManager.PERMISSION_GRANTED) {
            startFromFields();
        } else if (req == REQ_LOCATION) {
            setStatus("location permission denied", R.color.critical);
        }
    }
}
