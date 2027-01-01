package com.fadcam.ui;

import android.annotation.SuppressLint;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.fadcam.Utils;

import java.util.List;

/**
 * One-tap zoom in / zoom out buttons next to the zoom tile (Home) and in
 * fullscreen preview. A tap moves one step through the same ratio list the zoom
 * slider uses (0.5x steps). Holding a button keeps stepping until released.
 */
public final class ZoomStepButtons {

    /** Applies one step; return false when the end of the range was reached. */
    public interface StepAction {
        boolean step(boolean zoomIn);
    }

    private static final long REPEAT_START_DELAY_MS = 400L;
    private static final long REPEAT_INTERVAL_MS = 160L;

    private ZoomStepButtons() {}

    /**
     * Next ratio from {@code ratios} (sorted ascending) above or below {@code current}.
     * A pinch can leave the zoom between list entries (e.g. 1.27x): zoom in then goes
     * to 1.5x and zoom out to 1.0x. Returns {@code current} at either end.
     */
    public static float nextRatio(@Nullable List<Float> ratios, float current, boolean zoomIn) {
        if (ratios == null || ratios.isEmpty()) return current;
        if (zoomIn) {
            for (Float r : ratios) {
                if (r != null && r > current + 0.01f) return r;
            }
        } else {
            for (int i = ratios.size() - 1; i >= 0; i--) {
                Float r = ratios.get(i);
                if (r != null && r < current - 0.01f) return r;
            }
        }
        return current;
    }

    /** Wires tap, hold-to-repeat, press haptic and press scale on one button. */
    @SuppressLint("ClickableViewAccessibility")
    public static void attach(@Nullable View button, boolean zoomIn, @NonNull StepAction action) {
        if (button == null) return;
        final Handler handler = new Handler(Looper.getMainLooper());
        final boolean[] repeated = {false};
        final Runnable repeat = new Runnable() {
            @Override
            public void run() {
                repeated[0] = true;
                if (action.step(zoomIn)) {
                    Utils.pressTick(button);
                    handler.postDelayed(this, REPEAT_INTERVAL_MS);
                }
            }
        };
        // Taps (and TalkBack double-taps) arrive here; a hold's release does not.
        button.setOnClickListener(v -> action.step(zoomIn));
        button.setOnTouchListener((v, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    repeated[0] = false;
                    Utils.pressTick(v);
                    v.animate().cancel();
                    v.animate().scaleX(1.08f).scaleY(1.08f).setDuration(90)
                            .setInterpolator(new DecelerateInterpolator()).start();
                    handler.postDelayed(repeat, REPEAT_START_DELAY_MS);
                    return false;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    handler.removeCallbacks(repeat);
                    v.animate().cancel();
                    v.animate().scaleX(1f).scaleY(1f).setDuration(120)
                            .setInterpolator(new DecelerateInterpolator()).start();
                    if (repeated[0]) {
                        // Already stepped while held: swallow the release so no extra click
                        v.setPressed(false);
                        return true;
                    }
                    return false;
                default:
                    return false;
            }
        });
        button.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(@NonNull View v) {}
            @Override public void onViewDetachedFromWindow(@NonNull View v) {
                handler.removeCallbacks(repeat);
            }
        });
    }
}
