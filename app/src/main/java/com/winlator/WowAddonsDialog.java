package com.winlator;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.winlator.contentdialog.ContentDialog;
import com.winlator.core.AppUtils;
import com.winlator.core.FileUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public class WowAddonsDialog extends Dialog {
    private static class AddonInfo {
        final String folderName;
        final String title;
        final String version;
        final String author;
        final File folder;
        boolean enabled;

        AddonInfo(String folderName, String title, String version, String author, File folder, boolean enabled) {
            this.folderName = folderName;
            this.title = title;
            this.version = version;
            this.author = author;
            this.folder = folder;
            this.enabled = enabled;
        }
    }

    private static final String CAPRI_RELEASE_API = "https://api.github.com/repos/caprimedina/CaprimedinaUI/releases/latest";

    private final File gameDir;
    private final File addonsDir;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final TextView tvTitle;
    private final TextView tvSubtitle;
    private final TextView tvStatus;
    private final TextView tvEmpty;
    private final TextView btInstallZip;
    private final TextView btBack;
    private final TextView tvCapriStatus;
    private final TextView btCapriAction;
    private final ListView listView;

    private String latestTagVersion = null;
    private String latestAddonZipUrl = null;
    private String latestDataZipUrl = null;
    private boolean capriBusy = false;

    private final ArrayList<AddonInfo> addons = new ArrayList<>();
    private final ArrayList<File> zipEntries = new ArrayList<>();
    private boolean zipBrowseMode = false;
    private File currentBrowseDir;

    public WowAddonsDialog(@NonNull Context context, @NonNull File gameDir) {
        super(context);
        this.gameDir = gameDir;
        this.addonsDir = new File(gameDir, "Interface/AddOns");

        requestWindowFeature(Window.FEATURE_NO_TITLE);
        setContentView(R.layout.wow_addons_dialog);
        if (getWindow() != null) {
            getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }
        com.winlator.core.AppUtils.fitDialogToScreen(
            this, 600, (int)(context.getResources().getDisplayMetrics().heightPixels * 0.88f));

        tvTitle = findViewById(R.id.TVAddonsTitle);
        tvSubtitle = findViewById(R.id.TVAddonsSubtitle);
        tvStatus = findViewById(R.id.TVAddonsStatus);
        tvEmpty = findViewById(R.id.TVAddonsEmpty);
        btInstallZip = findViewById(R.id.BTInstallAddonZip);
        btBack = findViewById(R.id.BTAddonsBack);
        tvCapriStatus = findViewById(R.id.TVCapriUpdateStatus);
        btCapriAction = findViewById(R.id.BTCapriUpdateAction);
        listView = findViewById(R.id.LVAddons);

        btCapriAction.setOnClickListener((v) -> {
            if (capriBusy) return;
            if (latestAddonZipUrl != null) {
                downloadAndInstallCaprimedina();
            }
            else {
                checkCaprimedinaUpdate();
            }
        });

        findViewById(R.id.BTAddonsClose).setOnClickListener((v) -> dismiss());
        btInstallZip.setOnClickListener((v) -> {
            if (!zipBrowseMode) {
                zipBrowseMode = true;
                File downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
                openZipDir(downloads != null && downloads.isDirectory() ? downloads : Environment.getExternalStorageDirectory());
            }
            else {
                File parent = currentBrowseDir != null ? currentBrowseDir.getParentFile() : null;
                if (parent != null && parent.canRead()) {
                    openZipDir(parent);
                }
                else {
                    zipBrowseMode = false;
                    refreshAddons();
                }
            }
        });
        btBack.setOnClickListener((v) -> {
            zipBrowseMode = false;
            refreshAddons();
        });

        refreshAddons();
        checkCaprimedinaUpdate();
    }

    private void refreshAddons() {
        tvTitle.setText(R.string.wow_addons_title);
        tvSubtitle.setText(addonsDir.getAbsolutePath());
        btInstallZip.setText(R.string.wow_addons_install_zip);
        btBack.setVisibility(View.GONE);

        addons.clear();
        HashMap<String, Boolean> enabledStates = loadAddonStates();

        if (addonsDir.isDirectory()) {
            File[] dirs = addonsDir.listFiles();
            if (dirs != null) {
                for (File d : dirs) {
                    if (!d.isDirectory()) continue;
                    String folderName = d.getName();
                    if (folderName.startsWith(".") || folderName.startsWith("Blizzard_")) continue;

                    String title = folderName;
                    String version = "";
                    String author = "";
                    File tocFile = findTocFile(d);
                    if (tocFile != null) {
                        for (String line : FileUtils.readLines(tocFile, true)) {
                            String trimmed = line.trim();
                            if (trimmed.startsWith("## Title:")) {
                                String t = stripWowColors(trimmed.substring("## Title:".length()).trim());
                                if (!t.isEmpty()) title = t;
                            }
                            else if (trimmed.startsWith("## Version:")) {
                                version = trimmed.substring("## Version:".length()).trim();
                            }
                            else if (trimmed.startsWith("## Author:")) {
                                author = trimmed.substring("## Author:".length()).trim();
                            }
                        }
                    }

                    boolean enabled = true;
                    Boolean saved = enabledStates.get(folderName.toLowerCase(Locale.ENGLISH));
                    if (saved != null) enabled = saved;
                    addons.add(new AddonInfo(folderName, title, version, author, d, enabled));
                }
            }
        }

        Collections.sort(addons, (a, b) -> a.folderName.compareToIgnoreCase(b.folderName));

        int enabledCount = 0;
        for (AddonInfo info : addons) {
            if (info.enabled) enabledCount++;
        }
        tvStatus.setText(getContext().getString(R.string.wow_addons_count_format, addons.size(), enabledCount));

        if (addons.isEmpty()) {
            listView.setVisibility(View.GONE);
            tvEmpty.setVisibility(View.VISIBLE);
            tvEmpty.setText(R.string.wow_addons_empty);
            return;
        }

        listView.setVisibility(View.VISIBLE);
        tvEmpty.setVisibility(View.GONE);

        ArrayAdapter<AddonInfo> adapter = new ArrayAdapter<AddonInfo>(getContext(), R.layout.wow_addon_item, addons) {
            @NonNull
            @Override
            public View getView(int position, @Nullable View convertView, @NonNull ViewGroup parent) {
                View row = convertView != null ? convertView : LayoutInflater.from(getContext()).inflate(R.layout.wow_addon_item, parent, false);
                AddonInfo info = getItem(position);
                if (info == null) return row;

                CheckBox cb = row.findViewById(R.id.CBAddonEnabled);
                TextView tvName = row.findViewById(R.id.TVAddonName);
                TextView tvMeta = row.findViewById(R.id.TVAddonMeta);
                TextView btDelete = row.findViewById(R.id.BTAddonDelete);

                tvName.setText(info.title);
                tvName.setTextColor(info.enabled ? 0xFFF7E5B8 : 0xFF8C7E66);

                StringBuilder meta = new StringBuilder(info.folderName);
                if (!info.version.isEmpty()) meta.append(" · v").append(info.version);
                if (!info.author.isEmpty()) meta.append(" · ").append(info.author);
                tvMeta.setText(meta.toString());

                cb.setOnCheckedChangeListener(null);
                cb.setChecked(info.enabled);
                cb.setOnCheckedChangeListener((buttonView, isChecked) -> {
                    info.enabled = isChecked;
                    setAddonEnabled(info.folderName, isChecked);
                    tvName.setTextColor(isChecked ? 0xFFF7E5B8 : 0xFF8C7E66);
                    int active = 0;
                    for (AddonInfo a : addons) if (a.enabled) active++;
                    tvStatus.setText(getContext().getString(R.string.wow_addons_count_format, addons.size(), active));
                });

                btDelete.setOnClickListener((v) -> showDeleteConfirmDialog(info));

                return row;
            }
        };
        listView.setAdapter(adapter);
    }

    private void showDeleteConfirmDialog(final AddonInfo info) {
        final Dialog confirm = new Dialog(getContext());
        confirm.requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (confirm.getWindow() != null) {
            confirm.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }

        android.widget.LinearLayout root = new android.widget.LinearLayout(getContext());
        root.setOrientation(android.widget.LinearLayout.VERTICAL);
        root.setBackgroundResource(R.drawable.wow_panel_selected);
        int pad = (int)com.winlator.core.UnitUtils.dpToPx(20);
        root.setPadding(pad, pad, pad, pad);
        root.setMinimumWidth((int)com.winlator.core.UnitUtils.dpToPx(380));

        TextView tvTitle = new TextView(getContext());
        tvTitle.setText(R.string.wow_addons_title);
        tvTitle.setTextColor(0xFFF7DC88);
        tvTitle.setTextSize(17f);
        tvTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        root.addView(tvTitle);

        TextView tvMsg = new TextView(getContext());
        tvMsg.setText(getContext().getString(R.string.wow_addons_delete_confirm, info.folderName));
        tvMsg.setTextColor(0xFFEADAB5);
        tvMsg.setTextSize(13.5f);
        android.widget.LinearLayout.LayoutParams msgLp = new android.widget.LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        msgLp.topMargin = (int)com.winlator.core.UnitUtils.dpToPx(10);
        msgLp.bottomMargin = (int)com.winlator.core.UnitUtils.dpToPx(16);
        root.addView(tvMsg, msgLp);

        android.widget.LinearLayout btnRow = new android.widget.LinearLayout(getContext());
        btnRow.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        btnRow.setGravity(android.view.Gravity.END | android.view.Gravity.CENTER_VERTICAL);
        int btnH = (int)com.winlator.core.UnitUtils.dpToPx(38);
        int btnPadH = (int)com.winlator.core.UnitUtils.dpToPx(16);

        TextView btCancel = new TextView(getContext());
        btCancel.setText(android.R.string.cancel);
        btCancel.setTextColor(0xFFF2DFB0);
        btCancel.setTextSize(13f);
        btCancel.setTypeface(null, android.graphics.Typeface.BOLD);
        btCancel.setGravity(android.view.Gravity.CENTER);
        btCancel.setBackgroundResource(R.drawable.wow_btn_secondary);
        btCancel.setPadding(btnPadH, 0, btnPadH, 0);
        btCancel.setOnClickListener((v) -> confirm.dismiss());
        android.widget.LinearLayout.LayoutParams cancelLp = new android.widget.LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, btnH);
        cancelLp.rightMargin = (int)com.winlator.core.UnitUtils.dpToPx(8);
        btnRow.addView(btCancel, cancelLp);

        TextView btDelete = new TextView(getContext());
        btDelete.setText(R.string.remove);
        btDelete.setTextColor(0xFF1A1206);
        btDelete.setTextSize(13f);
        btDelete.setTypeface(null, android.graphics.Typeface.BOLD);
        btDelete.setGravity(android.view.Gravity.CENTER);
        btDelete.setBackgroundResource(R.drawable.wow_btn_play);
        btDelete.setPadding(btnPadH, 0, btnPadH, 0);
        btDelete.setOnClickListener((v) -> {
            confirm.dismiss();
            FileUtils.delete(info.folder);
            refreshAddons();
        });
        btnRow.addView(btDelete, new android.widget.LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, btnH));

        root.addView(btnRow);
        confirm.setContentView(root);
        confirm.show();
    }

    private File findTocFile(File addonDir) {
        File direct = new File(addonDir, addonDir.getName() + ".toc");
        if (direct.isFile()) return direct;
        File[] files = addonDir.listFiles();
        if (files != null) {
            for (File f : files) {
                if (f.isFile() && f.getName().toLowerCase(Locale.ENGLISH).endsWith(".toc")) {
                    return f;
                }
            }
        }
        return null;
    }

    private String stripWowColors(String s) {
        if (s == null) return "";
        return s.replaceAll("\\|c[0-9a-fA-F]{8}", "").replace("|r", "").trim();
    }

    private ArrayList<File> findAddonsTxtFiles() {
        ArrayList<File> result = new ArrayList<>();
        File accountRoot = new File(gameDir, "WTF/Account");
        if (!accountRoot.isDirectory()) return result;
        File[] accounts = accountRoot.listFiles();
        if (accounts == null) return result;
        for (File acc : accounts) {
            if (!acc.isDirectory()) continue;
            File top = new File(acc, "AddOns.txt");
            if (top.isFile()) result.add(top);
            File[] realms = acc.listFiles();
            if (realms != null) {
                for (File realm : realms) {
                    if (!realm.isDirectory()) continue;
                    File[] chars = realm.listFiles();
                    if (chars != null) {
                        for (File ch : chars) {
                            if (!ch.isDirectory()) continue;
                            File charFile = new File(ch, "AddOns.txt");
                            if (charFile.isFile()) result.add(charFile);
                        }
                    }
                }
            }
        }
        return result;
    }

    private HashMap<String, Boolean> loadAddonStates() {
        HashMap<String, Boolean> states = new HashMap<>();
        for (File f : findAddonsTxtFiles()) {
            for (String line : FileUtils.readLines(f, true)) {
                int idx = line.indexOf(':');
                if (idx <= 0) continue;
                String name = line.substring(0, idx).trim().toLowerCase(Locale.ENGLISH);
                String val = line.substring(idx + 1).trim().toLowerCase(Locale.ENGLISH);
                if (val.equals("disabled")) {
                    states.put(name, false);
                }
                else if (val.equals("enabled") && !states.containsKey(name)) {
                    states.put(name, true);
                }
            }
        }
        return states;
    }

    private void setAddonEnabled(String addonName, boolean enabled) {
        ArrayList<File> targets = findAddonsTxtFiles();
        if (targets.isEmpty()) {
            // Create default account AddOns.txt if an account folder exists
            File accountRoot = new File(gameDir, "WTF/Account");
            if (accountRoot.isDirectory()) {
                File[] accounts = accountRoot.listFiles();
                if (accounts != null) {
                    for (File acc : accounts) {
                        if (acc.isDirectory()) {
                            targets.add(new File(acc, "AddOns.txt"));
                        }
                    }
                }
            }
        }

        String desiredLine = addonName + ": " + (enabled ? "enabled" : "disabled");
        String targetLower = addonName.toLowerCase(Locale.ENGLISH);
        for (File file : targets) {
            ArrayList<String> lines = new ArrayList<>();
            boolean replaced = false;
            if (file.isFile()) {
                for (String line : FileUtils.readLines(file, true)) {
                    int idx = line.indexOf(':');
                    if (idx > 0 && line.substring(0, idx).trim().toLowerCase(Locale.ENGLISH).equals(targetLower)) {
                        if (!replaced) {
                            lines.add(desiredLine);
                            replaced = true;
                        }
                    }
                    else if (!line.trim().isEmpty()) {
                        lines.add(line);
                    }
                }
            }
            if (!replaced) lines.add(desiredLine);

            StringBuilder sb = new StringBuilder();
            for (String l : lines) sb.append(l).append("\r\n");
            FileUtils.writeString(file, sb.toString());
        }
    }

    private void openZipDir(File dir) {
        if (dir == null || !dir.isDirectory()) return;
        currentBrowseDir = dir;
        tvTitle.setText(R.string.wow_addons_install_zip);
        tvSubtitle.setText(dir.getAbsolutePath());
        btInstallZip.setText("..");
        btBack.setVisibility(View.VISIBLE);

        zipEntries.clear();
        File[] files = dir.listFiles();
        if (files != null) {
            Arrays.sort(files, (a, b) -> {
                int cmp = Boolean.compare(b.isDirectory(), a.isDirectory());
                if (cmp != 0) return cmp;
                return a.getName().compareToIgnoreCase(b.getName());
            });
            for (File f : files) {
                if (f.getName().startsWith(".")) continue;
                if (f.isDirectory() || f.getName().toLowerCase(Locale.ENGLISH).endsWith(".zip")) {
                    zipEntries.add(f);
                }
            }
        }

        boolean empty = zipEntries.isEmpty();
        listView.setVisibility(empty ? View.GONE : View.VISIBLE);
        tvEmpty.setVisibility(empty ? View.VISIBLE : View.GONE);
        if (empty) tvEmpty.setText("No hay archivos .zip en esta carpeta");

        ArrayAdapter<File> adapter = new ArrayAdapter<File>(getContext(), android.R.layout.simple_list_item_1, zipEntries) {
            @NonNull
            @Override
            public View getView(int position, @Nullable View convertView, @NonNull ViewGroup parent) {
                TextView tv = (TextView) super.getView(position, convertView, parent);
                File f = getItem(position);
                if (f != null) {
                    tv.setText((f.isDirectory() ? "📁  " : "📦  ") + f.getName());
                    tv.setTextColor(f.isDirectory() ? 0xFFEAD7AC : 0xFFF7DC88);
                    tv.setTextSize(14f);
                }
                return tv;
            }
        };
        listView.setAdapter(adapter);
        listView.setOnItemClickListener((parent, view, position, id) -> {
            File picked = zipEntries.get(position);
            if (picked.isDirectory()) {
                openZipDir(picked);
            }
            else {
                installAddonZip(picked);
            }
        });
    }

    private String readInstalledAddonVersion(String folderName) {
        File dir = new File(addonsDir, folderName);
        if (!dir.isDirectory()) return null;
        File tocFile = findTocFile(dir);
        if (tocFile == null || !tocFile.isFile()) return "";
        for (String line : FileUtils.readLines(tocFile, true)) {
            String trimmed = line.trim();
            if (trimmed.startsWith("## Version:")) {
                return normalizeVersion(trimmed.substring("## Version:".length()).trim());
            }
        }
        return "";
    }

    private String normalizeVersion(String v) {
        if (v == null) return "";
        v = v.trim();
        if (v.startsWith("v") || v.startsWith("V")) v = v.substring(1).trim();
        return v;
    }

    private int compareVersions(String remote, String local) {
        String r = normalizeVersion(remote);
        String l = normalizeVersion(local);
        if (r.isEmpty()) return 0;
        if (l.isEmpty()) return 1;
        String[] rp = r.split("\\.");
        String[] lp = l.split("\\.");
        int len = Math.max(rp.length, lp.length);
        for (int i = 0; i < len; i++) {
            int rv = i < rp.length ? parseIntSafe(rp[i]) : 0;
            int lv = i < lp.length ? parseIntSafe(lp[i]) : 0;
            if (rv != lv) return Integer.compare(rv, lv);
        }
        return 0;
    }

    private int parseIntSafe(String s) {
        try {
            return Integer.parseInt(s.replaceAll("[^0-9]", ""));
        }
        catch (Exception e) {
            return 0;
        }
    }

    private void checkCaprimedinaUpdate() {
        if (capriBusy) return;
        capriBusy = true;
        final String localVer = readInstalledAddonVersion("CaprimedinaUI");
        final boolean hasData = new File(addonsDir, "CaprimedinaUI_Data").isDirectory();

        tvCapriStatus.setText("CaprimedinaUI + Data (100% recomendado) • Buscando...");
        btCapriAction.setText("...");
        btCapriAction.setBackgroundResource(R.drawable.wow_btn_secondary);
        btCapriAction.setTextColor(0xFFF7DC88);

        Executors.newSingleThreadExecutor().execute(() -> {
            HttpURLConnection conn = null;
            try {
                URL url = new URL(CAPRI_RELEASE_API);
                conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(12000);
                conn.setReadTimeout(15000);
                conn.setUseCaches(false);
                conn.setRequestProperty("Accept", "application/vnd.github+json");
                conn.setRequestProperty("User-Agent", "Winlator-WoW");

                int code = conn.getResponseCode();
                if (code < 200 || code >= 300) {
                    throw new Exception("HTTP " + code);
                }

                String jsonText;
                try (InputStream is = conn.getInputStream();
                     ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = is.read(buf)) != -1) baos.write(buf, 0, n);
                    jsonText = new String(baos.toByteArray(), StandardCharsets.UTF_8);
                }

                JSONObject obj = new JSONObject(jsonText);
                final String tag = normalizeVersion(obj.optString("tag_name", ""));
                JSONArray assets = obj.optJSONArray("assets");
                String addonUrl = null;
                String dataUrl = null;
                if (assets != null) {
                    for (int i = 0; i < assets.length(); i++) {
                        JSONObject a = assets.getJSONObject(i);
                        String name = a.optString("name", "");
                        String dl = a.optString("browser_download_url", "");
                        String lower = name.toLowerCase(Locale.ENGLISH);
                        if (lower.endsWith(".zip")) {
                            if (lower.startsWith("caprimedinaui_data")) {
                                dataUrl = dl;
                            }
                            else if (lower.startsWith("caprimedinaui")) {
                                addonUrl = dl;
                            }
                        }
                    }
                }

                final String fAddonUrl = addonUrl;
                final String fDataUrl = dataUrl;
                mainHandler.post(() -> {
                    capriBusy = false;
                    latestTagVersion = tag;
                    latestAddonZipUrl = fAddonUrl;
                    latestDataZipUrl = fDataUrl;
                    if (!isShowing()) return;

                    if (fAddonUrl == null) {
                        tvCapriStatus.setText("CaprimedinaUI v" + tag + " encontrado (sin ZIP)");
                        btCapriAction.setText("Reintentar");
                        btCapriAction.setBackgroundResource(R.drawable.wow_btn_secondary);
                        btCapriAction.setTextColor(0xFFF7DC88);
                        return;
                    }

                    if (localVer == null) {
                        tvCapriStatus.setTextColor(0xFF4CE07A);
                        tvCapriStatus.setText("CaprimedinaUI v" + tag + " + Data • ¡100% recomendado!");
                        btCapriAction.setText("Instalar");
                        btCapriAction.setBackgroundResource(R.drawable.wow_btn_play);
                        btCapriAction.setTextColor(0xFF1A1206);
                    }
                    else if (compareVersions(tag, localVer) > 0) {
                        tvCapriStatus.setTextColor(0xFF4CE07A);
                        tvCapriStatus.setText("Actualización v" + tag + " disponible • 100% recomendado (actual: v" + localVer + ")");
                        btCapriAction.setText("Actualizar");
                        btCapriAction.setBackgroundResource(R.drawable.wow_btn_play);
                        btCapriAction.setTextColor(0xFF1A1206);
                    }
                    else if (fDataUrl != null && !hasData) {
                        tvCapriStatus.setTextColor(0xFF4CE07A);
                        tvCapriStatus.setText("CaprimedinaUI v" + localVer + " • Falta Data (100% recomendado)");
                        btCapriAction.setText("Instalar Data");
                        btCapriAction.setBackgroundResource(R.drawable.wow_btn_play);
                        btCapriAction.setTextColor(0xFF1A1206);
                    }
                    else {
                        tvCapriStatus.setTextColor(0xFFEAD7AC);
                        tvCapriStatus.setText("CaprimedinaUI v" + localVer + (hasData ? " + Data" : "") + " al día");
                        btCapriAction.setText("Reinstalar");
                        btCapriAction.setBackgroundResource(R.drawable.wow_btn_secondary);
                        btCapriAction.setTextColor(0xFFF7DC88);
                    }
                });
            }
            catch (Exception e) {
                mainHandler.post(() -> {
                    capriBusy = false;
                    if (!isShowing()) return;
                    String msg = localVer != null
                        ? "CaprimedinaUI v" + localVer + " • Sin conexión para verificar"
                        : "Sin conexión con GitHub (pulsa Reintentar)";
                    tvCapriStatus.setText(msg);
                    btCapriAction.setText("Reintentar");
                    btCapriAction.setBackgroundResource(R.drawable.wow_btn_secondary);
                    btCapriAction.setTextColor(0xFFF7DC88);
                });
            }
            finally {
                if (conn != null) conn.disconnect();
            }
        });
    }

    private void downloadAndInstallCaprimedina() {
        if (capriBusy || latestAddonZipUrl == null) return;
        capriBusy = true;
        final String addonUrl = latestAddonZipUrl;
        final String dataUrl = latestDataZipUrl;
        final String targetVersion = latestTagVersion != null ? latestTagVersion : "";

        tvCapriStatus.setText("Descargando CaprimedinaUI v" + targetVersion + "...");
        btCapriAction.setText("...");
        btCapriAction.setBackgroundResource(R.drawable.wow_btn_secondary);
        btCapriAction.setTextColor(0xFFF7DC88);

        Executors.newSingleThreadExecutor().execute(() -> {
            File tmpAddon = new File(getContext().getCacheDir(), "caprimedina_ui.zip");
            File tmpData = new File(getContext().getCacheDir(), "caprimedina_data.zip");
            try {
                if (!addonsDir.isDirectory() && !addonsDir.mkdirs()) {
                    throw new Exception("No se pudo crear Interface/AddOns");
                }

                downloadFileFollowingRedirects(addonUrl, tmpAddon);
                mainHandler.post(() -> {
                    if (isShowing()) tvCapriStatus.setText("Instalando CaprimedinaUI v" + targetVersion + "...");
                });
                extractAddonIntoFolder(tmpAddon, new File(addonsDir, "CaprimedinaUI"), "CaprimedinaUI");

                boolean installedData = false;
                if (dataUrl != null && !dataUrl.isEmpty()) {
                    mainHandler.post(() -> {
                        if (isShowing()) tvCapriStatus.setText("Descargando CaprimedinaUI_Data...");
                    });
                    downloadFileFollowingRedirects(dataUrl, tmpData);
                    mainHandler.post(() -> {
                        if (isShowing()) tvCapriStatus.setText("Instalando CaprimedinaUI_Data...");
                    });
                    extractAddonIntoFolder(tmpData, new File(addonsDir, "CaprimedinaUI_Data"), "CaprimedinaUI_Data");
                    installedData = true;
                }

                final boolean fInstalledData = installedData;
                mainHandler.post(() -> {
                    capriBusy = false;
                    if (!isShowing()) return;
                    tvCapriStatus.setText("CaprimedinaUI v" + targetVersion + (fInstalledData ? " + Data" : "") + " al día");
                    btCapriAction.setText("Reinstalar");
                    btCapriAction.setBackgroundResource(R.drawable.wow_btn_secondary);
                    btCapriAction.setTextColor(0xFFF7DC88);
                    AppUtils.showToast(getContext(), "CaprimedinaUI v" + targetVersion + (fInstalledData ? " + Data" : "") + " instalado");
                    zipBrowseMode = false;
                    refreshAddons();
                });
            }
            catch (Exception e) {
                mainHandler.post(() -> {
                    capriBusy = false;
                    if (!isShowing()) return;
                    tvCapriStatus.setText("Error al descargar/instalar: " + e.getMessage());
                    btCapriAction.setText("Reintentar");
                    btCapriAction.setBackgroundResource(R.drawable.wow_btn_play);
                    btCapriAction.setTextColor(0xFF1A1206);
                    AppUtils.showToast(getContext(), "Error instalando CaprimedinaUI");
                });
            }
            finally {
                if (tmpAddon.exists()) tmpAddon.delete();
                if (tmpData.exists()) tmpData.delete();
            }
        });
    }

    private void downloadFileFollowingRedirects(String urlStr, File destFile) throws Exception {
        String current = urlStr;
        for (int i = 0; i < 6; i++) {
            HttpURLConnection conn = (HttpURLConnection) new URL(current).openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(30000);
            conn.setUseCaches(false);
            conn.setRequestProperty("User-Agent", "Winlator-WoW");

            int code = conn.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String loc = conn.getHeaderField("Location");
                conn.disconnect();
                if (loc == null || loc.isEmpty()) throw new Exception("Redirección inválida");
                current = loc;
                continue;
            }
            if (code < 200 || code >= 300) {
                conn.disconnect();
                throw new Exception("HTTP " + code);
            }

            byte[] buffer = new byte[262144];
            try (InputStream is = conn.getInputStream();
                 FileOutputStream fos = new FileOutputStream(destFile)) {
                int len;
                while ((len = is.read(buffer)) != -1) {
                    fos.write(buffer, 0, len);
                }
            }
            finally {
                conn.disconnect();
            }
            return;
        }
        throw new Exception("Demasiadas redirecciones");
    }

    private void extractAddonIntoFolder(File zipFile, File targetDir, String topFolderName) throws Exception {
        if (targetDir.isDirectory()) {
            deleteRecursive(targetDir);
        }
        if (!targetDir.mkdirs()) {
            throw new Exception("No se pudo crear " + topFolderName);
        }
        String canonicalTarget = targetDir.getCanonicalPath() + File.separator;
        String prefix = topFolderName.toLowerCase(Locale.ENGLISH) + "/";
        byte[] buffer = new byte[65536];
        try (ZipInputStream zis = new ZipInputStream(new BufferedInputStream(new FileInputStream(zipFile)))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                String name = entry.getName().replace('\\', '/');
                if (name.toLowerCase(Locale.ENGLISH).startsWith(prefix)) {
                    name = name.substring(prefix.length());
                }
                if (name.isEmpty() || name.endsWith("/")) {
                    if (!name.isEmpty()) {
                        File d = new File(targetDir, name);
                        if (d.getCanonicalPath().startsWith(canonicalTarget)) d.mkdirs();
                    }
                    zis.closeEntry();
                    continue;
                }
                File outFile = new File(targetDir, name);
                if (!outFile.getCanonicalPath().startsWith(canonicalTarget)) {
                    zis.closeEntry();
                    continue;
                }
                File parent = outFile.getParentFile();
                if (parent != null && !parent.isDirectory()) parent.mkdirs();
                try (FileOutputStream fos = new FileOutputStream(outFile)) {
                    int len;
                    while ((len = zis.read(buffer)) != -1) {
                        fos.write(buffer, 0, len);
                    }
                }
                zis.closeEntry();
            }
        }
    }

    private void deleteRecursive(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) {
                for (File c : children) deleteRecursive(c);
            }
        }
        f.delete();
    }

    private void installAddonZip(File zipFile) {
        if (!addonsDir.isDirectory() && !addonsDir.mkdirs()) {
            AppUtils.showToast(getContext(), R.string.wow_addons_install_error);
            return;
        }
        try {
            String canonicalTarget = addonsDir.getCanonicalPath() + File.separator;
            byte[] buffer = new byte[8192];
            try (ZipInputStream zis = new ZipInputStream(new BufferedInputStream(new FileInputStream(zipFile)))) {
                ZipEntry entry;
                while ((entry = zis.getNextEntry()) != null) {
                    File outFile = new File(addonsDir, entry.getName());
                    if (!outFile.getCanonicalPath().startsWith(canonicalTarget)) {
                        continue; // Skip unsafe zip path
                    }
                    if (entry.isDirectory()) {
                        outFile.mkdirs();
                    }
                    else {
                        File parent = outFile.getParentFile();
                        if (parent != null && !parent.isDirectory()) parent.mkdirs();
                        try (FileOutputStream fos = new FileOutputStream(outFile)) {
                            int len;
                            while ((len = zis.read(buffer)) != -1) {
                                fos.write(buffer, 0, len);
                            }
                        }
                    }
                    zis.closeEntry();
                }
            }
            AppUtils.showToast(getContext(), R.string.wow_addons_installed);
            zipBrowseMode = false;
            refreshAddons();
        }
        catch (Exception e) {
            AppUtils.showToast(getContext(), R.string.wow_addons_install_error);
        }
    }
}
