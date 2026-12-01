package com.perso.positionfixe;

import android.app.Activity;
import android.app.AppOpsManager;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.os.Process;
import android.provider.Settings;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

public class MainActivity extends Activity {
    private EditText coords;
    private TextView status;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        coords = findViewById(R.id.coords);
        status = findViewById(R.id.status);

        if (Prefs.hasCoords(this)) {
            coords.setText(String.format(Locale.US, "%.6f, %.6f", Prefs.lat(this), Prefs.lon(this)));
        }

        findViewById(R.id.start).setOnClickListener(v -> onStartClicked());
        findViewById(R.id.stop).setOnClickListener(v -> {
            MockLocationService.stop(this);
            coords.postDelayed(this::refresh, 300);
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

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void onStartClicked() {
        double[] ll = parse(coords.getText().toString());
        if (ll == null) {
            Toast.makeText(this, "Format attendu : 48.8584, 2.2945", Toast.LENGTH_LONG).show();
            return;
        }
        if (!isMockApp()) {
            Toast.makeText(this,
                    "Options développeur → « Sélectionner une application de position fictive » → Position Fixe",
                    Toast.LENGTH_LONG).show();
            return;
        }
        MockLocationService.start(this, ll[0], ll[1]);
        coords.postDelayed(this::refresh, 300);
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
            sb.append(String.format(Locale.US, "🟢 Active : %.6f, %.6f", Prefs.lat(this), Prefs.lon(this)));
        } else {
            sb.append("⚪ Désactivée");
        }
        sb.append("\n").append(isMockApp()
                ? "✓ Application de position fictive sélectionnée"
                : "✗ Pas encore sélectionnée dans les options développeur");
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        sb.append("\n").append(pm.isIgnoringBatteryOptimizations(getPackageName())
                ? "✓ Optimisation batterie ignorée"
                : "! Optimisation batterie active (risque d'arrêt)");
        status.setText(sb.toString());
    }
}
