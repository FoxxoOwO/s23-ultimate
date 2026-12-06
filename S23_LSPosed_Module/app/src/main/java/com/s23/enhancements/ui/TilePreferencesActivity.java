package com.s23.enhancements.ui;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.util.Log;

/**
 * Target of a long-press on one of our Quick Settings tiles. Android resolves an activity with
 * TileService.ACTION_QS_TILE_PREFERENCES and passes the pressed tile's component in
 * Intent.EXTRA_COMPONENT_NAME; we forward the user to the matching settings screen.
 */
public final class TilePreferencesActivity extends Activity {

    private static final String TAG = "S23Enhancer";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Intent intent = getIntent();
        ComponentName tile = null;
        if (intent != null) {
            if (Build.VERSION.SDK_INT >= 33) {
                tile = intent.getParcelableExtra(Intent.EXTRA_COMPONENT_NAME, ComponentName.class);
            } else {
                @SuppressWarnings("deprecation")
                ComponentName legacy = intent.getParcelableExtra(Intent.EXTRA_COMPONENT_NAME);
                tile = legacy;
            }
        }
        String name = tile == null ? "" : tile.getClassName();
        Intent target;
        if (name.endsWith("OutdoorModeTileService")) {
            target = new Intent(this, MainActivity.class);
            target.putExtra(MainActivity.EXTRA_FOLDER, MainActivity.FOLDER_DISPLAY);
            target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        } else if (name.endsWith("PdBypassTileService")) {
            target = new Intent(this, MainActivity.class);
            target.putExtra(MainActivity.EXTRA_FOLDER, MainActivity.FOLDER_BATTERY);
            target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        } else if (name.endsWith("WirelessAdbTileService")) {
            // Some skins expose a dedicated screen, others only the Developer options root.
            target = new Intent("android.settings.WIRELESS_DEBUGGING_SETTINGS");
            target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (target.resolveActivity(getPackageManager()) == null) {
                target = new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS);
                target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            }
        } else {
            // USB ADB tile (or an unknown caller): developer options holds both ADB switches.
            target = new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS);
            target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        try {
            startActivity(target);
        } catch (Throwable t) {
            Log.w(TAG, "Could not open tile settings: " + t.getMessage());
            Intent fallback = new Intent(this, MainActivity.class);
            fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            try {
                startActivity(fallback);
            } catch (Throwable ignored) {
            }
        }
        finish();
    }
}
