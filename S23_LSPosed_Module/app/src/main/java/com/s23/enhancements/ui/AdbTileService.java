package com.s23.enhancements.ui;

import android.database.ContentObserver;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.widget.Toast;

import com.s23.enhancements.AdbTiles;
import com.s23.enhancements.R;

/** Quick Settings tile toggling USB/network ADB via WRITE_SECURE_SETTINGS. */
public final class AdbTileService extends TileService {

    private ContentObserver mObserver;

    @Override
    public void onStartListening() {
        updateTile();
        if (mObserver == null) {
            mObserver = AdbTiles.registerObserver(this, AdbTiles.ADB_ENABLED, this::updateTile);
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
            boolean on = AdbTiles.isOn(this, AdbTiles.ADB_ENABLED);
            if (!AdbTiles.set(this, AdbTiles.ADB_ENABLED, !on)) {
                Toast.makeText(this, R.string.tile_adb_error, Toast.LENGTH_SHORT).show();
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
        boolean on = AdbTiles.isOn(this, AdbTiles.ADB_ENABLED);
        tile.setLabel(getString(R.string.tile_adb_label));
        tile.setState(on ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        tile.setContentDescription(getString(on
                ? R.string.tile_adb_on : R.string.tile_adb_off));
        tile.updateTile();
    }
}
