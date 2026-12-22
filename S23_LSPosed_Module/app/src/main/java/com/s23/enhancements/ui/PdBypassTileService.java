package com.s23.enhancements.ui;

import android.database.ContentObserver;
import android.graphics.drawable.Icon;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.util.Log;

import com.s23.enhancements.PdBypassPolicy;
import com.s23.enhancements.R;
import com.s23.enhancements.SettingsMirror;

/**
 * Quick Settings tile for toggling Samsung PD Charging Bypass globally.
 */
public final class PdBypassTileService extends TileService {

    private static final String TAG = "PdBypassTile";

    private ContentObserver mObserver;

    @Override
    public void onStartListening() {
        super.onStartListening();
        updateTileState();
        if (mObserver == null) {
            mObserver = new ContentObserver(new Handler(Looper.getMainLooper())) {
                @Override
                public void onChange(boolean selfChange) {
                    updateTileState();
                }
            };
            try {
                getContentResolver().registerContentObserver(
                        Settings.Global.getUriFor(SettingsMirror.PREFIX + PdBypassPolicy.PREF_ENABLED),
                        false,
                        mObserver);
                getContentResolver().registerContentObserver(
                        Settings.System.getUriFor(PdBypassPolicy.SYSTEM_SETTING_PASS_THROUGH),
                        false,
                        mObserver);
            } catch (Throwable t) {
                Log.w(TAG, "Failed to register ContentObserver", t);
            }
        }
    }

    @Override
    public void onStopListening() {
        super.onStopListening();
        unregisterObserver();
    }

    @Override
    public void onDestroy() {
        unregisterObserver();
        super.onDestroy();
    }

    private void unregisterObserver() {
        if (mObserver != null) {
            try {
                getContentResolver().unregisterContentObserver(mObserver);
            } catch (Throwable ignored) {
            }
            mObserver = null;
        }
    }

    @Override
    public void onClick() {
        super.onClick();
        boolean next = !PdBypassController.isEnabled(this);
        PdBypassController.setEnabled(this, next);
        updateTileState();
    }

    private void updateTileState() {
        Tile tile = getQsTile();
        if (tile == null) return;
        try {
            boolean enabled = PdBypassController.isEnabled(this);
            boolean activeNow = enabled && PdBypassController.isDirectPowerActiveNow(this);
            tile.setLabel(getString(R.string.tile_pd_bypass_label));
            tile.setIcon(Icon.createWithResource(this, R.drawable.ic_pd_bypass));
            if (enabled) {
                tile.setState(Tile.STATE_ACTIVE);
                tile.setSubtitle(getString(activeNow
                        ? R.string.tile_pd_bypass_active
                        : R.string.tile_pd_bypass_ready));
            } else {
                tile.setState(Tile.STATE_INACTIVE);
                tile.setSubtitle(getString(R.string.tile_pd_bypass_off));
            }
            tile.updateTile();
        } catch (Throwable t) {
            Log.w(TAG, "Failed to update QS tile", t);
        }
    }
}
