package com.perso.positionfixe;

import android.app.Activity;
import android.app.AppOpsManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.os.Process;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;
import org.osmdroid.config.Configuration;
import org.osmdroid.config.IConfigurationProvider;
import org.osmdroid.events.MapEventsReceiver;
import org.osmdroid.tileprovider.tilesource.TileSourceFactory;
import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.MapView;
import org.osmdroid.views.overlay.MapEventsOverlay;
import org.osmdroid.views.overlay.Marker;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

public class MainActivity extends Activity {
    private static final String USER_AGENT = "PositionFixe-Android/1.1";

    private MapView map;
    private Marker marker;
    private GeoPoint selected;
    private TextView status, selectedText;
    private EditText search;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // osmdroid : cache des tuiles dans le stockage privé de l'appli (aucune permission de stockage requise).
        IConfigurationProvider conf = Configuration.getInstance();
        conf.load(this, getSharedPreferences("osmdroid", Context.MODE_PRIVATE));
        conf.setUserAgentValue(USER_AGENT);
        conf.setOsmdroidBasePath(getFilesDir());
        conf.setOsmdroidTileCache(getCacheDir());

        setContentView(R.layout.activity_main);
        status = findViewById(R.id.status);
        selectedText = findViewById(R.id.selected);
        search = findViewById(R.id.search);
        map = findViewById(R.id.map);

        map.setTileSource(TileSourceFactory.MAPNIK);
        map.setMultiTouchControls(true);
        map.setTilesScaledToDpi(true);
        map.setMinZoomLevel(2.0);
        map.setMaxZoomLevel(19.0);
        map.setVerticalMapRepetitionEnabled(false);

        marker = new Marker(map);
        marker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM);
        marker.setDraggable(true);
        marker.setInfoWindow(null);
        marker.setOnMarkerDragListener(new Marker.OnMarkerDragListener() {
            @Override public void onMarkerDrag(Marker m) { }
            @Override public void onMarkerDragStart(Marker m) { }
            @Override public void onMarkerDragEnd(Marker m) { select(m.getPosition(), false); }
        });

        map.getOverlays().add(0, new MapEventsOverlay(new MapEventsReceiver() {
            @Override public boolean singleTapConfirmedHelper(GeoPoint p) { select(p, false); return true; }
            @Override public boolean longPressHelper(GeoPoint p) { select(p, false); return true; }
        }));

        if (Prefs.hasCoords(this)) {
            GeoPoint p = new GeoPoint(Prefs.lat(this), Prefs.lon(this));
            map.getController().setZoom(15.0);
            map.getController().setCenter(p);
            select(p, false);
        } else {
            map.getController().setZoom(3.0);
            map.getController().setCenter(new GeoPoint(46.6, 2.4));
        }

        findViewById(R.id.searchBtn).setOnClickListener(v -> doSearch());
        search.setOnEditorActionListener((TextView v, int actionId, KeyEvent e) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH
                    || (e != null && e.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                doSearch();
                return true;
            }
            return false;
        });

        findViewById(R.id.start).setOnClickListener(v -> onStartClicked());
        findViewById(R.id.stop).setOnClickListener(v -> {
            MockLocationService.stop(this);
            map.postDelayed(this::refresh, 300);
        });
        findViewById(R.id.devopts).setOnClickListener(v -> {
            try {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS));
            } catch (Exception e) {
                Toast.makeText(this, "Active d'abord les options développeur", Toast.LENGTH_LONG).show();
            }
        });
        findViewById(R.id.battery).setOnClickListener(v -> requestIgnoreBattery());
    }

    private void select(GeoPoint p, boolean center) {
        selected = new GeoPoint(p.getLatitude(), p.getLongitude());
        marker.setPosition(selected);
        if (!map.getOverlays().contains(marker)) map.getOverlays().add(marker);
        if (center) map.getController().animateTo(selected);
        map.invalidate();
        selectedText.setText(String.format(Locale.US, "📍 Point choisi : %.6f, %.6f",
                selected.getLatitude(), selected.getLongitude()));
    }

    private void doSearch() {
        String q = search.getText().toString().trim();
        if (q.isEmpty()) return;
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        imm.hideSoftInputFromWindow(search.getWindowToken(), 0);

        // Coordonnées collées directement ("48.85, 2.29") : pas besoin d'Internet.
        double[] ll = parse(q);
        if (ll != null) {
            map.getController().setZoom(16.0);
            select(new GeoPoint(ll[0], ll[1]), true);
            return;
        }

        new Thread(() -> {
            GeoPoint found = null;
            try {
                URL url = new URL("https://nominatim.openstreetmap.org/search?format=json&limit=1&q="
                        + URLEncoder.encode(q, "UTF-8"));
                HttpURLConnection c = (HttpURLConnection) url.openConnection();
                c.setRequestProperty("User-Agent", USER_AGENT);
                c.setRequestProperty("Accept-Language", Locale.getDefault().getLanguage());
                c.setConnectTimeout(10000);
                c.setReadTimeout(10000);
                StringBuilder sb = new StringBuilder();
                try (BufferedReader r = new BufferedReader(
                        new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = r.readLine()) != null) sb.append(line);
                }
                JSONArray arr = new JSONArray(sb.toString());
                if (arr.length() > 0) {
                    JSONObject o = arr.getJSONObject(0);
                    found = new GeoPoint(Double.parseDouble(o.getString("lat")),
                            Double.parseDouble(o.getString("lon")));
                }
            } catch (Exception ignored) { }
            final GeoPoint result = found;
            runOnUiThread(() -> {
                if (result == null) {
                    Toast.makeText(this, "Lieu introuvable", Toast.LENGTH_SHORT).show();
                } else {
                    map.getController().setZoom(15.0);
                    select(result, true);
                }
            });
        }).start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        map.onResume();
        refresh();
    }

    @Override
    protected void onPause() {
        map.onPause();
        super.onPause();
    }

    private void onStartClicked() {
        if (selected == null) {
            Toast.makeText(this, "Touche d'abord la carte pour choisir un point", Toast.LENGTH_LONG).show();
            return;
        }
        if (!isMockApp()) {
            Toast.makeText(this,
                    "Options développeur → « Sélectionner une application de position fictive » → Position Fixe",
                    Toast.LENGTH_LONG).show();
            return;
        }
        MockLocationService.start(this, selected.getLatitude(), selected.getLongitude());
        map.postDelayed(this::refresh, 300);
    }

    static double[] parse(String s) {
        String[] parts = s.trim().split("[,;\\s]+");
        if (parts.length != 2) return null;
        try {
            double lat = Double.parseDouble(parts[0]);
            double lon = Double.parseDouble(parts[1]);
            if (lat < -90 || lat > 90 || lon < -180 || lon > 180) return null;
            return new double[]{lat, lon};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    @SuppressWarnings("deprecation")
    private boolean isMockApp() {
        AppOpsManager ops = (AppOpsManager) getSystemService(APP_OPS_SERVICE);
        int mode;
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                mode = ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_MOCK_LOCATION, Process.myUid(), getPackageName());
            } else {
                mode = ops.checkOpNoThrow(AppOpsManager.OPSTR_MOCK_LOCATION, Process.myUid(), getPackageName());
            }
        } catch (Exception e) {
            return true; // on laisse le service trancher
        }
        return mode == AppOpsManager.MODE_ALLOWED;
    }

    private void requestIgnoreBattery() {
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (pm.isIgnoringBatteryOptimizations(getPackageName())) {
            Toast.makeText(this, "Déjà ignoré ✓", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception e) {
            startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        }
    }

    private void refresh() {
        StringBuilder sb = new StringBuilder();
        if (Prefs.isActive(this)) {
            sb.append(String.format(Locale.US, "🟢 Active : %.5f, %.5f", Prefs.lat(this), Prefs.lon(this)));
        } else {
            sb.append("⚪ Désactivée");
        }
        sb.append("   ").append(isMockApp() ? "✓ appli fictive" : "✗ pas sélectionnée (options dév.)");
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        sb.append("   ").append(pm.isIgnoringBatteryOptimizations(getPackageName())
                ? "✓ batterie" : "! batterie optimisée");
        status.setText(sb.toString());
    }
}
