package com.winlator.inputcontrols;

import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;

import com.winlator.core.FileUtils;
import com.winlator.core.ImageUtils;

import java.io.File;

public abstract class ControlsBackgroundManager {
    private static final int MAX_BACKGROUND_SIZE = 1920;
    private static final int JPEG_QUALITY = 90;

    public static File getBackgroundsDir(Context context) {
        File dir = new File(context.getFilesDir(), "controls_backgrounds");
        if (!dir.isDirectory()) dir.mkdirs();
        return dir;
    }

    public static File getBackgroundFile(Context context, String filename) {
        if (filename == null || filename.isEmpty()) return null;
        return new File(getBackgroundsDir(context), filename);
    }

    public static File getBackgroundFile(Context context, int profileId) {
        return new File(getBackgroundsDir(context), buildFilename(profileId));
    }

    private static String buildFilename(int profileId) {
        return "background-"+profileId+".jpg";
    }

    public static boolean hasBackground(Context context, String filename) {
        File file = getBackgroundFile(context, filename);
        return file != null && file.isFile();
    }

    public static Bitmap decode(Context context, String filename) {
        File file = getBackgroundFile(context, filename);
        if (file == null || !file.isFile()) return null;
        return CustomIconManager.decodeSampledBitmap(file, MAX_BACKGROUND_SIZE);
    }

    public static String importBackground(Context context, int profileId, Uri sourceUri) {
        Bitmap bitmap = CustomIconManager.decodeSampledBitmap(context, sourceUri, MAX_BACKGROUND_SIZE);
        if (bitmap == null) return null;

        File file = getBackgroundFile(context, profileId);
        boolean saved = ImageUtils.save(bitmap, file, Bitmap.CompressFormat.JPEG, JPEG_QUALITY);
        bitmap.recycle();

        if (!saved) {
            FileUtils.delete(file);
            return null;
        }
        return file.getName();
    }

    public static String copyBackground(Context context, int fromProfileId, int toProfileId) {
        File source = getBackgroundFile(context, fromProfileId);
        if (!source.isFile()) return null;

        File target = getBackgroundFile(context, toProfileId);
        if (!FileUtils.copy(source, target) || !target.isFile()) {
            FileUtils.delete(target);
            return null;
        }
        return target.getName();
    }

    public static void deleteBackground(Context context, int profileId) {
        FileUtils.delete(getBackgroundFile(context, profileId));
    }
}
