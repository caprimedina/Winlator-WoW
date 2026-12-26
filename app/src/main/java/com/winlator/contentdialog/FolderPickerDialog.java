package com.winlator.contentdialog;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.Settings;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.NonNull;

import com.winlator.R;
import com.winlator.core.Callback;
import com.winlator.inputcontrols.CustomIconManager;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;

public class FolderPickerDialog extends ContentDialog {
    private final TextView tvCurrentPath;
    private final TextView tvIconCount;
    private final TextView tvEmpty;
    private final Button btAllowAllFiles;
    private final FolderAdapter adapter;
    private final ArrayList<File> subfolders = new ArrayList<>();
    private File currentDir;

    public FolderPickerDialog(@NonNull Context context, Callback<Uri> onFolderSelected, Runnable onOpenSystemPicker) {
        super(context, R.layout.folder_picker_dialog);
        setTitle(R.string.select_icons_folder);
        setIcon(R.drawable.container_folder);

        Button btConfirm = findViewById(R.id.BTConfirm);
        btConfirm.setText(R.string.use_this_folder);
        setOnConfirmCallback(() -> {
            if (currentDir != null) {
                Uri uri = Uri.fromFile(currentDir);
                CustomIconManager.saveFolderUri(context, uri);
                if (onFolderSelected != null) onFolderSelected.call(uri);
            }
        });

        tvCurrentPath = findViewById(R.id.TVCurrentPath);
        tvIconCount = findViewById(R.id.TVIconCount);
        tvEmpty = findViewById(R.id.TVEmpty);
        btAllowAllFiles = findViewById(R.id.BTAllowAllFiles);
        ListView lvFolders = findViewById(R.id.LVFolders);

        adapter = new FolderAdapter(context);
        lvFolders.setAdapter(adapter);
        lvFolders.setOnItemClickListener((parent, view, position, id) -> {
            if (position >= 0 && position < subfolders.size()) {
                loadDirectory(subfolders.get(position));
            }
        });

        findViewById(R.id.BTUp).setOnClickListener((v) -> {
            if (currentDir != null) {
                File parent = currentDir.getParentFile();
                if (parent != null && parent.canRead()) loadDirectory(parent);
            }
        });

        findViewById(R.id.BTStorage).setOnClickListener((v) -> loadDirectory(Environment.getExternalStorageDirectory()));
        findViewById(R.id.BTDownloads).setOnClickListener((v) -> {
            File downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
            loadDirectory(downloads.isDirectory() ? downloads : Environment.getExternalStorageDirectory());
        });
        findViewById(R.id.BTPictures).setOnClickListener((v) -> {
            File pictures = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES);
            loadDirectory(pictures.isDirectory() ? pictures : Environment.getExternalStorageDirectory());
        });
        findViewById(R.id.BTSystemPicker).setOnClickListener((v) -> {
            dismiss();
            if (onOpenSystemPicker != null) onOpenSystemPicker.run();
        });

        btAllowAllFiles.setOnClickListener((v) -> requestAllFilesAccess(context));

        File initialDir = resolveInitialDirectory(context);
        loadDirectory(initialDir);
    }

    private static File resolveInitialDirectory(Context context) {
        Uri saved = CustomIconManager.getSavedFolderUri(context);
        if (saved != null && "file".equals(saved.getScheme()) && saved.getPath() != null) {
            File dir = new File(saved.getPath());
            if (dir.isDirectory()) return dir;
        }
        File downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        if (downloads != null && downloads.isDirectory()) return downloads;
        return Environment.getExternalStorageDirectory();
    }

    private void loadDirectory(File dir) {
        if (dir == null || !dir.isDirectory()) dir = Environment.getExternalStorageDirectory();
        currentDir = dir;
        tvCurrentPath.setText(dir.getAbsolutePath());

        subfolders.clear();
        File[] files = dir.listFiles();
        if (files != null) {
            Arrays.sort(files, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
            for (File file : files) {
                if (file.isDirectory() && !file.getName().startsWith(".")) {
                    subfolders.add(file);
                }
            }
        }
        adapter.notifyDataSetChanged();
        tvEmpty.setVisibility(subfolders.isEmpty() ? View.VISIBLE : View.GONE);

        int count = CustomIconManager.countDirectImages(dir);
        tvIconCount.setText(getContext().getString(R.string.icons_in_folder, count));
        updateAllFilesButton();
    }

    private void updateAllFilesButton() {
        boolean show = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager();
        btAllowAllFiles.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    private static void requestAllFilesAccess(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return;
        try {
            Intent intent = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
            intent.setData(Uri.parse("package:" + context.getPackageName()));
            context.startActivity(intent);
        }
        catch (Exception e) {
            try {
                context.startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
            }
            catch (Exception ignored) {}
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && currentDir != null) {
            loadDirectory(currentDir);
        }
    }

    private final class FolderAdapter extends BaseAdapter {
        private final LayoutInflater inflater;

        FolderAdapter(Context context) {
            this.inflater = LayoutInflater.from(context);
        }

        @Override
        public int getCount() {
            return subfolders.size();
        }

        @Override
        public Object getItem(int position) {
            return subfolders.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            if (convertView == null) {
                convertView = inflater.inflate(R.layout.folder_picker_list_item, parent, false);
            }
            TextView tvName = convertView.findViewById(R.id.TVName);
            tvName.setText(subfolders.get(position).getName());
            return convertView;
        }
    }
}
