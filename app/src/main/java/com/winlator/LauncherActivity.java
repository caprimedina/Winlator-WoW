package com.winlator;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.preference.PreferenceManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.winlator.container.Container;
import com.winlator.container.ContainerManager;
import com.winlator.container.Shortcut;
import com.winlator.core.AppUtils;
import com.winlator.core.GameSetupHelper;
import com.winlator.core.LocaleHelper;
import com.winlator.core.PreloaderDialog;
import com.winlator.xenvironment.RootFS;
import com.winlator.xenvironment.RootFSInstaller;

import java.util.ArrayList;
import java.util.List;

public class LauncherActivity extends AppCompatActivity {
    private static final String PREF_LAST_SHORTCUT = "launcher_last_shortcut_path";
    public final PreloaderDialog preloaderDialog = new PreloaderDialog(this);

    private SharedPreferences preferences;
    private RecyclerView rvGames;
    private LinearLayout llEmptyGames;
    private ImageView ivHeroIcon;
    private TextView tvHeroTitle;
    private TextView tvHeroContainer;
    private TextView tvChipScreen;
    private TextView tvChipDriver;
    private TextView tvChipDXWrapper;
    private LinearLayout llRealmlistBar;
    private EditText etRealmlist;
    private TextView btPlayGame;
    private TextView btGameSettings;
    private TextView btDeleteContainer;
    private TextView btSelectServer;
    private TextView btFastLogin;
    private TextView tvStatus;

    private final ArrayList<Shortcut> shortcuts = new ArrayList<>();
    private Shortcut selectedShortcut;
    private GamesAdapter adapter;
    private boolean permissionsRequested = false;
    private boolean autoScanAttempted = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        AppUtils.setActivityTheme(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.wow_launcher_activity);

        preferences = PreferenceManager.getDefaultSharedPreferences(this);
        bindViews();
        AppUtils.hideSystemUI(this);

        if (!requestAppPermissions()) {
            RootFSInstaller.installIfNeeded(this);
        }

        handleDirectLaunchIntent(getIntent());
    }

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LocaleHelper.setSystemLocale(newBase));
    }

    @Override
    protected void onResume() {
        super.onResume();
        AppUtils.hideSystemUI(this);
        refreshGames();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) AppUtils.hideSystemUI(this);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == MainActivity.PERMISSION_WRITE_EXTERNAL_STORAGE_REQUEST_CODE) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                RootFSInstaller.installIfNeeded(this);
                refreshGames();
            }
            else {
                finish();
            }
        }
    }

    private void hideSystemUI() {
        View decorView = getWindow().getDecorView();
        decorView.setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_FULLSCREEN
        );
    }

    private boolean requestAppPermissions() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED) {
            return false;
        }
        if (permissionsRequested) return true;
        permissionsRequested = true;
        String[] permissions = new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.READ_EXTERNAL_STORAGE};
        ActivityCompat.requestPermissions(this, permissions, MainActivity.PERMISSION_WRITE_EXTERNAL_STORAGE_REQUEST_CODE);
        return true;
    }

    private void handleDirectLaunchIntent(Intent intent) {
        if (intent == null) return;
        int containerId = intent.getIntExtra("container_id", 0);
        String launchShortcutPath = intent.getStringExtra("launch_shortcut_path");
        if (containerId > 0 && launchShortcutPath != null) {
            Intent xServerIntent = new Intent(this, XServerDisplayActivity.class);
            xServerIntent.putExtra("container_id", containerId);
            xServerIntent.putExtra("shortcut_path", launchShortcutPath);
            startActivity(xServerIntent);
        }
    }

    private void bindViews() {
        rvGames = findViewById(R.id.RVLauncherGames);
        llEmptyGames = findViewById(R.id.LLEmptyGames);
        ivHeroIcon = findViewById(R.id.IVHeroIcon);
        tvHeroTitle = findViewById(R.id.TVHeroTitle);
        tvHeroContainer = findViewById(R.id.TVHeroContainer);
        tvChipScreen = findViewById(R.id.TVChipScreen);
        tvChipDriver = findViewById(R.id.TVChipDriver);
        tvChipDXWrapper = findViewById(R.id.TVChipDXWrapper);
        llRealmlistBar = findViewById(R.id.LLRealmlistBar);
        etRealmlist = findViewById(R.id.ETRealmlist);
        btPlayGame = findViewById(R.id.BTPlayGame);
        btGameSettings = findViewById(R.id.BTGameSettings);
        btDeleteContainer = findViewById(R.id.BTDeleteContainer);
        btSelectServer = findViewById(R.id.BTSelectServer);
        btFastLogin = findViewById(R.id.BTFastLogin);
        tvStatus = findViewById(R.id.TVLauncherStatus);

        rvGames.setLayoutManager(new LinearLayoutManager(this));
        adapter = new GamesAdapter(shortcuts);
        rvGames.setAdapter(adapter);

        findViewById(R.id.BTNavControls).setOnClickListener((v) -> openClassic(R.id.menu_item_input_controls));
        findViewById(R.id.BTNavSettings).setOnClickListener((v) -> openClassic(R.id.menu_item_settings));
        findViewById(R.id.BTNavClassic).setOnClickListener((v) -> openClassic(R.id.menu_item_shortcuts));
        findViewById(R.id.BTScanAddGame).setOnClickListener((v) -> scanAndPickGame());
        findViewById(R.id.BTEmptyOpenContainers).setOnClickListener((v) -> scanAndPickGame());
        findViewById(R.id.BTDownloadWoWEmpty).setOnClickListener((v) ->
            com.winlator.core.WoWClientDownloader.startDownload(this, (wowExe) -> {
                if (wowExe != null) {
                    setupSelectedGame(new GameSetupHelper.DetectedGame("WoW 3.3.5", wowExe, true));
                }
            })
        );
        findViewById(R.id.BTOpenContainersFooter).setOnClickListener((v) -> openClassic(R.id.menu_item_containers));
        findViewById(R.id.BTSelectServer).setOnClickListener((v) -> openServerPickerDialog());
        findViewById(R.id.BTSaveRealmlist).setOnClickListener((v) -> saveCurrentRealmlist(true));
        findViewById(R.id.BTFastLogin).setOnClickListener((v) -> openFastLoginDialog());
        findViewById(R.id.BTAddons).setOnClickListener((v) -> openAddonsDialog());

        btPlayGame.setOnClickListener((v) -> launchSelectedGame());
        btDeleteContainer.setOnClickListener((v) -> confirmRemoveContainer());
        btGameSettings.setOnClickListener((v) -> {
            if (selectedShortcut != null) {
                openWowSettings();
            }
            else {
                scanAndPickGame();
            }
        });
    }

    private void openWowSettings() {
        Intent intent = new Intent(this, WowSettingsActivity.class);
        if (selectedShortcut != null) {
            intent.putExtra(WowSettingsActivity.EXTRA_CONTAINER_ID, selectedShortcut.container.id);
            intent.putExtra(WowSettingsActivity.EXTRA_SHORTCUT_PATH, selectedShortcut.file.getPath());
        }
        startActivity(intent);
    }

    private void scanAndPickGame() {
        preloaderDialog.show(R.string.launcher_scanning);
        GameSetupHelper.scanForGamesAsync((detected) -> {
            preloaderDialog.close();
            if (isFinishing() || isDestroyed()) return;
            new WowGamePickerDialog(this, detected, this::setupSelectedGame).show();
        });
    }

    private void setupSelectedGame(GameSetupHelper.DetectedGame game) {
        if (game == null) return;
        RootFS rootFS = RootFS.find(this);
        if (!rootFS.isValid() || rootFS.getVersion() < RootFSInstaller.LATEST_VERSION) {
            RootFSInstaller.installIfNeeded(this);
            return;
        }
        preloaderDialog.show(R.string.launcher_scanning);
        GameSetupHelper.ensureContainerAndShortcutAsync(this, game, (shortcut) -> {
            preloaderDialog.close();
            if (shortcut != null) {
                preferences.edit().putString(PREF_LAST_SHORTCUT, shortcut.file.getPath()).apply();
                AppUtils.showToast(this, getString(R.string.launcher_container_ready, game.displayName));
                refreshGames();
            }
            else {
                AppUtils.showToast(this, R.string.launcher_container_error);
            }
        });
    }

    private void openClassic(int menuItemId) {
        Intent intent = new Intent(this, MainActivity.class);
        intent.putExtra("selected_menu_item_id", menuItemId);
        startActivity(intent);
    }

    private void refreshGames() {
        shortcuts.clear();
        int containerCount = 0;

        try {
            ContainerManager manager = new ContainerManager(this);
            ArrayList<Container> containers = manager.getContainers();
            containerCount = containers.size();
            ArrayList<Shortcut> loaded = manager.loadShortcuts(null);
            for (Shortcut shortcut : loaded) {
                if (shortcut != null && shortcut.file != null && shortcut.file.isFile()) {
                    if (shortcut.icon == null) {
                        GameSetupHelper.repairShortcutIfNeeded(shortcut);
                        shortcut = new Shortcut(shortcut.container, shortcut.file);
                    }
                    shortcuts.add(shortcut);
                }
            }
        }
        catch (Exception e) {
            // RootFS not yet ready on very first launch
        }

        String lastPath = preferences.getString(PREF_LAST_SHORTCUT, "");
        Shortcut nextSelected = null;

        if (!shortcuts.isEmpty()) {
            for (Shortcut s : shortcuts) {
                if (s.file.getPath().equals(lastPath)) {
                    nextSelected = s;
                    break;
                }
            }
            if (nextSelected == null) {
                for (Shortcut s : shortcuts) {
                    String lower = s.name.toLowerCase();
                    if (lower.contains("wow") || lower.contains("warcraft")) {
                        nextSelected = s;
                        break;
                    }
                }
            }
            if (nextSelected == null) {
                nextSelected = shortcuts.get(0);
            }
        }

        selectedShortcut = nextSelected;
        adapter.notifyDataSetChanged();

        boolean hasGames = !shortcuts.isEmpty();
        rvGames.setVisibility(hasGames ? View.VISIBLE : View.GONE);
        llEmptyGames.setVisibility(hasGames ? View.GONE : View.VISIBLE);

        tvStatus.setText(getString(R.string.launcher_status_format, containerCount, shortcuts.size()));
        updateHeroCard();

        if (!hasGames && !autoScanAttempted && RootFS.find(this).isValid()) {
            autoScanAttempted = true;
            scanAndPickGame();
        }
    }

    private void updateHeroCard() {
        if (selectedShortcut == null) {
            ivHeroIcon.setImageResource(R.drawable.container_file_link);
            tvHeroTitle.setText(R.string.launcher_select_game_title);
            tvHeroContainer.setText(R.string.launcher_select_game_subtitle);
            tvChipScreen.setVisibility(View.GONE);
            tvChipDriver.setVisibility(View.GONE);
            tvChipDXWrapper.setVisibility(View.GONE);
            llRealmlistBar.setVisibility(View.GONE);
            btPlayGame.setEnabled(false);
            btPlayGame.setAlpha(0.55f);
            btGameSettings.setText(R.string.launcher_scan_add);
            btDeleteContainer.setVisibility(View.GONE);
            return;
        }

        if (selectedShortcut.icon != null) {
            ivHeroIcon.setImageBitmap(selectedShortcut.icon);
        }
        else {
            ivHeroIcon.setImageResource(R.drawable.container_file_link);
        }

        tvHeroTitle.setText(selectedShortcut.name);
        tvHeroContainer.setText(getString(R.string.launcher_container_format, selectedShortcut.container.getName()));

        String screenSize = selectedShortcut.getExtra("screenSize", selectedShortcut.container.getScreenSize());
        String driver = selectedShortcut.getExtra("graphicsDriver", selectedShortcut.container.getGraphicsDriver());
        String dxwrapper = selectedShortcut.getExtra("dxwrapper", selectedShortcut.container.getDXWrapper());

        bindChip(tvChipScreen, screenSize);
        bindChip(tvChipDriver, driver);
        bindChip(tvChipDXWrapper, dxwrapper);

        if (GameSetupHelper.isWoWGame(selectedShortcut)) {
            java.io.File gameDir = GameSetupHelper.resolveGameDir(selectedShortcut);
            etRealmlist.setText(GameSetupHelper.readRealmlist(gameDir));
            boolean hasLoginLua = GameSetupHelper.findVxLoginFile(gameDir) != null;
            btFastLogin.setVisibility(hasLoginLua ? View.VISIBLE : View.GONE);
            btSelectServer.setVisibility(hasLoginLua ? View.VISIBLE : View.GONE);
            llRealmlistBar.setVisibility(View.VISIBLE);
        }
        else {
            llRealmlistBar.setVisibility(View.GONE);
            btFastLogin.setVisibility(View.GONE);
            btSelectServer.setVisibility(View.GONE);
        }

        btPlayGame.setEnabled(true);
        btPlayGame.setAlpha(1.0f);
        btGameSettings.setText(R.string.launcher_game_settings);
        btDeleteContainer.setVisibility(View.VISIBLE);
    }

    private void bindChip(TextView chip, String value) {
        if (value == null || value.trim().isEmpty()) {
            chip.setVisibility(View.GONE);
        }
        else {
            chip.setText(value.toUpperCase());
            chip.setVisibility(View.VISIBLE);
        }
    }

    private void selectShortcut(Shortcut shortcut) {
        selectedShortcut = shortcut;
        if (shortcut != null && shortcut.file != null) {
            preferences.edit().putString(PREF_LAST_SHORTCUT, shortcut.file.getPath()).apply();
        }
        adapter.notifyDataSetChanged();
        updateHeroCard();
    }

    private void openServerPickerDialog() {
        if (selectedShortcut == null || !GameSetupHelper.isWoWGame(selectedShortcut)) return;
        final java.io.File gameDir = GameSetupHelper.resolveGameDir(selectedShortcut);
        if (gameDir == null || !gameDir.isDirectory()) return;

        final ArrayList<GameSetupHelper.VxServer> servers = GameSetupHelper.parseVxServers(gameDir);
        if (servers.isEmpty()) {
            AppUtils.showToast(this, R.string.wow_fast_login_sub_missing);
            return;
        }

        final android.app.Dialog dialog = new android.app.Dialog(this);
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundResource(R.drawable.wow_panel_selected);
        int pad = (int)com.winlator.core.UnitUtils.dpToPx(14);
        root.setPadding(pad, pad, pad, pad);

        TextView tvTitle = new TextView(this);
        tvTitle.setText("Seleccionar servidor (Realmlist)");
        tvTitle.setTextColor(0xFFF7DC88);
        tvTitle.setTextSize(17f);
        tvTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.bottomMargin = (int)com.winlator.core.UnitUtils.dpToPx(10);
        root.addView(tvTitle, tLp);

        android.widget.ListView lv = new android.widget.ListView(this);
        lv.setBackgroundResource(R.drawable.wow_panel_bg);
        lv.setDivider(new android.graphics.drawable.ColorDrawable(0xFF4A3A1E));
        lv.setDividerHeight(1);

        ArrayList<String> labels = new ArrayList<>();
        for (GameSetupHelper.VxServer s : servers) {
            labels.add(s.getDisplayLabel());
        }
        labels.add("Otro / Escribir manualmente...");

        android.widget.ArrayAdapter<String> adapter = new android.widget.ArrayAdapter<String>(
            this, android.R.layout.simple_list_item_1, labels) {
            @NonNull
            @Override
            public View getView(int position, View convertView, @NonNull android.view.ViewGroup parent) {
                TextView tv = (TextView)super.getView(position, convertView, parent);
                tv.setTextColor(position == labels.size() - 1 ? 0xFFF7DC88 : 0xFFFFF2CE);
                tv.setTextSize(13.5f);
                return tv;
            }
        };
        lv.setAdapter(adapter);
        lv.setOnItemClickListener((parent, view, position, id) -> {
            dialog.dismiss();
            if (position == labels.size() - 1) {
                etRealmlist.requestFocus();
                etRealmlist.selectAll();
            }
            else {
                GameSetupHelper.VxServer picked = servers.get(position);
                etRealmlist.setText(picked.host);
                GameSetupHelper.writeRealmlist(gameDir, picked.host);
                AppUtils.showToast(this, "Servidor: " + picked.description + " (" + picked.host + ")");
            }
        });

        root.addView(lv, new LinearLayout.LayoutParams(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        dialog.setContentView(root);
        dialog.show();
        AppUtils.fitDialogToScreen(dialog, 460, (int)(getResources().getDisplayMetrics().heightPixels * 0.85f));
    }

    private void openFastLoginDialog() {
        if (selectedShortcut == null || !GameSetupHelper.isWoWGame(selectedShortcut)) return;
        final java.io.File gameDir = GameSetupHelper.resolveGameDir(selectedShortcut);
        if (gameDir == null || !gameDir.isDirectory()) return;

        final ArrayList<GameSetupHelper.VxServer> servers = GameSetupHelper.parseVxServers(gameDir);
        final String currentHost = etRealmlist.getText().toString().trim().isEmpty()
            ? GameSetupHelper.readRealmlist(gameDir)
            : etRealmlist.getText().toString().trim();

        final android.app.Dialog dialog = new android.app.Dialog(this);
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundResource(R.drawable.wow_panel_selected);
        int pad = (int)com.winlator.core.UnitUtils.dpToPx(14);
        root.setPadding(pad, pad, pad, pad);

        TextView tvTitle = new TextView(this);
        tvTitle.setText(R.string.wow_fast_login_title);
        tvTitle.setTextColor(0xFFF7DC88);
        tvTitle.setTextSize(17f);
        tvTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        root.addView(tvTitle);

        TextView tvSub = new TextView(this);
        tvSub.setText(GameSetupHelper.findVxLoginFile(gameDir) != null
            ? R.string.wow_fast_login_sub_ok
            : R.string.wow_fast_login_sub_missing);
        tvSub.setTextColor(0xFFB5A486);
        tvSub.setTextSize(11f);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = (int)com.winlator.core.UnitUtils.dpToPx(2);
        subLp.bottomMargin = (int)com.winlator.core.UnitUtils.dpToPx(8);
        root.addView(tvSub, subLp);

        // Scrollable body (keeps title and footer buttons always visible on small screens)
        android.widget.ScrollView bodyScroll = new android.widget.ScrollView(this);
        bodyScroll.setFillViewport(false);
        bodyScroll.setVerticalFadingEdgeEnabled(true);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        bodyScroll.addView(body);
        root.addView(bodyScroll, new LinearLayout.LayoutParams(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Server selector spinner
        TextView lblSrv = new TextView(this);
        lblSrv.setText("Servidor detectado");
        lblSrv.setTextColor(0xFFE8BF62);
        lblSrv.setTextSize(12f);
        body.addView(lblSrv);

        final android.widget.Spinner spServer = new android.widget.Spinner(this);
        spServer.setBackgroundResource(R.drawable.wow_btn_secondary);
        ArrayList<String> serverLabels = new ArrayList<>();
        int initialSrvIdx = 0;
        for (int i = 0; i < servers.size(); i++) {
            serverLabels.add(servers.get(i).getDisplayLabel());
            if (servers.get(i).host.equalsIgnoreCase(currentHost)) {
                initialSrvIdx = i;
            }
        }
        serverLabels.add("Otro servidor (escribir realmlist)...");
        if (servers.isEmpty() || !currentHost.isEmpty() && !hasVxHost(servers, currentHost)) {
            initialSrvIdx = serverLabels.size() - 1;
        }
        android.widget.ArrayAdapter<String> srvAdapter = new android.widget.ArrayAdapter<>(
            this, android.R.layout.simple_spinner_item, serverLabels);
        srvAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spServer.setAdapter(srvAdapter);
        LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT, (int)com.winlator.core.UnitUtils.dpToPx(40));
        spLp.topMargin = (int)com.winlator.core.UnitUtils.dpToPx(4);
        spLp.bottomMargin = (int)com.winlator.core.UnitUtils.dpToPx(8);
        body.addView(spServer, spLp);

        final EditText etHost = addFastLoginField(body, getString(R.string.wow_fast_login_host), currentHost, false);

        // Account rows container inside bodyScroll
        final LinearLayout accContainer = new LinearLayout(this);
        accContainer.setOrientation(LinearLayout.VERTICAL);
        body.addView(accContainer, new LinearLayout.LayoutParams(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT));

        final ArrayList<EditText[]> accountRows = new ArrayList<>();
        final Runnable addEmptyRow = () -> addAccountRow(accContainer, accountRows, "", "");

        final java.util.function.Consumer<ArrayList<GameSetupHelper.VxAccount>> populateAccounts = (accs) -> {
            accContainer.removeAllViews();
            accountRows.clear();
            if (accs == null || accs.isEmpty()) {
                addAccountRow(accContainer, accountRows, "", "");
            }
            else {
                for (GameSetupHelper.VxAccount a : accs) {
                    addAccountRow(accContainer, accountRows, a.login, a.password);
                }
            }
        };

        spServer.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) {
                if (position < servers.size()) {
                    GameSetupHelper.VxServer s = servers.get(position);
                    etHost.setText(s.host);
                    populateAccounts.accept(s.accounts);
                }
                else {
                    populateAccounts.accept(new ArrayList<>());
                }
            }

            @Override
            public void onNothingSelected(android.widget.AdapterView<?> parent) {}
        });
        spServer.setSelection(initialSrvIdx);

        // Footer buttons: + Cuenta | Cancelar | Guardar
        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.topMargin = (int)com.winlator.core.UnitUtils.dpToPx(12);

        int btnH = (int)com.winlator.core.UnitUtils.dpToPx(38);
        int padH = (int)com.winlator.core.UnitUtils.dpToPx(14);

        TextView btAddAcc = new TextView(this);
        btAddAcc.setText("+ Cuenta");
        btAddAcc.setTextColor(0xFFF7DC88);
        btAddAcc.setTextSize(12.5f);
        btAddAcc.setTypeface(null, android.graphics.Typeface.BOLD);
        btAddAcc.setGravity(android.view.Gravity.CENTER);
        btAddAcc.setBackgroundResource(R.drawable.wow_btn_secondary);
        btAddAcc.setPadding(padH, 0, padH, 0);
        btAddAcc.setOnClickListener((v) -> addEmptyRow.run());
        btnRow.addView(btAddAcc, new LinearLayout.LayoutParams(android.view.ViewGroup.LayoutParams.WRAP_CONTENT, btnH));

        View spacer = new View(this);
        btnRow.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        TextView btCancel = new TextView(this);
        btCancel.setText(android.R.string.cancel);
        btCancel.setTextColor(0xFFF2DFB0);
        btCancel.setTextSize(12.5f);
        btCancel.setTypeface(null, android.graphics.Typeface.BOLD);
        btCancel.setGravity(android.view.Gravity.CENTER);
        btCancel.setBackgroundResource(R.drawable.wow_btn_secondary);
        btCancel.setPadding(padH, 0, padH, 0);
        btCancel.setOnClickListener((v) -> dialog.dismiss());
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(android.view.ViewGroup.LayoutParams.WRAP_CONTENT, btnH);
        cLp.rightMargin = (int)com.winlator.core.UnitUtils.dpToPx(8);
        btnRow.addView(btCancel, cLp);

        TextView btSave = new TextView(this);
        btSave.setText(R.string.wow_settings_save);
        btSave.setTextColor(0xFF1A1206);
        btSave.setTextSize(13f);
        btSave.setTypeface(null, android.graphics.Typeface.BOLD);
        btSave.setGravity(android.view.Gravity.CENTER);
        btSave.setBackgroundResource(R.drawable.wow_btn_play);
        btSave.setPadding(padH + 6, 0, padH + 6, 0);
        btSave.setOnClickListener((v) -> {
            String host = etHost.getText().toString().trim();
            if (!host.isEmpty()) {
                ArrayList<GameSetupHelper.VxAccount> toSave = new ArrayList<>();
                for (EditText[] pair : accountRows) {
                    toSave.add(new GameSetupHelper.VxAccount(
                        pair[0].getText().toString().trim(),
                        pair[1].getText().toString()
                    ));
                }
                etRealmlist.setText(host);
                GameSetupHelper.writeRealmlist(gameDir, host);
                boolean vxOk = GameSetupHelper.writeVxServerAccounts(gameDir, host, toSave);
                AppUtils.showToast(this, vxOk ? R.string.wow_fast_login_saved : R.string.wow_fast_login_saved_realm_only);
            }
            dialog.dismiss();
        });
        btnRow.addView(btSave, new LinearLayout.LayoutParams(android.view.ViewGroup.LayoutParams.WRAP_CONTENT, btnH));

        root.addView(btnRow, rowLp);
        dialog.setContentView(root);
        dialog.show();
        AppUtils.fitDialogToScreen(dialog, 520, (int)(getResources().getDisplayMetrics().heightPixels * 0.90f));
    }

    private boolean hasVxHost(ArrayList<GameSetupHelper.VxServer> servers, String host) {
        for (GameSetupHelper.VxServer s : servers) {
            if (s.host.equalsIgnoreCase(host)) return true;
        }
        return false;
    }

    private void addAccountRow(LinearLayout container, ArrayList<EditText[]> rows, String login, String password) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
        rLp.bottomMargin = (int)com.winlator.core.UnitUtils.dpToPx(6);

        int h = (int)com.winlator.core.UnitUtils.dpToPx(40);
        int ph = (int)com.winlator.core.UnitUtils.dpToPx(10);

        EditText etUser = new EditText(this);
        etUser.setHint("Cuenta #" + (rows.size() + 1));
        etUser.setText(login != null ? login : "");
        etUser.setTextColor(0xFFFFF2CE);
        etUser.setHintTextColor(0xFF857559);
        etUser.setTextSize(12.5f);
        etUser.setSingleLine(true);
        etUser.setBackgroundResource(R.drawable.wow_btn_secondary);
        etUser.setPadding(ph, 0, ph, 0);
        LinearLayout.LayoutParams uLp = new LinearLayout.LayoutParams(0, h, 1f);
        uLp.rightMargin = (int)com.winlator.core.UnitUtils.dpToPx(6);
        row.addView(etUser, uLp);

        EditText etPass = new EditText(this);
        etPass.setHint("Contraseña");
        etPass.setText(password != null ? password : "");
        etPass.setTextColor(0xFFFFF2CE);
        etPass.setHintTextColor(0xFF857559);
        etPass.setTextSize(12.5f);
        etPass.setSingleLine(true);
        etPass.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        etPass.setBackgroundResource(R.drawable.wow_btn_secondary);
        etPass.setPadding(ph, 0, ph, 0);
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(0, h, 1f);
        row.addView(etPass, pLp);

        rows.add(new EditText[]{ etUser, etPass });
        container.addView(row, rLp);
    }

    private EditText addFastLoginField(LinearLayout parent, String label, String value, boolean isPassword) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(0xFFE8BF62);
        tv.setTextSize(12f);
        parent.addView(tv);

        EditText et = new EditText(this);
        et.setText(value != null ? value : "");
        et.setTextColor(0xFFFFF2CE);
        et.setHintTextColor(0xFF857559);
        et.setTextSize(13f);
        et.setSingleLine(true);
        et.setBackgroundResource(R.drawable.wow_btn_secondary);
        int ph = (int)com.winlator.core.UnitUtils.dpToPx(12);
        et.setPadding(ph, 0, ph, 0);
        if (isPassword) {
            et.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT, (int)com.winlator.core.UnitUtils.dpToPx(42));
        lp.topMargin = (int)com.winlator.core.UnitUtils.dpToPx(4);
        lp.bottomMargin = (int)com.winlator.core.UnitUtils.dpToPx(10);
        parent.addView(et, lp);
        return et;
    }

    private void confirmRemoveContainer() {
        if (selectedShortcut == null || selectedShortcut.container == null) return;
        final Container target = selectedShortcut.container;
        final String displayName = selectedShortcut.name;

        final android.app.Dialog confirm = new android.app.Dialog(this);
        confirm.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        if (confirm.getWindow() != null) {
            confirm.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundResource(R.drawable.wow_panel_selected);
        int pad = (int)com.winlator.core.UnitUtils.dpToPx(16);
        root.setPadding(pad, pad, pad, pad);

        TextView tvTitle = new TextView(this);
        tvTitle.setText(R.string.launcher_remove_container_title);
        tvTitle.setTextColor(0xFFF7DC88);
        tvTitle.setTextSize(17f);
        tvTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        root.addView(tvTitle);

        TextView tvMsg = new TextView(this);
        tvMsg.setText(getString(R.string.launcher_remove_container_msg, displayName, target.getName()));
        tvMsg.setTextColor(0xFFEADAB5);
        tvMsg.setTextSize(13.5f);
        tvMsg.setLineSpacing(0f, 1.18f);
        LinearLayout.LayoutParams msgLp = new LinearLayout.LayoutParams(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
        msgLp.topMargin = (int)com.winlator.core.UnitUtils.dpToPx(10);
        msgLp.bottomMargin = (int)com.winlator.core.UnitUtils.dpToPx(16);
        root.addView(tvMsg, msgLp);

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(android.view.Gravity.END | android.view.Gravity.CENTER_VERTICAL);
        int btnH = (int)com.winlator.core.UnitUtils.dpToPx(38);
        int padH = (int)com.winlator.core.UnitUtils.dpToPx(16);

        TextView btCancel = new TextView(this);
        btCancel.setText(android.R.string.cancel);
        btCancel.setTextColor(0xFFF2DFB0);
        btCancel.setTextSize(13f);
        btCancel.setTypeface(null, android.graphics.Typeface.BOLD);
        btCancel.setGravity(android.view.Gravity.CENTER);
        btCancel.setBackgroundResource(R.drawable.wow_btn_secondary);
        btCancel.setPadding(padH, 0, padH, 0);
        btCancel.setOnClickListener((v) -> confirm.dismiss());
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(android.view.ViewGroup.LayoutParams.WRAP_CONTENT, btnH);
        cLp.rightMargin = (int)com.winlator.core.UnitUtils.dpToPx(8);
        btnRow.addView(btCancel, cLp);

        TextView btConfirm = new TextView(this);
        btConfirm.setText(R.string.remove);
        btConfirm.setTextColor(0xFF1A1206);
        btConfirm.setTextSize(13f);
        btConfirm.setTypeface(null, android.graphics.Typeface.BOLD);
        btConfirm.setGravity(android.view.Gravity.CENTER);
        btConfirm.setBackgroundResource(R.drawable.wow_btn_play);
        btConfirm.setPadding(padH, 0, padH, 0);
        btConfirm.setOnClickListener((v) -> {
            confirm.dismiss();
            preloaderDialog.show(R.string.removing_files);
            ContainerManager manager = new ContainerManager(this);
            Container match = manager.getContainerById(target.id);
            if (match == null) {
                preloaderDialog.close();
                refreshGames();
                return;
            }
            manager.removeContainerAsync(match, () -> {
                preloaderDialog.close();
                preferences.edit().remove(PREF_LAST_SHORTCUT).apply();
                AppUtils.showToast(this, getString(R.string.launcher_remove_container_done, displayName));
                refreshGames();
            });
        });
        btnRow.addView(btConfirm, new LinearLayout.LayoutParams(android.view.ViewGroup.LayoutParams.WRAP_CONTENT, btnH));

        root.addView(btnRow);
        confirm.setContentView(root);
        confirm.show();
        AppUtils.fitDialogToScreen(confirm, 420, 0);
    }

    private void openAddonsDialog() {
        if (selectedShortcut == null || !GameSetupHelper.isWoWGame(selectedShortcut)) return;
        java.io.File gameDir = GameSetupHelper.resolveGameDir(selectedShortcut);
        if (gameDir == null || !gameDir.isDirectory()) return;
        new WowAddonsDialog(this, gameDir).show();
    }

    private void saveCurrentRealmlist(boolean showToast) {
        if (selectedShortcut == null || !GameSetupHelper.isWoWGame(selectedShortcut)) return;
        java.io.File gameDir = GameSetupHelper.resolveGameDir(selectedShortcut);
        String value = etRealmlist.getText().toString().trim();
        if (value.isEmpty()) return;
        if (GameSetupHelper.writeRealmlist(gameDir, value)) {
            if (showToast) AppUtils.showToast(this, "Realmlist actualizado: " + value);
        }
        else if (showToast) {
            AppUtils.showToast(this, "No se pudo guardar realmlist.wtf");
        }
    }

    private void launchSelectedGame() {
        if (selectedShortcut == null) return;
        GameSetupHelper.repairShortcutIfNeeded(selectedShortcut);
        saveCurrentRealmlist(false);
        String screenSize = selectedShortcut.getExtra("screenSize", selectedShortcut.container.getScreenSize());
        GameSetupHelper.syncWoWConfigResolution(selectedShortcut, screenSize);
        preferences.edit().putString(PREF_LAST_SHORTCUT, selectedShortcut.file.getPath()).apply();

        Intent intent = new Intent(this, XServerDisplayActivity.class);
        intent.putExtra("container_id", selectedShortcut.container.id);
        intent.putExtra("shortcut_path", selectedShortcut.file.getPath());
        startActivity(intent);
    }

    private class GamesAdapter extends RecyclerView.Adapter<GamesAdapter.ViewHolder> {
        private final List<Shortcut> data;

        class ViewHolder extends RecyclerView.ViewHolder {
            final LinearLayout root;
            final ImageView icon;
            final TextView title;
            final TextView subtitle;

            ViewHolder(View view) {
                super(view);
                root = view.findViewById(R.id.LLGameItemRoot);
                icon = view.findViewById(R.id.IVGameIcon);
                title = view.findViewById(R.id.TVGameTitle);
                subtitle = view.findViewById(R.id.TVGameSubtitle);
            }
        }

        GamesAdapter(List<Shortcut> data) {
            this.data = data;
        }

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.wow_launcher_game_item, parent, false);
            return new ViewHolder(view);
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
            Shortcut item = data.get(position);
            boolean isSelected = selectedShortcut != null && selectedShortcut.file.getPath().equals(item.file.getPath());

            holder.root.setBackgroundResource(isSelected ? R.drawable.wow_panel_selected : R.drawable.wow_btn_secondary);
            if (item.icon != null) {
                holder.icon.setImageBitmap(item.icon);
            }
            else {
                holder.icon.setImageResource(R.drawable.container_file_link);
            }
            holder.title.setText(item.name);
            holder.subtitle.setText(item.container.getName());
            holder.root.setOnClickListener((v) -> selectShortcut(item));
        }

        @Override
        public int getItemCount() {
            return data.size();
        }
    }
}
