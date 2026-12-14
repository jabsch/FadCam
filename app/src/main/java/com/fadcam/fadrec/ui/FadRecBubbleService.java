package com.fadcam.fadrec.ui;

import android.animation.ValueAnimator;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;
import androidx.core.content.res.ResourcesCompat;

import com.fadcam.Constants;
import com.fadcam.FLog;
import com.fadcam.R;
import com.fadcam.SharedPreferencesManager;
import com.fadcam.fadrec.ScreenRecordingState;
import com.fadcam.fadrec.services.ScreenRecordingService;
import com.fadcam.utils.ServiceUtils;

/**
 * Compact floating bubble for FadRec (FadRec Settings > Floating controls > Compact bubble).
 * <p>
 * A small round button that stays on top of other apps. Tap it to open a short row of
 * controls (record, stop, pause or resume, open JaCam, close). Drag it anywhere; it snaps to
 * the nearest side and fades to the idle opacity when left alone. Drag it onto the close
 * target at the bottom of the screen to turn it off.
 * <p>
 * With "Hide bubble while recording" on, the bubble disappears as soon as a recording starts
 * so it isn't in the video, and comes back when the recording ends. Stop a hidden recording
 * by shaking the phone (when Shake to stop is on), from the notification, or from the
 * status bar chip.
 */
public class FadRecBubbleService extends Service {

    private static final String TAG = "FadRecBubble";
    // Channel importance can't be lowered after creation, so the quiet (MIN) channel has a new id
    // and the old LOW channel is deleted.
    private static final String CHANNEL_ID = "fadrec_bubble_quiet";
    private static final String OLD_CHANNEL_ID = "fadrec_bubble";
    private static final int NOTIFICATION_ID = 3004;

    public static final String ACTION_SHOW_BUBBLE = "com.fadcam.fadrec.bubble.SHOW";
    public static final String ACTION_TURN_OFF = "com.fadcam.fadrec.bubble.TURN_OFF";
    /** Sent by Settings when a bubble setting changed, so a running bubble picks it up. */
    public static final String ACTION_REFRESH_SETTINGS = "com.fadcam.fadrec.bubble.REFRESH";

    /** Color choices for FadRec Settings > Bubble color, in picker order. */
    public static final String[] COLOR_KEYS = {"dark", "white", "red", "blue", "green", "purple", "orange"};
    private static final int[] COLOR_VALUES = {0xFF1C1C1E, 0xFFF5F5F5, 0xFFD32F2F, 0xFF1E88E5,
            0xFF43A047, 0xFF8E24AA, 0xFFFB8C00};
    private static final long FADE_DELAY_MS = 2500;
    private static final long PANEL_AUTO_COLLAPSE_MS = 5000;

    private WindowManager windowManager;
    private SharedPreferencesManager prefs;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private FrameLayout bubbleView;
    private TextView bubbleIcon;
    private WindowManager.LayoutParams bubbleParams;

    private LinearLayout panelView;
    private WindowManager.LayoutParams panelParams;

    private FrameLayout closeTargetView;
    private WindowManager.LayoutParams closeTargetParams;

    private ScreenRecordingState recordingState = ScreenRecordingState.NONE;
    /** User asked to see the bubble during this recording (notification "Show bubble"). */
    private boolean showDuringThisRecording;
    /** Record tapped with hiding on: hide now so the first frames don't show the bubble. */
    private boolean hiddenForPendingStart;
    /** Bubble hidden for a moment so it isn't in a screenshot taken from its panel. */
    private boolean hiddenForScreenshot;
    /** Time for the hidden bubble to leave the screen before the screenshot is taken. */
    private static final long SCREENSHOT_HIDE_DELAY_MS = 350;
    private long lastOutsideCollapseMs;
    private boolean destroyed;
    private Typeface iconFont;
    private ValueAnimator snapAnimator;

    private BroadcastReceiver stateReceiver;

    private final Runnable fadeRunnable = () -> {
        if (bubbleView != null && panelView == null) {
            bubbleView.animate().alpha(prefs.getFadRecBubbleIdleOpacity() / 100f).setDuration(250).start();
        }
    };

    private final Runnable collapseRunnable = this::collapsePanel;

    /** The capture prompt was dismissed or never answered: bring the bubble back. */
    private final Runnable pendingStartTimeout = () -> {
        if (hiddenForPendingStart && recordingState == ScreenRecordingState.NONE) {
            hiddenForPendingStart = false;
            applyVisibility();
        }
    };

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
        // startForegroundService() needs this right away
        startForeground(NOTIFICATION_ID, buildNotification());

        prefs = SharedPreferencesManager.getInstance(this);
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        try {
            iconFont = ResourcesCompat.getFont(this, R.font.materialicons);
        } catch (Exception e) {
            iconFont = Typeface.DEFAULT;
        }

        if (!android.provider.Settings.canDrawOverlays(this)) {
            FLog.w(TAG, "Overlay permission missing, bubble not shown");
            sendBroadcast(new Intent("com.fadcam.fadrec.ANNOTATION_SERVICE_PERMISSION_ERROR")
                    .setPackage(getPackageName()));
            stopSelf();
            return;
        }

        try {
            createBubble();
        } catch (RuntimeException e) {
            FLog.e(TAG, "Could not show the bubble", e);
            android.widget.Toast.makeText(this, R.string.fadrec_bubble_failed_toast,
                    android.widget.Toast.LENGTH_LONG).show();
            prefs.setFloatingControlsEnabled(false);
            stopSelf();
            return;
        }
        registerStateReceiver();
        syncRecordingStateFromService();
        sendBroadcast(new Intent("com.fadcam.fadrec.ANNOTATION_SERVICE_READY").setPackage(getPackageName()));
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && intent.getAction() != null) {
            switch (intent.getAction()) {
                case ACTION_SHOW_BUBBLE:
                    showDuringThisRecording = recordingState != ScreenRecordingState.NONE;
                    applyVisibility();
                    break;
                case ACTION_TURN_OFF:
                    turnOff();
                    break;
                case ACTION_REFRESH_SETTINGS:
                    collapsePanel();
                    applyBubbleSettings();
                    applyVisibility();
                    scheduleFade();
                    break;
                default:
                    break;
            }
        } else {
            // Started again while running (switch toggled): tell the screen it's ready
            sendBroadcast(new Intent("com.fadcam.fadrec.ANNOTATION_SERVICE_READY").setPackage(getPackageName()));
        }
        return START_NOT_STICKY;
    }

    // ── Bubble ──

    private void createBubble() {
        int size = bubbleSize();
        bubbleView = new FrameLayout(this);
        bubbleIcon = new TextView(this);
        bubbleIcon.setTypeface(iconFont);
        bubbleIcon.setGravity(Gravity.CENTER);
        bubbleIcon.setTextSize(TypedValue.COMPLEX_UNIT_PX, size * 0.48f);
        bubbleView.addView(bubbleIcon, new FrameLayout.LayoutParams(size, size));
        bubbleView.setElevation(dp(6));

        bubbleParams = new WindowManager.LayoutParams(
                size, size, overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        bubbleParams.gravity = Gravity.TOP | Gravity.START;
        bubbleParams.x = screenWidth() - size - edgeInset(size);
        bubbleParams.y = screenHeight() / 3;

        bubbleView.setOnTouchListener(new BubbleTouchListener());
        windowManager.addView(bubbleView, bubbleParams);
        updateBubbleLook();
        scheduleFade();
    }

    private void updateBubbleLook() {
        if (bubbleView == null) return;
        int size = bubbleSize();
        GradientDrawable bg = new GradientDrawable();
        String shape = prefs.getFadRecBubbleShape();
        if (Constants.BUBBLE_SHAPE_CIRCLE.equals(shape)) {
            bg.setShape(GradientDrawable.OVAL);
        } else {
            bg.setShape(GradientDrawable.RECTANGLE);
            bg.setCornerRadius(Constants.BUBBLE_SHAPE_ROUNDED.equals(shape) ? size * 0.3f : dp(3));
        }
        boolean ringLook = Constants.BUBBLE_LOOK_RING.equals(prefs.getFadRecBubbleLook());
        int base = idleColor();
        boolean lightBase = isLight(base);
        String glyph;
        int glyphColor;
        int fill;
        int ring;
        switch (recordingState) {
            case IN_PROGRESS:
                fill = 0xF0D32F2F;
                ring = ringLook ? 0xFFD32F2F : 0x66FFFFFF;
                glyph = "stop";
                glyphColor = ringLook ? 0xFFD32F2F : 0xFFFFFFFF;
                break;
            case PAUSED:
                fill = 0xF0F9A825;
                ring = ringLook ? 0xFFF9A825 : 0x66FFFFFF;
                glyph = "pause";
                glyphColor = ringLook ? 0xFFF9A825 : 0xFF1A1A1A;
                break;
            default:
                fill = (base & 0x00FFFFFF) | 0xF0000000;
                if (ringLook) {
                    // Outline only: clear middle, no record dot, solid edge in the chosen color
                    // (dark has no visible edge on dark screens, so it uses white)
                    ring = Constants.BUBBLE_COLOR_DARK.equals(prefs.getFadRecBubbleColor()) ? 0xFFFFFFFF : base;
                    glyph = "";
                    glyphColor = 0;
                } else {
                    ring = lightBase ? 0x33000000 : 0x55FFFFFF;
                    glyph = "fiber_manual_record";
                    glyphColor = base == COLOR_VALUES[0] || lightBase ? 0xFFFF5252 : 0xFFFFFFFF;
                    if (base == COLOR_VALUES[2]) glyphColor = 0xFFFFFFFF;
                }
                break;
        }
        if (ringLook) {
            // A faint tint keeps the middle touchable-looking without hiding what is behind it
            bg.setColor(0x14000000);
            bg.setStroke(Math.max(dp(2.5f), Math.round(size * 0.07f)), ring);
            bubbleView.setElevation(0);
        } else {
            bg.setColor(fill);
            bg.setStroke(dp(1.5f), ring);
            bubbleView.setElevation(dp(6));
        }
        bubbleView.setBackground(bg);
        bubbleIcon.setText(glyph);
        bubbleIcon.setTextColor(glyphColor);
        bubbleView.setContentDescription(getString(R.string.fadrec_bubble_cd));
    }

    /** Bubble width and height in px, from FadRec Settings > Bubble size. */
    private int bubbleSize() {
        switch (prefs.getFadRecBubbleSize()) {
            case Constants.BUBBLE_SIZE_SMALL: return dp(36);
            case Constants.BUBBLE_SIZE_LARGE: return dp(56);
            case Constants.BUBBLE_SIZE_XLARGE: return dp(66);
            default: return dp(46);
        }
    }

    /** Gap between the bubble and the screen side; negative tucks part of it past the edge. */
    private int edgeInset(int size) {
        switch (prefs.getFadRecBubbleEdge()) {
            case Constants.BUBBLE_EDGE_GAP: return dp(4);
            case Constants.BUBBLE_EDGE_FLUSH: return 0;
            case Constants.BUBBLE_EDGE_TUCKED: return -Math.round(size * 0.3f);
            case Constants.BUBBLE_EDGE_HALF: return -size / 2;
            // Mostly hidden: about a quarter stays on screen, never less than 12 dp to grab
            default: return -Math.min(Math.round(size * 0.72f), size - dp(12));
        }
    }

    private int idleColor() {
        return colorFor(prefs.getFadRecBubbleColor());
    }

    /** ARGB of a {@link #COLOR_KEYS} entry (dark for unknown keys); used for picker swatches too. */
    public static int colorFor(String key) {
        for (int i = 0; i < COLOR_KEYS.length; i++) {
            if (COLOR_KEYS[i].equals(key)) return COLOR_VALUES[i];
        }
        return COLOR_VALUES[0];
    }

    private static boolean isLight(int color) {
        int r = (color >> 16) & 0xFF, g = (color >> 8) & 0xFF, b = color & 0xFF;
        return (r * 299 + g * 587 + b * 114) / 1000 > 180;
    }

    /** Applies size, shape, color and edge changes from settings to the visible bubble. */
    private void applyBubbleSettings() {
        if (bubbleView == null || bubbleParams == null) return;
        int size = bubbleSize();
        if (bubbleParams.width != size) {
            bubbleParams.width = size;
            bubbleParams.height = size;
            bubbleIcon.setLayoutParams(new FrameLayout.LayoutParams(size, size));
            bubbleIcon.setTextSize(TypedValue.COMPLEX_UNIT_PX, size * 0.48f);
            safeUpdate(bubbleView, bubbleParams);
        }
        updateBubbleLook();
        snapToEdge();
    }

    private void scheduleFade() {
        handler.removeCallbacks(fadeRunnable);
        if (bubbleView != null) {
            bubbleView.animate().cancel();
            bubbleView.setAlpha(1f);
            handler.postDelayed(fadeRunnable, FADE_DELAY_MS);
        }
    }

    private class BubbleTouchListener implements View.OnTouchListener {
        private int startX, startY;
        private float downRawX, downRawY;
        private boolean dragging;
        // ViewConfiguration.get() wants a visual (activity) context; a service is not one
        private final int touchSlop = dp(8);

        @Override
        public boolean onTouch(View v, MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if (snapAnimator != null) snapAnimator.cancel();
                    handler.removeCallbacks(fadeRunnable);
                    bubbleView.animate().cancel();
                    bubbleView.setAlpha(1f);
                    startX = bubbleParams.x;
                    startY = bubbleParams.y;
                    downRawX = e.getRawX();
                    downRawY = e.getRawY();
                    dragging = false;
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    float dx = e.getRawX() - downRawX;
                    float dy = e.getRawY() - downRawY;
                    if (!dragging && Math.hypot(dx, dy) > touchSlop) {
                        dragging = true;
                        collapsePanel();
                        showCloseTarget();
                    }
                    if (dragging) {
                        bubbleParams.x = startX + (int) dx;
                        bubbleParams.y = startY + (int) dy;
                        safeUpdate(bubbleView, bubbleParams);
                        highlightCloseTarget(isOverCloseTarget());
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP:
                    if (dragging) {
                        boolean close = isOverCloseTarget();
                        hideCloseTarget();
                        if (close) {
                            v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                            turnOff();
                        } else {
                            snapToEdge();
                            scheduleFade();
                        }
                    } else {
                        v.performClick();
                        onBubbleTapped();
                    }
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    hideCloseTarget();
                    if (dragging) snapToEdge();
                    scheduleFade();
                    return true;
                default:
                    return false;
            }
        }
    }

    private void onBubbleTapped() {
        if (System.currentTimeMillis() - lastOutsideCollapseMs < 300) {
            // This tap already closed the panel through its outside-touch listener
            scheduleFade();
            return;
        }
        if (panelView != null) {
            collapsePanel();
        } else {
            expandPanel();
        }
    }

    private void snapToEdge() {
        if (bubbleView == null) return;
        int size = bubbleSize();
        int width = screenWidth();
        int center = bubbleParams.x + size / 2;
        int inset = edgeInset(size);
        int target = center < width / 2 ? inset : width - size - inset;
        int maxY = screenHeight() - size - dp(24);
        bubbleParams.y = Math.max(dp(24), Math.min(maxY, bubbleParams.y));
        if (snapAnimator != null) snapAnimator.cancel();
        snapAnimator = ValueAnimator.ofInt(bubbleParams.x, target);
        snapAnimator.setDuration(220);
        snapAnimator.setInterpolator(new DecelerateInterpolator());
        snapAnimator.addUpdateListener(a -> {
            if (bubbleView == null) return;
            bubbleParams.x = (int) a.getAnimatedValue();
            safeUpdate(bubbleView, bubbleParams);
        });
        snapAnimator.start();
    }

    // ── Panel ──

    private void expandPanel() {
        if (panelView != null || bubbleView == null) return;
        handler.removeCallbacks(fadeRunnable);
        bubbleView.setAlpha(1f);

        panelView = new LinearLayout(this);
        panelView.setOrientation(LinearLayout.HORIZONTAL);
        panelView.setGravity(Gravity.CENTER_VERTICAL);
        int pad = dp(6);
        panelView.setPadding(pad, pad, pad, pad);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF01C1C1E);
        bg.setCornerRadius(dp(26));
        bg.setStroke(dp(1), 0x33FFFFFF);
        panelView.setBackground(bg);
        panelView.setElevation(dp(8));

        if (recordingState == ScreenRecordingState.NONE) {
            addPanelButton("fiber_manual_record", 0xFFFF5252, R.string.fadrec_bubble_record, this::startRecording);
        } else {
            addPanelButton("stop", 0xFFFF5252, R.string.fadrec_bubble_stop, this::stopRecording);
            if (recordingState == ScreenRecordingState.PAUSED) {
                addPanelButton("play_arrow", 0xFF69F0AE, R.string.fadrec_bubble_resume, this::resumeRecording);
            } else {
                addPanelButton("pause", 0xFFFFD54F, R.string.fadrec_bubble_pause, this::pauseRecording);
            }
        }
        addPanelButton("screenshot", 0xFF80D8FF, R.string.fadrec_bubble_screenshot, () -> takeScreenshot(false));
        addPanelButton("swipe_vertical", 0xFF80D8FF, R.string.fadrec_bubble_scroll_screenshot, () -> takeScreenshot(true));
        addPanelButton("open_in_new", 0xFFE0E0E0, R.string.fadrec_bubble_open_app, this::openApp);
        addPanelButton("close", 0xFFBDBDBD, R.string.fadrec_bubble_turn_off, this::turnOff);

        panelView.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_OUTSIDE) {
                lastOutsideCollapseMs = System.currentTimeMillis();
                collapsePanel();
                return true;
            }
            return false;
        });

        panelParams = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
                PixelFormat.TRANSLUCENT);
        panelParams.gravity = Gravity.TOP | Gravity.START;

        panelView.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        int panelW = panelView.getMeasuredWidth();
        int panelH = panelView.getMeasuredHeight();
        int size = bubbleSize();
        boolean bubbleOnLeft = bubbleParams.x + size / 2 < screenWidth() / 2;
        panelParams.x = bubbleOnLeft
                ? bubbleParams.x + size + dp(8)
                : Math.max(0, bubbleParams.x - panelW - dp(8));
        panelParams.y = bubbleParams.y + (size - panelH) / 2;

        try {
            windowManager.addView(panelView, panelParams);
            panelView.setAlpha(0f);
            panelView.setTranslationX(bubbleOnLeft ? -dp(12) : dp(12));
            panelView.animate().alpha(1f).translationX(0).setDuration(160).start();
        } catch (RuntimeException e) {
            FLog.w(TAG, "Could not show bubble panel: " + e.getMessage());
            panelView = null;
            return;
        }
        handler.removeCallbacks(collapseRunnable);
        handler.postDelayed(collapseRunnable, PANEL_AUTO_COLLAPSE_MS);
    }

    /**
     * Screenshot from the panel. The bubble and panel hide first so they aren't in the shot.
     * Plain: JaCam's screenshot accessibility service saves it to JaCam like the shortcut does.
     * Scrolling: Android's own screenshot, whose preview offers Capture more on scrollable screens.
     */
    private void takeScreenshot(boolean scrolling) {
        if (!com.fadcam.service.FadRecScreenshotAccessibilityService.isServiceEnabled(this)) {
            // Same flow as the Screenshot shortcut: explains and opens Accessibility settings
            try {
                startActivity(new Intent(this, com.fadcam.ScreenShotCaptureActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (Exception e) {
                FLog.w(TAG, "Could not open screenshot setup: " + e.getMessage());
            }
            return;
        }
        hiddenForScreenshot = true;
        applyVisibility();
        handler.postDelayed(() -> {
            Intent trigger = new Intent(Constants.ACTION_TRIGGER_FADREC_SCREENSHOT).setPackage(getPackageName());
            if (scrolling) trigger.putExtra(Constants.EXTRA_FADREC_SYSTEM_SCREENSHOT, true);
            sendBroadcast(trigger);
        }, SCREENSHOT_HIDE_DELAY_MS);
        handler.postDelayed(() -> {
            hiddenForScreenshot = false;
            if (!destroyed) applyVisibility();
        }, SCREENSHOT_HIDE_DELAY_MS + (scrolling ? 2500 : 1200));
    }

    private void addPanelButton(String glyph, int color, int labelRes, Runnable action) {
        TextView b = new TextView(this);
        b.setTypeface(iconFont);
        b.setText(glyph);
        b.setTextColor(color);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        b.setGravity(Gravity.CENTER);
        b.setContentDescription(getString(labelRes));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            b.setTooltipText(getString(labelRes));
        }
        TypedValue outValue = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, outValue, true);
        if (outValue.resourceId != 0) {
            b.setBackgroundResource(outValue.resourceId);
        }
        b.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            collapsePanel();
            action.run();
        });
        int s = dp(44);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(s, s);
        lp.setMarginStart(dp(2));
        lp.setMarginEnd(dp(2));
        panelView.addView(b, lp);
    }

    private void collapsePanel() {
        handler.removeCallbacks(collapseRunnable);
        if (panelView != null) {
            try {
                windowManager.removeView(panelView);
            } catch (RuntimeException ignored) {
            }
            panelView = null;
        }
        scheduleFade();
    }

    // ── Close target (drag the bubble here to turn it off) ──

    private void showCloseTarget() {
        if (closeTargetView != null) return;
        int size = dp(56);
        closeTargetView = new FrameLayout(this);
        TextView x = new TextView(this);
        x.setTypeface(iconFont);
        x.setText("close");
        x.setTextColor(0xFFFFFFFF);
        x.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
        x.setGravity(Gravity.CENTER);
        closeTargetView.addView(x, new FrameLayout.LayoutParams(size, size));
        highlightCloseTarget(false);
        closeTargetParams = new WindowManager.LayoutParams(size, size, overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT);
        closeTargetParams.gravity = Gravity.TOP | Gravity.START;
        closeTargetParams.x = (screenWidth() - size) / 2;
        closeTargetParams.y = screenHeight() - size - dp(72);
        try {
            windowManager.addView(closeTargetView, closeTargetParams);
        } catch (RuntimeException e) {
            closeTargetView = null;
        }
    }

    private void highlightCloseTarget(boolean active) {
        if (closeTargetView == null) return;
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(active ? 0xF0D32F2F : 0xCC2A2A2A);
        bg.setStroke(dp(1.5f), 0x66FFFFFF);
        closeTargetView.setBackground(bg);
        closeTargetView.setScaleX(active ? 1.15f : 1f);
        closeTargetView.setScaleY(active ? 1.15f : 1f);
    }

    private boolean isOverCloseTarget() {
        if (closeTargetView == null || closeTargetParams == null) return false;
        int size = bubbleSize();
        int bx = bubbleParams.x + size / 2;
        int by = bubbleParams.y + size / 2;
        int t = dp(56);
        int cx = closeTargetParams.x + t / 2;
        int cy = closeTargetParams.y + t / 2;
        return Math.hypot(bx - cx, by - cy) < dp(64);
    }

    private void hideCloseTarget() {
        if (closeTargetView != null) {
            try {
                windowManager.removeView(closeTargetView);
            } catch (RuntimeException ignored) {
            }
            closeTargetView = null;
        }
    }

    // ── Actions ──

    private void startRecording() {
        FLog.d(TAG, "Record tapped on bubble");
        if (prefs.isFadRecBubbleHiddenWhileRecording()) {
            hiddenForPendingStart = true;
            applyVisibility();
            handler.removeCallbacks(pendingStartTimeout);
            handler.postDelayed(pendingStartTimeout, 30_000);
        }
        Intent intent = new Intent(this, TransparentPermissionActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        startActivity(intent);
    }

    private void stopRecording() {
        sendToRecorder(Constants.INTENT_ACTION_STOP_SCREEN_RECORDING);
    }

    private void pauseRecording() {
        sendToRecorder(Constants.INTENT_ACTION_PAUSE_SCREEN_RECORDING);
    }

    private void resumeRecording() {
        sendToRecorder(Constants.INTENT_ACTION_RESUME_SCREEN_RECORDING);
    }

    private void sendToRecorder(String action) {
        try {
            Intent i = new Intent(this, ScreenRecordingService.class);
            i.setAction(action);
            startService(i);
        } catch (RuntimeException e) {
            FLog.e(TAG, "Could not send " + action, e);
        }
    }

    private void openApp() {
        Intent launch = getPackageManager().getLaunchIntentForPackage(getPackageName());
        if (launch == null) {
            launch = new Intent(this, com.fadcam.MainActivity.class);
        }
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(launch);
    }

    private void turnOff() {
        prefs.setFloatingControlsEnabled(false);
        sendBroadcast(new Intent("com.fadcam.fadrec.ACTION_SERVICE_TERMINATED").setPackage(getPackageName()));
        stopSelf();
    }

    // ── Recording state ──

    private void registerStateReceiver() {
        stateReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (Constants.ACTION_SCREEN_RECORDING_PERMISSION_DENIED.equals(intent.getAction())) {
                    handler.removeCallbacks(pendingStartTimeout);
                    hiddenForPendingStart = false;
                    applyVisibility();
                    return;
                }
                String s = intent.getStringExtra("recordingState");
                if (s == null) return;
                try {
                    ScreenRecordingState next = ScreenRecordingState.valueOf(s);
                    if (next == ScreenRecordingState.STOPPING) return;
                    setRecordingState(next);
                } catch (IllegalArgumentException ignored) {
                }
            }
        };
        IntentFilter filter = new IntentFilter(Constants.BROADCAST_ON_SCREEN_RECORDING_STATE_CALLBACK);
        filter.addAction(Constants.ACTION_SCREEN_RECORDING_PERMISSION_DENIED);
        ContextCompat.registerReceiver(this, stateReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED);
    }

    private void syncRecordingStateFromService() {
        try {
            ScreenRecordingState saved = ScreenRecordingState.valueOf(prefs.getScreenRecordingState());
            if (saved != ScreenRecordingState.NONE
                    && ServiceUtils.isServiceRunning(this, ScreenRecordingService.class)) {
                setRecordingState(saved == ScreenRecordingState.STOPPING ? ScreenRecordingState.NONE : saved);
            }
        } catch (Exception ignored) {
        }
    }

    private void setRecordingState(ScreenRecordingState next) {
        ScreenRecordingState prev = recordingState;
        recordingState = next;
        if (next == ScreenRecordingState.NONE) {
            showDuringThisRecording = false;
            if (prev != ScreenRecordingState.NONE) {
                hiddenForPendingStart = false;
            }
        } else {
            hiddenForPendingStart = false;
            handler.removeCallbacks(pendingStartTimeout);
        }
        if (prev != next) {
            collapsePanel();
        }
        updateBubbleLook();
        applyVisibility();
        updateNotification();
    }

    private boolean shouldHideBubble() {
        if (hiddenForPendingStart || hiddenForScreenshot) return true;
        return recordingState != ScreenRecordingState.NONE
                && prefs.isFadRecBubbleHiddenWhileRecording()
                && !showDuringThisRecording;
    }

    private void applyVisibility() {
        if (bubbleView == null) return;
        boolean hide = shouldHideBubble();
        if (hide) {
            collapsePanel();
            hideCloseTarget();
        }
        bubbleView.setVisibility(hide ? View.GONE : View.VISIBLE);
        // A GONE overlay can still eat touches on some builds; make it untouchable too
        int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
        if (hide) flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        if (bubbleParams.flags != flags) {
            bubbleParams.flags = flags;
            safeUpdate(bubbleView, bubbleParams);
        }
        if (!hide) scheduleFade();
        updateNotification();
    }

    // ── Notification ──

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                    getString(R.string.fadrec_bubble_channel), NotificationManager.IMPORTANCE_MIN);
            channel.setDescription(getString(R.string.fadrec_bubble_channel_desc));
            channel.setShowBadge(false);
            channel.setSound(null, null);
            channel.enableVibration(false);
            channel.enableLights(false);
            channel.setLockscreenVisibility(Notification.VISIBILITY_SECRET);
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) {
                nm.createNotificationChannel(channel);
                try {
                    nm.deleteNotificationChannel(OLD_CHANNEL_ID);
                } catch (RuntimeException ignored) {
                }
            }
        }
    }

    private Notification buildNotification() {
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        Intent open = getPackageManager().getLaunchIntentForPackage(getPackageName());
        if (open == null) open = new Intent(this, com.fadcam.MainActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent openPi = PendingIntent.getActivity(this, 0, open, flags);
        PendingIntent offPi = PendingIntent.getService(this, 1,
                new Intent(this, FadRecBubbleService.class).setAction(ACTION_TURN_OFF), flags);

        boolean hidden = prefs != null && shouldHideBubble();
        NotificationCompat.Builder b = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification_icon)
                .setContentTitle(getString(R.string.fadrec_bubble_notification_title))
                .setContentText(getString(hidden
                        ? R.string.fadrec_bubble_notification_hidden
                        : R.string.fadrec_bubble_notification_text))
                .setPriority(NotificationCompat.PRIORITY_MIN)
                .setOngoing(true)
                .setSilent(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setVisibility(NotificationCompat.VISIBILITY_SECRET)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .setContentIntent(openPi);
        if (hidden) {
            PendingIntent showPi = PendingIntent.getService(this, 2,
                    new Intent(this, FadRecBubbleService.class).setAction(ACTION_SHOW_BUBBLE), flags);
            b.addAction(0, getString(R.string.fadrec_bubble_show), showPi);
        }
        b.addAction(0, getString(R.string.fadrec_bubble_turn_off), offPi);
        return b.build();
    }

    private void updateNotification() {
        if (destroyed) return;
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            try {
                nm.notify(NOTIFICATION_ID, buildNotification());
            } catch (RuntimeException ignored) {
            }
        }
    }

    // ── Helpers ──

    private int overlayType() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
    }

    private void safeUpdate(View v, WindowManager.LayoutParams p) {
        try {
            if (v != null && v.isAttachedToWindow()) windowManager.updateViewLayout(v, p);
        } catch (RuntimeException ignored) {
        }
    }

    private int screenWidth() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Rect b = windowManager.getCurrentWindowMetrics().getBounds();
            return b.width();
        }
        DisplayMetrics dm = getResources().getDisplayMetrics();
        return dm.widthPixels;
    }

    private int screenHeight() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Rect b = windowManager.getCurrentWindowMetrics().getBounds();
            return b.height();
        }
        DisplayMetrics dm = getResources().getDisplayMetrics();
        return dm.heightPixels;
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics()));
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        // Rotation: keep the bubble on screen and on its side
        collapsePanel();
        if (bubbleView != null) snapToEdge();
    }

    @Override
    public void onDestroy() {
        destroyed = true;
        handler.removeCallbacksAndMessages(null);
        if (snapAnimator != null) snapAnimator.cancel();
        if (stateReceiver != null) {
            try {
                unregisterReceiver(stateReceiver);
            } catch (IllegalArgumentException ignored) {
            }
            stateReceiver = null;
        }
        collapsePanel();
        handler.removeCallbacksAndMessages(null);
        hideCloseTarget();
        if (bubbleView != null) {
            try {
                windowManager.removeView(bubbleView);
            } catch (RuntimeException ignored) {
            }
            bubbleView = null;
        }
        super.onDestroy();
    }
}
