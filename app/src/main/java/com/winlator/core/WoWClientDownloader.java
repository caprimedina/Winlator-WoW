package com.winlator.core;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.winlator.R;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

public abstract class WoWClientDownloader {
    // ZIP recomendado (principal)
    public static final String ZIP_DRIVE_FILE_ID = "1STIJsphQs447iS0MglPhGVBc4QGFWx4d";
    public static final String ZIP_DRIVE_VIEW_URL = "https://drive.google.com/file/d/" + ZIP_DRIVE_FILE_ID + "/view?usp=drive_link";
    public static final String ZIP_DRIVE_DIRECT_URL = "https://drive.usercontent.google.com/download?id=" + ZIP_DRIVE_FILE_ID + "&export=download&confirm=t";

    // ZIP alternativo (opcional / respaldo)
    public static final String ZIP_ALT_DRIVE_FILE_ID = "1QcDMYm1zvfRQHIazu1hNHn91V9nONtlc";
    public static final String ZIP_ALT_DRIVE_VIEW_URL = "https://drive.google.com/file/d/" + ZIP_ALT_DRIVE_FILE_ID + "/view?usp=drive_link";
    public static final String ZIP_ALT_DRIVE_DIRECT_URL = "https://drive.usercontent.google.com/download?id=" + ZIP_ALT_DRIVE_FILE_ID + "&export=download&confirm=t";

    // RAR alternativo (opcional)
    public static final String RAR_DRIVE_FILE_ID = "1VEz49fAzwu2FdeOaG06CzBiVtej_ROBi";
    public static final String RAR_DRIVE_VIEW_URL = "https://drive.google.com/file/d/" + RAR_DRIVE_FILE_ID + "/view?usp=drive_link";
    public static final String RAR_DRIVE_DIRECT_URL = "https://drive.usercontent.google.com/download?id=" + RAR_DRIVE_FILE_ID + "&export=download&confirm=t";

    // Lista de mirrors (enlaces directos) en orden de prioridad.
    // Añade aquí copias alternativas (Archive.org, Cloudflare R2, otros IDs de Google Drive, etc.)
    // para que, si un enlace alcanza su cuota de descarga, Winlator salte automáticamente al siguiente.
    public static final String[] ZIP_MIRROR_URLS = new String[] {
        ZIP_DRIVE_DIRECT_URL,
        ZIP_ALT_DRIVE_DIRECT_URL,
    };

    public static final String[] ZIP_ALT_MIRROR_URLS = new String[] {
        ZIP_ALT_DRIVE_DIRECT_URL,
    };

    public static final String[] RAR_MIRROR_URLS = new String[] {
        RAR_DRIVE_DIRECT_URL,
    };

    private static final Pattern FORM_ACTION_PATTERN = Pattern.compile("<form[^>]+action=[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE);
    private static final Pattern INPUT_TAG_PATTERN = Pattern.compile("<input[^>]+>", Pattern.CASE_INSENSITIVE);
    private static final Pattern ATTR_NAME_PATTERN = Pattern.compile("name=[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE);
    private static final Pattern ATTR_VALUE_PATTERN = Pattern.compile("value=[\"']([^\"']*)[\"']", Pattern.CASE_INSENSITIVE);
    private static final Pattern CONFIRM_LINK_PATTERN = Pattern.compile("href=[\"']([^\"']*confirm=[^\"']+)[\"']", Pattern.CASE_INSENSITIVE);

    private static class OpenResult {
        HttpURLConnection conn;
        boolean quotaExceeded;
        String errorMessage;
    }

    public static void startDownload(final Activity activity, final Callback<File> onWowExeReady) {
        final Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundResource(R.drawable.wow_panel_selected);
        int pad = (int)UnitUtils.dpToPx(16);
        root.setPadding(pad, pad, pad, pad);

        TextView tvTitle = new TextView(activity);
        tvTitle.setText(R.string.wow_download_title);
        tvTitle.setTextColor(0xFFF7DC88);
        tvTitle.setTextSize(18f);
        tvTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        root.addView(tvTitle);

        TextView tvMsg = new TextView(activity);
        tvMsg.setText(R.string.wow_download_choose_format_msg);
        tvMsg.setTextColor(0xFFEADAB5);
        tvMsg.setTextSize(13f);
        tvMsg.setLineSpacing(0f, 1.2f);
        LinearLayout.LayoutParams msgLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        msgLp.topMargin = (int)UnitUtils.dpToPx(10);
        msgLp.bottomMargin = (int)UnitUtils.dpToPx(16);
        root.addView(tvMsg, msgLp);

        int btnH = (int)UnitUtils.dpToPx(44);
        int btnPadH = (int)UnitUtils.dpToPx(16);
        int gap = (int)UnitUtils.dpToPx(8);

        TextView btZip = makeStyledButton(activity, activity.getString(R.string.wow_download_zip_btn), true, btnH, btnPadH);
        btZip.setOnClickListener((v) -> {
            dialog.dismiss();
            runDownloadFlow(activity, ZIP_MIRROR_URLS, ZIP_DRIVE_VIEW_URL, "WoW_3.3.5.zip", onWowExeReady);
        });
        LinearLayout.LayoutParams zipLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, btnH);
        zipLp.bottomMargin = gap;
        root.addView(btZip, zipLp);

        TextView btZipAlt = makeStyledButton(activity, activity.getString(R.string.wow_download_zip_alt_btn), false, btnH, btnPadH);
        btZipAlt.setTextColor(0xFFF7DC88);
        btZipAlt.setOnClickListener((v) -> {
            dialog.dismiss();
            runDownloadFlow(activity, ZIP_ALT_MIRROR_URLS, ZIP_ALT_DRIVE_VIEW_URL, "WoW_3.3.5_alt.zip", onWowExeReady);
        });
        LinearLayout.LayoutParams zipAltLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, btnH);
        zipAltLp.bottomMargin = gap;
        root.addView(btZipAlt, zipAltLp);

        TextView btRar = makeStyledButton(activity, activity.getString(R.string.wow_download_rar_btn), false, btnH, btnPadH);
        btRar.setTextColor(0xFFF7DC88);
        btRar.setOnClickListener((v) -> {
            dialog.dismiss();
            runDownloadFlow(activity, RAR_MIRROR_URLS, RAR_DRIVE_VIEW_URL, "WoW_3.3.5.rar", onWowExeReady);
        });
        LinearLayout.LayoutParams rarLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, btnH);
        rarLp.bottomMargin = (int)UnitUtils.dpToPx(12);
        root.addView(btRar, rarLp);

        LinearLayout browserRow = new LinearLayout(activity);
        browserRow.setOrientation(LinearLayout.HORIZONTAL);
        browserRow.setGravity(Gravity.CENTER_VERTICAL);
        int smallH = (int)UnitUtils.dpToPx(36);
        int smallPad = (int)UnitUtils.dpToPx(10);

        TextView btBrowserZip = makeStyledButton(activity, activity.getString(R.string.wow_download_browser_zip), false, smallH, smallPad);
        btBrowserZip.setOnClickListener((v) -> {
            dialog.dismiss();
            openInBrowser(activity, ZIP_DRIVE_VIEW_URL);
        });
        LinearLayout.LayoutParams bzLp = new LinearLayout.LayoutParams(0, smallH, 1f);
        bzLp.rightMargin = gap;
        browserRow.addView(btBrowserZip, bzLp);

        TextView btBrowserZipAlt = makeStyledButton(activity, activity.getString(R.string.wow_download_browser_zip_alt), false, smallH, smallPad);
        btBrowserZipAlt.setOnClickListener((v) -> {
            dialog.dismiss();
            openInBrowser(activity, ZIP_ALT_DRIVE_VIEW_URL);
        });
        LinearLayout.LayoutParams bzaLp = new LinearLayout.LayoutParams(0, smallH, 1f);
        bzaLp.rightMargin = gap;
        browserRow.addView(btBrowserZipAlt, bzaLp);

        TextView btBrowserRar = makeStyledButton(activity, activity.getString(R.string.wow_download_browser_rar), false, smallH, smallPad);
        btBrowserRar.setOnClickListener((v) -> {
            dialog.dismiss();
            openInBrowser(activity, RAR_DRIVE_VIEW_URL);
        });
        LinearLayout.LayoutParams brLp = new LinearLayout.LayoutParams(0, smallH, 1f);
        browserRow.addView(btBrowserRar, brLp);

        LinearLayout.LayoutParams browserRowLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        browserRowLp.bottomMargin = gap;
        root.addView(browserRow, browserRowLp);

        LinearLayout footer = new LinearLayout(activity);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);

        TextView btCancel = makeStyledButton(activity, activity.getString(android.R.string.cancel), false, smallH, (int)UnitUtils.dpToPx(14));
        btCancel.setOnClickListener((v) -> dialog.dismiss());
        footer.addView(btCancel, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, smallH));

        root.addView(footer);
        android.widget.ScrollView sc = new android.widget.ScrollView(activity);
        sc.addView(root);
        dialog.setContentView(sc);
        dialog.show();
        AppUtils.fitDialogToScreen(dialog, 470, 0);
    }

    private static Dialog showStyledDialog(
            final Activity activity,
            String title,
            String message,
            String primaryText,
            final Runnable onPrimary,
            String neutralText,
            final Runnable onNeutral,
            String cancelText) {
        final Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundResource(R.drawable.wow_panel_selected);
        int pad = (int)UnitUtils.dpToPx(16);
        root.setPadding(pad, pad, pad, pad);

        TextView tvTitle = new TextView(activity);
        tvTitle.setText(title);
        tvTitle.setTextColor(0xFFF7DC88);
        tvTitle.setTextSize(18f);
        tvTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        root.addView(tvTitle);

        TextView tvMsg = new TextView(activity);
        tvMsg.setText(message);
        tvMsg.setTextColor(0xFFEADAB5);
        tvMsg.setTextSize(13.5f);
        tvMsg.setLineSpacing(0f, 1.18f);
        LinearLayout.LayoutParams msgLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        msgLp.topMargin = (int)UnitUtils.dpToPx(10);
        msgLp.bottomMargin = (int)UnitUtils.dpToPx(18);
        root.addView(tvMsg, msgLp);

        LinearLayout btnRow = new LinearLayout(activity);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);

        int btnH = (int)UnitUtils.dpToPx(40);
        int btnPadH = (int)UnitUtils.dpToPx(16);
        int gap = (int)UnitUtils.dpToPx(8);

        if (cancelText != null) {
            TextView btCancel = makeStyledButton(activity, cancelText, false, btnH, btnPadH);
            btCancel.setOnClickListener((v) -> dialog.dismiss());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, btnH);
            lp.rightMargin = (neutralText != null || primaryText != null) ? gap : 0;
            btnRow.addView(btCancel, lp);
        }

        if (neutralText != null) {
            TextView btNeutral = makeStyledButton(activity, neutralText, false, btnH, btnPadH);
            btNeutral.setTextColor(0xFFF7DC88);
            btNeutral.setOnClickListener((v) -> {
                dialog.dismiss();
                if (onNeutral != null) onNeutral.run();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, btnH);
            lp.rightMargin = primaryText != null ? gap : 0;
            btnRow.addView(btNeutral, lp);
        }

        if (primaryText != null) {
            TextView btPrimary = makeStyledButton(activity, primaryText, true, btnH, btnPadH);
            btPrimary.setOnClickListener((v) -> {
                dialog.dismiss();
                if (onPrimary != null) onPrimary.run();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, btnH);
            btnRow.addView(btPrimary, lp);
        }

        root.addView(btnRow);
        android.widget.ScrollView sc = new android.widget.ScrollView(activity);
        sc.addView(root);
        dialog.setContentView(sc);
        dialog.show();
        AppUtils.fitDialogToScreen(dialog, 440, 0);
        return dialog;
    }

    private static TextView makeStyledButton(Activity activity, String text, boolean primary, int heightPx, int padHPx) {
        TextView btn = new TextView(activity);
        btn.setText(text);
        btn.setTextColor(primary ? 0xFF1A1206 : 0xFFF2DFB0);
        btn.setTextSize(13f);
        btn.setTypeface(null, android.graphics.Typeface.BOLD);
        btn.setGravity(Gravity.CENTER);
        btn.setBackgroundResource(primary ? R.drawable.wow_btn_play : R.drawable.wow_btn_secondary);
        btn.setPadding(padHPx, 0, padHPx, 0);
        btn.setMinHeight(heightPx);
        btn.setClickable(true);
        btn.setFocusable(true);
        return btn;
    }

    public static void installFromLocalZip(final Activity activity, final File zipFile, final Callback<File> onGameExeReady) {
        if (zipFile == null || !zipFile.isFile()) {
            AppUtils.showToast(activity, "Archivo ZIP no encontrado");
            return;
        }
        if (!isZipFile(zipFile)) {
            showStyledDialog(
                activity,
                "Instalar desde ZIP",
                "El archivo seleccionado no es un ZIP válido:\n" + zipFile.getName() + "\n\nSi es .rar o .7z, descomprímelo con ZArchiver y elige el archivo .exe.",
                activity.getString(android.R.string.ok),
                null,
                null,
                null,
                null
            );
            return;
        }

        final File downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        if (!downloadsDir.isDirectory()) downloadsDir.mkdirs();
        String baseName = FileUtils.getBasename(zipFile.getName()).trim();
        if (baseName.isEmpty()) baseName = "Game";
        final File targetDir = new File(downloadsDir, "Games/" + baseName);

        final AtomicBoolean cancelled = new AtomicBoolean(false);
        final Handler mainHandler = new Handler(Looper.getMainLooper());

        final Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setCancelable(false);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundResource(R.drawable.wow_panel_selected);
        int pad = (int)UnitUtils.dpToPx(16);
        root.setPadding(pad, pad, pad, pad);

        TextView tvTitle = new TextView(activity);
        tvTitle.setText("Instalando " + baseName);
        tvTitle.setTextColor(0xFFF7DC88);
        tvTitle.setTextSize(17f);
        tvTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        root.addView(tvTitle);

        final TextView tvStatus = new TextView(activity);
        tvStatus.setText("Preparando extracción en Descargas/Games/" + baseName + "...");
        tvStatus.setTextColor(0xFFC2B194);
        tvStatus.setTextSize(13f);
        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        statusLp.topMargin = (int)UnitUtils.dpToPx(8);
        statusLp.bottomMargin = (int)UnitUtils.dpToPx(12);
        root.addView(tvStatus, statusLp);

        final ProgressBar progressBar = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setIndeterminate(false);
        progressBar.setProgress(0);
        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, (int)UnitUtils.dpToPx(14));
        root.addView(progressBar, pbLp);

        TextView btCancel = makeStyledButton(activity, activity.getString(android.R.string.cancel), false, (int)UnitUtils.dpToPx(38), (int)UnitUtils.dpToPx(18));
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, (int)UnitUtils.dpToPx(38));
        btnLp.gravity = Gravity.END;
        btnLp.topMargin = (int)UnitUtils.dpToPx(14);
        btCancel.setOnClickListener((v) -> {
            cancelled.set(true);
            tvStatus.setText(R.string.wow_download_cancelling);
        });
        root.addView(btCancel, btnLp);

        dialog.setContentView(root);
        dialog.show();
        AppUtils.fitDialogToScreen(dialog, 440, 0);

        final String finalBaseName = baseName;
        Executors.newSingleThreadExecutor().execute(() -> {
            if (!targetDir.isDirectory() && !targetDir.mkdirs()) {
                finishWithError(activity, mainHandler, dialog, null, null,
                    "No se pudo crear la carpeta: " + targetDir.getAbsolutePath());
                return;
            }
            byte[] buffer = new byte[1048576];
            boolean ok = extractZipFast(zipFile, targetDir, buffer, cancelled, mainHandler, progressBar, tvStatus);
            if (cancelled.get()) {
                mainHandler.post(() -> {
                    if (dialog.isShowing()) dialog.dismiss();
                });
                return;
            }
            if (!ok) {
                finishWithError(activity, mainHandler, dialog, null, null,
                    "Error al extraer el archivo ZIP en: " + targetDir.getAbsolutePath());
                return;
            }
            final File wowExe = findWowExe(targetDir, 0, 3);
            final File foundExe = wowExe != null ? wowExe : findAnyGameExe(targetDir, 0, 2);
            mainHandler.post(() -> {
                if (dialog.isShowing()) dialog.dismiss();
                if (foundExe != null) {
                    promptKeepOrDeleteArchive(activity, zipFile, finalBaseName, () -> {
                        AppUtils.showToast(activity, "¡" + finalBaseName + " instalado! Configurando contenedor...");
                        if (onGameExeReady != null) onGameExeReady.call(foundExe);
                    });
                }
                else {
                    promptKeepOrDeleteArchive(activity, zipFile, finalBaseName, () -> showStyledDialog(
                        activity,
                        "Extracción completada",
                        "Se extrajo en:\n" + targetDir.getAbsolutePath() + "\n\nUsa \"Buscar juego\" para elegir el archivo .exe manualmente.",
                        activity.getString(android.R.string.ok),
                        null,
                        null,
                        null,
                        null
                    ));
                }
            });
        });
    }

    private static void promptKeepOrDeleteArchive(final Activity activity, final File archiveFile, final String gameName, final Runnable onContinue) {
        if (archiveFile == null || !archiveFile.isFile()) {
            if (onContinue != null) onContinue.run();
            return;
        }
        final String sizeText = formatSize(archiveFile.length());
        Dialog d = showStyledDialog(
            activity,
            "¡" + gameName + " instalado!",
            "Archivo ZIP: " + archiveFile.getName() + " (" + sizeText + ")\n\n" +
            "¿Quieres eliminar el archivo ZIP para liberar espacio o mantenerlo guardado?",
            "Eliminar ZIP",
            () -> {
                boolean deleted = false;
                try {
                    deleted = archiveFile.delete();
                }
                catch (Exception ignored) {}
                if (deleted) {
                    AppUtils.showToast(activity, "ZIP eliminado · Liberados " + sizeText);
                }
                else {
                    AppUtils.showToast(activity, "No se pudo eliminar el archivo ZIP");
                }
                if (onContinue != null) onContinue.run();
            },
            "Mantener ZIP",
            () -> {
                if (onContinue != null) onContinue.run();
            },
            null
        );
        d.setCancelable(false);
        d.setCanceledOnTouchOutside(false);
    }

    private static File findAnyGameExe(File dir, int depth, int maxDepth) {
        if (dir == null || !dir.isDirectory() || depth > maxDepth) return null;
        File[] files = dir.listFiles();
        if (files == null) return null;
        File best = null;
        for (File f : files) {
            if (f.isFile() && f.getName().toLowerCase(Locale.ENGLISH).endsWith(".exe")) {
                String lower = f.getName().toLowerCase(Locale.ENGLISH);
                if (lower.contains("unins") || lower.contains("setup") || lower.contains("vcredist") ||
                    lower.contains("dxsetup") || lower.contains("repair") || lower.contains("crash") ||
                    lower.contains("error") || lower.contains("updater")) continue;
                if (best == null || f.length() > best.length()) best = f;
            }
        }
        if (best != null) return best;
        for (File f : files) {
            if (f.isDirectory() && !f.getName().equalsIgnoreCase("Data")) {
                File found = findAnyGameExe(f, depth + 1, maxDepth);
                if (found != null) return found;
            }
        }
        return null;
    }

    public static void openInBrowser(Activity activity, String url) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            activity.startActivity(intent);
        }
        catch (Exception e) {
            AppUtils.showToast(activity, R.string.wow_download_browser_error);
        }
    }

    private static void runDownloadFlow(final Activity activity, final String[] mirrorUrls, final String viewUrl, final String defaultFilename, final Callback<File> onWowExeReady) {
        final File downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        if (!downloadsDir.isDirectory()) downloadsDir.mkdirs();
        final File archiveFile = new File(downloadsDir, defaultFilename);
        final File gamesDir = new File(downloadsDir, "Games/WoW 3.3.5");

        final AtomicBoolean cancelled = new AtomicBoolean(false);
        final Handler mainHandler = new Handler(Looper.getMainLooper());

        // Dark-gold progress dialog
        final Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setCancelable(false);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundResource(R.drawable.wow_panel_selected);
        int pad = (int)UnitUtils.dpToPx(16);
        root.setPadding(pad, pad, pad, pad);

        TextView tvTitle = new TextView(activity);
        tvTitle.setText(R.string.wow_download_title);
        tvTitle.setTextColor(0xFFF7DC88);
        tvTitle.setTextSize(17f);
        tvTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        root.addView(tvTitle);

        final TextView tvStatus = new TextView(activity);
        tvStatus.setText(R.string.wow_download_connecting);
        tvStatus.setTextColor(0xFFC2B194);
        tvStatus.setTextSize(13f);
        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        statusLp.topMargin = (int)UnitUtils.dpToPx(8);
        statusLp.bottomMargin = (int)UnitUtils.dpToPx(12);
        root.addView(tvStatus, statusLp);

        final ProgressBar progressBar = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setIndeterminate(true);
        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, (int)UnitUtils.dpToPx(14));
        root.addView(progressBar, pbLp);

        TextView btCancel = new TextView(activity);
        btCancel.setText(android.R.string.cancel);
        btCancel.setTextColor(0xFFF2DFB0);
        btCancel.setTextSize(13f);
        btCancel.setTypeface(null, android.graphics.Typeface.BOLD);
        btCancel.setGravity(Gravity.CENTER);
        btCancel.setBackgroundResource(R.drawable.wow_btn_secondary);
        int btnPadH = (int)UnitUtils.dpToPx(18);
        btCancel.setPadding(btnPadH, 0, btnPadH, 0);
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, (int)UnitUtils.dpToPx(38));
        btnLp.gravity = Gravity.END;
        btnLp.topMargin = (int)UnitUtils.dpToPx(14);
        btCancel.setOnClickListener((v) -> {
            cancelled.set(true);
            tvStatus.setText(R.string.wow_download_cancelling);
        });
        root.addView(btCancel, btnLp);

        dialog.setContentView(root);
        dialog.show();
        AppUtils.fitDialogToScreen(dialog, 420, 0);

        Executors.newSingleThreadExecutor().execute(() -> {
            HttpURLConnection conn = null;
            try {
                boolean anyQuotaExceeded = false;
                if (mirrorUrls != null) {
                    for (int m = 0; m < mirrorUrls.length; m++) {
                        if (cancelled.get()) break;
                        String candidate = mirrorUrls[m];
                        if (candidate == null || candidate.trim().isEmpty()) continue;

                        if (m > 0) {
                            final int mirrorNum = m + 1;
                            final int mirrorTotal = mirrorUrls.length;
                            mainHandler.post(() -> {
                                progressBar.setIndeterminate(true);
                                tvStatus.setText(String.format(Locale.ENGLISH,
                                    "Mirror anterior no disponible. Probando mirror %d/%d...", mirrorNum, mirrorTotal));
                            });
                        }

                        OpenResult res = openMirrorConnection(candidate.trim(), 6);
                        if (res.conn != null) {
                            conn = res.conn;
                            break;
                        }
                        if (res.quotaExceeded) anyQuotaExceeded = true;
                    }
                }

                if (cancelled.get()) {
                    mainHandler.post(() -> {
                        if (dialog.isShowing()) dialog.dismiss();
                    });
                    return;
                }

                if (conn == null) {
                    String errMsg = anyQuotaExceeded
                        ? activity.getString(R.string.wow_download_drive_html_error)
                        : activity.getString(R.string.wow_download_failed_browser);
                    finishWithError(activity, mainHandler, dialog, archiveFile, viewUrl, errMsg);
                    return;
                }

                String contentType = conn.getContentType();
                if (contentType != null && contentType.toLowerCase(Locale.ENGLISH).contains("text/html")) {
                    finishWithError(activity, mainHandler, dialog, null, viewUrl,
                        activity.getString(R.string.wow_download_drive_html_error));
                    return;
                }

                long totalLength = -1L;
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
                    totalLength = conn.getContentLengthLong();
                }
                else {
                    totalLength = conn.getContentLength();
                }

                // Determine filename from Content-Disposition if provided
                File targetFile = archiveFile;
                String disposition = conn.getHeaderField("Content-Disposition");
                if (disposition != null) {
                    String parsedName = parseFilename(disposition);
                    if (parsedName != null && !parsedName.isEmpty()) {
                        targetFile = new File(downloadsDir, parsedName);
                    }
                }

                final File finalArchive = targetFile;
                final long finalTotal = totalLength;
                long downloaded = 0L;
                long startTime = System.currentTimeMillis();
                long lastUiUpdate = 0L;
                byte[] buffer = new byte[1048576]; // 1 MB buffer to maximize throughput

                try (InputStream in = new BufferedInputStream(conn.getInputStream(), 1048576);
                     BufferedOutputStream out = new BufferedOutputStream(new FileOutputStream(finalArchive), 1048576)) {
                    int read;
                    while ((read = in.read(buffer)) != -1) {
                        if (cancelled.get()) {
                            break;
                        }
                        if (downloaded == 0 && read >= 5 && isHtmlPrefix(buffer)) {
                            finishWithError(activity, mainHandler, dialog, finalArchive, viewUrl,
                                activity.getString(R.string.wow_download_drive_html_error));
                            return;
                        }
                        out.write(buffer, 0, read);
                        downloaded += read;

                        long now = System.currentTimeMillis();
                        if (now - lastUiUpdate > 150) {
                            lastUiUpdate = now;
                            final long cur = downloaded;
                            final double elapsedSec = Math.max(0.1, (now - startTime) / 1000.0);
                            final double speedMBs = (cur / (1024.0 * 1024.0)) / elapsedSec;
                            mainHandler.post(() -> {
                                if (finalTotal > 0) {
                                    int pct = (int)Math.min(100L, (cur * 100L) / finalTotal);
                                    progressBar.setIndeterminate(false);
                                    progressBar.setProgress(pct);
                                    tvStatus.setText(String.format(Locale.ENGLISH, "Descargando %d%% · %s / %s (%.1f MB/s)",
                                        pct, formatSize(cur), formatSize(finalTotal), speedMBs));
                                }
                                else {
                                    progressBar.setIndeterminate(true);
                                    tvStatus.setText(String.format(Locale.ENGLISH, "Descargando %s (%.1f MB/s)",
                                        formatSize(cur), speedMBs));
                                }
                            });
                        }
                    }
                    out.flush();
                }

                if (cancelled.get()) {
                    if (finalArchive.isFile()) finalArchive.delete();
                    mainHandler.post(() -> {
                        if (dialog.isShowing()) dialog.dismiss();
                    });
                    return;
                }

                // If it's a ZIP archive, extract directly inside Downloads/Games/WoW 3.3.5
                if (isZipFile(finalArchive)) {
                    if (!gamesDir.isDirectory() && !gamesDir.mkdirs()) {
                        finishWithError(activity, mainHandler, dialog, null, null,
                            "No se pudo crear la carpeta: " + gamesDir.getAbsolutePath());
                        return;
                    }

                    mainHandler.post(() -> {
                        progressBar.setIndeterminate(false);
                        progressBar.setProgress(0);
                        tvStatus.setText(R.string.wow_download_extracting);
                    });

                    boolean extractedOk = extractZipFast(finalArchive, gamesDir, buffer, cancelled, mainHandler, progressBar, tvStatus);
                    if (cancelled.get()) {
                        mainHandler.post(() -> {
                            if (dialog.isShowing()) dialog.dismiss();
                        });
                        return;
                    }
                    if (!extractedOk) {
                        finishWithError(activity, mainHandler, dialog, null, null,
                            "Error al extraer el archivo ZIP en: " + gamesDir.getAbsolutePath());
                        return;
                    }

                    final File wowExe = findWowExe(gamesDir, 0, 3);
                    mainHandler.post(() -> {
                        if (dialog.isShowing()) dialog.dismiss();
                        promptKeepOrDeleteArchive(activity, finalArchive, "WoW 3.3.5", () -> {
                            if (wowExe != null) {
                                AppUtils.showToast(activity, R.string.wow_download_done);
                                if (onWowExeReady != null) onWowExeReady.call(wowExe);
                            }
                            else {
                                AppUtils.showToast(activity, R.string.wow_download_saved_manual);
                            }
                        });
                    });
                }
                else {
                    final String savedPath = finalArchive.getAbsolutePath();
                    mainHandler.post(() -> {
                        if (dialog.isShowing()) dialog.dismiss();
                        showStyledDialog(
                            activity,
                            activity.getString(R.string.wow_download_title),
                            activity.getString(R.string.wow_download_non_zip_saved, savedPath),
                            activity.getString(android.R.string.ok),
                            null,
                            null,
                            null,
                            null
                        );
                    });
                }
            }
            catch (Exception e) {
                finishWithError(activity, mainHandler, dialog, archiveFile, viewUrl,
                    activity.getString(R.string.wow_download_failed_browser));
            }
            finally {
                if (conn != null) conn.disconnect();
            }
        });
    }

    private static OpenResult openMirrorConnection(String urlStr, int maxRedirects) {
        OpenResult result = new OpenResult();
        Map<String, String> cookies = new LinkedHashMap<>();
        try {
            HttpURLConnection conn = openFollowingRedirects(urlStr, maxRedirects, cookies);
            if (conn == null) {
                result.errorMessage = "No se pudo conectar al mirror";
                return result;
            }

            String contentType = conn.getContentType();
            if (contentType != null && contentType.toLowerCase(Locale.ENGLISH).contains("text/html")) {
                String html = readHtmlSnippet(conn, 65536);
                String currentUrl = conn.getURL() != null ? conn.getURL().toString() : urlStr;
                conn.disconnect();

                if (isDriveQuotaHtml(html)) {
                    result.quotaExceeded = true;
                    result.errorMessage = "Cuota de descarga excedida";
                    return result;
                }

                // Intenta auto-confirmar el formulario HTML de aviso de virus de Google Drive
                String confirmUrl = extractDriveConfirmUrl(currentUrl, html);
                if (confirmUrl != null && !confirmUrl.isEmpty()) {
                    HttpURLConnection retryConn = openFollowingRedirects(confirmUrl, maxRedirects, cookies);
                    if (retryConn != null) {
                        String retryType = retryConn.getContentType();
                        if (retryType != null && retryType.toLowerCase(Locale.ENGLISH).contains("text/html")) {
                            String retryHtml = readHtmlSnippet(retryConn, 65536);
                            retryConn.disconnect();
                            if (isDriveQuotaHtml(retryHtml)) {
                                result.quotaExceeded = true;
                            }
                            result.errorMessage = "Respuesta HTML inesperada";
                            return result;
                        }
                        result.conn = retryConn;
                        return result;
                    }
                }

                result.errorMessage = "El servidor devolvió una página HTML";
                return result;
            }

            result.conn = conn;
            return result;
        }
        catch (Exception e) {
            result.errorMessage = e.getMessage();
            return result;
        }
    }

    private static HttpURLConnection openFollowingRedirects(String urlStr, int maxRedirects, Map<String, String> cookies) throws Exception {
        String current = urlStr;
        for (int i = 0; i <= maxRedirects; i++) {
            HttpURLConnection conn = (HttpURLConnection)new URL(current).openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(20000);
            conn.setReadTimeout(30000);
            conn.setUseCaches(false);
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 Chrome/120.0.0.0 Mobile Safari/537.36");
            conn.setRequestProperty("Accept-Encoding", "identity");
            conn.setRequestProperty("Connection", "keep-alive");
            if (cookies != null && !cookies.isEmpty()) {
                conn.setRequestProperty("Cookie", buildCookieHeader(cookies));
            }

            int code = conn.getResponseCode();
            if (cookies != null) {
                storeCookiesFromHeaders(conn, cookies);
            }

            if (code == HttpURLConnection.HTTP_MOVED_PERM ||
                code == HttpURLConnection.HTTP_MOVED_TEMP ||
                code == HttpURLConnection.HTTP_SEE_OTHER ||
                code == 307 || code == 308) {
                String location = conn.getHeaderField("Location");
                conn.disconnect();
                if (location == null || location.isEmpty()) return null;
                current = new URL(new URL(current), location).toString();
                continue;
            }
            if (code == HttpURLConnection.HTTP_OK) return conn;
            conn.disconnect();
            return null;
        }
        return null;
    }

    private static void storeCookiesFromHeaders(HttpURLConnection conn, Map<String, String> cookies) {
        Map<String, java.util.List<String>> headers = conn.getHeaderFields();
        if (headers == null) return;
        for (Map.Entry<String, java.util.List<String>> entry : headers.entrySet()) {
            String key = entry.getKey();
            if (key == null || !key.equalsIgnoreCase("Set-Cookie")) continue;
            for (String header : entry.getValue()) {
                if (header == null) continue;
                int semi = header.indexOf(';');
                String pair = (semi != -1 ? header.substring(0, semi) : header).trim();
                int eq = pair.indexOf('=');
                if (eq > 0) {
                    cookies.put(pair.substring(0, eq).trim(), pair.substring(eq + 1).trim());
                }
            }
        }
    }

    private static String buildCookieHeader(Map<String, String> cookies) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : cookies.entrySet()) {
            if (sb.length() > 0) sb.append("; ");
            sb.append(e.getKey()).append('=').append(e.getValue());
        }
        return sb.toString();
    }

    private static String readHtmlSnippet(HttpURLConnection conn, int maxBytes) {
        try (InputStream in = conn.getInputStream();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int total = 0;
            int read;
            while (total < maxBytes && (read = in.read(buf, 0, Math.min(buf.length, maxBytes - total))) != -1) {
                out.write(buf, 0, read);
                total += read;
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
        catch (Exception e) {
            return "";
        }
    }

    private static boolean isDriveQuotaHtml(String html) {
        if (html == null || html.isEmpty()) return false;
        String lower = html.toLowerCase(Locale.ENGLISH);
        return lower.contains("too many users have viewed or downloaded") ||
               lower.contains("quota exceeded") ||
               lower.contains("demasiados usuarios") ||
               lower.contains("cuota de descarga") ||
               lower.contains("cannot view or download this file");
    }

    private static String extractDriveConfirmUrl(String baseUrl, String html) {
        if (html == null || html.isEmpty()) return null;
        try {
            // 1) Formulario moderno de drive.usercontent.google.com (<form action="..."> + <input ...>)
            Matcher formMatcher = FORM_ACTION_PATTERN.matcher(html);
            if (formMatcher.find()) {
                String action = formMatcher.group(1).replace("&amp;", "&");
                String actionUrl = new URL(new URL(baseUrl), action).toString();
                StringBuilder query = new StringBuilder();
                Matcher inputMatcher = INPUT_TAG_PATTERN.matcher(html);
                while (inputMatcher.find()) {
                    String tag = inputMatcher.group();
                    Matcher nameMatcher = ATTR_NAME_PATTERN.matcher(tag);
                    if (!nameMatcher.find()) continue;
                    String name = nameMatcher.group(1);
                    String value = "";
                    Matcher valueMatcher = ATTR_VALUE_PATTERN.matcher(tag);
                    if (valueMatcher.find()) {
                        value = valueMatcher.group(1).replace("&amp;", "&");
                    }
                    if (query.length() > 0) query.append('&');
                    query.append(URLEncoder.encode(name, "UTF-8"))
                         .append('=')
                         .append(URLEncoder.encode(value, "UTF-8"));
                }
                if (query.length() > 0) {
                    return actionUrl + (actionUrl.contains("?") ? "&" : "?") + query;
                }
                return actionUrl;
            }

            // 2) Enlace clásico href="...confirm=..."
            Matcher linkMatcher = CONFIRM_LINK_PATTERN.matcher(html);
            if (linkMatcher.find()) {
                String href = linkMatcher.group(1).replace("&amp;", "&");
                return new URL(new URL(baseUrl), href).toString();
            }
        }
        catch (Exception ignored) {}
        return null;
    }

    private static boolean extractZipFast(File zipFile, File targetDir, byte[] buffer, AtomicBoolean cancelled,
                                          Handler mainHandler, ProgressBar progressBar, TextView tvStatus) {
        try (ZipFile zf = new ZipFile(zipFile)) {
            int totalEntries = 0;
            long totalBytes = 0L;
            Enumeration<? extends ZipEntry> countEnum = zf.entries();
            while (countEnum.hasMoreElements()) {
                ZipEntry e = countEnum.nextElement();
                if (!e.isDirectory()) {
                    totalEntries++;
                    long sz = e.getSize();
                    if (sz > 0) totalBytes += sz;
                }
            }

            final int finalTotalEntries = Math.max(1, totalEntries);
            final long finalTotalBytes = totalBytes;
            int doneEntries = 0;
            long doneBytes = 0L;
            long lastUiUpdate = 0L;

            Enumeration<? extends ZipEntry> entries = zf.entries();
            while (entries.hasMoreElements()) {
                if (cancelled.get()) return false;
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                if (name == null || name.isEmpty() || name.contains("..") || name.startsWith("/")) {
                    continue;
                }
                File outFile = new File(targetDir, name);
                if (entry.isDirectory()) {
                    outFile.mkdirs();
                    continue;
                }
                File parent = outFile.getParentFile();
                if (parent != null && !parent.isDirectory()) parent.mkdirs();

                try (InputStream in = zf.getInputStream(entry);
                     BufferedOutputStream out = new BufferedOutputStream(new FileOutputStream(outFile), 524288)) {
                    int len;
                    while ((len = in.read(buffer)) != -1) {
                        if (cancelled.get()) return false;
                        out.write(buffer, 0, len);
                        doneBytes += len;

                        long now = System.currentTimeMillis();
                        if (now - lastUiUpdate > 180) {
                            lastUiUpdate = now;
                            final int curEntries = doneEntries;
                            final long curBytes = doneBytes;
                            mainHandler.post(() -> {
                                int pct = finalTotalBytes > 0
                                    ? (int)Math.min(100L, (curBytes * 100L) / finalTotalBytes)
                                    : (int)Math.min(100L, (curEntries * 100L) / finalTotalEntries);
                                progressBar.setIndeterminate(false);
                                progressBar.setProgress(pct);
                                if (finalTotalBytes > 0) {
                                    tvStatus.setText(String.format(Locale.ENGLISH, "Extrayendo %d%% · %d/%d archivos (%s / %s)",
                                        pct, curEntries, finalTotalEntries, formatSize(curBytes), formatSize(finalTotalBytes)));
                                }
                                else {
                                    tvStatus.setText(String.format(Locale.ENGLISH, "Extrayendo %d%% · %d/%d archivos (%s)",
                                        pct, curEntries, finalTotalEntries, formatSize(curBytes)));
                                }
                            });
                        }
                    }
                    out.flush();
                }
                doneEntries++;
            }
            return true;
        }
        catch (Exception e) {
            // Fallback to ZipInputStream if ZipFile cannot read central directory
            try (ZipInputStream zis = new ZipInputStream(new BufferedInputStream(new FileInputStream(zipFile), 262144))) {
                ZipEntry entry;
                long doneBytes = 0L;
                int doneEntries = 0;
                long lastUiUpdate = 0L;
                while ((entry = zis.getNextEntry()) != null) {
                    if (cancelled.get()) return false;
                    String name = entry.getName();
                    if (name == null || name.isEmpty() || name.contains("..") || name.startsWith("/")) {
                        zis.closeEntry();
                        continue;
                    }
                    File outFile = new File(targetDir, name);
                    if (entry.isDirectory()) {
                        outFile.mkdirs();
                    }
                    else {
                        File parent = outFile.getParentFile();
                        if (parent != null && !parent.isDirectory()) parent.mkdirs();
                        try (BufferedOutputStream out = new BufferedOutputStream(new FileOutputStream(outFile), 524288)) {
                            int len;
                            while ((len = zis.read(buffer)) != -1) {
                                if (cancelled.get()) return false;
                                out.write(buffer, 0, len);
                                doneBytes += len;
                                long now = System.currentTimeMillis();
                                if (now - lastUiUpdate > 200) {
                                    lastUiUpdate = now;
                                    final int ce = doneEntries;
                                    final long cb = doneBytes;
                                    mainHandler.post(() -> {
                                        progressBar.setIndeterminate(true);
                                        tvStatus.setText(String.format(Locale.ENGLISH, "Extrayendo... %d archivos (%s)", ce, formatSize(cb)));
                                    });
                                }
                            }
                            out.flush();
                        }
                        doneEntries++;
                    }
                    zis.closeEntry();
                }
                return true;
            }
            catch (Exception ignored) {
                return false;
            }
        }
    }

    private static void finishWithError(Activity activity, Handler mainHandler, Dialog dialog, File cleanup, final String viewUrl, String msg) {
        if (cleanup != null && cleanup.isFile()) cleanup.delete();
        mainHandler.post(() -> {
            if (dialog.isShowing()) dialog.dismiss();
            if (viewUrl != null) {
                showStyledDialog(
                    activity,
                    activity.getString(R.string.wow_download_title),
                    msg,
                    activity.getString(R.string.wow_download_open_browser),
                    () -> openInBrowser(activity, viewUrl),
                    null,
                    null,
                    activity.getString(android.R.string.cancel)
                );
            }
            else {
                AppUtils.showToast(activity, msg);
            }
        });
    }

    private static String parseFilename(String disposition) {
        int idx = disposition.indexOf("filename=");
        if (idx == -1) return null;
        String part = disposition.substring(idx + "filename=".length()).trim();
        if (part.startsWith("\"")) {
            int end = part.indexOf('"', 1);
            if (end > 1) return part.substring(1, end);
        }
        int semi = part.indexOf(';');
        return semi != -1 ? part.substring(0, semi).trim() : part;
    }

    private static boolean isHtmlPrefix(byte[] buf) {
        String head = new String(buf, 0, Math.min(buf.length, 64)).trim().toLowerCase(Locale.ENGLISH);
        return head.startsWith("<!doctype") || head.startsWith("<html");
    }

    private static boolean isZipFile(File file) {
        if (file == null || !file.isFile() || file.length() < 4) return false;
        try (FileInputStream fis = new FileInputStream(file)) {
            byte[] header = new byte[4];
            if (fis.read(header) == 4) {
                return header[0] == 0x50 && header[1] == 0x4B && header[2] == 0x03 && header[3] == 0x04;
            }
        }
        catch (Exception ignored) {}
        return false;
    }

    private static File findWowExe(File dir, int depth, int maxDepth) {
        if (dir == null || !dir.isDirectory() || depth > maxDepth) return null;
        File[] files = dir.listFiles();
        if (files == null) return null;
        for (File f : files) {
            if (f.isFile() && f.getName().equalsIgnoreCase("wow.exe")) {
                return f;
            }
        }
        for (File f : files) {
            if (f.isDirectory() && !f.getName().equalsIgnoreCase("Data")) {
                File found = findWowExe(f, depth + 1, maxDepth);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static String formatSize(long bytes) {
        if (bytes >= 1024L * 1024L * 1024L) {
            return String.format(Locale.ENGLISH, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0));
        }
        return String.format(Locale.ENGLISH, "%.1f MB", bytes / (1024.0 * 1024.0));
    }
}
