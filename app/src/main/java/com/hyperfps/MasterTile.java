package com.hyperfps;

import android.content.SharedPreferences;
import android.graphics.drawable.Icon;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** Quick Settings tile that toggles the HyperFPS master switch. */
public class MasterTile extends TileService {

    @Override
    public void onStartListening() {
        super.onStartListening();
        refresh();
    }

    @Override
    public void onClick() {
        super.onClick();
        SharedPreferences sp = Store.config(this);
        boolean on = !sp.getBoolean(Config.MASTER_EN, true);
        sp.edit().putBoolean(Config.MASTER_EN, on).apply();
        // The hook reads settings when an app starts, so already running apps need a restart.
        Store.app(this).edit().putBoolean("dirty", true).apply();
        refresh();
    }

    private void refresh() {
        Tile t = getQsTile();
        if (t == null) return;
        boolean on = Store.config(this).getBoolean(Config.MASTER_EN, true);
        t.setLabel("HyperFPS");
        t.setSubtitle(on ? "On" : "Off");
        t.setIcon(Icon.createWithResource(this, R.drawable.ic_apps));
        t.setState(on ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        t.updateTile();
    }
}
