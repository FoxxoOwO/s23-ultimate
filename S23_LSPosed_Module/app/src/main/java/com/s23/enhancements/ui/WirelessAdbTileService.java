package com.s23.enhancements.ui;

import android.database.ContentObserver;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.widget.Toast;

import com.s23.enhancements.AdbTiles;
import com.s23.enhancements.R;

/** Quick Settings tile toggling wireless debugging (Android 11+). */
public final class WirelessAdbTileService extends TileService {

    private ContentObserver mObserver;

    @Override
    public void onStartListening() {
        updateTile();
        if (mObserver == null) {
            mObserver = AdbTiles.registerObserver(
                    this, AdbTiles.ADB_WIFI_ENABLED, this::updateTile);
        }
    }

    @Override
    public void onStopListening() {
        unregisterObserver();
    }

    @Override
    public void onDestroy() {
        unregisterObserver();
        super.onDestroy();
    }

    private void unregisterObserver() {
        AdbTiles.unregisterObserver(this, mObserver);
        mObserver = null;
    }

    @Override
    public void onClick() {
        Runnable toggle = () -> {
            boolean on = AdbTiles.isOn(this, AdbTiles.ADB_WIFI_ENABLED);
            if (!AdbTiles.set(this, AdbTiles.ADB_WIFI_ENABLED, !on)) {
                Toast.makeText(this, R.string.tile_wifi_adb_error, Toast.LENGTH_SHORT).show();
            }
            updateTile();
        };
        if (isLocked()) {
            unlockAndRun(toggle);
        } else {
            toggle.run();
        }
    }

    private void updateTile() {
        Tile tile = getQsTile();
        if (tile == null) return;
        boolean on = AdbTiles.isOn(this, AdbTiles.ADB_WIFI_ENABLED);
        tile.setLabel(getString(R.string.tile_wifi_adb_label));
        tile.setState(on ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        tile.setContentDescription(getString(on
                ? R.string.tile_wifi_adb_on : R.string.tile_wifi_adb_off));
        tile.updateTile();
    }
}
