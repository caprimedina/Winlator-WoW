package com.winlator.contentdialog;

import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.LruCache;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;

import com.winlator.R;
import com.winlator.core.AppUtils;
import com.winlator.core.Callback;
import com.winlator.inputcontrols.CustomIconManager;
import com.winlator.inputcontrols.CustomIconManager.IconEntry;

import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

public class IconPickerDialog extends ContentDialog {
    private static final int THUMBNAIL_SIZE = 96;
    private final TextView tvFolderPath;
    private final TextView tvEmpty;
    private final EditText etSearch;
    private final GridView gvIconGrid;
    private final IconAdapter adapter;
    private final ArrayList<IconEntry> allEntries = new ArrayList<>();
    private final ArrayList<IconEntry> filteredEntries = new ArrayList<>();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService scanExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService thumbExecutor = Executors.newFixedThreadPool(2);
    private final LruCache<String, Bitmap> thumbCache = new LruCache<String, Bitmap>(4 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value.getByteCount();
        }
    };
    private boolean importing = false;

    public IconPickerDialog(@NonNull Context context, Runnable onChooseFolder, Callback<String> onIconSelected, Runnable onClearIcon) {
        super(context, R.layout.icon_picker_dialog);
        setTitle(R.string.select_icon);
        setIcon(R.drawable.icon_image_picker);

        findViewById(R.id.BTConfirm).setVisibility(View.GONE);
        Button btReset = findViewById(R.id.BTReset);
        btReset.setText(R.string.clear_icon);
        btReset.setVisibility(View.VISIBLE);
        btReset.setOnClickListener((v) -> {
            if (onClearIcon != null) onClearIcon.run();
            dismiss();
        });

        tvFolderPath = findViewById(R.id.TVFolderPath);
        tvEmpty = findViewById(R.id.TVEmpty);
        etSearch = findViewById(R.id.ETSearch);
        gvIconGrid = findViewById(R.id.GVIconGrid);

        findViewById(R.id.BTChooseFolder).setOnClickListener((v) -> {
            if (onChooseFolder != null) onChooseFolder.run();
        });

        adapter = new IconAdapter(context);
        gvIconGrid.setAdapter(adapter);
        gvIconGrid.setOnItemClickListener((parent, view, position, id) -> {
            if (importing || position < 0 || position >= filteredEntries.size()) return;
            importing = true;
            IconEntry entry = filteredEntries.get(position);
            scanExecutor.execute(() -> {
                String savedFilename = CustomIconManager.importCustomIcon(context, entry.uri, entry.displayName);
                mainHandler.post(() -> {
                    importing = false;
                    if (!isShowing()) return;
                    if (savedFilename != null) {
                        if (onIconSelected != null) onIconSelected.call(savedFilename);
                        dismiss();
                    }
                    else {
                        AppUtils.showToast(context, R.string.unable_to_load_icon);
                    }
                });
            });
        });

        etSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                applyFilter(s != null ? s.toString() : "");
            }

            @Override
            public void afterTextChanged(Editable s) {}
        });

        reloadFolder();
    }

    public void reloadFolder() {
        Uri treeUri = CustomIconManager.getSavedFolderUri(getContext());
        allEntries.clear();
        filteredEntries.clear();
        thumbCache.evictAll();
        adapter.notifyDataSetChanged();

        if (treeUri == null) {
            tvFolderPath.setText(R.string.icons_folder_none);
            tvEmpty.setText(R.string.icons_folder_none);
            tvEmpty.setVisibility(View.VISIBLE);
            return;
        }

        String folderName = CustomIconManager.getFolderDisplayName(getContext(), treeUri);
        tvFolderPath.setText(getContext().getString(R.string.icons_folder_label, folderName));
        tvEmpty.setText(R.string.loading_icons);
        tvEmpty.setVisibility(View.VISIBLE);

        scanExecutor.execute(() -> {
            ArrayList<IconEntry> scanned = CustomIconManager.listFolderIcons(getContext(), treeUri);
            mainHandler.post(() -> {
                if (!isShowing()) return;
                allEntries.clear();
                allEntries.addAll(scanned);
                applyFilter(etSearch.getText() != null ? etSearch.getText().toString() : "");
            });
        });
    }

    private void applyFilter(String query) {
        filteredEntries.clear();
        String normalized = query.trim().toLowerCase(Locale.ENGLISH);
        for (IconEntry entry : allEntries) {
            if (normalized.isEmpty() ||
                entry.displayName.toLowerCase(Locale.ENGLISH).contains(normalized) ||
                entry.relativePath.toLowerCase(Locale.ENGLISH).contains(normalized)) {
                filteredEntries.add(entry);
            }
        }
        adapter.notifyDataSetChanged();

        if (filteredEntries.isEmpty()) {
            tvEmpty.setText(CustomIconManager.getSavedFolderUri(getContext()) == null
                ? R.string.icons_folder_none
                : R.string.no_icons_found);
            tvEmpty.setVisibility(View.VISIBLE);
        }
        else {
            tvEmpty.setVisibility(View.GONE);
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        scanExecutor.shutdownNow();
        thumbExecutor.shutdownNow();
        thumbCache.evictAll();
    }

    private final class IconAdapter extends BaseAdapter {
        private final LayoutInflater inflater;

        IconAdapter(Context context) {
            this.inflater = LayoutInflater.from(context);
        }

        @Override
        public int getCount() {
            return filteredEntries.size();
        }

        @Override
        public Object getItem(int position) {
            return filteredEntries.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            ViewHolder holder;
            if (convertView == null) {
                convertView = inflater.inflate(R.layout.icon_picker_grid_item, parent, false);
                holder = new ViewHolder();
                holder.ivIcon = convertView.findViewById(R.id.IVIcon);
                holder.tvName = convertView.findViewById(R.id.TVName);
                convertView.setTag(holder);
            }
            else {
                holder = (ViewHolder)convertView.getTag();
            }

            IconEntry entry = filteredEntries.get(position);
            String key = entry.uri.toString();
            holder.tvName.setText(entry.displayName);
            holder.ivIcon.setTag(key);

            Bitmap cached = thumbCache.get(key);
            if (cached != null && !cached.isRecycled()) {
                holder.ivIcon.setImageBitmap(cached);
            }
            else {
                holder.ivIcon.setImageResource(R.drawable.icon_image_picker);
                try {
                    thumbExecutor.execute(() -> {
                        Bitmap thumb = CustomIconManager.decodeSampledBitmap(getContext(), entry.uri, THUMBNAIL_SIZE);
                        if (thumb != null) {
                            thumbCache.put(key, thumb);
                            mainHandler.post(() -> {
                                if (key.equals(holder.ivIcon.getTag()) && !thumb.isRecycled()) {
                                    holder.ivIcon.setImageBitmap(thumb);
                                }
                            });
                        }
                    });
                }
                catch (RejectedExecutionException ignored) {}
            }

            return convertView;
        }
    }

    private static final class ViewHolder {
        ImageView ivIcon;
        TextView tvName;
    }
}
