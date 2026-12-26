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
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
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
    private TextView status;
    private MiniMapView miniMap;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        float density = getResources().getDisplayMetrics().density;
        int pad = (int) (16 * density);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);

        cityEdit = new EditText(this);
        cityEdit.setHint("city or place");
        cityEdit.setText("Paris");
        root.addView(cityEdit);

        Button go = new Button(this);
        go.setText("SEARCH & START");
        go.setOnClickListener(v -> startBySearch());
        root.addView(go);

        latEdit = new EditText(this);
        latEdit.setHint("latitude");
        latEdit.setInputType(InputType.TYPE_CLASS_NUMBER
                | InputType.TYPE_NUMBER_FLAG_DECIMAL
                | InputType.TYPE_NUMBER_FLAG_SIGNED);
        latEdit.setText("48.858370");
        root.addView(latEdit);

        lonEdit = new EditText(this);
        lonEdit.setHint("longitude");
        lonEdit.setInputType(InputType.TYPE_CLASS_NUMBER
                | InputType.TYPE_NUMBER_FLAG_DECIMAL
                | InputType.TYPE_NUMBER_FLAG_SIGNED);
        lonEdit.setText("2.294481");
        root.addView(lonEdit);

        Button start = new Button(this);
        start.setText("START MOCK");
        start.setOnClickListener(v -> startFromFields());
        root.addView(start);

        Button stop = new Button(this);
        stop.setText("STOP MOCK");
        stop.setOnClickListener(v -> {
            Intent i = new Intent(this, MockLocService.class);
            i.setAction(MockLocService.ACTION_STOP);
            startService(i);
            status.setText("stopped");
        });
        root.addView(stop);

        status = new TextView(this);
        status.setText("idle");
        root.addView(status);

        miniMap = new MiniMapView(this);
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, (int) (240 * density));
        root.addView(miniMap, mp);

        setContentView(root);

        // adb-driven mode:
        //   am start ... --es city Paris --ez auto true
        //   am start ... --es lat 48.85 --es lon 2.29 --ez auto true
        handleIntent(getIntent());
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
            status.setText("geocoder unavailable on this device");
            return;
        }
        status.setText("searching: " + query + "...");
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
                    status.setText("not found: " + query);
                } else {
                    latEdit.setText(String.format(Locale.US, "%.6f", flat));
                    lonEdit.setText(String.format(Locale.US, "%.6f", flon));
                    status.setText("resolved: " + f);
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
        status.setText(String.format(Locale.US,
                "mock requested: %.5f, %.5f", lat, lon));
        miniMap.setTarget(lat, lon);
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] results) {
        super.onRequestPermissionsResult(req, perms, results);
        if (req == REQ_LOCATION && results.length > 0
                && results[0] == PackageManager.PERMISSION_GRANTED) {
            startFromFields();
        } else if (req == REQ_LOCATION) {
            status.setText("location permission denied");
        }
    }
}
