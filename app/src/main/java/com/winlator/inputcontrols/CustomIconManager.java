package com.winlator.inputcontrols;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.provider.DocumentsContract;

import androidx.preference.PreferenceManager;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Locale;

public abstract class CustomIconManager {
    public static final int MAX_ICON_SIZE = 256;
    private static final int MAX_SCAN_ICONS = 3000;
    private static final int MAX_SCAN_DIRS = 400;
    private static final int MAX_SCAN_DEPTH = 3;
    private static final String PREF_ICONS_FOLDER_URI = "custom_icons_folder_uri";

    public static class IconEntry implements Comparable<IconEntry> {
        public final Uri uri;
        public final String displayName;
        public final String relativePath;

        public IconEntry(Uri uri, String displayName, String relativePath) {
            this.uri = uri;
            this.displayName = displayName;
            this.relativePath = relativePath;
        }

        @Override
        public int compareTo(IconEntry other) {
            return displayName.compareToIgnoreCase(other.displayName);
        }
    }

    public static File getCustomIconsDir(Context context) {
        File dir = new File(context.getFilesDir(), "custom_icons");
        if (!dir.isDirectory()) dir.mkdirs();
        return dir;
    }

    public static Uri getSavedFolderUri(Context context) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        String raw = prefs.getString(PREF_ICONS_FOLDER_URI, null);
        if (raw == null || raw.isEmpty()) return null;
        try {
            return Uri.parse(raw);
        }
        catch (Exception e) {
            return null;
        }
    }

    public static void saveFolderUri(Context context, Uri treeUri) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        prefs.edit().putString(PREF_ICONS_FOLDER_URI, treeUri != null ? treeUri.toString() : null).apply();
    }

    public static String getFolderDisplayName(Context context, Uri folderUri) {
        if (folderUri == null) return "";
        if ("file".equals(folderUri.getScheme())) {
            String path = folderUri.getPath();
            if (path == null) return "";
            File dir = new File(path);
            return dir.getName().isEmpty() ? dir.getAbsolutePath() : dir.getName();
        }
        try {
            String docId = DocumentsContract.getTreeDocumentId(folderUri);
            Uri docUri = DocumentsContract.buildDocumentUriUsingTree(folderUri, docId);
            String[] projection = {DocumentsContract.Document.COLUMN_DISPLAY_NAME};
            try (Cursor cursor = context.getContentResolver().query(docUri, projection, null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    String name = cursor.getString(0);
                    if (name != null && !name.isEmpty()) return name;
                }
            }
        }
        catch (Exception ignored) {}

        String last = folderUri.getLastPathSegment();
        if (last != null) {
            int colon = last.lastIndexOf(':');
            if (colon >= 0 && colon + 1 < last.length()) return last.substring(colon + 1);
            return last;
        }
        return "";
    }

    public static ArrayList<IconEntry> listFolderIcons(Context context, Uri folderUri) {
        ArrayList<IconEntry> entries = new ArrayList<>();
        if (folderUri == null) return entries;

        if ("file".equals(folderUri.getScheme())) {
            String path = folderUri.getPath();
            if (path != null) listLocalFolderIcons(new File(path), entries);
            Collections.sort(entries);
            return entries;
        }

        String rootDocId;
        try {
            rootDocId = DocumentsContract.getTreeDocumentId(folderUri);
        }
        catch (Exception e) {
            return entries;
        }

        ContentResolver resolver = context.getContentResolver();
        String[] projection = {
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        };

        ArrayDeque<DirNode> queue = new ArrayDeque<>();
        queue.add(new DirNode(rootDocId, "", 0));
        int scannedDirs = 0;

        while (!queue.isEmpty() && scannedDirs < MAX_SCAN_DIRS && entries.size() < MAX_SCAN_ICONS) {
            DirNode node = queue.poll();
            scannedDirs++;

            Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(folderUri, node.docId);
            try (Cursor cursor = resolver.query(childrenUri, projection, null, null, null)) {
                if (cursor == null) continue;
                while (cursor.moveToNext() && entries.size() < MAX_SCAN_ICONS) {
                    String childId = cursor.getString(0);
                    String name = cursor.getString(1);
                    String mime = cursor.getString(2);
                    if (childId == null || name == null) continue;

                    if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                        if (node.depth < MAX_SCAN_DEPTH) {
                            String subPrefix = node.prefix.isEmpty() ? name : (node.prefix + "/" + name);
                            queue.add(new DirNode(childId, subPrefix, node.depth + 1));
                        }
                    }
                    else if (isSupportedImage(name, mime)) {
                        Uri docUri = DocumentsContract.buildDocumentUriUsingTree(folderUri, childId);
                        String relPath = node.prefix.isEmpty() ? name : (node.prefix + "/" + name);
                        entries.add(new IconEntry(docUri, name, relPath));
                    }
                }
            }
            catch (Exception ignored) {}
        }

        Collections.sort(entries);
        return entries;
    }

    private static void listLocalFolderIcons(File rootDir, ArrayList<IconEntry> entries) {
        if (rootDir == null || !rootDir.isDirectory()) return;

        ArrayDeque<FileNode> queue = new ArrayDeque<>();
        queue.add(new FileNode(rootDir, "", 0));
        int scannedDirs = 0;

        while (!queue.isEmpty() && scannedDirs < MAX_SCAN_DIRS && entries.size() < MAX_SCAN_ICONS) {
            FileNode node = queue.poll();
            scannedDirs++;

            File[] children = node.dir.listFiles();
            if (children == null) continue;

            for (File child : children) {
                if (entries.size() >= MAX_SCAN_ICONS) break;
                String name = child.getName();
                if (child.isDirectory()) {
                    if (node.depth < MAX_SCAN_DEPTH && !name.startsWith(".")) {
                        String subPrefix = node.prefix.isEmpty() ? name : (node.prefix + "/" + name);
                        queue.add(new FileNode(child, subPrefix, node.depth + 1));
                    }
                }
                else if (child.isFile() && isSupportedImage(name, null)) {
                    String relPath = node.prefix.isEmpty() ? name : (node.prefix + "/" + name);
                    entries.add(new IconEntry(Uri.fromFile(child), name, relPath));
                }
            }
        }
    }

    public static int countDirectImages(File dir) {
        if (dir == null || !dir.isDirectory()) return 0;
        File[] children = dir.listFiles();
        if (children == null) return 0;
        int count = 0;
        for (File child : children) {
            if (child.isFile() && isSupportedImage(child.getName(), null)) count++;
        }
        return count;
    }

    private static boolean isSupportedImage(String name, String mime) {
        if (mime != null && mime.startsWith("image/")) {
            return !mime.equalsIgnoreCase("image/svg+xml");
        }
        String lower = name.toLowerCase(Locale.ENGLISH);
        return lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg") ||
               lower.endsWith(".webp") || lower.endsWith(".bmp");
    }

    public static String importCustomIcon(Context context, Uri sourceUri, String displayName) {
        Bitmap bitmap = decodeSampledBitmap(context, sourceUri, MAX_ICON_SIZE);
        if (bitmap == null) return null;

        Bitmap scaled = scaleDownIfNeeded(bitmap, MAX_ICON_SIZE);
        if (scaled != bitmap) bitmap.recycle();

        String filename = buildStorageFilename(sourceUri.toString(), displayName);
        File outFile = new File(getCustomIconsDir(context), filename);
        try (FileOutputStream fos = new FileOutputStream(outFile)) {
            if (!scaled.compress(Bitmap.CompressFormat.PNG, 100, fos)) {
                outFile.delete();
                return null;
            }
            fos.flush();
            return filename;
        }
        catch (Throwable t) {
            outFile.delete();
            return null;
        }
        finally {
            scaled.recycle();
        }
    }

    public static Bitmap decodeSampledBitmap(Context context, Uri uri, int maxSize) {
        if (uri == null) return null;
        ContentResolver resolver = context.getContentResolver();
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            try (InputStream is = resolver.openInputStream(uri)) {
                if (is == null) return null;
                BitmapFactory.decodeStream(is, null, bounds);
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;

            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxSize);
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            try (InputStream is = resolver.openInputStream(uri)) {
                if (is == null) return null;
                Bitmap decoded = BitmapFactory.decodeStream(is, null, opts);
                if (decoded == null) return null;
                Bitmap result = scaleDownIfNeeded(decoded, maxSize);
                if (result != decoded) decoded.recycle();
                return result;
            }
        }
        catch (Throwable t) {
            return null;
        }
    }

    public static Bitmap decodeSampledBitmap(File file, int maxSize) {
        if (file == null || !file.isFile()) return null;
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getPath(), bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;

            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxSize);
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap decoded = BitmapFactory.decodeFile(file.getPath(), opts);
            if (decoded == null) return null;
            Bitmap result = scaleDownIfNeeded(decoded, maxSize);
            if (result != decoded) decoded.recycle();
            return result;
        }
        catch (Throwable t) {
            return null;
        }
    }

    private static int calculateInSampleSize(int width, int height, int maxSize) {
        int inSampleSize = 1;
        while ((width / (inSampleSize * 2)) >= maxSize || (height / (inSampleSize * 2)) >= maxSize) {
            inSampleSize *= 2;
        }
        return inSampleSize;
    }

    private static Bitmap scaleDownIfNeeded(Bitmap bitmap, int maxSize) {
        int w = bitmap.getWidth();
        int h = bitmap.getHeight();
        if (w <= maxSize && h <= maxSize) return bitmap;

        float ratio = Math.min((float)maxSize / w, (float)maxSize / h);
        int targetW = Math.max(1, Math.round(w * ratio));
        int targetH = Math.max(1, Math.round(h * ratio));
        try {
            return Bitmap.createScaledBitmap(bitmap, targetW, targetH, true);
        }
        catch (Throwable t) {
            return bitmap;
        }
    }

    private static String buildStorageFilename(String sourceKey, String displayName) {
        String base = displayName != null ? displayName.replaceFirst("\\.[^.]+$", "") : "icon";
        base = base.replaceAll("[^a-zA-Z0-9_-]", "_");
        if (base.isEmpty()) base = "icon";
        if (base.length() > 32) base = base.substring(0, 32);

        String hash = "00000000";
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(sourceKey.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 4; i++) sb.append(String.format(Locale.ENGLISH, "%02x", digest[i]));
            hash = sb.toString();
        }
        catch (Exception ignored) {}

        return base + "_" + hash + ".png";
    }

    private static final class DirNode {
        final String docId;
        final String prefix;
        final int depth;

        DirNode(String docId, String prefix, int depth) {
            this.docId = docId;
            this.prefix = prefix;
            this.depth = depth;
        }
    }

    private static final class FileNode {
        final File dir;
        final String prefix;
        final int depth;

        FileNode(File dir, String prefix, int depth) {
            this.dir = dir;
            this.prefix = prefix;
            this.depth = depth;
        }
    }
}
