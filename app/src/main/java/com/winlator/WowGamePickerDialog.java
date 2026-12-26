package com.winlator;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Environment;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.winlator.core.Callback;
import com.winlator.core.FileUtils;
import com.winlator.core.GameSetupHelper;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Locale;

public class WowGamePickerDialog extends Dialog {
    private final android.app.Activity ownerActivity;
    private final Callback<GameSetupHelper.DetectedGame> onGameSelected;
    private final TextView tvTitle;
    private final TextView tvPath;
    private final TextView tvEmpty;
    private final TextView btBrowse;
    private final ListView listView;

    private boolean browseMode = false;
    private File currentDir;
    private final ArrayList<GameSetupHelper.DetectedGame> detectedGames;
    private final ArrayList<File> currentEntries = new ArrayList<>();

    public WowGamePickerDialog(@NonNull Context context, ArrayList<GameSetupHelper.DetectedGame> detectedGames,
                               Callback<GameSetupHelper.DetectedGame> onGameSelected) {
        super(context);
        this.ownerActivity = unwrapActivity(context);
        this.detectedGames = detectedGames != null ? detectedGames : new ArrayList<>();
        this.onGameSelected = onGameSelected;

        requestWindowFeature(Window.FEATURE_NO_TITLE);
        setContentView(R.layout.wow_game_picker_dialog);
        if (getWindow() != null) {
            getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }
        com.winlator.core.AppUtils.fitDialogToScreen(
            this, 560, (int)(context.getResources().getDisplayMetrics().heightPixels * 0.88f));

        tvTitle = findViewById(R.id.TVPickerTitle);
        tvPath = findViewById(R.id.TVPickerPath);
        tvEmpty = findViewById(R.id.TVPickerEmpty);
        btBrowse = findViewById(R.id.BTPickerBrowse);
        listView = findViewById(R.id.LVPickerItems);

        findViewById(R.id.BTPickerClose).setOnClickListener((v) -> dismiss());
        findViewById(R.id.BTPickerInstallZip).setOnClickListener((v) -> {
            browseMode = true;
            File downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
            openDir(downloads != null && downloads.isDirectory() ? downloads : Environment.getExternalStorageDirectory());
        });
        findViewById(R.id.BTPickerDownloadWoW).setOnClickListener((v) -> {
            dismiss();
            if (ownerActivity != null) {
                com.winlator.core.WoWClientDownloader.startDownload(ownerActivity, (wowExe) -> {
                    if (wowExe != null && onGameSelected != null) {
                        onGameSelected.call(new GameSetupHelper.DetectedGame("WoW 3.3.5", wowExe, true));
                    }
                });
            }
        });
        btBrowse.setOnClickListener((v) -> {
            if (!browseMode) {
                browseMode = true;
                openDir(Environment.getExternalStorageDirectory());
            }
            else {
                File parent = currentDir != null ? currentDir.getParentFile() : null;
                if (parent != null && parent.canRead()) {
                    openDir(parent);
                }
                else {
                    browseMode = false;
                    showDetectedGames();
                }
            }
        });

        if (this.detectedGames.isEmpty()) {
            showDetectedGames();
        }
        else {
            showDetectedGames();
        }
    }

    private void showDetectedGames() {
        tvTitle.setText(R.string.launcher_detected_games);
        tvPath.setVisibility(View.GONE);
        btBrowse.setText(R.string.launcher_browse_exe);

        if (detectedGames.isEmpty()) {
            listView.setVisibility(View.GONE);
            tvEmpty.setVisibility(View.VISIBLE);
            return;
        }

        listView.setVisibility(View.VISIBLE);
        tvEmpty.setVisibility(View.GONE);

        ArrayAdapter<GameSetupHelper.DetectedGame> adapter = new ArrayAdapter<GameSetupHelper.DetectedGame>(
            getContext(), android.R.layout.simple_list_item_2, android.R.id.text1, detectedGames) {
            @NonNull
            @Override
            public View getView(int position, @Nullable View convertView, @NonNull ViewGroup parent) {
                View v = super.getView(position, convertView, parent);
                GameSetupHelper.DetectedGame game = getItem(position);
                TextView t1 = v.findViewById(android.R.id.text1);
                TextView t2 = v.findViewById(android.R.id.text2);
                if (game != null) {
                    t1.setText((game.isWoW ? "★ " : "") + game.displayName);
                    t1.setTextColor(game.isWoW ? 0xFFF7DC88 : 0xFFF2DFB0);
                    t2.setText(game.exeFile.getAbsolutePath());
                    t2.setTextColor(0xFFA8987D);
                    t2.setTextSize(11f);
                }
                return v;
            }
        };
        listView.setAdapter(adapter);
        listView.setOnItemClickListener((parent, view, position, id) -> {
            GameSetupHelper.DetectedGame selected = detectedGames.get(position);
            dismiss();
            if (onGameSelected != null) onGameSelected.call(selected);
        });
    }

    private void openDir(File dir) {
        if (dir == null || !dir.isDirectory()) return;
        currentDir = dir;
        tvTitle.setText(R.string.launcher_browse_exe);
        tvPath.setText(dir.getAbsolutePath());
        tvPath.setVisibility(View.VISIBLE);
        btBrowse.setText("..");

        currentEntries.clear();
        File[] files = dir.listFiles();
        if (files != null) {
            Arrays.sort(files, (a, b) -> {
                int cmp = Boolean.compare(b.isDirectory(), a.isDirectory());
                if (cmp != 0) return cmp;
                return a.getName().compareToIgnoreCase(b.getName());
            });
            for (File f : files) {
                if (f.getName().startsWith(".")) continue;
                String lower = f.getName().toLowerCase(Locale.ENGLISH);
                if (f.isDirectory() || lower.endsWith(".exe") || lower.endsWith(".zip")) {
                    currentEntries.add(f);
                }
            }
        }

        boolean empty = currentEntries.isEmpty();
        listView.setVisibility(empty ? View.GONE : View.VISIBLE);
        tvEmpty.setVisibility(empty ? View.VISIBLE : View.GONE);

        ArrayAdapter<File> adapter = new ArrayAdapter<File>(
            getContext(), android.R.layout.simple_list_item_1, currentEntries) {
            @NonNull
            @Override
            public View getView(int position, @Nullable View convertView, @NonNull ViewGroup parent) {
                TextView tv = (TextView) super.getView(position, convertView, parent);
                File f = getItem(position);
                if (f != null) {
                    if (f.isDirectory()) {
                        tv.setText("📁  " + f.getName());
                        tv.setTextColor(0xFFEAD7AC);
                    }
                    else if (f.getName().toLowerCase(Locale.ENGLISH).endsWith(".zip")) {
                        tv.setText("📦  " + f.getName() + "  (Instalar ZIP)");
                        tv.setTextColor(0xFFF7DC88);
                    }
                    else {
                        boolean isWoW = f.getName().toLowerCase(Locale.ENGLISH).contains("wow");
                        tv.setText((isWoW ? "★ " : "▶ ") + f.getName());
                        tv.setTextColor(isWoW ? 0xFFF7DC88 : 0xFF9EE69E);
                    }
                    tv.setTextSize(14f);
                }
                return tv;
            }
        };
        listView.setAdapter(adapter);
        listView.setOnItemClickListener((parent, view, position, id) -> {
            File picked = currentEntries.get(position);
            if (picked.isDirectory()) {
                openDir(picked);
            }
            else if (picked.getName().toLowerCase(Locale.ENGLISH).endsWith(".zip")) {
                dismiss();
                if (ownerActivity != null) {
                    com.winlator.core.WoWClientDownloader.installFromLocalZip(ownerActivity, picked, (gameExe) -> {
                        if (gameExe != null && onGameSelected != null) {
                            String lower = gameExe.getName().toLowerCase(Locale.ENGLISH);
                            boolean isWoW = lower.equals("wow.exe") || lower.equals("wow-64.exe") || lower.contains("warcraft");
                            String displayName = isWoW && gameExe.getParentFile() != null ? gameExe.getParentFile().getName() : FileUtils.getBasename(gameExe.getPath());
                            onGameSelected.call(new GameSetupHelper.DetectedGame(displayName, gameExe, isWoW));
                        }
                    });
                }
            }
            else {
                String lower = picked.getName().toLowerCase(Locale.ENGLISH);
                boolean isWoW = lower.equals("wow.exe") || lower.equals("wow-64.exe") || lower.contains("warcraft");
                String displayName = isWoW && picked.getParentFile() != null ? picked.getParentFile().getName() : FileUtils.getBasename(picked.getPath());
                dismiss();
                if (onGameSelected != null) {
                    onGameSelected.call(new GameSetupHelper.DetectedGame(displayName, picked, isWoW));
                }
            }
        });
    }

    private static android.app.Activity unwrapActivity(Context context) {
        while (context instanceof android.content.ContextWrapper) {
            if (context instanceof android.app.Activity) {
                return (android.app.Activity)context;
            }
            context = ((android.content.ContextWrapper)context).getBaseContext();
        }
        return null;
    }
}
