package com.winlator.widget;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Point;
import android.graphics.PointF;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RectF;
import android.media.AudioManager;
import android.util.LruCache;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;

import androidx.preference.PreferenceManager;

import com.winlator.core.UnitUtils;
import com.winlator.inputcontrols.Binding;
import com.winlator.inputcontrols.ControlElement;
import com.winlator.inputcontrols.ControlsBackgroundManager;
import com.winlator.inputcontrols.ControlsProfile;
import com.winlator.inputcontrols.CustomIconManager;
import com.winlator.inputcontrols.ExternalController;
import com.winlator.inputcontrols.ExternalControllerBinding;
import com.winlator.inputcontrols.GamepadState;
import com.winlator.math.Mathf;
import com.winlator.winhandler.WinHandler;
import com.winlator.xserver.Pointer;
import com.winlator.xserver.XKeycode;
import com.winlator.xserver.XServer;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashSet;
import java.util.List;
import java.util.Timer;
import java.util.TimerTask;

public class InputControlsView extends View {
    public static final float DEFAULT_OVERLAY_OPACITY = 0.4f;
    private boolean editMode = false;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private ColorFilter lightColorFilter;
    private ColorFilter darkColorFilter;
    private final Point cursor = new Point();
    private boolean readyToDraw = false;
    private boolean moveCursor = false;
    private boolean moveElement = false;
    private int snappingSize;
    private float startX;
    private float startY;
    private float offsetX;
    private float offsetY;
    private ControlElement selectedElement;
    private ControlsProfile profile;
    private Bitmap backgroundBitmap;
    private String backgroundFilename = "";
    private boolean showBackground = true;
    private float backgroundOpacity = 1.0f;
    private final RectF backgroundRect = new RectF();
    private float overlayOpacity = DEFAULT_OVERLAY_OPACITY;
    private TouchpadView touchpadView;
    private XServer xServer;
    private final Bitmap[] icons = new Bitmap[18];
    private final LruCache<String, Bitmap> customIcons = new LruCache<String, Bitmap>(24 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value.getByteCount();
        }
    };
    private final HashSet<String> missingCustomIcons = new HashSet<>();
    private Timer mouseMoveTimer;
    private final PointF mouseMoveOffset = new PointF();
    private boolean showTouchscreenControls = true;
    private boolean dragMouselookEnabled = false;
    private boolean showControlsToggleButton = true;
    public static final int TOOL_BUTTON_CURSOR = 0;
    public static final int TOOL_BUTTON_KEYBOARD = 1;
    public static final int TOOL_BUTTON_EYE = 2;
    private static final int TOOL_BUTTON_COUNT = 3;
    private final RectF toggleButtonRect = new RectF();
    private final RectF[] toolButtonRects = {new RectF(), new RectF(), new RectF()};
    private float toggleButtonPosX = -1.0f;
    private float toggleButtonPosY = -1.0f;
    private int toggleButtonPointerId = -1;
    private boolean toggleButtonDragged = false;
    private int pressedToolButton = -1;
    private float toggleButtonDownX;
    private float toggleButtonDownY;
    private float toggleButtonOffsetX;
    private float toggleButtonOffsetY;
    private ControlElement bridgeStick;
    private ControlElement bridgeJump;
    private ControlElement bridgeAutoRun;
    private ControlElement bridgeWalk;
    private ControlElement bridgeSit;
    private boolean bridgeActive = false;
    private boolean bridgeDpadActive = false;
    private boolean bridgeJumpActive = false;
    private boolean bridgeRunActive = false;
    private boolean bridgeWalkActive = false;
    private boolean bridgeSitActive = false;

    public InputControlsView(Context context) {
        super(context);
        setClickable(true);
        setFocusable(true);
        setFocusableInTouchMode(true);
        setBackgroundColor(0x00000000);
        setLayoutParams(new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(context);
        showControlsToggleButton = false;
        toggleButtonPosX = preferences.getFloat("show_hide_controls_button_x", -1.0f);
        toggleButtonPosY = preferences.getFloat("show_hide_controls_button_y", -1.0f);
        showBackground = preferences.getBoolean("controls_background_visible", true);
        backgroundOpacity = Mathf.clamp(preferences.getFloat("controls_background_opacity", 1.0f), 0.0f, 1.0f);
        dragMouselookEnabled = preferences.getBoolean("drag_mouselook_v3", true);
    }

    public void setEditMode(boolean editMode) {
        this.editMode = editMode;
        invalidate();
    }

    public boolean isEditMode() {
        return editMode;
    }

    public void setOverlayOpacity(float overlayOpacity) {
        this.overlayOpacity = overlayOpacity;
    }

    public float getOverlayOpacity() {
        return overlayOpacity;
    }

    public int getSnappingSize() {
        return snappingSize;
    }

    @Override
    protected synchronized void onDraw(Canvas canvas) {
        int width = getWidth();
        int height = getHeight();

        if (width == 0 || height == 0) {
            readyToDraw = false;
            return;
        }

        snappingSize = width / 100;
        readyToDraw = true;

        if (profile != null && !profile.isElementsLoaded()) profile.loadElements(this);

        if (editMode) {
            syncBackground();
            drawBackground(canvas);
            drawGrid(canvas);
            drawCursor(canvas);
        }

        if (profile != null) {
            List<ControlElement> elements = profile.getElements();
            if (touchpadView != null && elements.isEmpty()) touchpadView.setPointerButtonRightEnabled(true);
            if (showTouchscreenControls) for (ControlElement element : elements) element.draw(canvas);
        }

        super.onDraw(canvas);
    }

    public String getBackgroundImage() {
        return profile != null ? profile.getBackgroundImage() : "";
    }

    public boolean isBackgroundImageAvailable() {
        return ControlsBackgroundManager.hasBackground(getContext(), getBackgroundImage());
    }

    public boolean isBackgroundVisible() {
        return showBackground;
    }

    public void setBackgroundVisible(boolean showBackground) {
        this.showBackground = showBackground;
        PreferenceManager.getDefaultSharedPreferences(getContext()).edit()
            .putBoolean("controls_background_visible", showBackground)
            .apply();
        invalidate();
    }

    public float getBackgroundOpacity() {
        return backgroundOpacity;
    }

    public void setBackgroundOpacity(float backgroundOpacity) {
        this.backgroundOpacity = Mathf.clamp(backgroundOpacity, 0.0f, 1.0f);
        PreferenceManager.getDefaultSharedPreferences(getContext()).edit()
            .putFloat("controls_background_opacity", this.backgroundOpacity)
            .apply();
        invalidate();
    }

    public void reloadBackground() {
        releaseBackground();
        backgroundFilename = null;
        invalidate();
    }

    private void syncBackground() {
        String filename = getBackgroundImage();
        if (filename.equals(backgroundFilename)) return;

        releaseBackground();
        backgroundFilename = filename;
        if (!filename.isEmpty()) backgroundBitmap = ControlsBackgroundManager.decode(getContext(), filename);
    }

    private void releaseBackground() {
        if (backgroundBitmap != null && !backgroundBitmap.isRecycled()) backgroundBitmap.recycle();
        backgroundBitmap = null;
    }

    private boolean isBackgroundImageVisible() {
        return showBackground && backgroundBitmap != null && !backgroundBitmap.isRecycled();
    }

    private void drawBackground(Canvas canvas) {
        if (isBackgroundImageVisible()) {
            paint.setStyle(Paint.Style.FILL);
            paint.setAntiAlias(true);
            paint.setAlpha(Math.round(255 * backgroundOpacity));
            backgroundRect.set(0, 0, getWidth(), getHeight());
            canvas.drawBitmap(backgroundBitmap, null, backgroundRect, paint);
            paint.setAlpha(255);
        }
        else canvas.drawColor(0xff0E0B08);
    }

    private void drawGrid(Canvas canvas) {
        paint.setStyle(Paint.Style.FILL);
        paint.setStrokeWidth(snappingSize * 0.0625f);
        paint.setAntiAlias(false);

        boolean hasBackgroundImage = isBackgroundImageVisible();
        paint.setColor(hasBackgroundImage ? 0x33FFFFFF : 0xff2A2116);

        int width = getMaxWidth();
        int height = getMaxHeight();

        for (int i = 0; i < width; i += snappingSize) {
            canvas.drawLine(i, 0, i, height, paint);
            canvas.drawLine(0, i, width, i, paint);
        }

        float cx = Mathf.roundTo(width * 0.5f, snappingSize);
        float cy = Mathf.roundTo(height * 0.5f, snappingSize);
        paint.setColor(hasBackgroundImage ? 0x55FFFFFF : 0xff4A3820);

        for (int i = 0; i < width; i += snappingSize * 2) {
            canvas.drawLine(cx, i, cx, i + snappingSize, paint);
            canvas.drawLine(i, cy, i + snappingSize, cy, paint);
        }

        paint.setAntiAlias(true);
    }

    private void drawCursor(Canvas canvas) {
        paint.setStyle(Paint.Style.FILL);
        paint.setStrokeWidth(snappingSize * 0.0625f);
        paint.setColor(0xffE8BF62);

        paint.setAntiAlias(false);
        canvas.drawLine(0, cursor.y, getMaxWidth(), cursor.y, paint);
        canvas.drawLine(cursor.x, 0, cursor.x, getMaxHeight(), paint);

        paint.setAntiAlias(true);
    }

    public synchronized boolean addElement() {
        if (editMode && profile != null) {
            ControlElement element = new ControlElement(this);
            element.setX(cursor.x);
            element.setY(cursor.y);
            profile.addElement(element);
            profile.save();
            selectElement(element);
            return true;
        }
        else return false;
    }

    public synchronized boolean removeElement() {
        if (editMode && selectedElement != null && profile != null) {
            profile.removeElement(selectedElement);
            selectedElement = null;
            profile.save();
            invalidate();
            return true;
        }
        else return false;
    }

    public ControlElement getSelectedElement() {
        return selectedElement;
    }

    private synchronized void deselectAllElements() {
        selectedElement = null;
        if (profile != null) {
            for (ControlElement element : profile.getElements()) element.setSelected(false);
        }
    }

    private void selectElement(ControlElement element) {
        deselectAllElements();
        if (element != null) {
            selectedElement = element;
            selectedElement.setSelected(true);
        }
        invalidate();
    }

    public synchronized ControlsProfile getProfile() {
        return profile;
    }

    public synchronized void setProfile(ControlsProfile profile) {
        if (profile != null) {
            this.profile = profile;
            deselectAllElements();
        }
        else this.profile = null;
    }

    public boolean isShowTouchscreenControls() {
        return showTouchscreenControls;
    }

    public void setShowTouchscreenControls(boolean showTouchscreenControls) {
        this.showTouchscreenControls = showTouchscreenControls;
        updateTouchpadDragMouselook();
        invalidate();
    }

    public boolean isDragMouselookEnabled() {
        return dragMouselookEnabled;
    }

    public void setDragMouselookEnabled(boolean dragMouselookEnabled) {
        this.dragMouselookEnabled = dragMouselookEnabled;
        PreferenceManager.getDefaultSharedPreferences(getContext()).edit()
            .putBoolean("drag_mouselook_v3", dragMouselookEnabled)
            .apply();
        updateTouchpadDragMouselook();
    }

    private void updateTouchpadDragMouselook() {
        if (touchpadView != null) {
            touchpadView.setDragMouselookEnabled(dragMouselookEnabled);
        }
    }

    public boolean isShowControlsToggleButton() {
        return showControlsToggleButton;
    }

    public void setShowControlsToggleButton(boolean showControlsToggleButton) {
        this.showControlsToggleButton = showControlsToggleButton;
        invalidate();
    }

    private void layoutToggleButton() {
        float size = UnitUtils.dpToPx(42);
        float gap = UnitUtils.dpToPx(6);
        float margin = UnitUtils.dpToPx(8);
        float toolbarWidth = getToolbarWidth(size, gap);
        float left = toggleButtonPosX < 0 ? getWidth() - toolbarWidth - margin : toggleButtonPosX * getWidth();
        float top = toggleButtonPosY < 0 ? margin : toggleButtonPosY * getHeight();
        setToolbarPosition(left, top, size, gap);
    }

    private float getToolbarWidth(float size, float gap) {
        return size * TOOL_BUTTON_COUNT + gap * (TOOL_BUTTON_COUNT - 1);
    }

    private void setToolbarPosition(float left, float top, float size, float gap) {
        float toolbarWidth = getToolbarWidth(size, gap);
        left = Mathf.clamp(left, 0, Math.max(0, getWidth() - toolbarWidth));
        top = Mathf.clamp(top, 0, Math.max(0, getHeight() - size));
        toggleButtonRect.set(left, top, left + toolbarWidth, top + size);
        for (int i = 0; i < TOOL_BUTTON_COUNT; i++) {
            float buttonLeft = left + i * (size + gap);
            toolButtonRects[i].set(buttonLeft, top, buttonLeft + size, top + size);
        }
    }

    private void drawControlsToggleButton(Canvas canvas) {
        if (!showControlsToggleButton) {
            toggleButtonRect.setEmpty();
            for (RectF rect : toolButtonRects) rect.setEmpty();
            return;
        }

        layoutToggleButton();
        boolean cursorToTouchpoint = touchpadView != null && touchpadView.isMoveCursorToTouchpoint();

        drawToolButton(canvas, TOOL_BUTTON_CURSOR, cursorToTouchpoint);
        drawToolButton(canvas, TOOL_BUTTON_KEYBOARD, false);
        drawToolButton(canvas, TOOL_BUTTON_EYE, !showTouchscreenControls);
    }

    private void drawToolButton(Canvas canvas, int index, boolean active) {
        RectF rect = toolButtonRects[index];
        float radius = rect.width() * 0.5f;
        float cx = rect.centerX();
        float cy = rect.centerY();

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(active ? 0xD98C6B2D : 0x9915110D);
        canvas.drawRoundRect(rect, radius, radius, paint);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(UnitUtils.dpToPx(1.25f));
        paint.setColor(active ? 0xFFF4D27A : 0xAA7D622D);
        canvas.drawRoundRect(rect, radius, radius, paint);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(UnitUtils.dpToPx(2.0f));
        paint.setColor(0xFFFFF2CE);

        switch (index) {
            case TOOL_BUTTON_CURSOR: {
                float inner = rect.width() * 0.16f;
                float outer = rect.width() * 0.30f;
                canvas.drawCircle(cx, cy, inner, paint);
                canvas.drawLine(cx - outer, cy, cx - inner * 0.4f, cy, paint);
                canvas.drawLine(cx + inner * 0.4f, cy, cx + outer, cy, paint);
                canvas.drawLine(cx, cy - outer, cx, cy - inner * 0.4f, paint);
                canvas.drawLine(cx, cy + inner * 0.4f, cx, cy + outer, paint);
                paint.setStyle(Paint.Style.FILL);
                canvas.drawCircle(cx, cy, rect.width() * 0.05f, paint);
                break;
            }
            case TOOL_BUTTON_KEYBOARD: {
                float kw = rect.width() * 0.56f;
                float kh = rect.height() * 0.38f;
                float left = cx - kw * 0.5f;
                float top = cy - kh * 0.5f;
                float corner = UnitUtils.dpToPx(2.5f);
                RectF kb = new RectF(left, top, cx + kw * 0.5f, cy + kh * 0.5f);
                canvas.drawRoundRect(kb, corner, corner, paint);

                paint.setStrokeWidth(UnitUtils.dpToPx(1.6f));
                float row1Y = top + kh * 0.34f;
                float row2Y = top + kh * 0.68f;
                float padX = kw * 0.16f;
                float colW = (kw - padX * 2) / 3.0f;
                for (int i = 0; i < 3; i++) {
                    float kx = left + padX + colW * i + colW * 0.15f;
                    canvas.drawLine(kx, row1Y, kx + colW * 0.7f, row1Y, paint);
                }
                canvas.drawLine(left + kw * 0.24f, row2Y, left + kw * 0.76f, row2Y, paint);
                break;
            }
            case TOOL_BUTTON_EYE: {
                float eyeWidth = rect.width() * 0.52f;
                float eyeHeight = rect.height() * 0.32f;
                Path eye = new Path();
                eye.moveTo(cx - eyeWidth * 0.5f, cy);
                eye.quadTo(cx, cy - eyeHeight, cx + eyeWidth * 0.5f, cy);
                eye.quadTo(cx, cy + eyeHeight, cx - eyeWidth * 0.5f, cy);
                eye.close();
                canvas.drawPath(eye, paint);

                paint.setStyle(Paint.Style.FILL);
                canvas.drawCircle(cx, cy, rect.width() * 0.11f, paint);

                if (!showTouchscreenControls) {
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(UnitUtils.dpToPx(2.2f));
                    paint.setColor(0xFFFF6B6B);
                    float d = rect.width() * 0.26f;
                    canvas.drawLine(cx - d, cy - d, cx + d, cy + d, paint);
                }
                break;
            }
        }
    }

    private void performToolAction(int button) {
        switch (button) {
            case TOOL_BUTTON_CURSOR:
                toggleMoveCursorToTouchpoint();
                break;
            case TOOL_BUTTON_KEYBOARD:
                showKeyboard();
                break;
            case TOOL_BUTTON_EYE:
                toggleTouchscreenControls();
                break;
        }
    }

    private void toggleMoveCursorToTouchpoint() {
        if (touchpadView == null) return;
        boolean enabled = !touchpadView.isMoveCursorToTouchpoint();
        touchpadView.setMoveCursorToTouchpoint(enabled);
        PreferenceManager.getDefaultSharedPreferences(getContext()).edit()
            .putBoolean("move_cursor_to_touchpoint", enabled)
            .apply();
        invalidate();
    }

    private void showKeyboard() {
        Activity activity = findActivity();
        if (activity != null) {
            requestFocus();
            InputMethodManager imm = (InputMethodManager)activity.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.toggleSoftInput(InputMethodManager.SHOW_FORCED, 0);
        }
    }

    private Activity findActivity() {
        Context context = getContext();
        while (context instanceof ContextWrapper) {
            if (context instanceof Activity) return (Activity)context;
            context = ((ContextWrapper)context).getBaseContext();
        }
        return null;
    }

    private void toggleTouchscreenControls() {
        showTouchscreenControls = !showTouchscreenControls;
        if (!showTouchscreenControls) {
            if (profile != null) {
                for (ControlElement element : profile.getElements()) element.releaseAll();
            }
            if (touchpadView != null) touchpadView.setPointerButtonLeftEnabled(true);
        }
        updateTouchpadDragMouselook();
        invalidate();
    }

    private void saveToggleButtonPosition() {
        PreferenceManager.getDefaultSharedPreferences(getContext()).edit()
            .putFloat("show_hide_controls_button_x", toggleButtonPosX)
            .putFloat("show_hide_controls_button_y", toggleButtonPosY)
            .apply();
    }

    private boolean handleToggleButtonTouch(int actionMasked, int actionIndex, int pointerId, MotionEvent event) {
        if (!showControlsToggleButton) return false;
        float x = event.getX(actionIndex);
        float y = event.getY(actionIndex);

        switch (actionMasked) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN: {
                if (toggleButtonPointerId == -1 && toggleButtonRect.contains(x, y)) {
                    toggleButtonPointerId = pointerId;
                    toggleButtonDragged = false;
                    pressedToolButton = -1;
                    for (int i = 0; i < TOOL_BUTTON_COUNT; i++) {
                        if (toolButtonRects[i].contains(x, y)) {
                            pressedToolButton = i;
                            break;
                        }
                    }
                    toggleButtonDownX = x;
                    toggleButtonDownY = y;
                    toggleButtonOffsetX = x - toggleButtonRect.left;
                    toggleButtonOffsetY = y - toggleButtonRect.top;
                    return true;
                }
                return false;
            }
            case MotionEvent.ACTION_MOVE: {
                if (toggleButtonPointerId != -1) {
                    int index = event.findPointerIndex(toggleButtonPointerId);
                    if (index < 0) return true;
                    float mx = event.getX(index);
                    float my = event.getY(index);
                    float threshold = UnitUtils.dpToPx(6);
                    if (Math.abs(mx - toggleButtonDownX) > threshold || Math.abs(my - toggleButtonDownY) > threshold) toggleButtonDragged = true;
                    if (toggleButtonDragged) {
                        float size = UnitUtils.dpToPx(42);
                        float gap = UnitUtils.dpToPx(6);
                        setToolbarPosition(mx - toggleButtonOffsetX, my - toggleButtonOffsetY, size, gap);
                        toggleButtonPosX = getWidth() > 0 ? toggleButtonRect.left / getWidth() : -1.0f;
                        toggleButtonPosY = getHeight() > 0 ? toggleButtonRect.top / getHeight() : -1.0f;
                        invalidate();
                    }
                    return true;
                }
                return false;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP: {
                if (toggleButtonPointerId == pointerId) {
                    int index = event.findPointerIndex(pointerId);
                    float ux = index >= 0 ? event.getX(index) : x;
                    float uy = index >= 0 ? event.getY(index) : y;
                    if (!toggleButtonDragged && pressedToolButton >= 0 && toolButtonRects[pressedToolButton].contains(ux, uy)) {
                        performToolAction(pressedToolButton);
                    }
                    saveToggleButtonPosition();
                    toggleButtonPointerId = -1;
                    pressedToolButton = -1;
                    return true;
                }
                return false;
            }
            case MotionEvent.ACTION_CANCEL: {
                if (toggleButtonPointerId == pointerId) {
                    saveToggleButtonPosition();
                    toggleButtonPointerId = -1;
                    pressedToolButton = -1;
                    return true;
                }
                return false;
            }
        }
        return false;
    }

    private synchronized ControlElement intersectElement(float x, float y) {
        if (profile != null) {
            for (ControlElement element : profile.getElements()) {
                if (element.containsPoint(x, y)) return element;
            }
        }
        return null;
    }

    public Paint getPaint() {
        return paint;
    }

    public ColorFilter getLightColorFilter() {
        if (lightColorFilter == null) lightColorFilter = new PorterDuffColorFilter(0xffffffff, PorterDuff.Mode.SRC_IN);
        return lightColorFilter;
    }

    public ColorFilter getDarkColorFilter() {
        if (darkColorFilter == null) darkColorFilter = new PorterDuffColorFilter(0xff000000, PorterDuff.Mode.SRC_IN);
        return darkColorFilter;
    }

    public TouchpadView getTouchpadView() {
        return touchpadView;
    }

    public void setTouchpadView(TouchpadView touchpadView) {
        this.touchpadView = touchpadView;
        updateTouchpadDragMouselook();
    }

    public XServer getXServer() {
        return xServer;
    }

    public void setXServer(XServer xServer) {
        this.xServer = xServer;
        createMouseMoveTimer();
    }

    public int getMaxWidth() {
        return (int)Mathf.roundTo(getWidth(), snappingSize);
    }

    public int getMaxHeight() {
        return (int)Mathf.roundTo(getHeight(), snappingSize);
    }

    private void createMouseMoveTimer() {
        if (profile != null && mouseMoveTimer == null) {
            final float cursorSpeed = profile.getCursorSpeed();
            mouseMoveTimer = new Timer();
            mouseMoveTimer.schedule(new TimerTask() {
                @Override
                public void run() {
                    xServer.injectPointerMoveDelta((int)(mouseMoveOffset.x * 10 * cursorSpeed), (int)(mouseMoveOffset.y * 10 * cursorSpeed));
                }
            }, 0, 1000 / 60);
        }
    }

    private void processJoystickInput(ExternalController controller) {
        ExternalControllerBinding controllerBinding;
        final int[] axes = {MotionEvent.AXIS_X, MotionEvent.AXIS_Y, MotionEvent.AXIS_Z, MotionEvent.AXIS_RZ, MotionEvent.AXIS_HAT_X, MotionEvent.AXIS_HAT_Y};
        GamepadState state = controller.getGamepadState();
        final float[] values = {state.thumbLX, state.thumbLY, state.thumbRX, state.thumbRY, state.getDPadX(), state.getDPadY()};

        for (byte i = 0; i < axes.length; i++) {
            if (Math.abs(values[i]) > ControlElement.STICK_DEAD_ZONE) {
                controllerBinding = controller.getControllerBinding(ExternalControllerBinding.getKeyCodeForAxis(axes[i], Mathf.sign(values[i])));
                if (controllerBinding != null) handleInputEvent(controllerBinding.getBinding(), true, values[i]);
            }
            else {
                controllerBinding = controller.getControllerBinding(ExternalControllerBinding.getKeyCodeForAxis(axes[i], (byte) 1));
                if (controllerBinding != null) handleInputEvent(controllerBinding.getBinding(), false, values[i]);
                controllerBinding = controller.getControllerBinding(ExternalControllerBinding.getKeyCodeForAxis(axes[i], (byte)-1));
                if (controllerBinding != null) handleInputEvent(controllerBinding.getBinding(), false, values[i]);
            }
        }
    }

    @Override
    public boolean onGenericMotionEvent(MotionEvent event) {
        if (!editMode && profile != null) {
            ExternalController controller = profile.getController(event.getDeviceId());
            if (controller != null && controller.updateStateFromMotionEvent(event)) {
                GamepadState state = controller.getGamepadState();
                ExternalControllerBinding controllerBinding;
                controllerBinding = controller.getControllerBinding(KeyEvent.KEYCODE_BUTTON_L2);
                if (controllerBinding != null) handleInputEvent(controllerBinding.getBinding(), state.isPressed(ExternalController.IDX_BUTTON_L2));

                controllerBinding = controller.getControllerBinding(KeyEvent.KEYCODE_BUTTON_R2);
                if (controllerBinding != null) handleInputEvent(controllerBinding.getBinding(), state.isPressed(ExternalController.IDX_BUTTON_R2));

                processJoystickInput(controller);
                return true;
            }
        }
        return super.onGenericMotionEvent(event);
    }

    private void ensureBridgeElements() {
        if (bridgeStick == null) {
            bridgeStick = new ControlElement(this);
            bridgeStick.setType(ControlElement.Type.STICK);
            // WQSE: UP=W, RIGHT=E, DOWN=S, LEFT=Q
            bridgeStick.setBindingAt(0, Binding.KEY_W);
            bridgeStick.setBindingAt(1, Binding.KEY_E);
            bridgeStick.setBindingAt(2, Binding.KEY_S);
            bridgeStick.setBindingAt(3, Binding.KEY_Q);
            bridgeStick.setOpacity(0.0f);
        }
        if (bridgeJump == null) {
            bridgeJump = createBridgeButton(Binding.KEY_SPACE);
        }
        if (bridgeAutoRun == null) {
            bridgeAutoRun = createBridgeButton(Binding.KEY_INSERT);
        }
        if (bridgeWalk == null) {
            bridgeWalk = createBridgeButton(Binding.KEY_KP_DIVIDE);
        }
        if (bridgeSit == null) {
            bridgeSit = createBridgeButton(Binding.KEY_X);
        }
    }

    private ControlElement createBridgeButton(Binding binding) {
        ControlElement btn = new ControlElement(this);
        btn.setType(ControlElement.Type.BUTTON);
        btn.setShape(ControlElement.Shape.CIRCLE);
        btn.setBindingAt(0, binding);
        btn.setOpacity(0.0f);
        return btn;
    }

    public boolean isBridgeActive() {
        return bridgeActive;
    }

    private boolean applyBridgeButton(ControlElement el, boolean active, boolean wasActive,
                                      float ncx, float ncy, float nw, float nh,
                                      int vpLeft, int vpTop, int vpWidth, int vpHeight, int minHalf) {
        if (active && nw > 0.01f && nh > 0.01f) {
            int cx = vpLeft + Math.round(ncx * vpWidth);
            int cy = vpTop + Math.round(ncy * vpHeight);
            int hw = Math.max(minHalf, Math.round(nw * vpWidth * 0.5f));
            int hh = Math.max(minHalf, Math.round(nh * vpHeight * 0.5f));
            el.setX(cx);
            el.setY(cy);
            el.setBridgeBounds(hw, hh);
            return true;
        }
        if (wasActive) el.releaseAll();
        return false;
    }

    public void updateCapriBridge(boolean dpadActive, boolean jumpActive,
                                  float dpadCX, float dpadCY, float dpadW, float dpadH,
                                  float jumpCX, float jumpCY, float jumpW, float jumpH,
                                  boolean runActive, float runCX, float runCY, float runW, float runH,
                                  boolean walkActive, float walkCX, float walkCY, float walkW, float walkH,
                                  boolean sitActive, float sitCX, float sitCY, float sitW, float sitH,
                                  int vpLeft, int vpTop, int vpWidth, int vpHeight) {
        if (vpWidth <= 0 || vpHeight <= 0) return;
        if (profile != null) {
            clearCapriBridge();
            return;
        }
        ensureBridgeElements();
        bridgeActive = true;

        bridgeDpadActive = applyBridgeButton(bridgeStick, dpadActive, bridgeDpadActive, dpadCX, dpadCY, dpadW, dpadH, vpLeft, vpTop, vpWidth, vpHeight, 24);
        bridgeJumpActive = applyBridgeButton(bridgeJump, jumpActive, bridgeJumpActive, jumpCX, jumpCY, jumpW, jumpH, vpLeft, vpTop, vpWidth, vpHeight, 18);
        bridgeRunActive  = applyBridgeButton(bridgeAutoRun, runActive, bridgeRunActive, runCX, runCY, runW, runH, vpLeft, vpTop, vpWidth, vpHeight, 18);
        bridgeWalkActive = applyBridgeButton(bridgeWalk, walkActive, bridgeWalkActive, walkCX, walkCY, walkW, walkH, vpLeft, vpTop, vpWidth, vpHeight, 18);
        bridgeSitActive  = applyBridgeButton(bridgeSit, sitActive, bridgeSitActive, sitCX, sitCY, sitW, sitH, vpLeft, vpTop, vpWidth, vpHeight, 18);
    }

    public void clearCapriBridge() {
        if (bridgeStick != null) bridgeStick.releaseAll();
        if (bridgeJump != null) bridgeJump.releaseAll();
        if (bridgeAutoRun != null) bridgeAutoRun.releaseAll();
        if (bridgeWalk != null) bridgeWalk.releaseAll();
        if (bridgeSit != null) bridgeSit.releaseAll();
        bridgeActive = false;
        bridgeDpadActive = false;
        bridgeJumpActive = false;
        bridgeRunActive = false;
        bridgeWalkActive = false;
        bridgeSitActive = false;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (editMode && readyToDraw) {
            switch (event.getAction()) {
                case MotionEvent.ACTION_DOWN: {
                    startX = event.getX();
                    startY = event.getY();

                    ControlElement element = intersectElement(startX, startY);
                    moveCursor = true;
                    moveElement = false;
                    if (element != null) {
                        offsetX = startX - element.getX();
                        offsetY = startY - element.getY();
                        moveCursor = false;
                    }

                    selectElement(element);
                    break;
                }
                case MotionEvent.ACTION_MOVE: {
                    if (selectedElement != null) {
                        float dx = Math.abs(event.getX() - startX);
                        float dy = Math.abs(event.getY() - startY);

                        if (dx >= TouchpadView.MAX_TAP_TRAVEL_DISTANCE || dy >= TouchpadView.MAX_TAP_TRAVEL_DISTANCE) moveElement = true;

                        if (moveElement) {
                            selectedElement.setX((int)Mathf.roundTo(event.getX() - offsetX, snappingSize));
                            selectedElement.setY((int)Mathf.roundTo(event.getY() - offsetY, snappingSize));
                            invalidate();
                        }
                    }
                    break;
                }
                case MotionEvent.ACTION_UP: {
                    if (selectedElement != null && profile != null && moveElement) profile.save();
                    if (moveCursor) cursor.set((int)Mathf.roundTo(event.getX(), snappingSize), (int)Mathf.roundTo(event.getY(), snappingSize));
                    invalidate();
                    break;
                }
            }
        }

        if (!editMode && (profile != null || bridgeActive)) {
            int actionIndex = event.getActionIndex();
            int pointerId = event.getPointerId(actionIndex);
            int actionMasked = event.getActionMasked();
            boolean handled = false;

            if (profile != null && !showTouchscreenControls) {
                if (touchpadView != null) touchpadView.onTouchEvent(event);
                return true;
            }

            // Reconcilia dedos/estado del touchpad aunque este toque lo consuma un control en pantalla
            // (así se sueltan clics que hayan quedado "pegados" al tocar la barra de acción o el joystick).
            if (touchpadView != null) touchpadView.reconcilePointers(event);

            switch (actionMasked) {
                case MotionEvent.ACTION_DOWN:
                case MotionEvent.ACTION_POINTER_DOWN: {
                    float x = event.getX(actionIndex);
                    float y = event.getY(actionIndex);

                    if (touchpadView != null) touchpadView.setPointerButtonLeftEnabled(true);
                    if (bridgeActive && profile == null) {
                        // Priorizar botones pequeños de movimiento antes que el area grande del joystick
                        if (bridgeRunActive && bridgeAutoRun != null && bridgeAutoRun.handleTouchDown(pointerId, x, y)) handled = true;
                        if (bridgeWalkActive && bridgeWalk != null && bridgeWalk.handleTouchDown(pointerId, x, y)) handled = true;
                        if (bridgeSitActive && bridgeSit != null && bridgeSit.handleTouchDown(pointerId, x, y)) handled = true;
                        if (!handled && bridgeDpadActive && bridgeStick != null && bridgeStick.handleTouchDown(pointerId, x, y)) handled = true;
                        if (bridgeJumpActive && bridgeJump != null && bridgeJump.handleTouchDown(pointerId, x, y)) handled = true;
                    }
                    if (!handled && profile != null && showTouchscreenControls) {
                        for (ControlElement element : profile.getElements()) {
                            if (element.handleTouchDown(pointerId, x, y)) handled = true;
                            if (element.getBindingAt(0) == Binding.MOUSE_LEFT_BUTTON && element.getLastBindingIndex() == 0) {
                                if (touchpadView != null) touchpadView.setPointerButtonLeftEnabled(false);
                            }
                        }
                    }
                    if (!handled && touchpadView != null) touchpadView.onTouchEvent(event);
                    break;
                }
                case MotionEvent.ACTION_MOVE: {
                    boolean forwardToTouchpad = false;
                    for (byte i = 0, count = (byte)event.getPointerCount(); i < count; i++) {
                        float x = event.getX(i);
                        float y = event.getY(i);
                        int movePointerId = event.getPointerId(i);

                        handled = false;
                        if (bridgeActive && profile == null) {
                            if (bridgeAutoRun != null && bridgeAutoRun.handleTouchMove(movePointerId, x, y)) handled = true;
                            if (bridgeWalk != null && bridgeWalk.handleTouchMove(movePointerId, x, y)) handled = true;
                            if (bridgeSit != null && bridgeSit.handleTouchMove(movePointerId, x, y)) handled = true;
                            if (bridgeStick != null && bridgeStick.handleTouchMove(movePointerId, x, y)) handled = true;
                            if (bridgeJump != null && bridgeJump.handleTouchMove(movePointerId, x, y)) handled = true;
                        }
                        if (profile != null && showTouchscreenControls) {
                            for (ControlElement element : profile.getElements()) {
                                if (element.handleTouchMove(movePointerId, x, y)) handled = true;
                            }
                        }
                        if (!handled) forwardToTouchpad = true;
                    }
                    if (forwardToTouchpad && touchpadView != null) touchpadView.onTouchEvent(event);
                    break;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_POINTER_UP:
                case MotionEvent.ACTION_CANCEL: {
                    float x = event.getX(actionIndex);
                    float y = event.getY(actionIndex);
                    if (profile == null) {
                        if (bridgeAutoRun != null && bridgeAutoRun.handleTouchUp(pointerId, x, y)) handled = true;
                        if (bridgeWalk != null && bridgeWalk.handleTouchUp(pointerId, x, y)) handled = true;
                        if (bridgeSit != null && bridgeSit.handleTouchUp(pointerId, x, y)) handled = true;
                        if (bridgeStick != null && bridgeStick.handleTouchUp(pointerId, x, y)) handled = true;
                        if (bridgeJump != null && bridgeJump.handleTouchUp(pointerId, x, y)) handled = true;
                    }
                    if (profile != null && showTouchscreenControls) {
                        for (ControlElement element : profile.getElements()) if (element.handleTouchUp(pointerId, x, y)) handled = true;
                    }
                    // Siempre notificamos el levantamiento/cancelación al touchpad: si un dedo suyo
                    // se levantó aquí, debe soltar el botón derecho del drag-mouselook aunque un control
                    // haya consumido el evento.
                    if (touchpadView != null) touchpadView.onTouchEvent(event);
                    break;
                }
            }
        }
        return true;
    }

    public boolean onKeyEvent(KeyEvent event) {
        if (profile != null && event.getRepeatCount() == 0) {
            ExternalController controller = profile.getController(event.getDeviceId());
            if (controller != null) {
                ExternalControllerBinding controllerBinding = controller.getControllerBinding(event.getKeyCode());
                if (controllerBinding != null) {
                    int action = event.getAction();

                    if (action == KeyEvent.ACTION_DOWN) {
                        handleInputEvent(controllerBinding.getBinding(), true);
                    }
                    else if (action == KeyEvent.ACTION_UP) {
                        handleInputEvent(controllerBinding.getBinding(), false);
                    }
                    return true;
                }
            }
        }
        return false;
    }

    public void handleInputEvent(Binding[] bindings, boolean isActionDown) {
        for (Binding binding : bindings) {
            if (binding != Binding.NONE) handleInputEvent(binding, isActionDown, 0);
        }
    }

    public void handleInputEvent(Binding binding, boolean isActionDown) {
        handleInputEvent(binding, isActionDown, 0);
    }

    public void handleInputEvent(Binding binding, boolean isActionDown, float offset) {
        if (binding.isGamepad()) {
            WinHandler winHandler = xServer != null ? xServer.getWinHandler() : null;
            GamepadState state = profile.getGamepadState();

            int buttonIdx = binding.ordinal() - Binding.GAMEPAD_BUTTON_A.ordinal();
            if (buttonIdx <= 11) {
                state.setPressed(buttonIdx, isActionDown);
            }
            else if (binding == Binding.GAMEPAD_LEFT_THUMB_UP || binding == Binding.GAMEPAD_LEFT_THUMB_DOWN) {
                state.thumbLY = isActionDown ? offset : 0;
            }
            else if (binding == Binding.GAMEPAD_LEFT_THUMB_LEFT || binding == Binding.GAMEPAD_LEFT_THUMB_RIGHT) {
                state.thumbLX = isActionDown ? offset : 0;
            }
            else if (binding == Binding.GAMEPAD_RIGHT_THUMB_UP || binding == Binding.GAMEPAD_RIGHT_THUMB_DOWN) {
                state.thumbRY = isActionDown ? offset : 0;
            }
            else if (binding == Binding.GAMEPAD_RIGHT_THUMB_LEFT || binding == Binding.GAMEPAD_RIGHT_THUMB_RIGHT) {
                state.thumbRX = isActionDown ? offset : 0;
            }
            else if (binding == Binding.GAMEPAD_DPAD_UP || binding == Binding.GAMEPAD_DPAD_RIGHT ||
                     binding == Binding.GAMEPAD_DPAD_DOWN || binding == Binding.GAMEPAD_DPAD_LEFT) {
                state.dpad[binding.ordinal() - Binding.GAMEPAD_DPAD_UP.ordinal()] = isActionDown;
            }

            if (winHandler != null) winHandler.gamepadHandler.sendGamepadState(profile);
        }
        else {
            if (binding == Binding.MOUSE_MOVE_LEFT || binding == Binding.MOUSE_MOVE_RIGHT) {
                mouseMoveOffset.x = isActionDown ? (offset != 0 ? offset : (binding == Binding.MOUSE_MOVE_LEFT ? -1 : 1)) : 0;
                if (isActionDown) createMouseMoveTimer();
            }
            else if (binding == Binding.MOUSE_MOVE_DOWN || binding == Binding.MOUSE_MOVE_UP) {
                mouseMoveOffset.y = isActionDown ? (offset != 0 ? offset : (binding == Binding.MOUSE_MOVE_UP ? -1 : 1)) : 0;
                if (isActionDown) createMouseMoveTimer();
            }
            else if (binding.keycode.isCustomKey()) {
                if (!isActionDown) handleCommandKeyEvent(binding);
            }
            else {
                Pointer.Button pointerButton = binding.getPointerButton();
                if (isActionDown) {
                    if (pointerButton != null) {
                        xServer.injectPointerButtonPress(pointerButton);
                    }
                    else xServer.injectKeyPress(binding.keycode);
                }
                else {
                    if (pointerButton != null) {
                        xServer.injectPointerButtonRelease(pointerButton);
                    }
                    else xServer.injectKeyRelease(binding.keycode);
                }
            }
        }
    }

    public Bitmap getIcon(byte id) {
        if (id <= 0 || id >= icons.length) return null;
        if (icons[id] == null) {
            Context context = getContext();
            try (InputStream is = context.getAssets().open("inputcontrols/icons/"+id+".png")) {
                icons[id] = BitmapFactory.decodeStream(is);
            }
            catch (IOException e) {}
        }
        return icons[id];
    }

    public Bitmap getCustomIcon(String filename) {
        if (filename == null || filename.isEmpty() || missingCustomIcons.contains(filename)) return null;
        Bitmap cached = customIcons.get(filename);
        if (cached != null && !cached.isRecycled()) return cached;

        File file = new File(CustomIconManager.getCustomIconsDir(getContext()), filename);
        Bitmap bitmap = CustomIconManager.decodeSampledBitmap(file, CustomIconManager.MAX_ICON_SIZE);
        if (bitmap != null) {
            customIcons.put(filename, bitmap);
            return bitmap;
        }
        missingCustomIcons.add(filename);
        return null;
    }

    public void invalidateCustomIcon(String filename) {
        if (filename == null || filename.isEmpty()) return;
        customIcons.remove(filename);
        missingCustomIcons.remove(filename);
    }

    private void handleCommandKeyEvent(Binding binding) {
        Context context = getContext();
        if (binding == Binding.KEY_VOL_UP || binding == Binding.KEY_VOL_DOWN) {
            AudioManager audioManager = (AudioManager)context.getSystemService(Context.AUDIO_SERVICE);
            if (binding == Binding.KEY_VOL_UP) {
                audioManager.adjustVolume(AudioManager.ADJUST_RAISE, AudioManager.FLAG_PLAY_SOUND);
            }
            else audioManager.adjustVolume(AudioManager.ADJUST_LOWER, AudioManager.FLAG_PLAY_SOUND);
        }
    }
}
