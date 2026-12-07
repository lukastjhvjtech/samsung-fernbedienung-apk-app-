package de.example.tvremote;

import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.GridLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends AppCompatActivity {

    private TvController controller;
    private IrSender irSender;
    private final List<TvDevice> devices = new ArrayList<>();
    private ArrayAdapter<TvDevice> adapter;

    private TextView tvStatus;
    private Button btnScan;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        // --- TabHost verkabeln (AppCompatActivity nutzt eigenes Layout) ---
        android.widget.TabHost tabHost = findViewById(android.R.id.tabhost);
        tabHost.setup();
        android.widget.TabHost.TabSpec s1 = tabHost.newTabSpec("net");
        s1.setIndicator(getString(R.string.tab_net));
        s1.setContent(R.id.tab_net);
        android.widget.TabHost.TabSpec s2 = tabHost.newTabSpec("ir");
        s2.setIndicator(getString(R.string.tab_ir));
        s2.setContent(R.id.tab_ir);
        tabHost.addTab(s1);
        tabHost.addTab(s2);

        controller = new TvController(this);
        irSender = new IrSender(this);

        tvStatus = findViewById(R.id.tvStatus);
        btnScan = findViewById(R.id.btnScan);

        // Spinner für gefundene TVs
        adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, devices);
        androidx.appcompat.widget.AppCompatSpinner spinner =
                findViewById(R.id.spTv);
        spinner.setAdapter(adapter);

        // Ziffernblock 1-9, -, 0, -- (wie Original-Fernbedienung)
        GridLayout grid = findViewById(R.id.gridDigits);
        int[] keys = {1,2,3,4,5,6,7,8,9,-1,0,-2};
        for (int k : keys) {
            Button b = new Button(this);
            b.setText(k == -1 ? "−" : k == -2 ? "--" : String.valueOf(k));
            b.setBackgroundResource(android.R.drawable.btn_default); // Fallback-Look
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = dp(72); lp.height = dp(56);
            lp.setMargins(dp(4), dp(4), dp(4), dp(4));
            b.setLayoutParams(lp);
            b.setTextColor(getColor(android.R.color.white));
            b.setOnClickListener(v -> sendKey(digitName(k)));
            grid.addView(b);
        }

        // IR-Reiter: nur aktivieren wenn Hardware vorhanden
        Button btnIrPower = findViewById(R.id.btnIrPower);
        if (irSender.hasIr()) {
            btnIrPower.setEnabled(true);
            findViewById(R.id.tvIrInfo).setVisibility(TextView.GONE);
            btnIrPower.setOnClickListener(v ->
                    irSender.sendNec(IrSender.KEY_POWER));
        }

        // Tasten belegen
        findViewById(R.id.btnPower).setOnClickListener(v -> power());
        findViewById(R.id.btnMute).setOnClickListener(v -> sendKey("Mute"));
        findViewById(R.id.btnSource).setOnClickListener(v -> sendKey("Source"));
        findViewById(R.id.btnGuide).setOnClickListener(v -> sendKey("Guide"));
        findViewById(R.id.btnVolUp).setOnClickListener(v -> volume(+5));
        findViewById(R.id.btnVolDown).setOnClickListener(v -> volume(-5));
        findViewById(R.id.btnChUp).setOnClickListener(v -> sendKey("ChannelUp"));
        findViewById(R.id.btnChDown).setOnClickListener(v -> sendKey("ChannelDown"));
        findViewById(R.id.btnUp).setOnClickListener(v -> sendKey("Up"));
        findViewById(R.id.btnDown).setOnClickListener(v -> sendKey("Down"));
        findViewById(R.id.btnLeft).setOnClickListener(v -> sendKey("Left"));
        findViewById(R.id.btnRight).setOnClickListener(v -> sendKey("Right"));
        findViewById(R.id.btnOk).setOnClickListener(v -> sendKey("Select"));
        findViewById(R.id.btnBack).setOnClickListener(v -> sendKey("Back"));
        findViewById(R.id.btnHome).setOnClickListener(v -> sendKey("Home"));

        btnScan.setOnClickListener(v -> startScan());
        maybeRequestPermissions();
    }

    /** Name der Zifferntaste für RC:SendKey (UPnP/DTV-Standardnamen). */
    private static String digitName(int k) {
        if (k == -1) return "Dot";
        if (k == -2) return "Enter";
        return "Digit" + k;
    }

    private void maybeRequestPermissions() {
        if (Build.VERSION.SDK_INT >= 33) {
            if (ContextCompat.checkSelfPermission(this,
                    Manifest.permission.NEARBY_WIFI_DEVICES)
                    != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this,
                        new String[]{Manifest.permission.NEARBY_WIFI_DEVICES}, 1);
            }
        }
    }

    private void startScan() {
        btnScan.setEnabled(false);
        tvStatus.setText("Suche TVs im WLAN …");
        devices.clear();
        adapter.notifyDataSetChanged();
        controller.scan(new TvController.Callback() {
            @Override public void onDeviceFound(TvDevice d) {
                devices.add(d);
                adapter.notifyDataSetChanged();
                tvStatus.setText("Gefunden: " + d.name);
            }
            @Override public void onScanFinished(int count) {
                btnScan.setEnabled(true);
                if (count == 0) {
                    tvStatus.setText(R.string.no_tv);
                } else {
                    tvStatus.setText(count + " TV(s) gefunden – bitte auswählen.");
                }
            }
            @Override public void onError(String m) {
                btnScan.setEnabled(true);
                tvStatus.setText("Fehler: " + m);
            }
        });
    }

    private TvDevice selected() {
        if (devices.isEmpty()) {
            Toast.makeText(this, R.string.no_tv, Toast.LENGTH_SHORT).show();
            return null;
        }
        androidx.appcompat.widget.AppCompatSpinner sp = findViewById(R.id.spTv);
        int i = sp.getSelectedItemPosition();
        return devices.get(i >= 0 && i < devices.size() ? i : 0);
    }

    private void sendKey(String name) {
        TvDevice d = selected();
        if (d != null) controller.sendKey(d, name);
    }

    private int currentVolume = 15;

    private void volume(int delta) {
        TvDevice d = selected();
        if (d == null) return;
        currentVolume = Math.max(0, Math.min(100, currentVolume + delta));
        controller.setVolume(d, currentVolume);
    }

    private void power() {
        TvDevice d = selected();
        if (d != null) controller.powerToggle(d);
    }

    private int dp(int v) {
        return Math.round(getResources().getDisplayMetrics().density * v);
    }
}
