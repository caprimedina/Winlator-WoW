package com.winlator;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.preference.PreferenceManager;

import com.winlator.box64.Box64EditPresetDialog;
import com.winlator.box64.Box64Preset;
import com.winlator.box64.Box64PresetManager;
import com.winlator.container.Container;
import com.winlator.container.ContainerManager;
import com.winlator.container.DXWrapperPicker;
import com.winlator.container.GraphicsDriverPicker;
import com.winlator.container.GraphicsDrivers;
import com.winlator.container.Shortcut;
import com.winlator.contentdialog.AddEnvVarDialog;
import com.winlator.contentdialog.AudioDriverConfigDialog;
import com.winlator.contentdialog.ContentDialog;
import com.winlator.contentdialog.VortekConfigDialog;
import com.winlator.core.AppUtils;
import com.winlator.core.DefaultVersion;
import com.winlator.core.EnvVars;
import com.winlator.core.GeneralComponents;
import com.winlator.core.LocaleHelper;
import com.winlator.core.PerformanceOptimizer;
import com.winlator.core.RootBooster;
import com.winlator.core.StringUtils;
import com.winlator.core.WineRegistryEditor;
import com.winlator.core.WineUtils;
import com.winlator.inputcontrols.ControlsProfile;
import com.winlator.inputcontrols.InputControlsManager;
import com.winlator.widget.CPUListView;
import com.winlator.widget.EnvVarsView;
import com.winlator.widget.FrameRating;
import com.winlator.widget.SeekBar;
import com.winlator.win32.WinVersions;
import com.winlator.winhandler.GamepadHandler;
import com.winlator.xenvironment.RootFSInstaller;

import java.io.File;
import java.util.ArrayList;

public class WowSettingsActivity extends AppCompatActivity {
    public static final String EXTRA_CONTAINER_ID = "container_id";
    public static final String EXTRA_SHORTCUT_PATH = "shortcut_path";

    private static final String[] MOUSE_WARP_VALUES = { "disable", "enable", "force" };
    private static final String[] MOUSE_WARP_LABELS = { "Desactivado", "Activado", "Forzar" };

    private SharedPreferences preferences;
    private Container container;
    private Shortcut shortcut;
    private InputControlsManager inputControlsManager;
    private ArrayList<ControlsProfile> controlsProfiles = new ArrayList<>();
    private GraphicsDriverPicker graphicsDriverPicker;
    private DXWrapperPicker dxWrapperPicker;
    private EnvVarsView envVarsView;
    private String oldGraphicsDriverConfig = "";
    private int oldLanguageIndex = 0;

    // Tabs
    private TextView btTabGraphics, btTabPerf, btTabSystem, btTabApp;
    private View panelGraphics, panelPerf, panelSystem, panelApp;

    // Container controls
    private EditText etContainerName, etDrivesRaw, etExecArgs;
    private Spinner sHUDMode, sWinVersion, sMouseWarpOverride;
    private Spinner sAudioDriver, sStartupSelection, sBox64Preset, sBox64Version;
    private View btAudioDriverConfig;
    private SeekBar sbLogPixels;
    private CPUListView cpuListView, cpuListViewWoW64;
    private CheckBox cbForceFullscreen;
    private Spinner sControlsProfile, sDInputMapperType;

    // Global app preferences
    private SeekBar sbCursorSpeed, sbCursorSize;
    private CheckBox cbMoveCursor, cbHideCursor, cbCapturePointer, cbWineDebug;
    private CheckBox cbAndroidClipboard, cbAndroidBrowser, cbBgProtection, cbBgWakelock;
    private CheckBox cbRootBoost;
    private TextView tvRootBoostStatus;
    private Spinner sBox64Logs, sLanguage;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        AppUtils.setActivityTheme(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.wow_settings_activity);
        AppUtils.hideSystemUI(this);

        preferences = PreferenceManager.getDefaultSharedPreferences(this);
        inputControlsManager = new InputControlsManager(this);

        int containerId = getIntent().getIntExtra(EXTRA_CONTAINER_ID, 0);
        String shortcutPath = getIntent().getStringExtra(EXTRA_SHORTCUT_PATH);

        ContainerManager manager = new ContainerManager(this);
        if (containerId > 0) container = manager.getContainerById(containerId);
        if (container == null && !manager.getContainers().isEmpty()) {
            container = manager.getContainers().get(0);
        }
        if (container != null && shortcutPath != null && !shortcutPath.isEmpty()) {
            File file = new File(shortcutPath);
            if (file.isFile()) shortcut = new Shortcut(container, file);
        }

        bindViews();
        selectTab(0);
        loadValues();
    }

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LocaleHelper.setSystemLocale(newBase));
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) AppUtils.hideSystemUI(this);
    }

    private void bindViews() {
        TextView tvSubtitle = findViewById(R.id.TVSettingsSubtitle);
        if (shortcut != null && container != null) {
            tvSubtitle.setText(shortcut.name + " · " + container.getName());
        }
        else if (container != null) {
            tvSubtitle.setText(container.getName());
        }
        else {
            tvSubtitle.setText("Ajustes globales de Winlator WoW");
        }

        btTabGraphics = findViewById(R.id.BTTabGraphics);
        btTabPerf = findViewById(R.id.BTTabPerf);
        btTabSystem = findViewById(R.id.BTTabSystem);
        btTabApp = findViewById(R.id.BTTabApp);

        panelGraphics = findViewById(R.id.PanelTabGraphics);
        panelPerf = findViewById(R.id.PanelTabPerf);
        panelSystem = findViewById(R.id.PanelTabSystem);
        panelApp = findViewById(R.id.PanelTabApp);

        btTabGraphics.setOnClickListener((v) -> selectTab(0));
        btTabPerf.setOnClickListener((v) -> selectTab(1));
        btTabSystem.setOnClickListener((v) -> selectTab(2));
        btTabApp.setOnClickListener((v) -> selectTab(3));

        etContainerName = findViewById(R.id.ETContainerName);
        etDrivesRaw = findViewById(R.id.ETDrivesRaw);
        etExecArgs = findViewById(R.id.ETWowExecArgs);
        sHUDMode = findViewById(R.id.SHUDMode);
        sWinVersion = findViewById(R.id.SWinVersion);
        sMouseWarpOverride = findViewById(R.id.SMouseWarpOverride);
        sbLogPixels = findViewById(R.id.SBLogPixels);
        cbForceFullscreen = findViewById(R.id.CBWowForceFullscreen);

        sAudioDriver = findViewById(R.id.SAudioDriver);
        btAudioDriverConfig = findViewById(R.id.BTAudioDriverConfig);
        sStartupSelection = findViewById(R.id.SStartupSelection);
        sBox64Preset = findViewById(R.id.SBox64Preset);
        sBox64Version = findViewById(R.id.SBox64Version);
        cpuListView = findViewById(R.id.CPUListView);
        cpuListViewWoW64 = findViewById(R.id.CPUListViewWoW64);
        envVarsView = findViewById(R.id.EnvVarsView);

        sControlsProfile = findViewById(R.id.SWowControlsProfile);
        sDInputMapperType = findViewById(R.id.SDInputMapperType);
        sbCursorSpeed = findViewById(R.id.SBCursorSpeed);
        sbCursorSize = findViewById(R.id.SBCursorSize);
        cbMoveCursor = findViewById(R.id.CBMoveCursorToTouchpoint);
        cbHideCursor = findViewById(R.id.CBHideMouseCursor);
        cbCapturePointer = findViewById(R.id.CBCapturePointer);
        cbWineDebug = findViewById(R.id.CBEnableWineDebug);
        cbAndroidClipboard = findViewById(R.id.CBAndroidClipboard);
        cbAndroidBrowser = findViewById(R.id.CBAndroidBrowser);
        cbBgProtection = findViewById(R.id.CBBackgroundProtection);
        cbBgWakelock = findViewById(R.id.CBBackgroundWakelock);
        cbRootBoost = findViewById(R.id.CBRootBoost);
        tvRootBoostStatus = findViewById(R.id.TVRootBoostStatus);
        sBox64Logs = findViewById(R.id.SBox64Logs);
        sLanguage = findViewById(R.id.SLanguage);

        findViewById(R.id.BTSettingsCancel).setOnClickListener((v) -> finish());
        findViewById(R.id.BTSettingsSave).setOnClickListener((v) -> saveSettings());

        btAudioDriverConfig.setOnClickListener((v) -> (new AudioDriverConfigDialog(v)).show());
        findViewById(R.id.BTEditBox64Preset).setOnClickListener((v) -> {
            String presetId = Box64PresetManager.getSpinnerSelectedId(sBox64Preset);
            Box64EditPresetDialog dialog = new Box64EditPresetDialog(this, presetId);
            dialog.setOnConfirmCallback(() -> Box64PresetManager.loadSpinner(sBox64Preset, presetId));
            dialog.show();
        });
        findViewById(R.id.BTAddEnvVar).setOnClickListener((v) -> (new AddEnvVarDialog(this, envVarsView)).show());
        findViewById(R.id.BTAutoOptimize).setOnClickListener((v) -> runAutoOptimize());

        findViewById(R.id.BTOpenControlsEditor).setOnClickListener((v) -> {
            Intent intent = new Intent(this, MainActivity.class);
            intent.putExtra("selected_menu_item_id", R.id.menu_item_input_controls);
            startActivity(intent);
        });
        findViewById(R.id.BTReinstallSystemFiles).setOnClickListener((v) ->
            ContentDialog.confirm(this, R.string.do_you_want_to_reinstall_system_files, () -> RootFSInstaller.install(this))
        );
        findViewById(R.id.BTSettingsAdvanced).setOnClickListener((v) -> {
            Intent intent = new Intent(this, MainActivity.class);
            intent.putExtra("selected_menu_item_id", R.id.menu_item_containers);
            startActivity(intent);
        });
    }

    private void selectTab(int index) {
        TextView[] tabs = { btTabGraphics, btTabPerf, btTabSystem, btTabApp };
        View[] panels = { panelGraphics, panelPerf, panelSystem, panelApp };
        for (int i = 0; i < tabs.length; i++) {
            boolean active = i == index;
            tabs[i].setBackgroundResource(active ? R.drawable.wow_panel_selected : R.drawable.wow_btn_secondary);
            tabs[i].setTextColor(active ? 0xFFF7DC88 : 0xFFC8B692);
            panels[i].setVisibility(active ? View.VISIBLE : View.GONE);
        }
    }

    private void loadValues() {
        View rootView = getWindow().getDecorView();

        // Global preferences (always loaded even if no container exists yet)
        sbCursorSpeed.setValue(preferences.getFloat("cursor_speed", 1.0f) * 100);
        sbCursorSize.setValue(preferences.getFloat("cursor_scale", 1.0f) * 100);
        cbMoveCursor.setChecked(preferences.getBoolean("move_cursor_to_touchpoint", true));
        cbHideCursor.setChecked(preferences.getBoolean("hide_mouse_cursor", false));
        cbCapturePointer.setChecked(preferences.getBoolean("capture_pointer_on_external_mouse", true));
        cbWineDebug.setChecked(preferences.getBoolean("enable_wine_debug", false));
        cbAndroidClipboard.setChecked(preferences.getBoolean("use_android_clipboard_on_wine", false));
        cbAndroidBrowser.setChecked(preferences.getBoolean("open_android_browser_from_wine", true));
        cbBgProtection.setChecked(preferences.getBoolean("enable_background_protection", false));
        cbBgWakelock.setChecked(preferences.getBoolean("enable_background_wakelock", false));
        cbRootBoost.setChecked(preferences.getBoolean(RootBooster.PREF_ENABLE_ROOT_BOOST, true));
        new Thread(() -> {
            final boolean hasRoot = RootBooster.isRootAvailable();
            runOnUiThread(() -> {
                if (tvRootBoostStatus != null) {
                    tvRootBoostStatus.setText(hasRoot
                        ? "Root detectado: se aplicará al iniciar el juego y se restaurará al salir."
                        : "Sin root detectado: esta opción solo surtirá efecto en equipos con acceso root.");
                    tvRootBoostStatus.setTextColor(hasRoot ? 0xFFF4D27A : 0xFF857559);
                }
            });
        }).start();
        sBox64Logs.setSelection(preferences.getInt("box64_logs", 0));

        oldLanguageIndex = LocaleHelper.getLocaleIndex(this);
        sLanguage.setSelection(oldLanguageIndex);

        String box64Version = preferences.getString("box64_version", null);
        GeneralComponents.initViews(GeneralComponents.Type.BOX64, findViewById(R.id.Box64Toolbox), sBox64Version, box64Version, DefaultVersion.BOX64);

        if (container == null) {
            Box64PresetManager.loadSpinner(sBox64Preset, preferences.getString("box64_preset", Box64Preset.DEFAULT));
            return;
        }

        // Tab 1: Graphics & Display
        etContainerName.setText(container.getName());
        ContainerDetailFragment.loadScreenSizeSpinner(rootView, container.getScreenSize());

        oldGraphicsDriverConfig = container.getGraphicsDriverConfig();
        graphicsDriverPicker = new GraphicsDriverPicker(
            findViewById(R.id.LLGraphicsDriver),
            container.getGraphicsDriver(),
            oldGraphicsDriverConfig
        );

        dxWrapperPicker = new DXWrapperPicker(
            findViewById(R.id.LLDXWrapper),
            graphicsDriverPicker,
            container.getDXWrapper(),
            container.getDXWrapperConfig()
        );

        int hudIdx = container.getHUDMode();
        if (hudIdx < 0 || hudIdx > FrameRating.Mode.FULL.ordinal()) hudIdx = 0;
        sHUDMode.setSelection(hudIdx);

        WinVersions.loadSpinner(container, sWinVersion);

        ArrayAdapter<String> warpAdapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, MOUSE_WARP_LABELS);
        warpAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        sMouseWarpOverride.setAdapter(warpAdapter);
        loadRegistryExtras();

        cbForceFullscreen.setChecked(shortcut == null || "1".equals(shortcut.getExtra("forceFullscreen", "1")));

        // Tab 2: Performance & Audio
        AppUtils.setSpinnerSelectionFromIdentifier(sAudioDriver, container.getAudioDriver());
        btAudioDriverConfig.setTag(container.getAudioDriverConfig());
        sStartupSelection.setSelection(container.getStartupSelection());
        Box64PresetManager.loadSpinner(sBox64Preset, container.getBox64Preset());
        cpuListView.setCheckedCPUList(container.getCPUList(true));
        cpuListViewWoW64.setCheckedCPUList(container.getCPUListWoW64(true));

        // Tab 3: System & Env
        ContainerDetailFragment.createWinComponentsTab(rootView, container.getWinComponents());
        envVarsView.setEnvVars(new EnvVars(container.getEnvVars()));
        etDrivesRaw.setText(container.getDrives());

        // Tab 4: Controls & Launch
        controlsProfiles = inputControlsManager.getProfiles(true);
        String[] profileNames = new String[controlsProfiles.size() + 1];
        profileNames[0] = getString(R.string.none);
        int selectedProfileId = shortcut != null ? Integer.parseInt(shortcut.getExtra("controlsProfile", "0")) : 0;
        int selectedProfilePos = 0;
        for (int i = 0; i < controlsProfiles.size(); i++) {
            ControlsProfile profile = controlsProfiles.get(i);
            profileNames[i + 1] = profile.getName();
            if (profile.id == selectedProfileId) selectedProfilePos = i + 1;
        }
        ArrayAdapter<String> profileAdapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, profileNames);
        profileAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        sControlsProfile.setAdapter(profileAdapter);
        sControlsProfile.setSelection(selectedProfilePos);

        byte mapperType = shortcut != null ?
            Byte.parseByte(shortcut.getExtra("dinputMapperType", String.valueOf(GamepadHandler.DINPUT_MAPPER_TYPE_XINPUT))) :
            GamepadHandler.DINPUT_MAPPER_TYPE_XINPUT;
        sDInputMapperType.setSelection(mapperType);
        etExecArgs.setText(shortcut != null ? shortcut.getExtra("execArgs", "") : "");
    }

    private void loadRegistryExtras() {
        File userRegFile = new File(container.getRootDir(), ".wine/user.reg");
        int dpi = 96;
        int warpIdx = 1;
        if (userRegFile.isFile()) {
            try (WineRegistryEditor editor = new WineRegistryEditor(userRegFile)) {
                Integer savedDpi = editor.getDwordValue("Control Panel\\Desktop", "LogPixels");
                if (savedDpi != null && savedDpi >= 72 && savedDpi <= 240) dpi = savedDpi;
                String warp = editor.getStringValue("Software\\Wine\\DirectInput", "MouseWarpOverride", "enable");
                for (int i = 0; i < MOUSE_WARP_VALUES.length; i++) {
                    if (MOUSE_WARP_VALUES[i].equalsIgnoreCase(warp)) {
                        warpIdx = i;
                        break;
                    }
                }
            }
            catch (Exception ignored) {}
        }
        sbLogPixels.setValue(dpi);
        sMouseWarpOverride.setSelection(warpIdx);
    }

    private void runAutoOptimize() {
        final PerformanceOptimizer.Profile profile = PerformanceOptimizer.detect(this);
        final View rootView = getWindow().getDecorView();

        if (container != null) {
            graphicsDriverPicker = new GraphicsDriverPicker(
                findViewById(R.id.LLGraphicsDriver),
                profile.graphicsDriver,
                ""
            );
            dxWrapperPicker = new DXWrapperPicker(
                findViewById(R.id.LLDXWrapper),
                graphicsDriverPicker,
                profile.dxWrapper,
                ""
            );

            sStartupSelection.setSelection(profile.startupSelection);
            Box64PresetManager.loadSpinner(sBox64Preset, profile.box64Preset);
            cpuListView.setCheckedCPUList(profile.cpuList);
            cpuListViewWoW64.setCheckedCPUList(profile.cpuListWoW64);

            EnvVars currentEnv = new EnvVars(envVarsView.getEnvVars());
            PerformanceOptimizer.applyRecommendedEnvVars(currentEnv);
            envVarsView.setEnvVars(currentEnv);
        }
        else {
            Box64PresetManager.loadSpinner(sBox64Preset, profile.box64Preset);
        }

        ContentDialog dialog = new ContentDialog(this);
        dialog.setTitle("Perfil optimizado aplicado");
        dialog.setMessage(profile.summary + "\n\nPulsa Guardar para conservar los cambios.");
        dialog.findViewById(R.id.BTCancel).setVisibility(View.GONE);
        dialog.show();
    }

    private void saveSettings() {
        // Save global Winlator preferences
        SharedPreferences.Editor editor = preferences.edit();
        editor.putFloat("cursor_speed", sbCursorSpeed.getValue() / 100.0f);
        editor.putFloat("cursor_scale", sbCursorSize.getValue() / 100.0f);
        editor.putBoolean("move_cursor_to_touchpoint", cbMoveCursor.isChecked());
        editor.putBoolean("hide_mouse_cursor", cbHideCursor.isChecked());
        editor.putBoolean("capture_pointer_on_external_mouse", cbCapturePointer.isChecked());
        editor.putBoolean("enable_wine_debug", cbWineDebug.isChecked());
        editor.putBoolean("use_android_clipboard_on_wine", cbAndroidClipboard.isChecked());
        editor.putBoolean("open_android_browser_from_wine", cbAndroidBrowser.isChecked());
        editor.putBoolean("enable_background_protection", cbBgProtection.isChecked());
        editor.putBoolean("enable_background_wakelock", cbBgWakelock.isChecked());
        editor.putBoolean(RootBooster.PREF_ENABLE_ROOT_BOOST, cbRootBoost.isChecked());
        editor.putInt("box64_logs", sBox64Logs.getSelectedItemPosition());
        editor.putString("box64_preset", Box64PresetManager.getSpinnerSelectedId(sBox64Preset));
        if (sBox64Version.getSelectedItem() != null) {
            editor.putString("box64_version", StringUtils.parseIdentifier(sBox64Version.getSelectedItem()));
        }
        int newLangIdx = sLanguage.getSelectedItemPosition();
        editor.putInt("lc_index", newLangIdx);
        editor.apply();

        boolean requireRestart = oldLanguageIndex != newLangIdx;

        if (container != null) {
            View rootView = getWindow().getDecorView();
            String name = etContainerName.getText().toString().trim();
            if (!name.isEmpty()) container.setName(name);

            container.setScreenSize(ContainerDetailFragment.getScreenSize(rootView));

            String graphicsDriver = graphicsDriverPicker.getGraphicsDriver();
            String graphicsDriverConfig = graphicsDriverPicker.getGraphicsDriverConfig();
            container.setGraphicsDriver(graphicsDriver);
            container.setGraphicsDriverConfig(graphicsDriverConfig);

            container.setDXWrapper(dxWrapperPicker.getDXWrapper());
            container.setDXWrapperConfig(dxWrapperPicker.getDXWrapperConfig());

            container.setAudioDriver(StringUtils.parseIdentifier(sAudioDriver.getSelectedItem()));
            container.setAudioDriverConfig(btAudioDriverConfig.getTag() != null ? btAudioDriverConfig.getTag().toString() : "");
            container.setHUDMode((byte)sHUDMode.getSelectedItemPosition());
            container.setStartupSelection((byte)sStartupSelection.getSelectedItemPosition());
            container.setBox64Preset(Box64PresetManager.getSpinnerSelectedId(sBox64Preset));
            container.setCPUList(cpuListView.getCheckedCPUListAsString());
            container.setCPUListWoW64(cpuListViewWoW64.getCheckedCPUListAsString());
            container.setWinComponents(ContainerDetailFragment.getWinComponents(rootView));
            container.setEnvVars(envVarsView.getEnvVars());

            String drives = etDrivesRaw.getText().toString().trim();
            if (!drives.isEmpty()) {
                container.setDrives(drives);
                WineUtils.createDosdevicesSymlinks(container, true);
            }

            container.saveData();

            // Registry settings
            File userRegFile = new File(container.getRootDir(), ".wine/user.reg");
            if (userRegFile.isFile()) {
                try (WineRegistryEditor reg = new WineRegistryEditor(userRegFile)) {
                    reg.setDwordValue("Control Panel\\Desktop", "LogPixels", (int)sbLogPixels.getValue());
                    reg.setStringValue("Software\\Wine\\DirectInput", "MouseWarpOverride", MOUSE_WARP_VALUES[sMouseWarpOverride.getSelectedItemPosition()]);
                    reg.setStringValue("Software\\Wine\\Direct3D", "shader_backend", "glsl");
                    reg.setStringValue("Software\\Wine\\Direct3D", "UseGLSL", "enabled");
                }
                catch (Exception ignored) {}
            }
            if (sWinVersion.getSelectedItemPosition() >= 0) {
                WineUtils.setWinVersion(container, sWinVersion.getSelectedItemPosition());
            }

            if (shortcut != null) {
                shortcut.putExtra("screenSize", null);
                shortcut.putExtra("graphicsDriver", null);
                shortcut.putExtra("graphicsDriverConfig", null);
                shortcut.putExtra("dxwrapper", null);
                shortcut.putExtra("dxwrapperConfig", null);
                shortcut.putExtra("audioDriver", null);
                shortcut.putExtra("audioDriverConfig", null);
                shortcut.putExtra("box64Preset", null);
                shortcut.putExtra("wincomponents", null);
                shortcut.putExtra("forceFullscreen", cbForceFullscreen.isChecked() ? "1" : null);

                String execArgs = etExecArgs.getText().toString().trim();
                shortcut.putExtra("execArgs", execArgs.isEmpty() ? null : execArgs);

                int profilePos = sControlsProfile.getSelectedItemPosition();
                int profileId = profilePos > 0 && (profilePos - 1) < controlsProfiles.size() ? controlsProfiles.get(profilePos - 1).id : 0;
                shortcut.putExtra("controlsProfile", profileId > 0 ? String.valueOf(profileId) : null);

                int mapper = sDInputMapperType.getSelectedItemPosition();
                shortcut.putExtra("dinputMapperType", mapper != GamepadHandler.DINPUT_MAPPER_TYPE_XINPUT ? String.valueOf(mapper) : null);

                shortcut.saveData();
            }

            if (graphicsDriver.contains(GraphicsDrivers.VORTEK) && VortekConfigDialog.isRequireRestart(oldGraphicsDriverConfig, graphicsDriverConfig)) {
                requireRestart = true;
            }
        }

        AppUtils.showToast(this, R.string.wow_settings_saved);
        if (requireRestart) {
            ContentDialog.confirm(this, R.string.the_settings_have_been_changed_do_you_want_to_restart_the_app, () -> AppUtils.restartApplication(this));
        }
        else {
            finish();
        }
    }
}
