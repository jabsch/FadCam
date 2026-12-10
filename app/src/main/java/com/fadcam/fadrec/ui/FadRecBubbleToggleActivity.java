package com.fadcam.fadrec.ui;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Toast;

import androidx.core.content.ContextCompat;

import com.fadcam.Constants;
import com.fadcam.FLog;
import com.fadcam.R;
import com.fadcam.SharedPreferencesManager;
import com.fadcam.utils.ServiceUtils;

/**
 * Invisible activity behind the "Floating bubble" app shortcut (long-press the JaCam icon).
 * Turns the compact FadRec bubble on, or off when it is already showing. Turning it on also
 * sets FadRec Settings > Floating controls to Compact bubble. Without the "Display over
 * other apps" permission it opens that Android screen instead.
 */
public class FadRecBubbleToggleActivity extends Activity {

    private static final String TAG = "FadRecBubbleToggle";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // Exported so the launcher can start it like the other shortcut targets; other
        // apps need Security > Allow Other Apps to Trigger
        if (!com.fadcam.ExternalTriggerGate.allows(this)) {
            finish();
            return;
        }
        try {
            toggle();
        } catch (Exception e) {
            FLog.e(TAG, "Could not toggle the bubble", e);
            Toast.makeText(this, R.string.fadrec_bubble_failed_toast, Toast.LENGTH_SHORT).show();
        }
        finish();
    }

    private void toggle() {
        SharedPreferencesManager prefs = SharedPreferencesManager.getInstance(this);
        if (ServiceUtils.isServiceRunning(this, FadRecBubbleService.class)) {
            prefs.setFloatingControlsEnabled(false);
            sendBroadcast(new Intent("com.fadcam.fadrec.ACTION_SERVICE_TERMINATED").setPackage(getPackageName()));
            stopService(new Intent(this, FadRecBubbleService.class));
            Toast.makeText(this, R.string.shortcut_fadrec_bubble_off_toast, Toast.LENGTH_SHORT).show();
            return;
        }

        prefs.setFadRecOverlayStyle(Constants.FADREC_OVERLAY_STYLE_BUBBLE);
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, R.string.shortcut_fadrec_bubble_permission_toast, Toast.LENGTH_LONG).show();
            Intent perm = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            perm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(perm);
            return;
        }
        prefs.setFloatingControlsEnabled(true);
        stopService(new Intent(this, AnnotationService.class));
        ContextCompat.startForegroundService(this, new Intent(this, FadRecBubbleService.class));
    }
}
