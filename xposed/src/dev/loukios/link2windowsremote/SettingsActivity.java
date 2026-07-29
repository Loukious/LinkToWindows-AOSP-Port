package dev.loukios.link2windowsremote;

import android.app.Activity;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

public final class SettingsActivity extends Activity {
    private SharedPreferences preferences;
    private boolean updatingControls;
    private boolean darkMode;
    private int maxBitrateMbps;
    private int colorBackground;
    private int colorText;
    private int colorSecondary;
    private int colorDivider;

    private Switch fpsOverride;
    private SeekBar fpsSeekBar;
    private TextView fpsValue;
    private Switch resolutionOverride;
    private SeekBar resolutionSeekBar;
    private TextView resolutionValue;
    private Spinner bitrateMode;
    private SeekBar bitrateSeekBar;
    private TextView bitrateValue;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        darkMode = (getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        setTheme(darkMode
                ? android.R.style.Theme_Material_NoActionBar
                : android.R.style.Theme_Material_Light_NoActionBar);
        super.onCreate(savedInstanceState);
        if (darkMode) {
            colorBackground = Color.rgb(18, 19, 21);
            colorText = Color.rgb(241, 243, 244);
            colorSecondary = Color.rgb(174, 180, 186);
            colorDivider = Color.rgb(53, 56, 60);
        } else {
            colorBackground = Color.rgb(247, 248, 250);
            colorText = Color.rgb(32, 33, 36);
            colorSecondary = Color.rgb(95, 99, 104);
            colorDivider = Color.rgb(218, 220, 224);
        }
        preferences = getSharedPreferences(
                MirrorSettings.PREFERENCES,
                MODE_PRIVATE);
        getWindow().setStatusBarColor(colorBackground);
        getWindow().setNavigationBarColor(colorBackground);
        setTitle("Link to Windows AOSP Port");
        setContentView(createContent());

        WindowInsetsController insetsController =
                getWindow().getInsetsController();
        if (insetsController != null) {
            int lightSystemBars =
                    WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | WindowInsetsController
                                    .APPEARANCE_LIGHT_NAVIGATION_BARS;
            insetsController.setSystemBarsAppearance(
                    darkMode ? 0 : lightSystemBars,
                    lightSystemBars);
        }
        bindListeners();
        loadSettings();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (preferences != null && fpsOverride != null) {
            loadSettings();
        }
    }

    private View createContent() {
        ScrollView scrollView = new ScrollView(this);
        scrollView.setFillViewport(true);
        scrollView.setBackgroundColor(colorBackground);
        scrollView.setClipToPadding(false);
        scrollView.setOnApplyWindowInsetsListener(
                new View.OnApplyWindowInsetsListener() {
                    @Override
                    public WindowInsets onApplyWindowInsets(
                            View view,
                            WindowInsets windowInsets) {
                        Insets bars = windowInsets.getInsets(
                                WindowInsets.Type.systemBars());
                        view.setPadding(0, bars.top, 0, bars.bottom);
                        return windowInsets;
                    }
                });

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20), dp(24), dp(20), dp(32));
        scrollView.addView(
                content,
                new ScrollView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView title = text("Mirror quality", 26, colorText);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        content.addView(title);

        TextView subtitle = text(
                "Link to Windows AOSP Port",
                14,
                colorSecondary);
        LinearLayout.LayoutParams subtitleLayout = wrap();
        subtitleLayout.topMargin = dp(4);
        content.addView(subtitle, subtitleLayout);

        addSectionTitle(content, "Frame rate");
        fpsOverride = new Switch(this);
        fpsValue = text("", 15, colorSecondary);
        content.addView(toggleRow("Custom FPS", fpsValue, fpsOverride));
        fpsSeekBar = new SeekBar(this);
        fpsSeekBar.setMax(MirrorSettings.MAX_FPS - MirrorSettings.MIN_FPS);
        content.addView(fpsSeekBar, seekBarLayout());

        addDivider(content);
        addSectionTitle(content, "Resolution");
        resolutionOverride = new Switch(this);
        resolutionValue = text("", 15, colorSecondary);
        content.addView(toggleRow(
                "Custom scale",
                resolutionValue,
                resolutionOverride));
        resolutionSeekBar = new SeekBar(this);
        resolutionSeekBar.setMax(
                (MirrorSettings.MAX_RESOLUTION_PERCENT
                        - MirrorSettings.MIN_RESOLUTION_PERCENT) / 5);
        content.addView(resolutionSeekBar, seekBarLayout());

        addDivider(content);
        addSectionTitle(content, "Video bitrate");
        LinearLayout bitrateModeRow = new LinearLayout(this);
        bitrateModeRow.setOrientation(LinearLayout.HORIZONTAL);
        bitrateModeRow.setGravity(Gravity.CENTER_VERTICAL);
        bitrateModeRow.addView(
                text("Mode", 16, colorText),
                new LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1));

        bitrateMode = new Spinner(this);
        String[] bitrateModes = new String[] {
                "Adaptive",
                "Adaptive limit",
                "Fixed"
        };
        ArrayAdapter<String> bitrateAdapter = new ArrayAdapter<>(
                this,
                android.R.layout.simple_spinner_item,
                bitrateModes);
        bitrateAdapter.setDropDownViewResource(
                android.R.layout.simple_spinner_dropdown_item);
        bitrateMode.setAdapter(bitrateAdapter);
        bitrateModeRow.addView(
                bitrateMode,
                new LinearLayout.LayoutParams(
                        dp(150),
                        ViewGroup.LayoutParams.WRAP_CONTENT));
        content.addView(bitrateModeRow);

        bitrateValue = text("", 15, colorSecondary);
        LinearLayout.LayoutParams bitrateValueLayout = wrap();
        bitrateValueLayout.topMargin = dp(12);
        content.addView(bitrateValue, bitrateValueLayout);

        bitrateSeekBar = new SeekBar(this);
        maxBitrateMbps = MirrorSettings.getMaxSupportedAvcBitrateMbps();
        bitrateSeekBar.setMax(
                maxBitrateMbps
                        - MirrorSettings.MIN_BITRATE_MBPS);
        content.addView(bitrateSeekBar, seekBarLayout());

        addDivider(content);
        addSectionTitle(content, "Encoder");
        LinearLayout encoderRow = new LinearLayout(this);
        encoderRow.setOrientation(LinearLayout.HORIZONTAL);
        encoderRow.setGravity(Gravity.CENTER_VERTICAL);
        encoderRow.addView(
                text("Video format", 16, colorText),
                new LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1));
        TextView encoderValue = text(
                "AVC (H.264)",
                15,
                colorSecondary);
        encoderValue.setGravity(Gravity.END);
        encoderRow.addView(encoderValue);
        content.addView(encoderRow);

        Button reset = new Button(this);
        reset.setText("Restore defaults");
        reset.setAllCaps(false);
        LinearLayout.LayoutParams resetLayout = match();
        resetLayout.topMargin = dp(36);
        resetLayout.height = dp(48);
        content.addView(reset, resetLayout);
        reset.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                preferences.edit().clear().apply();
                MirrorSettings.notifyChanged(SettingsActivity.this);
                loadSettings();
                Toast.makeText(
                        SettingsActivity.this,
                        "Defaults restored",
                        Toast.LENGTH_SHORT).show();
            }
        });

        return scrollView;
    }

    private void bindListeners() {
        fpsOverride.setOnCheckedChangeListener((button, checked) -> {
            fpsSeekBar.setEnabled(checked);
            if (!updatingControls) {
                preferences.edit()
                        .putBoolean(MirrorSettings.KEY_FPS_OVERRIDE, checked)
                        .apply();
                settingsChanged();
            }
        });
        fpsSeekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(
                    SeekBar seekBar,
                    int progress,
                    boolean fromUser) {
                updateFpsValue(fpsFromProgress(progress));
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                preferences.edit()
                        .putInt(
                                MirrorSettings.KEY_FPS,
                                fpsFromProgress(seekBar.getProgress()))
                        .apply();
                settingsChanged();
            }
        });

        resolutionOverride.setOnCheckedChangeListener((button, checked) -> {
            resolutionSeekBar.setEnabled(checked);
            if (!updatingControls) {
                preferences.edit()
                        .putBoolean(
                                MirrorSettings.KEY_RESOLUTION_OVERRIDE,
                                checked)
                        .apply();
                settingsChanged();
            }
        });
        resolutionSeekBar.setOnSeekBarChangeListener(
                new SeekBar.OnSeekBarChangeListener() {
                    @Override
                    public void onProgressChanged(
                            SeekBar seekBar,
                            int progress,
                            boolean fromUser) {
                        updateResolutionValue(
                                resolutionFromProgress(progress));
                    }

                    @Override
                    public void onStartTrackingTouch(SeekBar seekBar) {
                    }

                    @Override
                    public void onStopTrackingTouch(SeekBar seekBar) {
                        preferences.edit()
                                .putInt(
                                        MirrorSettings.KEY_RESOLUTION_PERCENT,
                                        resolutionFromProgress(
                                                seekBar.getProgress()))
                                .apply();
                        settingsChanged();
                    }
                });

        bitrateMode.setOnItemSelectedListener(
                new AdapterView.OnItemSelectedListener() {
                    @Override
                    public void onItemSelected(
                            AdapterView<?> parent,
                            View view,
                            int position,
                            long id) {
                        updateBitrateControls(position, bitrateFromProgress(
                                bitrateSeekBar.getProgress()));
                        if (!updatingControls) {
                            preferences.edit()
                                    .putInt(
                                            MirrorSettings.KEY_BITRATE_MODE,
                                            position)
                                    .apply();
                            settingsChanged();
                        }
                    }

                    @Override
                    public void onNothingSelected(AdapterView<?> parent) {
                    }
                });
        bitrateSeekBar.setOnSeekBarChangeListener(
                new SeekBar.OnSeekBarChangeListener() {
                    @Override
                    public void onProgressChanged(
                            SeekBar seekBar,
                            int progress,
                            boolean fromUser) {
                        updateBitrateControls(
                                bitrateMode.getSelectedItemPosition(),
                                bitrateFromProgress(progress));
                    }

                    @Override
                    public void onStartTrackingTouch(SeekBar seekBar) {
                    }

                    @Override
                    public void onStopTrackingTouch(SeekBar seekBar) {
                        preferences.edit()
                                .putInt(
                                        MirrorSettings.KEY_BITRATE_MBPS,
                                        bitrateFromProgress(
                                                seekBar.getProgress()))
                                .apply();
                        settingsChanged();
                    }
                });
    }

    private void loadSettings() {
        MirrorSettings.Snapshot settings =
                MirrorSettings.readLocal(this);
        updatingControls = true;
        fpsOverride.setChecked(settings.fpsOverride);
        fpsSeekBar.setProgress(settings.fps - MirrorSettings.MIN_FPS);
        fpsSeekBar.setEnabled(settings.fpsOverride);
        updateFpsValue(settings.fps);

        resolutionOverride.setChecked(settings.resolutionOverride);
        resolutionSeekBar.setProgress(
                (settings.resolutionPercent
                        - MirrorSettings.MIN_RESOLUTION_PERCENT) / 5);
        resolutionSeekBar.setEnabled(settings.resolutionOverride);
        updateResolutionValue(settings.resolutionPercent);

        bitrateMode.setSelection(settings.bitrateMode);
        bitrateSeekBar.setProgress(
                settings.bitrateMbps - MirrorSettings.MIN_BITRATE_MBPS);
        updateBitrateControls(settings.bitrateMode, settings.bitrateMbps);
        updatingControls = false;
    }

    private void settingsChanged() {
        MirrorSettings.notifyChanged(this);
    }

    private void updateFpsValue(int fps) {
        fpsValue.setText(fps + " FPS");
    }

    private void updateResolutionValue(int percent) {
        resolutionValue.setText(percent + "% of negotiated size");
    }

    private void updateBitrateControls(int mode, int megabitsPerSecond) {
        boolean adjustable = mode != MirrorSettings.BITRATE_ADAPTIVE;
        bitrateSeekBar.setEnabled(adjustable);
        if (mode == MirrorSettings.BITRATE_ADAPTIVE) {
            bitrateValue.setText("Managed by Link to Windows");
        } else if (mode == MirrorSettings.BITRATE_MAXIMUM) {
            bitrateValue.setText("Up to " + megabitsPerSecond + " Mbps");
        } else {
            bitrateValue.setText(megabitsPerSecond + " Mbps");
        }
    }

    private int fpsFromProgress(int progress) {
        return MirrorSettings.MIN_FPS + progress;
    }

    private int resolutionFromProgress(int progress) {
        return MirrorSettings.MIN_RESOLUTION_PERCENT + progress * 5;
    }

    private int bitrateFromProgress(int progress) {
        return MirrorSettings.MIN_BITRATE_MBPS + progress;
    }

    private LinearLayout toggleRow(
            String label,
            TextView value,
            Switch toggle) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout labels = new LinearLayout(this);
        labels.setOrientation(LinearLayout.VERTICAL);
        labels.addView(text(label, 16, colorText));
        LinearLayout.LayoutParams valueLayout = wrap();
        valueLayout.topMargin = dp(2);
        labels.addView(value, valueLayout);
        row.addView(
                labels,
                new LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1));
        row.addView(toggle);
        return row;
    }

    private void addSectionTitle(LinearLayout content, String title) {
        TextView view = text(title, 18, colorText);
        view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        LinearLayout.LayoutParams layout = wrap();
        layout.topMargin = dp(28);
        layout.bottomMargin = dp(14);
        content.addView(view, layout);
    }

    private void addDivider(LinearLayout content) {
        View divider = new View(this);
        divider.setBackgroundColor(colorDivider);
        LinearLayout.LayoutParams layout = match();
        layout.height = dp(1);
        layout.topMargin = dp(28);
        content.addView(divider, layout);
    }

    private TextView text(String value, int sizeSp, int color) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(sizeSp);
        view.setTextColor(color);
        view.setLetterSpacing(0);
        return view;
    }

    private LinearLayout.LayoutParams seekBarLayout() {
        LinearLayout.LayoutParams layout = match();
        layout.topMargin = dp(10);
        return layout;
    }

    private LinearLayout.LayoutParams wrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private LinearLayout.LayoutParams match() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
