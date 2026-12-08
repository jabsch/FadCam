package com.fadcam.fadrec;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Handler;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.fadcam.Constants;
import com.fadcam.FLog;

/**
 * Listens to the accelerometer during a FadRec recording and calls back once the phone is
 * shaken firmly. A shake is two strong jolts inside {@link #SHAKE_WINDOW_MS}, so a single
 * bump, a step or setting the phone down does not end the recording.
 * <p>
 * Sensitivity comes from FadRec Settings > Shake to stop: a lower g-force threshold means a
 * gentler shake is enough. Shakes in the first {@link #ARM_DELAY_MS} after starting are
 * ignored, so picking the phone up right after tapping Record doesn't stop it.
 */
public class ShakeToStopDetector implements SensorEventListener {

    private static final String TAG = "ShakeToStop";

    /** Time after start() during which shakes are ignored. */
    static final long ARM_DELAY_MS = 2000;
    /** Both jolts must land inside this window. */
    static final long SHAKE_WINDOW_MS = 900;
    /** Jolts closer together than this are one jolt (the same swing). */
    static final long MIN_GAP_MS = 120;
    /** Jolts needed for a shake. */
    static final int JOLTS_NEEDED = 2;

    public interface Listener {
        void onShake();
    }

    private final SensorManager sensorManager;
    @Nullable
    private final Sensor accelerometer;
    private final Listener listener;
    private final Handler handler;

    private float thresholdG = 2.7f;
    private boolean running;
    private long armedAtMs;
    private long firstJoltMs;
    private long lastJoltMs;
    private int jolts;
    private boolean fired;

    public ShakeToStopDetector(@NonNull Context context, @NonNull Handler handler, @NonNull Listener listener) {
        this.sensorManager = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
        this.accelerometer = sensorManager != null
                ? sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
                : null;
        this.handler = handler;
        this.listener = listener;
    }

    /** g-force threshold for a sensitivity setting, or 0 when shake-to-stop is off. */
    public static float thresholdFor(String sensitivity) {
        if (Constants.SHAKE_HIGH.equals(sensitivity)) return 2.1f;
        if (Constants.SHAKE_MEDIUM.equals(sensitivity)) return 2.7f;
        if (Constants.SHAKE_LOW.equals(sensitivity)) return 3.4f;
        return 0f;
    }

    /** Starts listening. Does nothing when the setting is off or the phone has no accelerometer. */
    public synchronized void start(String sensitivity) {
        float threshold = thresholdFor(sensitivity);
        if (threshold <= 0f || accelerometer == null || sensorManager == null) {
            stop();
            return;
        }
        thresholdG = threshold;
        reset();
        fired = false;
        armedAtMs = SystemClock.elapsedRealtime() + ARM_DELAY_MS;
        if (!running) {
            running = sensorManager.registerListener(this, accelerometer,
                    SensorManager.SENSOR_DELAY_GAME, handler);
            FLog.d(TAG, "Shake to stop listening (threshold " + thresholdG + "g): " + running);
        }
    }

    public synchronized void stop() {
        if (running && sensorManager != null) {
            sensorManager.unregisterListener(this);
            FLog.d(TAG, "Shake to stop no longer listening");
        }
        running = false;
        reset();
    }

    private void reset() {
        jolts = 0;
        firstJoltMs = 0;
        lastJoltMs = 0;
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (event == null || event.values == null || event.values.length < 3) return;
        boolean shake = onSample(event.values[0], event.values[1], event.values[2],
                SystemClock.elapsedRealtime());
        if (shake) {
            listener.onShake();
        }
    }

    /**
     * Feeds one accelerometer sample (m/s²). Returns true exactly once, when the shake
     * completes. Package-private so the gesture logic can be unit tested.
     */
    synchronized boolean onSample(float x, float y, float z, long nowMs) {
        if (!running || fired || nowMs < armedAtMs) return false;
        float gX = x / SensorManager.GRAVITY_EARTH;
        float gY = y / SensorManager.GRAVITY_EARTH;
        float gZ = z / SensorManager.GRAVITY_EARTH;
        double gForce = Math.sqrt(gX * gX + gY * gY + gZ * gZ);
        if (gForce < thresholdG) return false;

        if (lastJoltMs != 0 && nowMs - lastJoltMs < MIN_GAP_MS) {
            return false; // same swing
        }
        if (firstJoltMs == 0 || nowMs - firstJoltMs > SHAKE_WINDOW_MS) {
            firstJoltMs = nowMs;
            jolts = 0;
        }
        lastJoltMs = nowMs;
        jolts++;
        if (jolts >= JOLTS_NEEDED) {
            fired = true;
            reset();
            FLog.i(TAG, "Shake detected (" + String.format(java.util.Locale.US, "%.1f", gForce) + "g)");
            return true;
        }
        return false;
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
        // not needed
    }

    /** Test hook: marks the detector as running and armed without a real sensor. */
    synchronized void startForTest(float threshold, long nowMs) {
        thresholdG = threshold;
        running = true;
        fired = false;
        reset();
        armedAtMs = nowMs;
    }
}
