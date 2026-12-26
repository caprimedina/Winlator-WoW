package com.winlator;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.PointF;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.RadioGroup;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.winlator.contentdialog.FolderPickerDialog;
import com.winlator.contentdialog.IconPickerDialog;
import com.winlator.core.Callback;
import com.winlator.core.LocaleHelper;
import com.winlator.inputcontrols.Binding;
import com.winlator.inputcontrols.ControlElement;
import com.winlator.inputcontrols.ControlsBackgroundManager;
import com.winlator.inputcontrols.ControlsProfile;
import com.winlator.inputcontrols.CustomIconManager;
import com.winlator.inputcontrols.InputControlsManager;
import com.winlator.math.Mathf;
import com.winlator.core.AppUtils;
import com.winlator.core.FileUtils;
import com.winlator.core.UnitUtils;
import com.winlator.widget.InputControlsView;
import com.winlator.widget.NumberPicker;
import com.winlator.widget.SeekBar;
import com.winlator.winhandler.MIDIHandler;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;

public class ControlsEditorActivity extends AppCompatActivity implements View.OnClickListener {
    private static final int OPEN_BACKGROUND_IMAGE_REQUEST_CODE = 5;
    private InputControlsView inputControlsView;
    private ControlsProfile profile;
    private View toolbox;
    private Callback<Uri> openDirectoryCallback;

    @Override
    public void onCreate(Bundle bundle) {
        AppUtils.setActivityTheme(this);
        super.onCreate(bundle);
        AppUtils.hideSystemUI(this);
        setContentView(R.layout.controls_editor_activity);

        inputControlsView = new InputControlsView(this);
        inputControlsView.setEditMode(true);
        inputControlsView.setOverlayOpacity(0.6f);

        profile = InputControlsManager.loadProfile(this, ControlsProfile.getProfileFile(this, getIntent().getIntExtra("profile_id", 0)));
        ((TextView)findViewById(R.id.TVProfileName)).setText(profile.getName());
        inputControlsView.setProfile(profile);

        FrameLayout container = findViewById(R.id.FLContainer);
        container.addView(inputControlsView, 0);

        container.findViewById(R.id.BTAddElement).setOnClickListener(this);
        container.findViewById(R.id.BTRemoveElement).setOnClickListener(this);
        container.findViewById(R.id.BTElementSettings).setOnClickListener(this);
        container.findViewById(R.id.BTBackgroundImage).setOnClickListener(this);

        toolbox = container.findViewById(R.id.Toolbox);

        final PointF startPoint = new PointF();
        final boolean[] isActionDown = {false};
        container.findViewById(R.id.BTMove).setOnTouchListener((v, event) -> {
            switch (event.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    startPoint.x = event.getX();
                    startPoint.y = event.getY();
                    isActionDown[0] = true;
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (isActionDown[0]) {
                        float newX = toolbox.getX() + (event.getX() - startPoint.x);
                        float newY = toolbox.getY() + (event.getY() - startPoint.y);
                        moveToolbox(newX, newY);
                    }
                    break;
                case MotionEvent.ACTION_UP:
                    isActionDown[0] = false;
                    break;
            }
            return true;
        });
    }

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LocaleHelper.setSystemLocale(newBase));
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == MainActivity.OPEN_DIRECTORY_REQUEST_CODE && resultCode == Activity.RESULT_OK && data != null) {
            Uri treeUri = data.getData();
            if (treeUri != null) {
                try {
                    getContentResolver().takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                }
                catch (SecurityException ignored) {}
                CustomIconManager.saveFolderUri(this, treeUri);
                if (openDirectoryCallback != null) openDirectoryCallback.call(treeUri);
            }
        }
        else if (requestCode == OPEN_BACKGROUND_IMAGE_REQUEST_CODE && resultCode == Activity.RESULT_OK && data != null) {
            Uri imageUri = data.getData();
            if (imageUri != null) importBackgroundImage(imageUri);
        }
    }

    private void moveToolbox(float x, float y) {
        final int padding = (int)UnitUtils.dpToPx(8);
        ViewGroup parent = (ViewGroup)toolbox.getParent();
        int width = toolbox.getWidth();
        int height = toolbox.getHeight();
        int parentWidth = parent.getWidth();
        int parentHeight = parent.getHeight();
        x = Mathf.clamp(x, padding, parentWidth - padding - width);
        y = Mathf.clamp(y, padding, parentHeight - padding - height);
        toolbox.setX(x);
        toolbox.setY(y);
    }

    @Override
    public void onClick(View v) {
        switch (v.getId()) {
            case R.id.BTAddElement:
                if (!inputControlsView.addElement()) {
                    AppUtils.showToast(this, R.string.no_profile_selected);
                }
                break;
            case R.id.BTRemoveElement:
                if (!inputControlsView.removeElement()) {
                    AppUtils.showToast(this, R.string.no_control_element_selected);
                }
                break;
            case R.id.BTElementSettings:
                ControlElement selectedElement = inputControlsView.getSelectedElement();
                if (selectedElement != null) {
                    showControlElementSettings(v);
                }
                else AppUtils.showToast(this, R.string.no_control_element_selected);
                break;
            case R.id.BTBackgroundImage:
                showBackgroundImageSettings(v);
                break;
        }
    }

    private boolean hasBackgroundImage() {
        return ControlsBackgroundManager.hasBackground(this, inputControlsView.getBackgroundImage());
    }

    private void showBackgroundImageSettings(View anchorView) {
        final View view = LayoutInflater.from(this).inflate(R.layout.controls_editor_background, null);
        final TextView tvHint = view.findViewById(R.id.TVBackgroundHint);
        final CheckBox cbShow = view.findViewById(R.id.CBShowBackground);
        final View llOpacity = view.findViewById(R.id.LLBackgroundOpacity);
        final SeekBar sbOpacity = view.findViewById(R.id.SBBackgroundOpacity);
        final View btChoose = view.findViewById(R.id.BTChooseBackgroundImage);
        final View btRemove = view.findViewById(R.id.BTRemoveBackgroundImage);
        final PopupWindow[] popupWindowRef = new PopupWindow[1];

        boolean hasImage = hasBackgroundImage();
        tvHint.setText(hasImage ? R.string.background_image_loaded : R.string.background_image_hint);
        cbShow.setChecked(inputControlsView.isBackgroundVisible());
        cbShow.setEnabled(hasImage);
        llOpacity.setAlpha(hasImage ? 1.0f : 0.4f);
        sbOpacity.setEnabled(hasImage);
        sbOpacity.setValue(inputControlsView.getBackgroundOpacity() * 100);
        btRemove.setEnabled(hasImage);

        cbShow.setOnCheckedChangeListener((buttonView, isChecked) -> inputControlsView.setBackgroundVisible(isChecked));

        SeekBar.OnValueChangeListener opacityListener = (seekBar, value) -> inputControlsView.setBackgroundOpacity(value / 100.0f);
        sbOpacity.setOnValueChangeListener(opacityListener);
        sbOpacity.setOnValueDragListener(opacityListener);

        btChoose.setOnClickListener((v) -> {
            if (popupWindowRef[0] != null) popupWindowRef[0].dismiss();
            pickBackgroundImage();
        });

        btRemove.setOnClickListener((v) -> {
            if (popupWindowRef[0] != null) popupWindowRef[0].dismiss();
            removeBackgroundImage();
        });

        popupWindowRef[0] = AppUtils.showPopupWindow(anchorView, view, 300, 0);
    }

    private void pickBackgroundImage() {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("image/*");
        try {
            startActivityForResult(Intent.createChooser(intent, getString(R.string.choose_background_image)), OPEN_BACKGROUND_IMAGE_REQUEST_CODE);
        }
        catch (Exception e) {
            AppUtils.showToast(this, R.string.unable_to_load_image);
        }
    }

    private void importBackgroundImage(Uri imageUri) {
        if (profile == null) return;

        final int profileId = profile.id;
        AppUtils.showToast(this, R.string.loading_image);

        new Thread(() -> {
            final String filename = ControlsBackgroundManager.importBackground(getApplicationContext(), profileId, imageUri);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (filename == null) {
                    AppUtils.showToast(this, R.string.unable_to_load_image);
                    return;
                }
                profile.setBackgroundImage(filename);
                profile.save();
                inputControlsView.setBackgroundVisible(true);
                inputControlsView.reloadBackground();
                AppUtils.showToast(this, R.string.background_image_applied);
            });
        }).start();
    }

    private void removeBackgroundImage() {
        if (profile == null) return;
        profile.setBackgroundImage("");
        profile.save();
        ControlsBackgroundManager.deleteBackground(this, profile.id);
        inputControlsView.reloadBackground();
        AppUtils.showToast(this, R.string.background_image_removed);
    }

    private void showControlElementSettings(View anchorView) {
        final ControlElement element = inputControlsView.getSelectedElement();
        final View view = LayoutInflater.from(this).inflate(R.layout.control_element_settings, null);
        final CheckBox cbActionBarCollapsible = view.findViewById(R.id.CBActionBarCollapsible);
        final Spinner sActionBarDirection = view.findViewById(R.id.SActionBarDirection);
        final NumberPicker npActionBarCount = view.findViewById(R.id.NPActionBarCount);
        final View llActionBarRows = view.findViewById(R.id.LLActionBarRows);
        final RadioGroup rgActionBarRows = view.findViewById(R.id.RGActionBarRows);
        final View llActionBarOpenerIcon = view.findViewById(R.id.LLActionBarOpenerIcon);
        final ImageView ivOpenerIconPreview = view.findViewById(R.id.IVOpenerIconPreview);
        final View btClearOpenerIcon = view.findViewById(R.id.BTClearOpenerIcon);
        final ImageView ivCustomIconPreview = view.findViewById(R.id.IVCustomIconPreview);
        final View btClearCustomIcon = view.findViewById(R.id.BTClearCustomIcon);
        final boolean[] updatingActionBarRows = {false};

        final Runnable updateLayout = () -> {
            ControlElement.Type type = element.getType();
            view.findViewById(R.id.LLShape).setVisibility(View.GONE);
            view.findViewById(R.id.LLOrientation).setVisibility(View.GONE);
            view.findViewById(R.id.CBToggleSwitch).setVisibility(View.GONE);
            view.findViewById(R.id.CBMouseMoveMode).setVisibility(View.GONE);
            view.findViewById(R.id.LLCustomTextIcon).setVisibility(View.GONE);
            view.findViewById(R.id.LLRangeOptions).setVisibility(View.GONE);
            view.findViewById(R.id.LLMIDIKeyOptions).setVisibility(View.GONE);
            view.findViewById(R.id.LLRadialMenuOptions).setVisibility(View.GONE);
            view.findViewById(R.id.LLActionBarOptions).setVisibility(View.GONE);

            switch (type) {
                case BUTTON:
                    view.findViewById(R.id.LLShape).setVisibility(View.VISIBLE);
                    view.findViewById(R.id.CBToggleSwitch).setVisibility(View.VISIBLE);
                    view.findViewById(R.id.CBMouseMoveMode).setVisibility(View.VISIBLE);
                    view.findViewById(R.id.LLCustomTextIcon).setVisibility(View.VISIBLE);
                    updateIconPreview(ivCustomIconPreview, btClearCustomIcon, element.getCustomIcon(), (byte)0);
                    break;
                case RANGE_BUTTON:
                    view.findViewById(R.id.LLOrientation).setVisibility(View.VISIBLE);
                    view.findViewById(R.id.LLRangeOptions).setVisibility(View.VISIBLE);
                    break;
                case MIDI_KEY:
                    view.findViewById(R.id.LLMIDIKeyOptions).setVisibility(View.VISIBLE);
                    break;
                case RADIAL_MENU:
                    ((NumberPicker)view.findViewById(R.id.NPBindings)).setValue(element.getBindingCount());
                    view.findViewById(R.id.LLRadialMenuOptions).setVisibility(View.VISIBLE);
                    break;
                case ACTION_BAR:
                case COLLAPSIBLE_BAR: {
                    boolean collapsible = element.isActionBarCollapsible();
                    if (cbActionBarCollapsible.isChecked() != element.getActionBarCollapsible()) {
                        cbActionBarCollapsible.setChecked(element.getActionBarCollapsible());
                    }
                    cbActionBarCollapsible.setVisibility(type == ControlElement.Type.COLLAPSIBLE_BAR ? View.GONE : View.VISIBLE);
                    view.findViewById(R.id.LLOrientation).setVisibility(collapsible ? View.GONE : View.VISIBLE);
                    view.findViewById(R.id.LLActionBarOptions).setVisibility(View.VISIBLE);
                    view.findViewById(R.id.TVActionBarDirection).setVisibility(collapsible ? View.VISIBLE : View.GONE);
                    sActionBarDirection.setVisibility(collapsible ? View.VISIBLE : View.GONE);
                    llActionBarRows.setVisibility(collapsible ? View.GONE : View.VISIBLE);
                    llActionBarOpenerIcon.setVisibility(collapsible ? View.VISIBLE : View.GONE);
                    if (sActionBarDirection.getSelectedItemPosition() != element.getActionBarDirection()) {
                        sActionBarDirection.setSelection(element.getActionBarDirection(), false);
                    }
                    updatingActionBarRows[0] = true;
                    int rowsCount = element.getActionBarRowsCount();
                    rgActionBarRows.check(rowsCount == 1 ? R.id.RBRows1 : (rowsCount == 3 ? R.id.RBRows3 : R.id.RBRows2));
                    updatingActionBarRows[0] = false;
                    updateIconPreview(ivOpenerIconPreview, btClearOpenerIcon, element.getCustomIcon(), element.getIconId());
                    npActionBarCount.setValue(element.getBindingCount());
                    break;
                }
            }

            loadBindingSpinners(element, view);
        };

        loadTypeSpinner(element, view.findViewById(R.id.SType), updateLayout);
        loadShapeSpinner(element, view.findViewById(R.id.SShape));
        loadRangeSpinner(element, view.findViewById(R.id.SRange));
        loadNoteSpinner(element, view.findViewById(R.id.SNote));

        RadioGroup rgOrientation = view.findViewById(R.id.RGOrientation);
        rgOrientation.check(element.getOrientation() == 1 ? R.id.RBVertical : R.id.RBHorizontal);
        rgOrientation.setOnCheckedChangeListener((group, checkedId) -> {
            element.setOrientation((byte)(checkedId == R.id.RBVertical ? 1 : 0));
            profile.save();
            inputControlsView.invalidate();
        });

        NumberPicker npColumns = view.findViewById(R.id.NPColumns);
        npColumns.setValue(element.getBindingCount());
        npColumns.setOnValueChangeListener((numberPicker, value) -> {
            element.setBindingCount(value);
            profile.save();
            inputControlsView.invalidate();
        });

        NumberPicker npBindings = view.findViewById(R.id.NPBindings);
        npBindings.setValue(element.getBindingCount());
        npBindings.setOnValueChangeListener((numberPicker, value) -> {
            element.setBindingCount(value);
            loadBindingSpinners(element, view);
            profile.save();
            inputControlsView.invalidate();
        });

        cbActionBarCollapsible.setOnCheckedChangeListener((buttonView, isChecked) -> {
            element.setActionBarCollapsible(isChecked);
            profile.save();
            inputControlsView.invalidate();
            updateLayout.run();
        });

        sActionBarDirection.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, getResources().getStringArray(R.array.action_bar_direction_entries)));
        sActionBarDirection.setSelection(element.getActionBarDirection(), false);
        sActionBarDirection.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                element.setActionBarDirection((byte)position);
                profile.save();
                inputControlsView.invalidate();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });

        npActionBarCount.setValue(element.getBindingCount());
        npActionBarCount.setOnValueChangeListener((numberPicker, value) -> {
            element.setBindingCount(value);
            loadBindingSpinners(element, view);
            profile.save();
            inputControlsView.invalidate();
        });

        rgActionBarRows.setOnCheckedChangeListener((group, checkedId) -> {
            if (updatingActionBarRows[0]) return;
            byte rows = 2;
            if (checkedId == R.id.RBRows1) rows = 1;
            else if (checkedId == R.id.RBRows3) rows = 3;
            element.setActionBarRowsCount(rows);
            profile.save();
            inputControlsView.invalidate();
        });

        view.findViewById(R.id.BTPickOpenerIcon).setOnClickListener((v) -> openIconPicker(
            (filename) -> {
                element.setCustomIcon(filename);
                element.setIconId(0);
                updateIconPreview(ivOpenerIconPreview, btClearOpenerIcon, element.getCustomIcon(), element.getIconId());
            },
            () -> {
                element.setCustomIcon("");
                element.setIconId(0);
                updateIconPreview(ivOpenerIconPreview, btClearOpenerIcon, "", (byte)0);
            }
        ));

        btClearOpenerIcon.setOnClickListener((v) -> {
            element.setCustomIcon("");
            element.setIconId(0);
            updateIconPreview(ivOpenerIconPreview, btClearOpenerIcon, "", (byte)0);
            profile.save();
            inputControlsView.invalidate();
        });

        SeekBar sbScale = view.findViewById(R.id.SBScale);
        sbScale.setOnValueChangeListener((seekBar, value) -> {
            element.setScale(value / 100.0f);
            profile.save();
            inputControlsView.invalidate();
        });
        sbScale.setValue(element.getScale() * 100);

        SeekBar sbOpacity = view.findViewById(R.id.SBOpacity);
        sbOpacity.setOnValueChangeListener((seekBar, value) -> {
            element.setOpacity(value / 100.0f);
            profile.save();
            inputControlsView.invalidate();
        });
        sbOpacity.setValue(element.getOpacity() * 100);

        CheckBox cbToggleSwitch = view.findViewById(R.id.CBToggleSwitch);
        cbToggleSwitch.setChecked(element.isToggleSwitch());
        cbToggleSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            element.setToggleSwitch(isChecked);
            profile.save();
        });

        CheckBox cbMouseMoveMode = view.findViewById(R.id.CBMouseMoveMode);
        cbMouseMoveMode.setChecked(element.isMouseMoveMode());
        cbMouseMoveMode.setOnCheckedChangeListener((buttonView, isChecked) -> {
            element.setMouseMoveMode(isChecked);
            profile.save();
        });

        final EditText etCustomText = view.findViewById(R.id.ETCustomText);
        etCustomText.setText(element.getText());
        final LinearLayout llIconList = view.findViewById(R.id.LLIconList);
        loadIcons(llIconList, element.getIconId(), () -> {
            element.setCustomIcon("");
            updateIconPreview(ivCustomIconPreview, btClearCustomIcon, "", (byte)0);
        });

        view.findViewById(R.id.BTPickCustomIcon).setOnClickListener((v) -> openIconPicker(
            (filename) -> {
                element.setCustomIcon(filename);
                element.setIconId(0);
                for (int i = 0; i < llIconList.getChildCount(); i++) llIconList.getChildAt(i).setSelected(false);
                updateIconPreview(ivCustomIconPreview, btClearCustomIcon, element.getCustomIcon(), (byte)0);
            },
            () -> {
                element.setCustomIcon("");
                updateIconPreview(ivCustomIconPreview, btClearCustomIcon, "", (byte)0);
            }
        ));

        btClearCustomIcon.setOnClickListener((v) -> {
            element.setCustomIcon("");
            updateIconPreview(ivCustomIconPreview, btClearCustomIcon, "", (byte)0);
            profile.save();
            inputControlsView.invalidate();
        });

        updateLayout.run();

        PopupWindow popupWindow = AppUtils.showPopupWindow(anchorView, view, 340, 0);
        popupWindow.setOnDismissListener(() -> {
            if (element.getType() == ControlElement.Type.BUTTON) {
                byte iconId = 0;
                for (int i = 0; i < llIconList.getChildCount(); i++) {
                    View child = llIconList.getChildAt(i);
                    if (child.isSelected()) {
                        iconId = (byte)child.getTag();
                        break;
                    }
                }

                String text = etCustomText.getText().toString().trim();
                element.setText(text);
                element.setIconId(iconId);
            }

            profile.save();
            inputControlsView.invalidate();
        });
    }

    private void loadTypeSpinner(final ControlElement element, Spinner spinner, final Runnable callback) {
        spinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, ControlElement.Type.names()));
        spinner.setSelection(element.getType().ordinal(), false);
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                ControlElement.Type newType = ControlElement.Type.values()[position];
                if (newType == element.getType()) return;
                element.setType(newType);
                profile.save();
                callback.run();
                inputControlsView.invalidate();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });
    }

    private void loadShapeSpinner(final ControlElement element, Spinner spinner) {
        spinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, ControlElement.Shape.names()));
        spinner.setSelection(element.getShape().ordinal(), false);
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                element.setShape(ControlElement.Shape.values()[position]);
                profile.save();
                inputControlsView.invalidate();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });
    }

    private void loadBindingSpinners(ControlElement element, View view) {
        LinearLayout container = view.findViewById(R.id.LLBindings);
        container.removeAllViews();

        ControlElement.Type type = element.getType();
        if (type == ControlElement.Type.BUTTON) {
            byte first = element.getFirstBindingIndex();
            for (byte i = 0, count = 0; i < element.getBindingCount(); i++) {
                if (i <= first || element.getBindingAt(i) != Binding.NONE) {
                    loadBindingSpinner(element, container, i, count++ == 0 ? R.string.binding : 0);
                }
            }
        }
        else if (type == ControlElement.Type.D_PAD || type == ControlElement.Type.STICK || type == ControlElement.Type.TRACKPAD) {
            loadBindingSpinner(element, container, 0, R.string.binding_up);
            loadBindingSpinner(element, container, 1, R.string.binding_right);
            loadBindingSpinner(element, container, 2, R.string.binding_down);
            loadBindingSpinner(element, container, 3, R.string.binding_left);
        }
        else if (type == ControlElement.Type.RADIAL_MENU) {
            for (byte i = 0; i < element.getBindingCount(); i++) loadBindingSpinner(element, container, i, 0);
        }
        else if (type == ControlElement.Type.ACTION_BAR || type == ControlElement.Type.COLLAPSIBLE_BAR) {
            for (byte i = 0; i < element.getBindingCount(); i++) {
                loadBindingSpinner(element, container, i, getString(R.string.action_bar_cell, i + 1));
            }
        }
    }

    private void loadBindingSpinner(final ControlElement element, final LinearLayout container, final int index, int titleResId) {
        loadBindingSpinner(element, container, index, titleResId > 0 ? (CharSequence)getString(titleResId) : null);
    }

    private void loadBindingSpinner(final ControlElement element, final LinearLayout container, final int index, CharSequence title) {
        View view = LayoutInflater.from(this).inflate(R.layout.binding_field, container, false);

        LinearLayout titleBar = view.findViewById(R.id.LLTitleBar);
        if (title != null) {
            titleBar.setVisibility(View.VISIBLE);
            ((TextView)view.findViewById(R.id.TVTitle)).setText(title);
        }
        else titleBar.setVisibility(View.GONE);

        final Spinner sBindingType = view.findViewById(R.id.SBindingType);
        final Spinner sBinding = view.findViewById(R.id.SBinding);

        ControlElement.Type type = element.getType();
        if (type == ControlElement.Type.BUTTON || type == ControlElement.Type.RADIAL_MENU) {
            ImageButton addButton = view.findViewById(R.id.BTAdd);
            addButton.setVisibility(View.VISIBLE);
            addButton.setOnClickListener((v) -> {
                int nextIndex = container.getChildCount();
                if (nextIndex < element.getBindingCount()) loadBindingSpinner(element, container, nextIndex, 0);
            });
        }
        else if (type == ControlElement.Type.ACTION_BAR || type == ControlElement.Type.COLLAPSIBLE_BAR) {
            final ImageView ivCellIconPreview = view.findViewById(R.id.IVCellIconPreview);
            final ImageButton btCellIconPick = view.findViewById(R.id.BTCellIconPick);
            final ImageButton btCellIconClear = view.findViewById(R.id.BTCellIconClear);

            btCellIconPick.setVisibility(View.VISIBLE);
            updateIconPreview(ivCellIconPreview, btCellIconClear, element.getCellCustomIcon(index), element.getCellIconId(index), true);

            View.OnClickListener pickClick = (v) -> openIconPicker(
                (filename) -> {
                    element.setCellCustomIcon(index, filename);
                    element.setCellIconId(index, 0);
                    updateIconPreview(ivCellIconPreview, btCellIconClear, element.getCellCustomIcon(index), element.getCellIconId(index), true);
                },
                () -> {
                    element.setCellCustomIcon(index, "");
                    element.setCellIconId(index, 0);
                    updateIconPreview(ivCellIconPreview, btCellIconClear, "", (byte)0, true);
                }
            );
            btCellIconPick.setOnClickListener(pickClick);
            ivCellIconPreview.setOnClickListener(pickClick);
            btCellIconClear.setOnClickListener((v) -> {
                element.setCellCustomIcon(index, "");
                element.setCellIconId(index, 0);
                updateIconPreview(ivCellIconPreview, btCellIconClear, "", (byte)0, true);
                profile.save();
                inputControlsView.invalidate();
            });
        }

        Runnable update = () -> {
            String[] bindingEntries = null;
            switch (sBindingType.getSelectedItemPosition()) {
                case 0:
                    bindingEntries = Binding.keyboardBindingLabels();
                    break;
                case 1:
                    bindingEntries = Binding.mouseBindingLabels();
                    break;
                case 2:
                    bindingEntries = Binding.gamepadBindingLabels();
                    break;
            }

            sBinding.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, bindingEntries));
            AppUtils.setSpinnerSelectionFromValue(sBinding, element.getBindingAt(index).toString());
        };

        sBindingType.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                update.run();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });

        Binding selectedBinding = element.getBindingAt(index);
        if (selectedBinding.isKeyboard()) {
            sBindingType.setSelection(0, false);
        }
        else if (selectedBinding.isMouse()) {
            sBindingType.setSelection(1, false);
        }
        else if (selectedBinding.isGamepad()) {
            sBindingType.setSelection(2, false);
        }

        sBinding.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                Binding binding = Binding.NONE;
                switch (sBindingType.getSelectedItemPosition()) {
                    case 0:
                        binding = Binding.keyboardBindingValues()[position];
                        break;
                    case 1:
                        binding = Binding.mouseBindingValues()[position];
                        break;
                    case 2:
                        binding = Binding.gamepadBindingValues()[position];
                        break;
                }

                if (binding != element.getBindingAt(index)) {
                    element.setBindingAt(index, binding);
                    profile.save();
                    inputControlsView.invalidate();
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });

        update.run();
        container.addView(view);
    }

    private void loadRangeSpinner(final ControlElement element, Spinner spinner) {
        spinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, ControlElement.Range.names()));
        spinner.setSelection(element.getRange().ordinal(), false);
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                element.setRange(ControlElement.Range.values()[position]);
                profile.save();
                inputControlsView.invalidate();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });
    }

    private void loadNoteSpinner(final ControlElement element, Spinner spinner) {
        String[] notes = MIDIHandler.getNotes();
        spinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, notes));
        AppUtils.setSpinnerSelectionFromValue(spinner, element.getText());
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                element.setText(notes[position]);
                profile.save();
                inputControlsView.invalidate();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });
    }

    private void loadIcons(final LinearLayout parent, byte selectedId, final Runnable onSelectCallback) {
        byte[] iconIds = new byte[0];
        try {
            String[] filenames = getAssets().list("inputcontrols/icons/");
            iconIds = new byte[filenames.length];
            for (int i = 0; i < filenames.length; i++) {
                iconIds[i] = Byte.parseByte(FileUtils.getBasename(filenames[i]));
            }
        }
        catch (IOException e) {}

        Arrays.sort(iconIds);

        int size = (int)UnitUtils.dpToPx(40);
        int margin = (int)UnitUtils.dpToPx(2);
        int padding = (int)UnitUtils.dpToPx(4);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(size, size);
        params.setMargins(margin, 0, margin, 0);

        for (final byte id : iconIds) {
            ImageView imageView = new ImageView(this);
            imageView.setLayoutParams(params);
            imageView.setPadding(padding, padding, padding, padding);
            imageView.setBackgroundResource(R.drawable.icon_background);
            imageView.setTag(id);
            imageView.setSelected(id == selectedId);
            imageView.setOnClickListener((v) -> {
                for (int i = 0; i < parent.getChildCount(); i++) parent.getChildAt(i).setSelected(false);
                imageView.setSelected(true);
                if (onSelectCallback != null) onSelectCallback.run();
            });

            try (InputStream is = getAssets().open("inputcontrols/icons/"+id+".png")) {
                imageView.setImageBitmap(BitmapFactory.decodeStream(is));
            }
            catch (IOException e) {}

            parent.addView(imageView);
        }
    }

    private void openIconPicker(final Callback<String> onSelected, final Runnable onCleared) {
        final IconPickerDialog[] dialogRef = new IconPickerDialog[1];
        openDirectoryCallback = (treeUri) -> {
            if (dialogRef[0] != null) dialogRef[0].reloadFolder();
        };

        IconPickerDialog dialog = new IconPickerDialog(
            this,
            () -> new FolderPickerDialog(
                this,
                (folderUri) -> {
                    if (dialogRef[0] != null) dialogRef[0].reloadFolder();
                },
                () -> {
                    Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
                    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                        | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                        | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
                    startActivityForResult(intent, MainActivity.OPEN_DIRECTORY_REQUEST_CODE);
                }
            ).show(),
            (filename) -> {
                inputControlsView.invalidateCustomIcon(filename);
                if (onSelected != null) onSelected.call(filename);
                profile.save();
                inputControlsView.invalidate();
            },
            () -> {
                if (onCleared != null) onCleared.run();
                profile.save();
                inputControlsView.invalidate();
            }
        );
        dialog.setOnDismissListener((d) -> openDirectoryCallback = null);
        dialogRef[0] = dialog;
        dialog.show();
    }

    private void updateIconPreview(ImageView preview, View clearButton, String customIcon, byte iconId) {
        updateIconPreview(preview, clearButton, customIcon, iconId, false);
    }

    private void updateIconPreview(ImageView preview, View clearButton, String customIcon, byte iconId, boolean hideWhenEmpty) {
        Bitmap bitmap = null;
        if (customIcon != null && !customIcon.isEmpty()) {
            File file = new File(CustomIconManager.getCustomIconsDir(this), customIcon);
            bitmap = CustomIconManager.decodeSampledBitmap(file, 96);
        }
        else if (iconId > 0) {
            bitmap = inputControlsView.getIcon(iconId);
        }

        if (bitmap != null && !bitmap.isRecycled()) {
            preview.setImageBitmap(bitmap);
            preview.setVisibility(View.VISIBLE);
            clearButton.setVisibility(View.VISIBLE);
        }
        else {
            preview.setImageResource(R.drawable.icon_image_picker);
            preview.setVisibility(hideWhenEmpty ? View.GONE : View.VISIBLE);
            clearButton.setVisibility(View.GONE);
        }
    }
}
