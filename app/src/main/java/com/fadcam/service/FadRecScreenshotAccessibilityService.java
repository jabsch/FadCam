package com.fadcam.service;

import com.fadcam.Log;
import com.fadcam.FLog;
import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.hardware.HardwareBuffer;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Display;
import android.view.accessibility.AccessibilityEvent;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.fadcam.Constants;
import com.fadcam.R;
import com.fadcam.utils.PhotoStorageHelper;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class FadRecScreenshotAccessibilityService extends AccessibilityService {
    private static final String TAG = "FadRecScreenshotSvc";
    private static final String PREFS_NAME = "fadrec_screenshot_shortcut";
    private static final String KEY_PENDING_CAPTURE = "pending_capture";
    // The shortcut sends its trigger twice (a retry for a late-connecting service),
    // so requests this close together are one screenshot.
    private static final long DUPLICATE_TRIGGER_WINDOW_MS = 1500L;

    private final ExecutorService screenshotExecutor = Executors.newSingleThreadExecutor();
    private long lastCaptureRequestMs = 0L;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final BroadcastReceiver triggerReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null || !Constants.ACTION_TRIGGER_FADREC_SCREENSHOT.equals(intent.getAction())) {
                return;
            }
            FLog.d(TAG, "Trigger broadcast received in accessibility service.");
            // This trigger is handled now; the pending flag is only for a service that wasn't running
            consumePendingCapture();
            if (intent.getBooleanExtra(Constants.EXTRA_FADREC_SYSTEM_SCREENSHOT, false)) {
                // Android's own screenshot: on Pixel its preview has Capture more, which scrolls
                // the app for a long (scrolling) screenshot. No public API does that for other apps.
                boolean triggered = performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT);
                FLog.d(TAG, "System screenshot (for scrolling capture) triggered=" + triggered);
                if (!triggered) showToast(R.string.screenshot_capture_failed);
                return;
            }
            captureNow();
        }
    };
    private boolean receiverRegistered = false;

    @Override
    public void onCreate() {
        super.onCreate();
        FLog.d(TAG, "Accessibility screenshot service created.");
        ensureReceiverRegistered();
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        ensureReceiverRegistered();
        if (consumePendingCapture()) {
            FLog.d(TAG, "Pending screenshot request consumed on service connected.");
            captureNow();
        }
    }

    private void ensureReceiverRegistered() {
        if (receiverRegistered) {
            return;
        }
        try {
            IntentFilter filter = new IntentFilter(Constants.ACTION_TRIGGER_FADREC_SCREENSHOT);
            androidx.core.content.ContextCompat.registerReceiver(this, triggerReceiver, filter, androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED);
            receiverRegistered = true;
            FLog.d(TAG, "Screenshot trigger receiver registered.");
        } catch (Exception e) {
            FLog.w(TAG, "Failed to register screenshot trigger receiver", e);
        }
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // No-op. This service is only used for screenshot automation.
    }

    @Override
    public void onInterrupt() {
        // No-op.
    }

    @Override
    public void onDestroy() {
        if (receiverRegistered) {
            try {
                unregisterReceiver(triggerReceiver);
            } catch (Exception ignored) {
            }
            receiverRegistered = false;
        }
        screenshotExecutor.shutdown();
        super.onDestroy();
        FLog.d(TAG, "Accessibility screenshot service destroyed.");
    }

    private void captureNow() {
        FLog.d(TAG, "captureNow invoked");
        long now = android.os.SystemClock.uptimeMillis();
        if (lastCaptureRequestMs > 0L && now - lastCaptureRequestMs < DUPLICATE_TRIGGER_WINDOW_MS) {
            FLog.d(TAG, "Duplicate screenshot trigger ignored.");
            return;
        }
        lastCaptureRequestMs = now;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            FLog.d(TAG, "Using takeScreenshot API (R+).");
            takeScreenshot(Display.DEFAULT_DISPLAY, screenshotExecutor,
                    new TakeScreenshotCallback() {
                        @Override
                        public void onSuccess(@NonNull ScreenshotResult screenshotResult) {
                            FLog.d(TAG, "takeScreenshot success callback.");
                            saveScreenshotResult(screenshotResult);
                        }

                        @Override
                        public void onFailure(int errorCode) {
                            FLog.e(TAG, "takeScreenshot failed. errorCode=" + errorCode);
                            showToast(R.string.screenshot_capture_failed);
                        }
                    });
            return;
        }

        // API 28-29 fallback: system screenshot action without direct bitmap callback.
        boolean triggered = performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT);
        FLog.d(TAG, "Using GLOBAL_ACTION_TAKE_SCREENSHOT fallback. triggered=" + triggered);
        showToast(triggered ? R.string.screenshot_capture_system_saved : R.string.screenshot_capture_failed);
    }

    private void saveScreenshotResult(@NonNull ScreenshotResult screenshotResult) {
        Bitmap hardwareBitmap = null;
        Bitmap copyBitmap = null;
        @Nullable HardwareBuffer hardwareBuffer = screenshotResult.getHardwareBuffer();
        try {
            if (hardwareBuffer == null) {
                showToast(R.string.screenshot_capture_failed);
                return;
            }
            hardwareBitmap = Bitmap.wrapHardwareBuffer(hardwareBuffer, screenshotResult.getColorSpace());
            if (hardwareBitmap == null) {
                showToast(R.string.screenshot_capture_failed);
                return;
            }
            copyBitmap = hardwareBitmap.copy(Bitmap.Config.ARGB_8888, false);
            if (copyBitmap == null) {
                showToast(R.string.screenshot_capture_failed);
                return;
            }
            Uri savedUri = PhotoStorageHelper.saveJpegBitmap(
                    getApplicationContext(),
                    copyBitmap,
                    false,
                    PhotoStorageHelper.ShotSource.FADREC);
            if (savedUri != null) {
                FLog.i(TAG, "Screenshot saved successfully. uri=" + savedUri);
                clearPendingCapture();
                Intent updateIntent = new Intent(Constants.ACTION_RECORDING_COMPLETE);
                updateIntent.putExtra(Constants.EXTRA_RECORDING_SUCCESS, true);
                updateIntent.putExtra(Constants.EXTRA_RECORDING_URI_STRING, savedUri.toString());
                sendBroadcast(updateIntent.setPackage(getPackageName()));
                showToast(R.string.screenshot_capture_saved);
            } else {
                FLog.e(TAG, "Screenshot save failed: PhotoStorageHelper returned null URI.");
                showToast(R.string.screenshot_capture_failed);
            }
        } catch (Exception e) {
            FLog.e(TAG, "saveScreenshotResult exception", e);
            showToast(R.string.screenshot_capture_failed);
        } finally {
            if (copyBitmap != null && !copyBitmap.isRecycled()) {
                copyBitmap.recycle();
            }
            if (hardwareBitmap != null && !hardwareBitmap.isRecycled()) {
                hardwareBitmap.recycle();
            }
            if (hardwareBuffer != null) {
                hardwareBuffer.close();
            }
        }
    }

    private void showToast(int messageResId) {
        mainHandler.post(() -> android.widget.Toast.makeText(
                getApplicationContext(),
                messageResId,
                android.widget.Toast.LENGTH_SHORT
        ).show());
    }

    public static boolean isServiceEnabled(@NonNull Context context) {
        try {
            int enabled = Settings.Secure.getInt(
                    context.getContentResolver(),
                    Settings.Secure.ACCESSIBILITY_ENABLED
            );
            if (enabled != 1) {
                return false;
            }
            String enabledServices = Settings.Secure.getString(
                    context.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            );
            if (enabledServices == null) {
                return false;
            }
            ComponentName componentName = new ComponentName(context, FadRecScreenshotAccessibilityService.class);
            // Compare parsed entries so the short "pkg/.Class" form also counts
            boolean enabledForApp = false;
            android.text.TextUtils.SimpleStringSplitter splitter = new android.text.TextUtils.SimpleStringSplitter(':');
            splitter.setString(enabledServices);
            for (String entry : splitter) {
                if (componentName.equals(ComponentName.unflattenFromString(entry))) {
                    enabledForApp = true;
                    break;
                }
            }
            FLog.d(TAG, "isServiceEnabled=" + enabledForApp + ", enabledServices=" + enabledServices);
            return enabledForApp;
        } catch (Exception e) {
            FLog.w(TAG, "isServiceEnabled check failed", e);
            return false;
        }
    }

    private boolean consumePendingCapture() {
        try {
            android.content.SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
            boolean pending = prefs.getBoolean(KEY_PENDING_CAPTURE, false);
            if (pending) {
                prefs.edit().putBoolean(KEY_PENDING_CAPTURE, false).apply();
            }
            return pending;
        } catch (Exception ignored) {
            return false;
        }
    }

    private void clearPendingCapture() {
        try {
            getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                    .edit()
                    .putBoolean(KEY_PENDING_CAPTURE, false)
                    .apply();
        } catch (Exception ignored) {
        }
    }

    public static void markPendingCapture(@NonNull Context context) {
        try {
            context.getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                    .edit()
                    .putBoolean(KEY_PENDING_CAPTURE, true)
                    .apply();
        } catch (Exception ignored) {
        }
    }
}
