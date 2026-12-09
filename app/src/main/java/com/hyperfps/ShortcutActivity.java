package com.hyperfps;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.widget.Toast;

/** Handles the launcher shortcuts (long-press the app icon): Soft reboot and Boost. */
public class ShortcutActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String action = getIntent() == null ? null : getIntent().getAction();

        if ("com.hyperfps.BOOST".equals(action)) {
            Toast.makeText(this, "Boosting...", Toast.LENGTH_SHORT).show();
            final Activity self = this;
            new Thread(() -> {
                final RootUtil.Result r = RootUtil.boost();
                runOnUiThread(() -> {
                    Toast.makeText(self, r.code == 0 ? "Boost done" : "Boost failed. Is root granted?",
                            Toast.LENGTH_SHORT).show();
                    finish();
                });
            }).start();
            return;
        }

        if ("com.hyperfps.SOFT_REBOOT".equals(action)) {
            new AlertDialog.Builder(this)
                    .setTitle("Soft reboot")
                    .setMessage("The system UI will restart and all apps will close. Continue?")
                    .setPositiveButton("Soft reboot", (d, w) -> {
                        RootUtil.softRebootNow(this);
                        finish();
                    })
                    .setNegativeButton("Cancel", (d, w) -> finish())
                    .setOnCancelListener(d -> finish())
                    .show();
            return;
        }

        finish();
    }
}
