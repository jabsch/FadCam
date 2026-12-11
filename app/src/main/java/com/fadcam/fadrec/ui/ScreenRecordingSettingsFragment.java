package com.fadcam.fadrec.ui;

import android.content.Context;
import android.os.Bundle;
import android.util.Size;
import android.view.Display;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.fadcam.Constants;
import com.fadcam.R;
import com.fadcam.SharedPreferencesManager;
import com.fadcam.ui.OverlayNavUtil;
import com.fadcam.ui.picker.MaterialNumberPickerBottomSheetFragment;
import com.fadcam.ui.picker.OptionItem;
import com.fadcam.ui.picker.PickerBottomSheetFragment;
import com.fadcam.FLog;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Screen Recording Settings — production-quality screen recording configuration
 * using dynamically queried device display capabilities, not hardcoded values.
 *
 * Resolution: derived from the device's native display resolution with standard
 * downscale factors, plus common target resolutions that fit within the native size.
 *
 * FPS: standard encoder frame rates (60/30/24) plus any additional display
 * refresh rates the device advertises (e.g. 90/120 on high-refresh screens).
 * MediaCodec can encode at these rates regardless of the display's physical refresh rate.
 *
 * Bitrate: VBR (Variable Bit Rate) / Auto mode as default, with optional manual
 * fixed bitrate. VBR lets MediaCodec adapt to content complexity for optimal
 * quality-to-file-size ratio — the industry standard for screen recording.
 *
 * Orientation: isolated from FadCam camera recording. Each mode remembers its own.
 */
public class ScreenRecordingSettingsFragment extends Fragment {

    private static final String TAG = "ScreenRecordingSettings";

    private static final String BITRATE_AUTO = "auto";
    private static final String BITRATE_MANUAL = "manual";

    private SharedPreferencesManager prefs;
    private TextView valueResolution;
    private TextView valueFrameRate;
    private TextView valueCodec;
    private TextView valueBitrate;
    private TextView valueOrientation;
    private TextView valueAudioSource;
    private TextView valueAudioDevice;
    private TextView valueSplitting;
    private TextView valueEncoderProfile;
    /** Waiting for the overlay permission before showing the chosen floating controls. */
    private boolean pendingOverlayStart;
    private TextView valueInternalAudioChannels;
    private TextView valueCaptureTarget;
    private TextView valueOverlayStyle;
    private TextView valueBubbleHide;
    private TextView valueBubbleOpacity;
    private TextView valueShakeStop;
    private TextView valueBubbleLook;
    private TextView valueBubbleSize;
    private TextView valueBubbleShape;
    private TextView valueBubbleColor;
    private TextView valueBubbleEdge;
    private TextView valueShakeCount;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_settings_screen_recording, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        com.fadcam.Utils.attachPressScaleToClickableRows(view);
        super.onViewCreated(view, savedInstanceState);
        prefs = SharedPreferencesManager.getInstance(requireContext());

        valueResolution = view.findViewById(R.id.value_resolution);
        valueFrameRate = view.findViewById(R.id.value_framerate);
        valueCodec = view.findViewById(R.id.value_codec);
        valueBitrate = view.findViewById(R.id.value_bitrate);
        valueOrientation = view.findViewById(R.id.value_orientation);
        valueAudioSource = view.findViewById(R.id.value_audio_source);
        valueAudioDevice = view.findViewById(R.id.value_audio_device);
        valueSplitting = view.findViewById(R.id.value_splitting);
        valueEncoderProfile = view.findViewById(R.id.value_encoder_profile);
        valueInternalAudioChannels = view.findViewById(R.id.value_internal_audio_channels);
        valueCaptureTarget = view.findViewById(R.id.value_capture_target);
        valueOverlayStyle = view.findViewById(R.id.value_overlay_style);
        valueBubbleHide = view.findViewById(R.id.value_bubble_hide);
        valueBubbleOpacity = view.findViewById(R.id.value_bubble_opacity);
        valueShakeStop = view.findViewById(R.id.value_shake_stop);
        valueBubbleLook = view.findViewById(R.id.value_bubble_look);
        valueBubbleSize = view.findViewById(R.id.value_bubble_size);
        valueBubbleShape = view.findViewById(R.id.value_bubble_shape);
        valueBubbleColor = view.findViewById(R.id.value_bubble_color);
        valueBubbleEdge = view.findViewById(R.id.value_bubble_edge);
        valueShakeCount = view.findViewById(R.id.value_shake_count);

        ImageView backBtn = view.findViewById(R.id.back_button);
        if (backBtn != null) {
            backBtn.setOnClickListener(v -> {
                if (getActivity() != null) {
                    OverlayNavUtil.dismiss(getActivity());
                }
            });
        }

        bindRowHandlers(view);
        refreshValues();
    }

    @Override
    public void onResume() {
        super.onResume();
        // Back from Android's "Display over other apps" screen
        if (pendingOverlayStart) {
            pendingOverlayStart = false;
            Context ctx = getContext();
            if (ctx != null && android.provider.Settings.canDrawOverlays(ctx)) {
                prefs.setFloatingControlsEnabled(true);
                restartFloatingControlsIfOn();
            } else if (ctx != null) {
                com.fadcam.Utils.showQuickToast(ctx, R.string.floating_controls_permission_needed);
            }
        }
        refreshValues();
    }

    private void bindRowHandlers(View root) {
        root.findViewById(R.id.row_resolution).setOnClickListener(v -> showResolutionPicker());
        root.findViewById(R.id.row_framerate).setOnClickListener(v -> showFrameRatePicker());
        root.findViewById(R.id.row_codec).setOnClickListener(v -> showCodecPicker());
        root.findViewById(R.id.row_bitrate).setOnClickListener(v -> showBitrateModePicker());
        root.findViewById(R.id.row_orientation).setOnClickListener(v -> showOrientationPicker());
        root.findViewById(R.id.row_audio_source).setOnClickListener(v -> showAudioSourcePicker());
        root.findViewById(R.id.row_audio_device).setOnClickListener(v -> showAudioDevicePicker());
        root.findViewById(R.id.row_video_splitting).setOnClickListener(v -> showVideoSplittingPicker());
        root.findViewById(R.id.row_encoder_profile).setOnClickListener(v -> showEncoderProfilePicker());
        root.findViewById(R.id.row_internal_audio_channels).setOnClickListener(v -> showInternalAudioChannelsPicker());
        root.findViewById(R.id.row_capture_target).setOnClickListener(v -> showCaptureTargetPicker());
        root.findViewById(R.id.row_overlay_style).setOnClickListener(v -> showOverlayStylePicker());
        root.findViewById(R.id.row_bubble_hide).setOnClickListener(v -> showBubbleHidePicker());
        root.findViewById(R.id.row_bubble_opacity).setOnClickListener(v -> showBubbleOpacityPicker());
        root.findViewById(R.id.row_shake_stop).setOnClickListener(v -> showShakeToStopPicker());
        root.findViewById(R.id.row_shake_count).setOnClickListener(v -> showShakeCountPicker());
        root.findViewById(R.id.row_bubble_look).setOnClickListener(v -> showBubbleChoicePicker("screen_bubble_look",
                R.string.fadrec_bubble_look_title, R.string.fadrec_bubble_look_helper, BUBBLE_LOOK_OPTIONS,
                prefs.getFadRecBubbleLook(), prefs::setFadRecBubbleLook));
        root.findViewById(R.id.row_bubble_size).setOnClickListener(v -> showBubbleChoicePicker("screen_bubble_size",
                R.string.fadrec_bubble_size_title, R.string.fadrec_bubble_size_helper, BUBBLE_SIZE_OPTIONS,
                prefs.getFadRecBubbleSize(), prefs::setFadRecBubbleSize));
        root.findViewById(R.id.row_bubble_shape).setOnClickListener(v -> showBubbleChoicePicker("screen_bubble_shape",
                R.string.fadrec_bubble_shape_title, R.string.fadrec_bubble_shape_helper, BUBBLE_SHAPE_OPTIONS,
                prefs.getFadRecBubbleShape(), prefs::setFadRecBubbleShape));
        root.findViewById(R.id.row_bubble_color).setOnClickListener(v -> showBubbleChoicePicker("screen_bubble_color",
                R.string.fadrec_bubble_color_title, R.string.fadrec_bubble_color_helper, BUBBLE_COLOR_OPTIONS,
                prefs.getFadRecBubbleColor(), prefs::setFadRecBubbleColor));
        root.findViewById(R.id.row_bubble_edge).setOnClickListener(v -> showBubbleChoicePicker("screen_bubble_edge",
                R.string.fadrec_bubble_edge_title, R.string.fadrec_bubble_edge_helper, BUBBLE_EDGE_OPTIONS,
                prefs.getFadRecBubbleEdge(), prefs::setFadRecBubbleEdge));
    }

    private void refreshValues() {
        if (!isAdded() || valueResolution == null) return;

        Size res = prefs.getScreenRecordingResolution();
        valueResolution.setText(res.getWidth() + "\u00d7" + res.getHeight());

        int fps = prefs.getScreenRecordingFrameRate();
        valueFrameRate.setText(fps + " fps");

        if (valueCodec != null) {
            valueCodec.setText(prefs.getScreenRecordingCodec().getName());
        }

        if (valueBitrate != null) {
            int br = prefs.getScreenRecordingBitrate();
            if (br <= 0) {
                valueBitrate.setText(getString(R.string.screen_rec_bitrate_mode_auto));
            } else {
                valueBitrate.setText((br / 1_000_000) + " Mbps");
            }
        }

        if (valueOrientation != null) {
            String orient = prefs.getScreenRecordingOrientation();
            boolean isLandscape = SharedPreferencesManager.ORIENTATION_LANDSCAPE.equals(orient);
            valueOrientation.setText(isLandscape
                    ? getString(R.string.screen_rec_orientation_landscape)
                    : getString(R.string.screen_rec_orientation_portrait));
        }

        if (valueAudioSource != null) {
            String audio = prefs.getScreenRecordingAudioSource();
            if (Constants.AUDIO_SOURCE_NONE.equals(audio)) {
                valueAudioSource.setText(getString(R.string.fadrec_audio_source_none));
            } else if (Constants.AUDIO_SOURCE_INTERNAL.equals(audio)) {
                valueAudioSource.setText(getString(R.string.fadrec_audio_source_internal));
            } else {
                valueAudioSource.setText(getString(R.string.fadrec_audio_source_mic));
            }
        }

        if (valueAudioDevice != null) {
            valueAudioDevice.setText(buildAudioDeviceStatus());
        }

        refreshBubbleAndQualityValues();

        // Video splitting — uses shared prefs (same as FadCam)
        if (valueSplitting != null) {
            boolean enabled = prefs.isVideoSplittingEnabled();
            int mb = prefs.getVideoSplitSizeMb();
            if (!enabled) {
                valueSplitting.setText(getString(R.string.setting_disabled));
            } else {
                String sizeLabel;
                if (mb == 500) sizeLabel = getString(R.string.video_split_size_500mb);
                else if (mb == 1024) sizeLabel = getString(R.string.video_split_size_1gb);
                else if (mb == 2048) sizeLabel = getString(R.string.video_split_size_2gb);
                else if (mb == 4096) sizeLabel = getString(R.string.video_split_size_4gb);
                else sizeLabel = getString(R.string.video_split_size_custom_format, mb);
                valueSplitting.setText(getString(R.string.screen_rec_splitting_value_format, sizeLabel));
            }
        }
    }

    // ── Encoder profile, internal audio channels, capture target, bubble, shake ──

    private void refreshBubbleAndQualityValues() {
        if (valueEncoderProfile != null) {
            boolean avc = prefs.getScreenRecordingCodec() == com.fadcam.VideoCodec.AVC;
            if (!avc) {
                valueEncoderProfile.setText(R.string.fadrec_profile_value_hevc);
            } else {
                valueEncoderProfile.setText(Constants.AVC_PROFILE_BASELINE.equals(prefs.getFadRecAvcProfile())
                        ? R.string.fadrec_profile_baseline : R.string.fadrec_profile_high);
            }
        }
        if (valueInternalAudioChannels != null) {
            valueInternalAudioChannels.setText(prefs.isFadRecInternalAudioStereo()
                    ? R.string.fadrec_channels_stereo : R.string.fadrec_channels_mono);
        }
        if (valueCaptureTarget != null) {
            if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                valueCaptureTarget.setText(R.string.fadrec_capture_value_old_android);
            } else {
                valueCaptureTarget.setText(Constants.CAPTURE_TARGET_FULL.equals(prefs.getFadRecCaptureTarget())
                        ? R.string.fadrec_capture_full : R.string.fadrec_capture_ask);
            }
        }
        boolean bubble = prefs.isFadRecBubbleStyle();
        if (valueOverlayStyle != null) {
            String choice = currentOverlayChoice();
            valueOverlayStyle.setText(OVERLAY_OFF.equals(choice)
                    ? R.string.fadrec_overlay_style_off
                    : (bubble ? R.string.fadrec_overlay_style_bubble : R.string.fadrec_overlay_style_toolbar));
        }
        if (valueBubbleHide != null) {
            valueBubbleHide.setText(prefs.isFadRecBubbleHiddenWhileRecording()
                    ? R.string.fadrec_bubble_hide_on : R.string.fadrec_bubble_hide_off);
        }
        if (valueBubbleOpacity != null) {
            valueBubbleOpacity.setText(getString(R.string.fadrec_bubble_opacity_value, prefs.getFadRecBubbleIdleOpacity()));
        }
        // Hide and opacity only apply to the compact bubble
        View root = getView();
        if (root != null) {
            setRowEnabled(root.findViewById(R.id.row_bubble_hide), bubble);
            setRowEnabled(root.findViewById(R.id.row_bubble_opacity), bubble);
            for (int id : new int[]{R.id.row_bubble_look, R.id.row_bubble_size, R.id.row_bubble_shape,
                    R.id.row_bubble_color, R.id.row_bubble_edge}) {
                setRowEnabled(root.findViewById(id), bubble);
            }
            setRowEnabled(root.findViewById(R.id.row_shake_count),
                    !Constants.SHAKE_OFF.equals(prefs.getFadRecShakeToStop()));
        }
        if (valueShakeStop != null) {
            valueShakeStop.setText(shakeLabel(prefs.getFadRecShakeToStop()));
        }
        setChoiceLabel(valueBubbleLook, BUBBLE_LOOK_OPTIONS, prefs.getFadRecBubbleLook());
        setChoiceLabel(valueBubbleSize, BUBBLE_SIZE_OPTIONS, prefs.getFadRecBubbleSize());
        setChoiceLabel(valueBubbleShape, BUBBLE_SHAPE_OPTIONS, prefs.getFadRecBubbleShape());
        setChoiceLabel(valueBubbleColor, BUBBLE_COLOR_OPTIONS, prefs.getFadRecBubbleColor());
        setChoiceLabel(valueBubbleEdge, BUBBLE_EDGE_OPTIONS, prefs.getFadRecBubbleEdge());
        if (valueShakeCount != null) {
            int n = prefs.getFadRecShakeCount();
            valueShakeCount.setText(n == 1 ? R.string.fadrec_shake_count_1
                    : n == 3 ? R.string.fadrec_shake_count_3 : R.string.fadrec_shake_count_2);
        }
    }

    private static void setRowEnabled(@Nullable View row, boolean enabled) {
        if (row == null) return;
        row.setAlpha(enabled ? 1f : 0.45f);
    }

    private int shakeLabel(String v) {
        if (Constants.SHAKE_OFF.equals(v)) return R.string.fadrec_shake_off;
        if (Constants.SHAKE_LOW.equals(v)) return R.string.fadrec_shake_low;
        if (Constants.SHAKE_HIGH.equals(v)) return R.string.fadrec_shake_high;
        if (Constants.SHAKE_VERY_HIGH.equals(v)) return R.string.fadrec_shake_very_high;
        if (Constants.SHAKE_MAX.equals(v)) return R.string.fadrec_shake_max;
        return R.string.fadrec_shake_medium;
    }

    // Bubble appearance choices: {key, label, description (0 = none)}
    private static final Object[][] BUBBLE_LOOK_OPTIONS = {
            {Constants.BUBBLE_LOOK_FILLED, R.string.fadrec_bubble_look_filled, R.string.fadrec_bubble_look_filled_desc},
            {Constants.BUBBLE_LOOK_RING, R.string.fadrec_bubble_look_ring, R.string.fadrec_bubble_look_ring_desc},
    };
    private static final Object[][] BUBBLE_SIZE_OPTIONS = {
            {Constants.BUBBLE_SIZE_SMALL, R.string.fadrec_bubble_size_small, 0},
            {Constants.BUBBLE_SIZE_MEDIUM, R.string.fadrec_bubble_size_medium, 0},
            {Constants.BUBBLE_SIZE_LARGE, R.string.fadrec_bubble_size_large, 0},
            {Constants.BUBBLE_SIZE_XLARGE, R.string.fadrec_bubble_size_xlarge, 0},
    };
    private static final Object[][] BUBBLE_SHAPE_OPTIONS = {
            {Constants.BUBBLE_SHAPE_CIRCLE, R.string.fadrec_bubble_shape_circle, 0},
            {Constants.BUBBLE_SHAPE_ROUNDED, R.string.fadrec_bubble_shape_rounded, 0},
            {Constants.BUBBLE_SHAPE_SQUARE, R.string.fadrec_bubble_shape_square, 0},
    };
    private static final Object[][] BUBBLE_COLOR_OPTIONS = {
            {"dark", R.string.fadrec_bubble_color_dark, 0},
            {"white", R.string.fadrec_bubble_color_white, 0},
            {"red", R.string.fadrec_bubble_color_red, 0},
            {"blue", R.string.fadrec_bubble_color_blue, 0},
            {"green", R.string.fadrec_bubble_color_green, 0},
            {"purple", R.string.fadrec_bubble_color_purple, 0},
            {"orange", R.string.fadrec_bubble_color_orange, 0},
    };
    private static final Object[][] BUBBLE_EDGE_OPTIONS = {
            {Constants.BUBBLE_EDGE_GAP, R.string.fadrec_bubble_edge_gap, R.string.fadrec_bubble_edge_gap_desc},
            {Constants.BUBBLE_EDGE_FLUSH, R.string.fadrec_bubble_edge_flush, R.string.fadrec_bubble_edge_flush_desc},
            {Constants.BUBBLE_EDGE_TUCKED, R.string.fadrec_bubble_edge_tucked, R.string.fadrec_bubble_edge_tucked_desc},
            {Constants.BUBBLE_EDGE_HALF, R.string.fadrec_bubble_edge_half, R.string.fadrec_bubble_edge_half_desc},
            {Constants.BUBBLE_EDGE_MOSTLY, R.string.fadrec_bubble_edge_mostly, R.string.fadrec_bubble_edge_mostly_desc},
    };

    private void setChoiceLabel(@Nullable TextView value, Object[][] options, String current) {
        if (value == null) return;
        for (Object[] o : options) {
            if (o[0].equals(current)) {
                value.setText((Integer) o[1]);
                return;
            }
        }
    }

    private void showBubbleChoicePicker(String tag, int titleRes, int helperRes, Object[][] options,
                                        String current, java.util.function.Consumer<String> save) {
        if (!prefs.isFadRecBubbleStyle()) {
            com.fadcam.Utils.showQuickToast(requireContext(), R.string.fadrec_bubble_only_toast);
            return;
        }
        ArrayList<OptionItem> items = new ArrayList<>();
        for (Object[] o : options) {
            int desc = (Integer) o[2];
            if (options == BUBBLE_COLOR_OPTIONS) {
                items.add(new OptionItem((String) o[0], getString((Integer) o[1]), null,
                        FadRecBubbleService.colorFor((String) o[0])));
                continue;
            }
            items.add(desc != 0
                    ? new OptionItem((String) o[0], getString((Integer) o[1]), getString(desc))
                    : new OptionItem((String) o[0], getString((Integer) o[1])));
        }
        showSimplePicker(tag, titleRes, items, current, getString(helperRes), sel -> {
            save.accept(sel);
            refreshRunningBubble();
        });
    }

    private void showShakeCountPicker() {
        ArrayList<OptionItem> items = new ArrayList<>();
        items.add(new OptionItem("1", getString(R.string.fadrec_shake_count_1), getString(R.string.fadrec_shake_count_1_desc)));
        items.add(new OptionItem("2", getString(R.string.fadrec_shake_count_2), getString(R.string.fadrec_shake_count_2_desc)));
        items.add(new OptionItem("3", getString(R.string.fadrec_shake_count_3), getString(R.string.fadrec_shake_count_3_desc)));
        showSimplePicker("screen_shake_count", R.string.fadrec_shake_count_title, items,
                String.valueOf(prefs.getFadRecShakeCount()), getString(R.string.fadrec_shake_count_helper),
                sel -> {
                    try {
                        prefs.setFadRecShakeCount(Integer.parseInt(sel));
                    } catch (NumberFormatException ignored) {
                    }
                });
    }

    /** Shows a picker; onPick gets the chosen id when it differs from the current one. */
    private void showSimplePicker(String tag, int titleRes, ArrayList<OptionItem> items, String currentId,
                                  String helper, java.util.function.Consumer<String> onPick) {
        if (!isAdded() || getActivity() == null) return;
        final String resultKey = "picker_result_" + tag;
        getParentFragmentManager().setFragmentResultListener(resultKey, getViewLifecycleOwner(), (key, bundle) -> {
            String sel = bundle.getString(PickerBottomSheetFragment.BUNDLE_SELECTED_ID);
            if (sel != null && !sel.equals(currentId)) {
                onPick.accept(sel);
                refreshValues();
            }
        });
        PickerBottomSheetFragment sheet = PickerBottomSheetFragment.newInstance(
                getString(titleRes), items, currentId, resultKey, helper);
        sheet.show(getParentFragmentManager(), tag);
    }

    private void showEncoderProfilePicker() {
        if (prefs.getScreenRecordingCodec() != com.fadcam.VideoCodec.AVC) {
            com.fadcam.Utils.showQuickToast(requireContext(), R.string.fadrec_profile_value_hevc);
            return;
        }
        ArrayList<OptionItem> items = new ArrayList<>();
        items.add(new OptionItem(Constants.AVC_PROFILE_HIGH, getString(R.string.fadrec_profile_high),
                getString(R.string.fadrec_profile_high_desc)));
        items.add(new OptionItem(Constants.AVC_PROFILE_BASELINE, getString(R.string.fadrec_profile_baseline),
                getString(R.string.fadrec_profile_baseline_desc)));
        showSimplePicker("screen_avc_profile", R.string.fadrec_profile_title, items,
                prefs.getFadRecAvcProfile(), getString(R.string.fadrec_profile_helper),
                prefs::setFadRecAvcProfile);
    }

    private void showInternalAudioChannelsPicker() {
        ArrayList<OptionItem> items = new ArrayList<>();
        items.add(new OptionItem("stereo", getString(R.string.fadrec_channels_stereo),
                getString(R.string.fadrec_channels_stereo_desc)));
        items.add(new OptionItem("mono", getString(R.string.fadrec_channels_mono),
                getString(R.string.fadrec_channels_mono_desc)));
        showSimplePicker("screen_internal_channels", R.string.fadrec_channels_title, items,
                prefs.isFadRecInternalAudioStereo() ? "stereo" : "mono",
                getString(R.string.fadrec_channels_helper),
                sel -> prefs.setFadRecInternalAudioStereo("stereo".equals(sel)));
    }

    private void showCaptureTargetPicker() {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            com.fadcam.Utils.showQuickToast(requireContext(), R.string.fadrec_capture_value_old_android);
            return;
        }
        ArrayList<OptionItem> items = new ArrayList<>();
        items.add(new OptionItem(Constants.CAPTURE_TARGET_ASK, getString(R.string.fadrec_capture_ask),
                getString(R.string.fadrec_capture_ask_desc)));
        items.add(new OptionItem(Constants.CAPTURE_TARGET_FULL, getString(R.string.fadrec_capture_full),
                getString(R.string.fadrec_capture_full_desc)));
        showSimplePicker("screen_capture_target", R.string.fadrec_capture_title, items,
                prefs.getFadRecCaptureTarget(), getString(R.string.fadrec_capture_helper),
                prefs::setFadRecCaptureTarget);
    }

    private static final String OVERLAY_OFF = "off";

    /** Current Floating controls choice: off, bubble or toolbar. */
    private String currentOverlayChoice() {
        Context ctx = getContext();
        boolean on = prefs.isFloatingControlsEnabled()
                && ctx != null && android.provider.Settings.canDrawOverlays(ctx);
        return on ? prefs.getFadRecOverlayStyle() : OVERLAY_OFF;
    }

    private void showOverlayStylePicker() {
        ArrayList<OptionItem> items = new ArrayList<>();
        items.add(new OptionItem(Constants.FADREC_OVERLAY_STYLE_BUBBLE, getString(R.string.fadrec_overlay_style_bubble),
                getString(R.string.fadrec_overlay_style_bubble_desc)));
        items.add(new OptionItem(Constants.FADREC_OVERLAY_STYLE_TOOLBAR, getString(R.string.fadrec_overlay_style_toolbar),
                getString(R.string.fadrec_overlay_style_toolbar_desc)));
        items.add(new OptionItem(OVERLAY_OFF, getString(R.string.fadrec_overlay_style_off),
                getString(R.string.fadrec_overlay_style_off_desc)));
        showSimplePicker("screen_overlay_style", R.string.fadrec_overlay_style_title, items,
                currentOverlayChoice(), getString(R.string.fadrec_overlay_style_helper),
                this::applyOverlayChoice);
    }

    /**
     * Picking a style turns floating controls on and shows them right away (asking for the
     * "Display over other apps" permission first when needed). Off hides them.
     */
    private void applyOverlayChoice(String sel) {
        Context ctx = getContext();
        if (ctx == null) return;
        if (OVERLAY_OFF.equals(sel)) {
            prefs.setFloatingControlsEnabled(false);
            try {
                ctx.stopService(new android.content.Intent(ctx, FadRecBubbleService.class));
                ctx.stopService(new android.content.Intent(ctx, AnnotationService.class));
            } catch (Exception e) {
                FLog.w(TAG, "Could not stop floating controls: " + e.getMessage());
            }
            return;
        }
        prefs.setFadRecOverlayStyle(sel);
        if (!android.provider.Settings.canDrawOverlays(ctx)) {
            pendingOverlayStart = true;
            com.fadcam.Utils.showQuickToast(ctx, R.string.fadrec_overlay_permission_toast);
            try {
                startActivity(new android.content.Intent(
                        android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        android.net.Uri.parse("package:" + ctx.getPackageName())));
            } catch (Exception e) {
                pendingOverlayStart = false;
                FLog.w(TAG, "Could not open overlay permission screen: " + e.getMessage());
            }
            return;
        }
        prefs.setFloatingControlsEnabled(true);
        restartFloatingControlsIfOn();
    }

    /** Swaps the running overlay for the chosen style, when floating controls are on. */
    private void restartFloatingControlsIfOn() {
        Context ctx = getContext();
        if (ctx == null || !prefs.isFloatingControlsEnabled()
                || !android.provider.Settings.canDrawOverlays(ctx)) {
            return;
        }
        try {
            if (prefs.isFadRecBubbleStyle()) {
                ctx.stopService(new android.content.Intent(ctx, AnnotationService.class));
                androidx.core.content.ContextCompat.startForegroundService(ctx,
                        new android.content.Intent(ctx, FadRecBubbleService.class));
            } else {
                ctx.stopService(new android.content.Intent(ctx, FadRecBubbleService.class));
                androidx.core.content.ContextCompat.startForegroundService(ctx,
                        new android.content.Intent(ctx, AnnotationService.class));
            }
        } catch (Exception e) {
            FLog.w(TAG, "Could not switch floating controls: " + e.getMessage());
        }
    }

    /** Lets a running bubble pick up a changed bubble setting right away. */
    private void refreshRunningBubble() {
        Context ctx = getContext();
        if (ctx == null) return;
        if (com.fadcam.utils.ServiceUtils.isServiceRunning(ctx, FadRecBubbleService.class)) {
            try {
                ctx.startService(new android.content.Intent(ctx, FadRecBubbleService.class)
                        .setAction(FadRecBubbleService.ACTION_REFRESH_SETTINGS));
            } catch (Exception e) {
                FLog.w(TAG, "Could not refresh bubble: " + e.getMessage());
            }
        }
    }

    private void showBubbleHidePicker() {
        if (!prefs.isFadRecBubbleStyle()) {
            com.fadcam.Utils.showQuickToast(requireContext(), R.string.fadrec_bubble_only_toast);
            return;
        }
        ArrayList<OptionItem> items = new ArrayList<>();
        items.add(new OptionItem("on", getString(R.string.fadrec_bubble_hide_on),
                getString(R.string.fadrec_bubble_hide_on_desc)));
        items.add(new OptionItem("off", getString(R.string.fadrec_bubble_hide_off),
                getString(R.string.fadrec_bubble_hide_off_desc)));
        showSimplePicker("screen_bubble_hide", R.string.fadrec_bubble_hide_title, items,
                prefs.isFadRecBubbleHiddenWhileRecording() ? "on" : "off",
                getString(R.string.fadrec_bubble_hide_helper),
                sel -> {
                    prefs.setFadRecBubbleHiddenWhileRecording("on".equals(sel));
                    refreshRunningBubble();
                });
    }

    private void showBubbleOpacityPicker() {
        if (!prefs.isFadRecBubbleStyle()) {
            com.fadcam.Utils.showQuickToast(requireContext(), R.string.fadrec_bubble_only_toast);
            return;
        }
        ArrayList<OptionItem> items = new ArrayList<>();
        for (int pct : new int[]{100, 80, 60, 40, 30, 20, 10}) {
            items.add(new OptionItem(String.valueOf(pct), getString(R.string.fadrec_bubble_opacity_value, pct)));
        }
        showSimplePicker("screen_bubble_opacity", R.string.fadrec_bubble_opacity_title, items,
                String.valueOf(prefs.getFadRecBubbleIdleOpacity()),
                getString(R.string.fadrec_bubble_opacity_helper),
                sel -> {
                    try {
                        prefs.setFadRecBubbleIdleOpacity(Integer.parseInt(sel));
                    } catch (NumberFormatException ignored) {
                    }
                    refreshRunningBubble();
                });
    }

    private void showShakeToStopPicker() {
        ArrayList<OptionItem> items = new ArrayList<>();
        items.add(new OptionItem(Constants.SHAKE_OFF, getString(R.string.fadrec_shake_off),
                getString(R.string.fadrec_shake_off_desc)));
        items.add(new OptionItem(Constants.SHAKE_LOW, getString(R.string.fadrec_shake_low),
                getString(R.string.fadrec_shake_low_desc)));
        items.add(new OptionItem(Constants.SHAKE_MEDIUM, getString(R.string.fadrec_shake_medium),
                getString(R.string.fadrec_shake_medium_desc)));
        items.add(new OptionItem(Constants.SHAKE_HIGH, getString(R.string.fadrec_shake_high),
                getString(R.string.fadrec_shake_high_desc)));
        items.add(new OptionItem(Constants.SHAKE_VERY_HIGH, getString(R.string.fadrec_shake_very_high),
                getString(R.string.fadrec_shake_very_high_desc)));
        items.add(new OptionItem(Constants.SHAKE_MAX, getString(R.string.fadrec_shake_max),
                getString(R.string.fadrec_shake_max_desc)));
        showSimplePicker("screen_shake_stop", R.string.fadrec_shake_title, items,
                prefs.getFadRecShakeToStop(), getString(R.string.fadrec_shake_helper),
                prefs::setFadRecShakeToStop);
    }

    // ── Resolution: dynamically queried from device display ──

    /**
     * Codec picker — same component and row styling as the camera Video settings.
     * Only codecs the device can actually encode are offered; H.264 stays the default.
     */
    private void showCodecPicker() {
        com.fadcam.VideoCodec saved = prefs.getScreenRecordingCodec();
        List<com.fadcam.VideoCodec> codecs = getCompatibleScreenCodecs();
        ArrayList<OptionItem> items = new ArrayList<>();
        for (com.fadcam.VideoCodec c : codecs) {
            items.add(new OptionItem(c.name(), c.getName()));
        }
        final String currentId = saved.name();
        final String resultKey = "picker_result_screen_codec";
        getParentFragmentManager().setFragmentResultListener(resultKey, this, (key, bundle) -> {
            String sel = bundle.getString(PickerBottomSheetFragment.BUNDLE_SELECTED_ID);
            if (sel != null && !sel.equals(currentId)) {
                try {
                    prefs.setScreenRecordingCodec(com.fadcam.VideoCodec.valueOf(sel));
                } catch (Exception e) {
                    FLog.w(TAG, "Invalid screen recording codec selection: " + sel);
                }
                refreshValues();
            }
        });
        String helper = getString(R.string.note_screen_codec, com.fadcam.VideoCodec.AVC.getName());
        PickerBottomSheetFragment sheet = PickerBottomSheetFragment.newInstance(
                getString(R.string.setting_codec_title), items, currentId, resultKey, helper);
        sheet.show(getParentFragmentManager(), "screen_codec_picker");
    }

    private List<com.fadcam.VideoCodec> getCompatibleScreenCodecs() {
        List<com.fadcam.VideoCodec> codecs = new ArrayList<>();
        for (com.fadcam.VideoCodec c : com.fadcam.VideoCodec.values()) {
            if (com.fadcam.Utils.isCodecSupported(c.getMimeType())) {
                codecs.add(c);
            }
        }
        if (codecs.isEmpty()) {
            codecs.add(com.fadcam.VideoCodec.AVC);
        }
        return codecs;
    }

    private void showResolutionPicker() {
        if (!isAdded() || getActivity() == null) return;

        List<Size> resolutions = getSupportedResolutions();
        Size current = prefs.getScreenRecordingResolution();
        String currentId = current.getWidth() + "x" + current.getHeight();

        ArrayList<OptionItem> items = new ArrayList<>();
        for (Size s : resolutions) {
            String id = s.getWidth() + "x" + s.getHeight();
            items.add(new OptionItem(id, buildResolutionLabel(s)));
        }

        final String resultKey = "picker_result_screen_resolution";
        getParentFragmentManager().setFragmentResultListener(resultKey, getViewLifecycleOwner(), (key, bundle) -> {
            String sel = bundle.getString(PickerBottomSheetFragment.BUNDLE_SELECTED_ID);
            if (sel != null && !sel.equals(currentId)) {
                try {
                    String[] parts = sel.split("x");
                    int w = Integer.parseInt(parts[0]);
                    int h = Integer.parseInt(parts[1]);
                    prefs.setScreenRecordingResolution(w, h);
                    refreshValues();
                } catch (Exception ignored) {
                }
            }
        });

        PickerBottomSheetFragment sheet = PickerBottomSheetFragment.newInstance(
                getString(R.string.screen_rec_resolution), items, currentId, resultKey,
                "Resolutions supported by the device's display and encoder");
        sheet.show(getParentFragmentManager(), "screen_resolution_picker");
    }

    // ── FPS: standard encoder rates + device display rates ──

    private void showFrameRatePicker() {
        if (!isAdded() || getActivity() == null) return;

        List<Integer> frameRates = getSupportedFrameRates();
        int current = prefs.getScreenRecordingFrameRate();
        String currentId = String.valueOf(current);

        ArrayList<OptionItem> items = new ArrayList<>();
        for (int fps : frameRates) {
            items.add(new OptionItem(String.valueOf(fps), fps + " fps"));
        }

        final String resultKey = "picker_result_screen_framerate";
        getParentFragmentManager().setFragmentResultListener(resultKey, getViewLifecycleOwner(), (key, bundle) -> {
            String sel = bundle.getString(PickerBottomSheetFragment.BUNDLE_SELECTED_ID);
            if (sel != null && !sel.equals(currentId)) {
                try {
                    int fps = Integer.parseInt(sel);
                    prefs.setScreenRecordingFrameRate(fps);
                    refreshValues();
                } catch (Exception ignored) {
                }
            }
        });

        PickerBottomSheetFragment sheet = PickerBottomSheetFragment.newInstance(
                getString(R.string.screen_rec_framerate), items, currentId, resultKey,
                getString(R.string.note_framerate, Constants.DEFAULT_SCREEN_RECORDING_FPS));
        sheet.show(getParentFragmentManager(), "screen_framerate_picker");
    }

    // ── Bitrate: VBR (Auto) default, with manual CBR option ──

    private void showBitrateModePicker() {
        if (!isAdded() || getActivity() == null) return;

        ArrayList<OptionItem> items = new ArrayList<>();
        items.add(new OptionItem(BITRATE_AUTO,
                getString(R.string.screen_rec_bitrate_mode_auto),
                "Let the encoder adapt bitrate dynamically for best quality"));
        items.add(new OptionItem(BITRATE_MANUAL,
                getString(R.string.screen_rec_bitrate_mode_manual),
                "Fixed bitrate: " + (prefs.getScreenRecordingBitrate() > 0
                        ? (prefs.getScreenRecordingBitrate() / 1_000_000) + " Mbps"
                        : "8 Mbps (default)")));

        String currentId = prefs.getScreenRecordingBitrate() > 0 ? BITRATE_MANUAL : BITRATE_AUTO;

        final String resultKey = "picker_result_screen_bitrate_mode";
        getParentFragmentManager().setFragmentResultListener(resultKey, getViewLifecycleOwner(), (key, bundle) -> {
            String sel = bundle.getString(PickerBottomSheetFragment.BUNDLE_SELECTED_ID);
            if (sel == null) return;
            if (BITRATE_AUTO.equals(sel)) {
                prefs.setScreenRecordingBitrate(0); // 0 = auto/VBR
                refreshValues();
            } else if (BITRATE_MANUAL.equals(sel)) {
                showBitrateManualInput();
            }
        });

        PickerBottomSheetFragment sheet = PickerBottomSheetFragment.newInstance(
                getString(R.string.screen_rec_bitrate), items, currentId, resultKey,
                getString(R.string.screen_rec_bitrate_helper));
        sheet.show(getParentFragmentManager(), "screen_bitrate_mode_picker");
    }

    private void showBitrateManualInput() {
        if (!isAdded() || getActivity() == null) return;

        int currentMbps = prefs.getScreenRecordingBitrate() / 1_000_000;
        if (currentMbps <= 0) currentMbps = 8;

        final String resultKey = "picker_result_screen_bitrate_value";
        getParentFragmentManager().setFragmentResultListener(resultKey, getViewLifecycleOwner(), (key, bundle) -> {
            if (bundle.containsKey(MaterialNumberPickerBottomSheetFragment.RESULT_NUMBER)) {
                int val = bundle.getInt(MaterialNumberPickerBottomSheetFragment.RESULT_NUMBER);
                prefs.setScreenRecordingBitrate(val * 1_000_000);
                refreshValues();
            }
        });

        MaterialNumberPickerBottomSheetFragment sheet = MaterialNumberPickerBottomSheetFragment.newInstance(
                getString(R.string.screen_rec_bitrate), 1, 50, currentMbps,
                getString(R.string.screen_rec_bitrate_range),
                3, 20,
                getString(R.string.screen_rec_bitrate_low_hint),
                getString(R.string.screen_rec_bitrate_high_hint),
                resultKey);
        sheet.show(getParentFragmentManager(), "screen_bitrate_input");
    }

    // ── Orientation: isolated from camera recording ──

    private void showOrientationPicker() {
        if (!isAdded() || getActivity() == null) return;

        String current = prefs.getScreenRecordingOrientation();

        ArrayList<OptionItem> items = new ArrayList<>();
        items.add(new OptionItem(SharedPreferencesManager.ORIENTATION_PORTRAIT,
                getString(R.string.screen_rec_orientation_portrait)));
        items.add(new OptionItem(SharedPreferencesManager.ORIENTATION_LANDSCAPE,
                getString(R.string.screen_rec_orientation_landscape)));

        final String resultKey = "picker_result_screen_orientation";
        getParentFragmentManager().setFragmentResultListener(resultKey, getViewLifecycleOwner(), (key, bundle) -> {
            String sel = bundle.getString(PickerBottomSheetFragment.BUNDLE_SELECTED_ID);
            if (sel != null && !sel.equals(current)) {
                prefs.setScreenRecordingOrientation(sel);
                refreshValues();
            }
        });

        PickerBottomSheetFragment sheet = PickerBottomSheetFragment.newInstance(
                getString(R.string.screen_rec_orientation), items, current, resultKey,
                "Applies to the next screen recording session");
        sheet.show(getParentFragmentManager(), "screen_orientation_picker");
    }

    // ── Audio Source ──

    private void showAudioSourcePicker() {
        if (!isAdded() || getActivity() == null) return;

        String current = prefs.getScreenRecordingAudioSource();

        ArrayList<OptionItem> items = new ArrayList<>();
        items.add(new OptionItem(Constants.AUDIO_SOURCE_MIC,
                getString(R.string.fadrec_audio_source_mic),
                getString(R.string.fadrec_audio_source_mic_desc)));
        // Internal audio capture needs AudioPlaybackCapture (Android 10+); older versions would record the mic instead
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            items.add(new OptionItem(Constants.AUDIO_SOURCE_INTERNAL,
                    getString(R.string.fadrec_audio_source_internal),
                    getString(R.string.fadrec_audio_source_internal_desc)));
        }
        items.add(new OptionItem(Constants.AUDIO_SOURCE_NONE,
                getString(R.string.fadrec_audio_source_none),
                getString(R.string.fadrec_audio_source_none_desc)));

        final String resultKey = "picker_result_screen_audio_source";
        getParentFragmentManager().setFragmentResultListener(resultKey, getViewLifecycleOwner(), (key, bundle) -> {
            String sel = bundle.getString(PickerBottomSheetFragment.BUNDLE_SELECTED_ID);
            if (sel != null && !sel.equals(current)) {
                prefs.setScreenRecordingAudioSource(sel);
                refreshValues();
            }
        });

        PickerBottomSheetFragment sheet = PickerBottomSheetFragment.newInstance(
                getString(R.string.fadrec_audio_source_title), items, current, resultKey,
                getString(R.string.fadrec_audio_source_helper));
        sheet.show(getParentFragmentManager(), "screen_audio_source_picker");
    }

    // ── Audio input device (independent from video mode, issue #334) ──
    // "Default" = system routing (no forced device) — the reliable legacy behavior.
    // Any external device = explicit force-routing via setAudioDevice at record time.

    private String buildAudioDeviceStatus() {
        if (!SharedPreferencesManager.AUDIO_INPUT_SOURCE_WIRED.equals(
                prefs.getScreenRecordingAudioInputSource())) {
            return getString(R.string.screen_rec_audio_device_default);
        }
        String name = prefs.getScreenRecordingAudioDeviceName();
        if (name != null && !name.isEmpty()) {
            return name;
        }
        return getDeviceTypeLabel(prefs.getScreenRecordingAudioDeviceType());
    }

    private String getDeviceTypeLabel(int type) {
        if (type == android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET) return getString(R.string.audio_device_type_wired_headset);
        if (type == android.media.AudioDeviceInfo.TYPE_USB_DEVICE) return getString(R.string.audio_device_type_usb);
        if (type == android.media.AudioDeviceInfo.TYPE_USB_HEADSET) return getString(R.string.audio_device_type_usb_headset);
        if (type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO) return getString(R.string.audio_device_type_bt_sco);
        if (type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP) return getString(R.string.audio_device_type_bt_a2dp);
        if (type == android.media.AudioDeviceInfo.TYPE_BLE_HEADSET) return getString(R.string.audio_device_type_ble_headset);
        return getString(R.string.audio_device_type_external);
    }

    private void showAudioDevicePicker() {
        if (!isAdded() || getActivity() == null) return;

        ArrayList<OptionItem> items = new ArrayList<>();
        String defaultId = SharedPreferencesManager.AUDIO_INPUT_SOURCE_PHONE;
        items.add(new OptionItem(defaultId, getString(R.string.screen_rec_audio_device_default),
                getString(R.string.screen_rec_audio_device_helper)));

        // Enumerate external input devices (same candidates as video mode's picker).
        try {
            android.media.AudioManager am = (android.media.AudioManager)
                    requireContext().getSystemService(Context.AUDIO_SERVICE);
            android.media.AudioDeviceInfo[] devices =
                    am.getDevices(android.media.AudioManager.GET_DEVICES_INPUTS);
            if (devices != null) {
                for (android.media.AudioDeviceInfo device : devices) {
                    if (device == null || !com.fadcam.utils.AudioDeviceResolver.isExternalInputDevice(device.getType())) {
                        continue;
                    }
                    CharSequence pn = device.getProductName();
                    String label = pn != null ? pn.toString() : getDeviceTypeLabel(device.getType());
                    String id = "dev:" + device.getType() + ":" + label; // unique per device
                    items.add(new OptionItem(id, label, getDeviceTypeLabel(device.getType())));
                }
            }
        } catch (Exception e) {
            com.fadcam.FLog.e("ScreenRecordingSettingsFragment", "Failed to enumerate audio devices", e);
        }

        String currentId;
        if (SharedPreferencesManager.AUDIO_INPUT_SOURCE_WIRED.equals(
                prefs.getScreenRecordingAudioInputSource())) {
            String name = prefs.getScreenRecordingAudioDeviceName();
            if (name != null && !name.isEmpty()) {
                currentId = "dev:" + prefs.getScreenRecordingAudioDeviceType() + ":" + name;
            } else {
                currentId = "dev:" + prefs.getScreenRecordingAudioDeviceType() + ":";
            }
        } else {
            currentId = defaultId;
        }

        final String resultKey = "picker_result_screen_audio_device";
        getParentFragmentManager().setFragmentResultListener(resultKey, getViewLifecycleOwner(), (key, bundle) -> {
            String sel = bundle.getString(PickerBottomSheetFragment.BUNDLE_SELECTED_ID);
            if (sel == null) return;
            if (defaultId.equals(sel)) {
                prefs.setScreenRecordingAudioInputSource(SharedPreferencesManager.AUDIO_INPUT_SOURCE_PHONE);
                prefs.setScreenRecordingAudioDeviceType(-1);
                prefs.setScreenRecordingAudioDeviceName(null);
            } else if (sel.startsWith("dev:")) {
                // Find the matching device for its product name/type.
                String[] parts = sel.split(":", 3);
                int type = parts.length > 1 ? parseType(parts[1]) : -1;
                String label = parts.length > 2 ? parts[2] : null;
                String name = null;
                if (label != null && !label.isEmpty()) {
                    // Resolve the real product name (label may be a type label fallback).
                    for (OptionItem item : items) {
                        if (item.id.equals(sel)) {
                            CharSequence pn = findDeviceProductName(item);
                            if (pn != null) name = pn.toString();
                            break;
                        }
                    }
                    if (name == null) name = label;
                }
                prefs.setScreenRecordingAudioInputSource(SharedPreferencesManager.AUDIO_INPUT_SOURCE_WIRED);
                prefs.setScreenRecordingAudioDeviceType(type);
                prefs.setScreenRecordingAudioDeviceName(name);
            }
            refreshValues();
        });

        PickerBottomSheetFragment sheet = PickerBottomSheetFragment.newInstance(
                getString(R.string.screen_rec_audio_device_title), items, currentId, resultKey,
                getString(R.string.screen_rec_audio_device_helper));
        sheet.show(getParentFragmentManager(), "screen_audio_device_picker");
    }

    /** Finds the real product name for a picked device item by re-enumerating. */
    @Nullable
    private CharSequence findDeviceProductName(OptionItem pickedItem) {
        try {
            android.media.AudioManager am = (android.media.AudioManager)
                    requireContext().getSystemService(Context.AUDIO_SERVICE);
            android.media.AudioDeviceInfo[] devices =
                    am.getDevices(android.media.AudioManager.GET_DEVICES_INPUTS);
            if (devices == null) return null;
            for (android.media.AudioDeviceInfo device : devices) {
                if (device == null || !com.fadcam.utils.AudioDeviceResolver.isExternalInputDevice(device.getType())) {
                    continue;
                }
                CharSequence pn = device.getProductName();
                String label = pn != null ? pn.toString() : getDeviceTypeLabel(device.getType());
                if (pickedItem.id.equals("dev:" + device.getType() + ":" + label)) {
                    return pn;
                }
            }
        } catch (Exception ignored) {}
        return null;
    }

    private static int parseType(String s) {
        try {
            return Integer.parseInt(s);
        } catch (Exception e) {
            return -1;
        }
    }

    // ── Video Splitting (reuses exact same logic & prefs as FadCam) ──

    private void showVideoSplittingPicker() {
        if (!isAdded() || getActivity() == null) return;

        boolean enabled = prefs.isVideoSplittingEnabled();
        int mb = prefs.getVideoSplitSizeMb();
        String sizeLabel;
        if (mb == 500) sizeLabel = getString(R.string.video_split_size_500mb);
        else if (mb == 1024) sizeLabel = getString(R.string.video_split_size_1gb);
        else if (mb == 2048) sizeLabel = getString(R.string.video_split_size_2gb);
        else if (mb == 4096) sizeLabel = getString(R.string.video_split_size_4gb);
        else sizeLabel = getString(R.string.video_split_size_custom_format, mb);

        ArrayList<OptionItem> items = new ArrayList<>();
        items.add(new OptionItem("size", getString(R.string.video_split_change_format, sizeLabel)));

        final String resultKey = "picker_result_screen_split";
        getParentFragmentManager().setFragmentResultListener(resultKey, getViewLifecycleOwner(), (key, bundle) -> {
            // The sheet only reports the switch when its title is video_splitting_title
            if (bundle.containsKey(PickerBottomSheetFragment.BUNDLE_SWITCH_STATE)) {
                prefs.setVideoSplittingEnabled(bundle.getBoolean(PickerBottomSheetFragment.BUNDLE_SWITCH_STATE));
                refreshValues();
            }
            String sel = bundle.getString(PickerBottomSheetFragment.BUNDLE_SELECTED_ID);
            if (sel == null) return;

            if ("size".equals(sel)) {
                showVideoSplitSizePicker();
            }
        });

        PickerBottomSheetFragment sheet = PickerBottomSheetFragment.newInstanceWithSwitchDependencies(
                getString(R.string.video_splitting_title), items, null, resultKey,
                getString(R.string.video_splitting_description),
                getString(R.string.video_splitting_title),
                enabled, new java.util.ArrayList<String>(java.util.Arrays.asList("size")));
        sheet.show(getParentFragmentManager(), "screen_video_splitting_picker");
    }

    private void showVideoSplitSizePicker() {
        if (!isAdded() || getActivity() == null) return;
        if (!prefs.isVideoSplittingEnabled()) return;

        final int[] presetMb = {500, 1024, 2048, 4096, -1};
        ArrayList<OptionItem> items = new ArrayList<>();
        for (int mb : presetMb) {
            if (mb == -1) {
                items.add(new OptionItem("custom", getString(R.string.video_split_custom_option)));
            } else {
                items.add(new OptionItem(String.valueOf(mb),
                        (mb == 1024 ? getString(R.string.video_split_size_1gb) : mb == 2048 ? getString(R.string.video_split_size_2gb)
                                : mb == 4096 ? getString(R.string.video_split_size_4gb) : getString(R.string.video_split_size_500mb))));
            }
        }

        int current = prefs.getVideoSplitSizeMb();
        String currentId = null;
        for (int mb : presetMb) {
            if (mb == current) {
                currentId = String.valueOf(mb);
                break;
            }
        }

        final String resultKey = "picker_result_screen_split_size";
        getParentFragmentManager().setFragmentResultListener(resultKey, getViewLifecycleOwner(), (key, bundle) -> {
            String sel = bundle.getString(PickerBottomSheetFragment.BUNDLE_SELECTED_ID);
            if (sel == null) return;
            if ("custom".equals(sel)) {
                showCustomSplitSizeInput();
            } else {
                try {
                    int mbVal = Integer.parseInt(sel);
                    prefs.setVideoSplitSizeMb(mbVal);
                    refreshValues();
                } catch (Exception ignored) {}
            }
        });

        PickerBottomSheetFragment sheet = PickerBottomSheetFragment.newInstance(
                getString(R.string.video_splitting_title), items, currentId, resultKey,
                getString(R.string.video_splitting_description));
        sheet.show(getParentFragmentManager(), "screen_split_size_picker");
    }

    private void showCustomSplitSizeInput() {
        if (!isAdded() || getActivity() == null) return;

        int current = prefs.getVideoSplitSizeMb();
        if (current == 500 || current == 1024 || current == 2048 || current == 4096) current = 2048;

        final String resultKey = "picker_result_screen_split_custom";
        getParentFragmentManager().setFragmentResultListener(resultKey, getViewLifecycleOwner(), (key, bundle) -> {
            if (bundle.containsKey(MaterialNumberPickerBottomSheetFragment.RESULT_NUMBER)) {
                int mb = bundle.getInt(MaterialNumberPickerBottomSheetFragment.RESULT_NUMBER);
                prefs.setVideoSplitSizeMb(mb);
                refreshValues();
            }
        });

        MaterialNumberPickerBottomSheetFragment sheet = MaterialNumberPickerBottomSheetFragment.newInstance(
                getString(R.string.video_split_custom_title), 100, 102400, Math.max(100, current), "100 - 102400", 0, 0,
                null, null, resultKey);
        sheet.show(getParentFragmentManager(), "screen_split_custom_input");
    }

    // ── Hardware query helpers ──

    /**
     * Returns resolutions the device display supports for screen recording.
     * Starts from the native display resolution, adds standard downscale factors,
     * and standard target resolutions that fit within the native size.
     * This mirrors how professional screen recorders (e.g. AZ Screen Recorder,
     * Mobizen) handle resolution selection.
     */
    /**
     * Returns resolutions available for screen recording.
     * <p>
     * Every resolution offered here is an exact proportional scale of the
     * device's physical screen.  This guarantees the VirtualDisplay
     * (MediaProjection → SurfaceTexture → encoder) captures at the native
     * aspect ratio and the recorded video is never letterboxed or pillarboxed.
     * <p>
     * The options are:
     * <ul>
     *   <li><b>Max</b>   — native screen resolution (1.0×)
     *   <li><b>High</b>  — ¾ of native (0.75×)
     *   <li><b>Medium</b>— ½ of native (0.50×)
     *   <li><b>Low</b>   — ≈⅓ of native (0.35×)
     * </ul>
     * All dimensions are rounded to multiples of 8 (H.264 requirement) and the
     * aspect ratio is preserved by computing the long side from the short side
     * using the device's exact aspect ratio rather than scaling both axes
     * independently.
     */
    private List<Size> getSupportedResolutions() {
        List<Size> result = new ArrayList<>();
        Context ctx = getContext();
        if (ctx == null) return result;

        // ── Device physical screen dimensions ──────────────────────
        android.util.DisplayMetrics metrics = ctx.getResources().getDisplayMetrics();
        int physW = metrics.widthPixels;
        int physH = metrics.heightPixels;
        if (physW < 400 || physH < 400) {
            android.util.DisplayMetrics wmMetrics = new android.util.DisplayMetrics();
            com.fadcam.Utils.getRealDisplayMetrics(ctx, wmMetrics);
            if (wmMetrics.widthPixels > 0 && wmMetrics.heightPixels > 0) {
                physW = wmMetrics.widthPixels;
                physH = wmMetrics.heightPixels;
            }
        }
        if (physW < 400 || physH < 400) { physW = 1920; physH = 1080; }

        // Resolutions are stored in landscape order (longest × shortest)
        // so they normalise correctly in ScreenRecordingService regardless
        // of portrait / landscape preference.
        final int longest  = Math.max(physW, physH);
        final int shortest = Math.min(physW, physH);
        final float deviceAspect = (float) longest / (float) shortest;

        final Set<String> seen = new LinkedHashSet<>();

        // ── Build options from proportional scales ─────────────────
        // We scale the SHORTEST side (height in landscape), then compute
        // the LONGEST side from the exact device aspect ratio.  This
        // guarantees every option fills the encoder frame completely.
        final float[] scales = {1.00f, 0.75f, 0.50f, 0.35f};
        for (float scale : scales) {
            int h = (Math.round(shortest * scale) / 8) * 8;
            if (h < 360) continue; // below minimum sane recording height
            int w = (Math.round(h * deviceAspect) / 8) * 8;
            if (w < 640) continue;
            addIfUnique(result, seen, w, h);
        }

        // ── Keep the current stored resolution selectable ──────────
        Size currentStored = prefs.getScreenRecordingResolution();
        if (currentStored != null) {
            addIfUnique(result, seen, currentStored.getWidth(), currentStored.getHeight());
        }

        if (result.isEmpty()) {
            result.add(new Size(physW, physH));
        }

        FLog.d(TAG, "Screen recording resolutions: " + result.size()
                + " options (device " + longest + "×" + shortest
                + ", aspect " + String.format(java.util.Locale.US, "%.3f", deviceAspect) + ")");
        return result;
    }

    /**
     * Returns frame rates suitable for screen recording.
     * Standard encoder rates (60, 30, 24) are always available because MediaCodec
     * can encode at any rate regardless of display refresh rate. Additionally,
     * we surface any device-specific display rates (90, 120) for completeness.
     */
    private List<Integer> getSupportedFrameRates() {
        Set<Integer> result = new LinkedHashSet<>();

        // Standard encoder rates — always available via MediaCodec
        result.add(60);
        result.add(30);
        result.add(24);

        // Device display rates (optional, for high-refresh screens)
        Context ctx = getContext();
        if (ctx != null) {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                android.view.Display d = ctx.getDisplay();
                if (d != null) {
                    int rounded = Math.round(d.getRefreshRate());
                    if (rounded >= 24 && rounded <= 120) {
                        result.add(rounded);
                    }
                    // Adaptive displays (Pixel 1-120 Hz) report the rate they're running at
                    // right now, often 60 at rest, so 90/120 were missing. Offer every rate
                    // the panel supports.
                    for (android.view.Display.Mode mode : d.getSupportedModes()) {
                        int r = Math.round(mode.getRefreshRate());
                        if (r >= 24 && r <= 120) {
                            result.add(r);
                        }
                    }
                }
            } else {
                WindowManager wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
                if (wm != null) {
                    @SuppressWarnings("deprecation")
                    Display display = wm.getDefaultDisplay();
                    if (display != null) {
                        int rounded = Math.round(display.getRefreshRate());
                        if (rounded >= 24 && rounded <= 120) {
                            result.add(rounded);
                        }
                    }
                }
            }
        }

        List<Integer> sorted = new ArrayList<>(result);
        java.util.Collections.sort(sorted, java.util.Collections.reverseOrder());
        return sorted;
    }

    private void addIfUnique(List<Size> list, Set<String> seen, int w, int h) {
        String key = w + "x" + h;
        if (!seen.contains(key)) {
            seen.add(key);
            list.add(new Size(w, h));
        }
    }

    /**
     * Returns a human-readable label for a screen recording resolution.
     * <p>
     * Labels are based on the quality tier relative to the device's native
     * screen size, not on arbitrary standard names like "1080p" which imply
     * a 16:9 aspect ratio that may not match the device.
     */
    private String buildResolutionLabel(Size s) {
        int w = s.getWidth();
        int h = s.getHeight();

        // Determine quality tier from the short side relative to native.
        android.util.DisplayMetrics m = requireContext().getResources().getDisplayMetrics();
        int nativeShortest = Math.min(m.widthPixels, m.heightPixels);

        int targetShortest = Math.min(w, h);
        float ratio = (float) targetShortest / (float) Math.max(nativeShortest, 1);

        String tier;
        if (ratio >= 0.95f)       tier = "Max";
        else if (ratio >= 0.70f)  tier = "High";
        else if (ratio >= 0.45f)  tier = "Medium";
        else                       tier = "Low";

        return tier + " (" + w + "\u00d7" + h + ")";
    }
}
