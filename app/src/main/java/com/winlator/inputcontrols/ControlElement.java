package com.winlator.inputcontrols;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PointF;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.MotionEvent;

import androidx.core.graphics.ColorUtils;

import com.winlator.core.Bitmask;
import com.winlator.core.CubicBezierInterpolator;
import com.winlator.math.Mathf;
import com.winlator.widget.InputControlsView;
import com.winlator.widget.TouchpadView;
import com.winlator.winhandler.MIDIHandler;
import com.winlator.winhandler.WinHandler;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.Arrays;

public class ControlElement {
    public static final float STICK_DEAD_ZONE = 0.15f;
    public static final float DPAD_DEAD_ZONE = 0.3f;
    public static final float STICK_SENSITIVITY = 3.0f;
    public static final float TRACKPAD_MIN_SPEED = 0.8f;
    public static final float TRACKPAD_MAX_SPEED = 20.0f;
    public static final byte TRACKPAD_ACCELERATION_THRESHOLD = 4;
    public static final short BUTTON_MIN_TIME_TO_KEEP_PRESSED = 300;
    public static final int FLAG_SELECTED = 1<<0;
    public static final int FLAG_PRESSED = 1<<1;
    public static final int FLAG_VISIBLE = 1<<2;
    public static final int FLAG_TOGGLE_SWITCH = 1<<3;
    public static final int FLAG_BOUNDING_BOX_NEEDS_UPDATE = 1<<4;
    public static final int FLAG_MOUSE_MOVE_MODE = 1<<5;
    public enum Type {
        BUTTON, D_PAD, RANGE_BUTTON, STICK, TRACKPAD, MIDI_KEY, RADIAL_MENU, ACTION_BAR, COLLAPSIBLE_BAR;

        public static String[] names() {
            Type[] types = values();
            String[] names = new String[types.length];
            for (int i = 0; i < types.length; i++) {
                switch (types[i]) {
                    case BUTTON:
                        names[i] = "BOTÓN";
                        break;
                    case D_PAD:
                        names[i] = "CRUZETA";
                        break;
                    case RANGE_BUTTON:
                        names[i] = "BOTÓN DE RANGO";
                        break;
                    case STICK:
                        names[i] = "PALANCA";
                        break;
                    case TRACKPAD:
                        names[i] = "TRACKPAD";
                        break;
                    case MIDI_KEY:
                        names[i] = "TECLA MIDI";
                        break;
                    case RADIAL_MENU:
                        names[i] = "MENÚ RADIAL";
                        break;
                    case ACTION_BAR:
                        names[i] = "BARRA DE ACCIÓN";
                        break;
                    case COLLAPSIBLE_BAR:
                        names[i] = "BARRA DESPLEGABLE";
                        break;
                }
            }
            return names;
        }
    }
    public enum Shape {
        CIRCLE, RECT, ROUND_RECT, SQUARE;

        public static String[] names() {
            Shape[] shapes = values();
            String[] names = new String[shapes.length];
            for (int i = 0; i < shapes.length; i++) names[i] = shapes[i].name().replace("_", " ");
            return names;
        }
    }
    public enum Range {
        FROM_A_TO_Z(26), FROM_0_TO_9(10), FROM_F1_TO_F12(12), FROM_NP0_TO_NP9(10);
        public final byte max;

        Range(int max) {
            this.max = (byte)max;
        }

        public static String[] names() {
            Range[] ranges = values();
            String[] names = new String[ranges.length];
            for (int i = 0; i < ranges.length; i++) names[i] = ranges[i].name().replace("_", " ");
            return names;
        }
    }
    private final InputControlsView inputControlsView;
    private Type type = Type.BUTTON;
    private Shape shape = Shape.CIRCLE;
    private Binding[] bindings = {Binding.NONE, Binding.NONE, Binding.NONE, Binding.NONE};
    private float scale = 1.0f;
    private float opacity = 1.0f;
    private short x;
    private short y;
    private int bridgeHalfW = -1;
    private int bridgeHalfH = -1;
    private int currentPointerId = -1;
    private int actionBarPressedIndex = -1;
    private boolean actionBarOpenerPressed = false;
    private boolean actionBarCollapsible = true;
    private byte actionBarDirection = 0;
    private byte actionBarRows = 2;
    private boolean actionBarExpanded = false;
    private final Rect boundingBox = new Rect();
    private boolean[] states = new boolean[4];
    private final Bitmask propertyFlags = new Bitmask(new int[]{FLAG_BOUNDING_BOX_NEEDS_UPDATE});
    private String text = "";
    private byte iconId;
    private String customIcon = "";
    private String[] cellCustomIcons = {"", "", "", ""};
    private byte[] cellIconIds = new byte[4];
    private Range range;
    private byte orientation;
    private PointF currentPosition;
    private RangeScroller scroller;
    private CubicBezierInterpolator interpolator;
    private Object touchTime;
    private Path[] paths;

    public ControlElement(InputControlsView inputControlsView) {
        this.inputControlsView = inputControlsView;
    }

    private void reset() {
        bindings = new Binding[4];
        setBinding(Binding.NONE);
        scroller = null;
        text = "";
        actionBarPressedIndex = -1;
        actionBarExpanded = false;
        customIcon = "";
        cellCustomIcons = new String[4];
        Arrays.fill(cellCustomIcons, "");
        cellIconIds = new byte[4];

        switch (type) {
            case D_PAD:
            case STICK:
                bindings[0] = Binding.KEY_W;
                bindings[1] = Binding.KEY_D;
                bindings[2] = Binding.KEY_S;
                bindings[3] = Binding.KEY_A;
                break;
            case TRACKPAD:
                bindings[0] = Binding.MOUSE_MOVE_UP;
                bindings[1] = Binding.MOUSE_MOVE_RIGHT;
                bindings[2] = Binding.MOUSE_MOVE_DOWN;
                bindings[3] = Binding.MOUSE_MOVE_LEFT;
                break;
            case RANGE_BUTTON:
                scroller = new RangeScroller(inputControlsView, this);
                break;
            case MIDI_KEY:
                shape = Shape.SQUARE;
                text = "C1";
                break;
            case RADIAL_MENU:
                setBindingCount(3);
                break;
            case ACTION_BAR:
            case COLLAPSIBLE_BAR:
                shape = Shape.SQUARE;
                actionBarCollapsible = type == Type.COLLAPSIBLE_BAR;
                actionBarDirection = 0;
                actionBarRows = 2;
                actionBarExpanded = false;
                setBindingCount(12);
                // Distribución por defecto tipo barra de acción de juego: 1-9, 0, - y [
                bindings[0] = Binding.KEY_1;
                bindings[1] = Binding.KEY_2;
                bindings[2] = Binding.KEY_3;
                bindings[3] = Binding.KEY_4;
                bindings[4] = Binding.KEY_5;
                bindings[5] = Binding.KEY_6;
                bindings[6] = Binding.KEY_7;
                bindings[7] = Binding.KEY_8;
                bindings[8] = Binding.KEY_9;
                bindings[9] = Binding.KEY_0;
                bindings[10] = Binding.KEY_MINUS;
                bindings[11] = Binding.KEY_BRACKET_LEFT;
                break;
        }

        iconId = 0;
        range = null;
        propertyFlags.set(FLAG_BOUNDING_BOX_NEEDS_UPDATE);
    }

    public Type getType() {
        return type;
    }

    public void setType(Type type) {
        this.type = type;
        reset();
    }

    public byte getBindingCount() {
        return (byte)bindings.length;
    }

    public byte getFirstBindingIndex() {
        for (byte i = 0; i < bindings.length; i++) if (bindings[i] != Binding.NONE) return i;
        return 0;
    }

    public byte getLastBindingIndex() {
        byte last = 0;
        for (byte i = 0; i < bindings.length; i++) if (bindings[i] != Binding.NONE) last = i;
        return last;
    }

    public void releaseAll() {
        if (type == Type.BUTTON && propertyFlags.isSet(FLAG_PRESSED)) {
            inputControlsView.handleInputEvent(bindings, false);
        }
        for (byte i = 0; i < bindings.length && i < states.length; i++) {
            if (states[i]) inputControlsView.handleInputEvent(bindings[i], false);
            states[i] = false;
        }
        currentPointerId = -1;
        currentPosition = null;
        actionBarPressedIndex = -1;
        actionBarOpenerPressed = false;
        propertyFlags.unset(FLAG_PRESSED);
    }

    public void setBridgeBounds(int halfW, int halfH) {
        if (this.bridgeHalfW != halfW || this.bridgeHalfH != halfH) {
            this.bridgeHalfW = halfW;
            this.bridgeHalfH = halfH;
            propertyFlags.set(FLAG_BOUNDING_BOX_NEEDS_UPDATE);
        }
    }

    public boolean isPressed() {
        return propertyFlags.isSet(FLAG_PRESSED);
    }

    public void setBindingCount(int bindingCount) {
        Binding[] newBindings = new Binding[bindingCount];
        Arrays.fill(newBindings, Binding.NONE);
        System.arraycopy(bindings, 0, newBindings, 0, Math.min(bindings.length, newBindings.length));
        bindings = newBindings;
        states = new boolean[bindingCount];

        String[] newCellCustomIcons = new String[bindingCount];
        Arrays.fill(newCellCustomIcons, "");
        if (cellCustomIcons != null) {
            System.arraycopy(cellCustomIcons, 0, newCellCustomIcons, 0, Math.min(cellCustomIcons.length, newCellCustomIcons.length));
        }
        cellCustomIcons = newCellCustomIcons;

        byte[] newCellIconIds = new byte[bindingCount];
        if (cellIconIds != null) {
            System.arraycopy(cellIconIds, 0, newCellIconIds, 0, Math.min(cellIconIds.length, newCellIconIds.length));
        }
        cellIconIds = newCellIconIds;

        propertyFlags.set(FLAG_BOUNDING_BOX_NEEDS_UPDATE);
    }

    public Shape getShape() {
        return shape;
    }

    public void setShape(Shape shape) {
        this.shape = shape;
        propertyFlags.set(FLAG_BOUNDING_BOX_NEEDS_UPDATE);
    }

    public Range getRange() {
        return range != null ? range : Range.FROM_A_TO_Z;
    }

    public void setRange(Range range) {
        this.range = range;
    }

    public byte getOrientation() {
        return orientation;
    }

    public void setOrientation(byte orientation) {
        this.orientation = orientation;
        propertyFlags.set(FLAG_BOUNDING_BOX_NEEDS_UPDATE);
    }

    public boolean isActionBarType() {
        return type == Type.ACTION_BAR || type == Type.COLLAPSIBLE_BAR;
    }

    public boolean isActionBarCollapsible() {
        return type == Type.COLLAPSIBLE_BAR || actionBarCollapsible;
    }

    public boolean getActionBarCollapsible() {
        return actionBarCollapsible;
    }

    public void setActionBarCollapsible(boolean collapsible) {
        this.actionBarCollapsible = collapsible;
        actionBarExpanded = false;
        propertyFlags.set(FLAG_BOUNDING_BOX_NEEDS_UPDATE);
    }

    public byte getActionBarDirection() {
        return actionBarDirection;
    }

    public void setActionBarDirection(byte direction) {
        this.actionBarDirection = (byte)Mathf.clamp(direction, 0, 3);
        actionBarExpanded = false;
        propertyFlags.set(FLAG_BOUNDING_BOX_NEEDS_UPDATE);
    }

    public byte getActionBarRowsCount() {
        return actionBarRows;
    }

    public void setActionBarRowsCount(byte rows) {
        this.actionBarRows = (byte)Mathf.clamp(rows, 1, 3);
        propertyFlags.set(FLAG_BOUNDING_BOX_NEEDS_UPDATE);
    }

    public boolean isActionBarExpanded() {
        return actionBarExpanded;
    }

    public int getActionBarCellCount() {
        return isActionBarCollapsible() ? bindings.length + 1 : bindings.length;
    }

    private int getActionBarColumns() {
        if (isActionBarCollapsible()) return actionBarDirection <= 1 ? getActionBarCellCount() : 1;
        int count = Math.max(1, bindings.length);
        int lines = Mathf.clamp(actionBarRows, 1, 3);
        if (orientation == 1) return Math.min(count, lines);
        return Math.max(1, (int)Math.ceil(count / (double)lines));
    }

    private int getActionBarRows() {
        if (isActionBarCollapsible()) return actionBarDirection <= 1 ? 1 : getActionBarCellCount();
        int count = Math.max(1, bindings.length);
        int columns = getActionBarColumns();
        return Math.max(1, (count + columns - 1) / columns);
    }

    public Rect getActionBarCellRect(int index) {
        Rect boundingBox = getBoundingBox();
        int columns = getActionBarColumns();
        int rows = getActionBarRows();
        float cellWidth = boundingBox.width() / (float)columns;
        float cellHeight = boundingBox.height() / (float)rows;
        int column = index % columns;
        int row = index / columns;

        if (isActionBarCollapsible()) {
            if (actionBarDirection == 1) column = columns - 1 - column;
            if (actionBarDirection == 3) row = rows - 1 - row;
        }

        return new Rect(
            (int)(boundingBox.left + column * cellWidth),
            (int)(boundingBox.top + row * cellHeight),
            (int)(boundingBox.left + (column + 1) * cellWidth),
            (int)(boundingBox.top + (row + 1) * cellHeight)
        );
    }

    public boolean isToggleSwitch() {
        return propertyFlags.isSet(FLAG_TOGGLE_SWITCH);
    }

    public void setToggleSwitch(boolean toggleSwitch) {
        propertyFlags.set(FLAG_TOGGLE_SWITCH, toggleSwitch);
    }

    public boolean isMouseMoveMode() {
        return propertyFlags.isSet(FLAG_MOUSE_MOVE_MODE);
    }

    public void setMouseMoveMode(boolean mouseMoveMode) {
        propertyFlags.set(FLAG_MOUSE_MOVE_MODE, mouseMoveMode);
    }

    public Binding getBindingAt(int index) {
        return index < bindings.length ? bindings[index] : Binding.NONE;
    }

    public void setBindingAt(int index, Binding binding) {
        if (index >= bindings.length) {
            int oldLength = bindings.length;
            bindings = Arrays.copyOf(bindings, index+1);
            Arrays.fill(bindings, oldLength, bindings.length, Binding.NONE);
            states = new boolean[bindings.length];
            propertyFlags.set(FLAG_BOUNDING_BOX_NEEDS_UPDATE);
        }
        bindings[index] = binding;
    }

    public void setBinding(Binding binding) {
        Arrays.fill(bindings, binding);
    }

    public float getScale() {
        return scale;
    }

    public void setScale(float scale) {
        this.scale = scale;
        propertyFlags.set(FLAG_BOUNDING_BOX_NEEDS_UPDATE);
    }

    public float getOpacity() {
        return opacity;
    }

    public void setOpacity(float opacity) {
        this.opacity = opacity;
    }

    public short getX() {
        return x;
    }

    public void setX(int x) {
        this.x = (short)x;
        propertyFlags.set(FLAG_BOUNDING_BOX_NEEDS_UPDATE);
    }

    public short getY() {
        return y;
    }

    public void setY(int y) {
        this.y = (short)y;
        propertyFlags.set(FLAG_BOUNDING_BOX_NEEDS_UPDATE);
    }

    public boolean isSelected() {
        return propertyFlags.isSet(FLAG_SELECTED);
    }

    public void setSelected(boolean selected) {
        if (type == Type.RADIAL_MENU) propertyFlags.set(FLAG_VISIBLE, selected);
        propertyFlags.set(FLAG_SELECTED, selected);
    }

    public String getText() {
        return text;
    }

    public void setText(String text) {
        this.text = text != null ? text : "";
    }

    public byte getIconId() {
        return iconId;
    }

    public void setIconId(int iconId) {
        this.iconId = (byte)iconId;
    }

    public String getCustomIcon() {
        return customIcon;
    }

    public void setCustomIcon(String customIcon) {
        this.customIcon = customIcon != null ? customIcon : "";
    }

    public String getCellCustomIcon(int index) {
        if (cellCustomIcons == null || index < 0 || index >= cellCustomIcons.length) return "";
        return cellCustomIcons[index] != null ? cellCustomIcons[index] : "";
    }

    public void setCellCustomIcon(int index, String customIcon) {
        if (index < 0 || index >= bindings.length) return;
        if (cellCustomIcons == null || cellCustomIcons.length != bindings.length) {
            String[] resized = new String[bindings.length];
            Arrays.fill(resized, "");
            if (cellCustomIcons != null) System.arraycopy(cellCustomIcons, 0, resized, 0, Math.min(cellCustomIcons.length, resized.length));
            cellCustomIcons = resized;
        }
        cellCustomIcons[index] = customIcon != null ? customIcon : "";
    }

    public byte getCellIconId(int index) {
        if (cellIconIds == null || index < 0 || index >= cellIconIds.length) return 0;
        return cellIconIds[index];
    }

    public void setCellIconId(int index, int iconId) {
        if (index < 0 || index >= bindings.length) return;
        if (cellIconIds == null || cellIconIds.length != bindings.length) {
            byte[] resized = new byte[bindings.length];
            if (cellIconIds != null) System.arraycopy(cellIconIds, 0, resized, 0, Math.min(cellIconIds.length, resized.length));
            cellIconIds = resized;
        }
        cellIconIds[index] = (byte)iconId;
    }

    public Rect getBoundingBox() {
        if (propertyFlags.isSet(FLAG_BOUNDING_BOX_NEEDS_UPDATE)) computeBoundingBox();
        return boundingBox;
    }

    private Rect computeBoundingBox() {
        if (bridgeHalfW > 0 && bridgeHalfH > 0) {
            boundingBox.set(x - bridgeHalfW, y - bridgeHalfH, x + bridgeHalfW, y + bridgeHalfH);
            propertyFlags.unset(FLAG_BOUNDING_BOX_NEEDS_UPDATE);
            paths = null;
            return boundingBox;
        }

        int snappingSize = inputControlsView.getSnappingSize();
        int halfWidth = 0;
        int halfHeight = 0;

        switch (type) {
            case BUTTON:
            case MIDI_KEY:
                switch (shape) {
                    case RECT:
                    case ROUND_RECT:
                        halfWidth = snappingSize * 4;
                        halfHeight = snappingSize * 2;
                        break;
                    case SQUARE:
                        halfWidth = (int)(snappingSize * 2.5f);
                        halfHeight = (int)(snappingSize * 2.5f);
                        break;
                    case CIRCLE:
                        halfWidth = snappingSize * 3;
                        halfHeight = snappingSize * 3;
                        break;
                }
                break;
            case D_PAD: {
                halfWidth = snappingSize * 7;
                halfHeight = snappingSize * 7;
                break;
            }
            case TRACKPAD:
            case STICK: {
                halfWidth = snappingSize * 6;
                halfHeight = snappingSize * 6;
                break;
            }
            case RANGE_BUTTON: {
                halfWidth = snappingSize * ((bindings.length * 4) / 2);
                halfHeight = snappingSize * 2;

                if (orientation == 1) {
                    int tmp = halfWidth;
                    halfWidth = halfHeight;
                    halfHeight = tmp;
                }
                break;
            }
            case RADIAL_MENU:
                halfWidth = snappingSize * 3;
                halfHeight = snappingSize * 3;
                break;
            case ACTION_BAR:
            case COLLAPSIBLE_BAR: {
                int cell = Math.round(snappingSize * 5 * scale);
                if (isActionBarCollapsible()) {
                    // The opener cell is always centered on (x, y) and the bar grows only
                    // towards the chosen direction, so it never slides off screen when it opens.
                    int barLength = cell * getActionBarCellCount();
                    int halfCell = cell / 2;
                    int left, top, right, bottom;

                    switch (actionBarDirection) {
                        case 1: // left
                            right = x + halfCell;
                            left = right - barLength;
                            top = y - halfCell;
                            bottom = top + cell;
                            break;
                        case 2: // down
                            left = x - halfCell;
                            right = left + cell;
                            top = y - halfCell;
                            bottom = top + barLength;
                            break;
                        case 3: // up
                            left = x - halfCell;
                            right = left + cell;
                            bottom = y + halfCell;
                            top = bottom - barLength;
                            break;
                        default: // right
                            left = x - halfCell;
                            right = left + barLength;
                            top = y - halfCell;
                            bottom = top + cell;
                            break;
                    }

                    boundingBox.set(left, top, right, bottom);
                    propertyFlags.unset(FLAG_BOUNDING_BOX_NEEDS_UPDATE);
                    paths = null;
                    return boundingBox;
                }
                else {
                    // Fixed grid of buttons, centered on (x, y).
                    int columns = getActionBarColumns();
                    int rows = getActionBarRows();
                    int totalWidth = cell * columns;
                    int totalHeight = cell * rows;
                    int left = x - totalWidth / 2;
                    int top = y - totalHeight / 2;
                    boundingBox.set(left, top, left + totalWidth, top + totalHeight);
                    propertyFlags.unset(FLAG_BOUNDING_BOX_NEEDS_UPDATE);
                    paths = null;
                    return boundingBox;
                }
            }
        }

        halfWidth *= scale;
        halfHeight *= scale;
        boundingBox.set(x - halfWidth, y - halfHeight, x + halfWidth, y + halfHeight);
        propertyFlags.unset(FLAG_BOUNDING_BOX_NEEDS_UPDATE);
        paths = null;
        return boundingBox;
    }

    private String getBindingTextAt(int index) {
        Binding binding = getBindingAt(index);
        String text = binding.toString().replace("NUMPAD ", "NP").replace("BUTTON ", "");
        if (text.length() > 7) {
            String[] parts = text.split(" ");
            StringBuilder sb = new StringBuilder();
            for (String part : parts) sb.append(part.charAt(0));
            return (binding.isMouse() ? "M" : "")+sb;
        }
        else return text;
    }

    private String getDisplayText() {
        if (text != null && !text.isEmpty()) {
            return text;
        }
        else {
            if (type == Type.BUTTON) {
                StringBuilder sb = new StringBuilder();
                for (byte i = 0; i < bindings.length; i++) {
                    if (bindings[i] != Binding.NONE) {
                        if (sb.length() > 0) sb.append("+");
                        sb.append(getBindingTextAt(i));
                    }
                }
                if (sb.length() > 0) return sb.toString();
            }

            return getBindingTextAt(0);
        }
    }

    private static float getTextSizeForWidth(Paint paint, String text, float desiredWidth) {
        final byte testTextSize = 48;
        paint.setTextSize(testTextSize);
        return testTextSize * desiredWidth / paint.measureText(text);
    }

    private static Binding getRangeBindingForIndex(Range range, int index) {
        switch (range) {
            case FROM_A_TO_Z:
                return Binding.valueOf("KEY_"+((char)(65 + index)));
            case FROM_0_TO_9:
                return Binding.valueOf("KEY_"+((index + 1) % 10));
            case FROM_F1_TO_F12:
                return Binding.valueOf("KEY_F"+(index + 1));
            case FROM_NP0_TO_NP9:
                return Binding.valueOf("KEY_KP_"+((index + 1) % 10));
            default:
                return Binding.NONE;
        }
    }

    private static String getRangeTextForIndex(Range range, int index) {
        switch (range) {
            case FROM_A_TO_Z:
                return String.valueOf((char)(65 + index));
            case FROM_0_TO_9:
                return String.valueOf((index + 1) % 10);
            case FROM_F1_TO_F12:
                return  "F"+(index + 1);
            case FROM_NP0_TO_NP9:
                return  "NP"+((index + 1) % 10);
            default:
                return "";
        }
    }

    private int getEffectiveAlpha() {
        float baseOpacity = inputControlsView.isEditMode() ? Math.max(0.25f, this.opacity) : this.opacity;
        return Mathf.clamp(Math.round(baseOpacity * inputControlsView.getOverlayOpacity() * 255), 0, 255);
    }

    private int getGlassFillColor(int alpha, boolean pressed) {
        if (pressed) return Color.argb(Math.round(alpha * 0.70f), 41, 121, 255);
        return Color.argb(Math.round(alpha * 0.46f), 14, 19, 28);
    }

    private int getBorderColor(int alpha, boolean selected, boolean pressed) {
        if (selected) return getHighlightColor();
        if (pressed) return Color.argb(Math.min(255, Math.round(alpha * 0.98f)), 140, 205, 255);
        return Color.argb(Math.round(alpha * 0.68f), 232, 240, 255);
    }

    private int getInnerRimColor(int alpha, boolean pressed) {
        return Color.argb(Math.round(alpha * (pressed ? 0.36f : 0.16f)), 255, 255, 255);
    }

    private int getLabelColor(int alpha) {
        return Color.argb(Math.min(255, Math.round(alpha * 0.96f)), 255, 255, 255);
    }

    private void configureLabelPaint(Paint paint, int alpha, float textSize) {
        paint.setStyle(Paint.Style.FILL);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setFakeBoldText(true);
        paint.setTextSize(textSize);
        paint.setColor(getLabelColor(alpha));
        paint.setShadowLayer(2.5f, 0f, 1.2f, Color.argb(Math.round(alpha * 0.85f), 0, 0, 0));
    }

    private void resetLabelPaint(Paint paint) {
        paint.clearShadowLayer();
        paint.setFakeBoldText(false);
    }

    private void drawShapeGeometry(Canvas canvas, Rect boundingBox, float radius, float inset, Paint paint) {
        float left = boundingBox.left + inset;
        float top = boundingBox.top + inset;
        float right = boundingBox.right - inset;
        float bottom = boundingBox.bottom - inset;
        float cx = boundingBox.centerX();
        float cy = boundingBox.centerY();

        switch (shape) {
            case CIRCLE:
                canvas.drawCircle(cx, cy, Math.max(1f, boundingBox.width() * 0.5f - inset), paint);
                break;
            case RECT:
                canvas.drawRect(left, top, right, bottom, paint);
                break;
            case ROUND_RECT:
                canvas.drawRoundRect(left, top, right, bottom, Math.max(1f, (bottom - top) * 0.5f), Math.max(1f, (bottom - top) * 0.5f), paint);
                break;
            case SQUARE:
                canvas.drawRoundRect(left, top, right, bottom, Math.max(1f, radius - inset * 0.5f), Math.max(1f, radius - inset * 0.5f), paint);
                break;
        }
    }

    private void addShapeToPath(Path path, Rect boundingBox, float radius, float inset) {
        float left = boundingBox.left + inset;
        float top = boundingBox.top + inset;
        float right = boundingBox.right - inset;
        float bottom = boundingBox.bottom - inset;
        float cx = boundingBox.centerX();
        float cy = boundingBox.centerY();

        switch (shape) {
            case CIRCLE:
                path.addCircle(cx, cy, Math.max(1f, boundingBox.width() * 0.5f - inset), Path.Direction.CW);
                break;
            case RECT:
                path.addRect(left, top, right, bottom, Path.Direction.CW);
                break;
            case ROUND_RECT: {
                float r = Math.max(1f, (bottom - top) * 0.5f);
                path.addRoundRect(left, top, right, bottom, r, r, Path.Direction.CW);
                break;
            }
            case SQUARE: {
                float r = Math.max(1f, radius - inset * 0.5f);
                path.addRoundRect(left, top, right, bottom, r, r, Path.Direction.CW);
                break;
            }
        }
    }

    public void draw(Canvas canvas) {
        int snappingSize = inputControlsView.getSnappingSize();
        Paint paint = inputControlsView.getPaint();
        int alpha = getEffectiveAlpha();
        boolean selected = propertyFlags.isSet(FLAG_SELECTED);
        boolean pressed = propertyFlags.isSet(FLAG_PRESSED);
        int lightColor = getLightColor();

        float strokeWidth = Math.max(1.5f, snappingSize * 0.18f);
        paint.setStrokeWidth(strokeWidth);
        Rect boundingBox = getBoundingBox();

        switch (type) {
            case BUTTON:
            case MIDI_KEY: {
                float cx = boundingBox.centerX();
                float cy = boundingBox.centerY();
                float radius = snappingSize * 0.85f * scale;
                boolean saved = false;
                if (pressed) {
                    canvas.save();
                    canvas.scale(0.94f, 0.94f, cx, cy);
                    saved = true;
                }

                paint.setStyle(Paint.Style.FILL);
                paint.setColor(getGlassFillColor(alpha, pressed));
                drawShapeGeometry(canvas, boundingBox, radius, 0f, paint);

                Bitmap customBmp = !customIcon.isEmpty() ? inputControlsView.getCustomIcon(customIcon) : null;
                if (customBmp != null) {
                    Path clipPath = new Path();
                    addShapeToPath(clipPath, boundingBox, radius, strokeWidth * 0.5f);
                    canvas.save();
                    canvas.clipPath(clipPath);
                    drawCustomIcon(canvas, cx, cy, boundingBox.width(), boundingBox.height(), customBmp, pressed, true);
                    if (pressed) {
                        paint.setStyle(Paint.Style.FILL);
                        paint.setColor(Color.argb(Math.round(alpha * 0.25f), 120, 195, 255));
                        drawShapeGeometry(canvas, boundingBox, radius, 0f, paint);
                    }
                    canvas.restore();
                }

                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(1f, strokeWidth * 0.6f));
                paint.setColor(getInnerRimColor(alpha, pressed));
                drawShapeGeometry(canvas, boundingBox, radius, strokeWidth * 1.15f, paint);

                paint.setStrokeWidth(strokeWidth);
                paint.setColor(getBorderColor(alpha, selected, pressed));
                drawShapeGeometry(canvas, boundingBox, radius, 0f, paint);

                if (customBmp == null) {
                    if (iconId > 0) {
                        drawIcon(canvas, cx, cy, boundingBox.width(), boundingBox.height(), iconId, true);
                    }
                    else {
                        String text = getDisplayText();
                        float textSize = Math.min(getTextSizeForWidth(paint, text, boundingBox.width() - strokeWidth * 3.5f), snappingSize * 2.0f * scale);
                        configureLabelPaint(paint, alpha, textSize);
                        canvas.drawText(text, cx, (cy - ((paint.descent() + paint.ascent()) * 0.5f)), paint);
                        resetLabelPaint(paint);
                    }
                }

                if (saved) canvas.restore();
                break;
            }
            case D_PAD: {
                float cx = boundingBox.centerX();
                float cy = boundingBox.centerY();
                float offsetX = snappingSize * 2 * scale;
                float offsetY = snappingSize * 3 * scale;
                float start = snappingSize * 0.9f * scale;

                if (paths == null || paths.length != 4) {
                    Path up = new Path();
                    up.moveTo(cx, cy - start);
                    up.lineTo(cx - offsetX, cy - offsetY);
                    up.lineTo(cx - offsetX, boundingBox.top);
                    up.lineTo(cx + offsetX, boundingBox.top);
                    up.lineTo(cx + offsetX, cy - offsetY);
                    up.close();

                    Path right = new Path();
                    right.moveTo(cx + start, cy);
                    right.lineTo(cx + offsetY, cy - offsetX);
                    right.lineTo(boundingBox.right, cy - offsetX);
                    right.lineTo(boundingBox.right, cy + offsetX);
                    right.lineTo(cx + offsetY, cy + offsetX);
                    right.close();

                    Path down = new Path();
                    down.moveTo(cx, cy + start);
                    down.lineTo(cx - offsetX, cy + offsetY);
                    down.lineTo(cx - offsetX, boundingBox.bottom);
                    down.lineTo(cx + offsetX, boundingBox.bottom);
                    down.lineTo(cx + offsetX, cy + offsetY);
                    down.close();

                    Path left = new Path();
                    left.moveTo(cx - start, cy);
                    left.lineTo(cx - offsetY, cy - offsetX);
                    left.lineTo(boundingBox.left, cy - offsetX);
                    left.lineTo(boundingBox.left, cy + offsetX);
                    left.lineTo(cx - offsetY, cy + offsetX);
                    left.close();

                    paths = new Path[]{up, right, down, left};
                }

                float arrowSize = snappingSize * 1.45f * scale;
                float arrowDist = snappingSize * 4.9f * scale;
                float[] arrowX = {cx, cx + arrowDist, cx, cx - arrowDist};
                float[] arrowY = {cy - arrowDist, cy, cy + arrowDist, cy};
                int[] arrowDirs = {3, 0, 2, 1};

                for (int i = 0; i < 4; i++) {
                    boolean armPressed = i < states.length && states[i];
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(getGlassFillColor(alpha, armPressed));
                    canvas.drawPath(paths[i], paint);

                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(strokeWidth);
                    paint.setColor(getBorderColor(alpha, selected, armPressed));
                    canvas.drawPath(paths[i], paint);

                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(Color.argb(Math.round(alpha * (armPressed ? 0.98f : 0.72f)), 240, 246, 255));
                    drawArrow(canvas, paint, arrowX[i], arrowY[i], arrowSize, arrowDirs[i]);
                }
                break;
            }
            case RANGE_BUTTON: {
                Range range = getRange();
                float radius = snappingSize * 0.85f * scale;
                float elementSize = scroller.getElementSize();
                float minTextSize = snappingSize * 1.9f * scale;
                float scrollOffset = scroller.getScrollOffset();
                byte[] rangeIndex = scroller.getRangeIndex();
                Binding selectedBinding = scroller.getBinding();

                boolean wasPressed = false;
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(getGlassFillColor(alpha, false));
                canvas.drawRoundRect(boundingBox.left, boundingBox.top, boundingBox.right, boundingBox.bottom, radius, radius, paint);

                if (orientation == 0) {
                    float lineTop = boundingBox.top + strokeWidth * 0.5f;
                    float lineBottom = boundingBox.bottom - strokeWidth * 0.5f;
                    float startX = boundingBox.left;

                    if (paths == null) {
                        Path path = new Path();
                        path.addRoundRect(startX, boundingBox.top, boundingBox.right, boundingBox.bottom, radius, radius, Path.Direction.CW);
                        paths = new Path[]{path};
                    }

                    canvas.save();
                    canvas.clipPath(paths[0]);
                    startX -= scrollOffset % elementSize;

                    for (byte i = rangeIndex[0]; i < rangeIndex[1]; i++) {
                        int index = i % range.max;
                        boolean cellPressed = pressed && selectedBinding == getRangeBindingForIndex(range, index);

                        if (startX > boundingBox.left && startX < boundingBox.right && !cellPressed && !wasPressed) {
                            paint.setStyle(Paint.Style.STROKE);
                            paint.setStrokeWidth(Math.max(1f, strokeWidth * 0.65f));
                            paint.setColor(getInnerRimColor(alpha, false));
                            canvas.drawLine(startX, lineTop, startX, lineBottom, paint);
                        }
                        String text = getRangeTextForIndex(range, index);

                        if (startX < boundingBox.right && startX + elementSize > boundingBox.left) {
                            if (cellPressed) {
                                paint.setStyle(Paint.Style.FILL);
                                paint.setColor(getGlassFillColor(alpha, true));
                                canvas.drawRect(startX, lineTop, startX + elementSize, lineBottom, paint);
                            }

                            float textSize = Math.min(getTextSizeForWidth(paint, text, elementSize - strokeWidth * 2), minTextSize);
                            configureLabelPaint(paint, alpha, textSize);
                            canvas.drawText(text, startX + elementSize * 0.5f, (boundingBox.centerY() - ((paint.descent() + paint.ascent()) * 0.5f)), paint);
                            resetLabelPaint(paint);
                        }

                        startX += elementSize;
                        wasPressed = cellPressed;
                    }
                    canvas.restore();
                }
                else {
                    float lineLeft = boundingBox.left + strokeWidth * 0.5f;
                    float lineRight = boundingBox.right - strokeWidth * 0.5f;
                    float startY = boundingBox.top;

                    if (paths == null) {
                        Path path = new Path();
                        path.addRoundRect(boundingBox.left, startY, boundingBox.right, boundingBox.bottom, radius, radius, Path.Direction.CW);
                        paths = new Path[]{path};
                    }

                    canvas.save();
                    canvas.clipPath(paths[0]);
                    startY -= scrollOffset % elementSize;

                    for (byte i = rangeIndex[0]; i < rangeIndex[1]; i++) {
                        int index = i % range.max;
                        boolean cellPressed = pressed && selectedBinding == getRangeBindingForIndex(range, index);

                        if (startY > boundingBox.top && startY < boundingBox.bottom && !cellPressed && !wasPressed) {
                            paint.setStyle(Paint.Style.STROKE);
                            paint.setStrokeWidth(Math.max(1f, strokeWidth * 0.65f));
                            paint.setColor(getInnerRimColor(alpha, false));
                            canvas.drawLine(lineLeft, startY, lineRight, startY, paint);
                        }
                        String text = getRangeTextForIndex(range, index);

                        if (startY < boundingBox.bottom && startY + elementSize > boundingBox.top) {
                            if (cellPressed) {
                                paint.setStyle(Paint.Style.FILL);
                                paint.setColor(getGlassFillColor(alpha, true));
                                canvas.drawRect(lineLeft, startY, lineRight, startY + elementSize, paint);
                            }

                            float textSize = Math.min(getTextSizeForWidth(paint, text, boundingBox.width() - strokeWidth * 2), minTextSize);
                            configureLabelPaint(paint, alpha, textSize);
                            canvas.drawText(text, boundingBox.centerX(), startY + elementSize * 0.5f - ((paint.descent() + paint.ascent()) * 0.5f), paint);
                            resetLabelPaint(paint);
                        }

                        startY += elementSize;
                        wasPressed = cellPressed;
                    }
                    canvas.restore();
                }

                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(strokeWidth);
                paint.setColor(getBorderColor(alpha, selected, pressed));
                canvas.drawRoundRect(boundingBox.left, boundingBox.top, boundingBox.right, boundingBox.bottom, radius, radius, paint);
                break;
            }
            case STICK: {
                int cx = boundingBox.centerX();
                int cy = boundingBox.centerY();
                float outerRadius = boundingBox.height() * 0.5f;
                boolean stickActive = currentPosition != null;

                paint.setStyle(Paint.Style.FILL);
                paint.setColor(Color.argb(Math.round(alpha * 0.36f), 12, 17, 26));
                canvas.drawCircle(cx, cy, outerRadius, paint);

                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(1f, strokeWidth * 0.6f));
                paint.setColor(getInnerRimColor(alpha, false));
                canvas.drawCircle(cx, cy, outerRadius * 0.65f, paint);

                float dotRadius = Math.max(1.5f, snappingSize * 0.28f * scale);
                float dotDist = outerRadius * 0.84f;
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(Color.argb(Math.round(alpha * 0.38f), 220, 232, 255));
                canvas.drawCircle(cx, cy - dotDist, dotRadius, paint);
                canvas.drawCircle(cx + dotDist, cy, dotRadius, paint);
                canvas.drawCircle(cx, cy + dotDist, dotRadius, paint);
                canvas.drawCircle(cx - dotDist, cy, dotRadius, paint);

                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(strokeWidth);
                paint.setColor(getBorderColor(alpha, selected, stickActive));
                canvas.drawCircle(cx, cy, outerRadius, paint);

                float thumbstickX = stickActive ? currentPosition.x : cx;
                float thumbstickY = stickActive ? currentPosition.y : cy;

                if (stickActive) {
                    paint.setStrokeWidth(Math.max(1.5f, strokeWidth * 0.9f));
                    paint.setColor(Color.argb(Math.round(alpha * 0.35f), 100, 181, 246));
                    canvas.drawLine(cx, cy, thumbstickX, thumbstickY, paint);
                }

                float thumbRadius = snappingSize * 3.3f * scale;
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(Color.argb(Math.round(alpha * 0.42f), 0, 0, 0));
                canvas.drawCircle(thumbstickX, thumbstickY + snappingSize * 0.35f, thumbRadius, paint);

                paint.setColor(stickActive
                    ? Color.argb(Math.round(alpha * 0.78f), 41, 121, 255)
                    : Color.argb(Math.round(alpha * 0.68f), 32, 42, 58));
                canvas.drawCircle(thumbstickX, thumbstickY, thumbRadius, paint);

                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(1f, strokeWidth * 0.65f));
                paint.setColor(Color.argb(Math.round(alpha * 0.28f), 255, 255, 255));
                canvas.drawCircle(thumbstickX, thumbstickY, thumbRadius * 0.56f, paint);

                paint.setStrokeWidth(strokeWidth);
                paint.setColor(Color.argb(Math.min(255, Math.round(alpha * (stickActive ? 0.98f : 0.82f))), 235, 244, 255));
                canvas.drawCircle(thumbstickX, thumbstickY, thumbRadius, paint);
                break;
            }
            case TRACKPAD: {
                float radius = boundingBox.height() * 0.16f;
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(getGlassFillColor(alpha, false));
                canvas.drawRoundRect(boundingBox.left, boundingBox.top, boundingBox.right, boundingBox.bottom, radius, radius, paint);

                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(strokeWidth);
                paint.setColor(getBorderColor(alpha, selected, false));
                canvas.drawRoundRect(boundingBox.left, boundingBox.top, boundingBox.right, boundingBox.bottom, radius, radius, paint);

                float offset = strokeWidth * 2.6f;
                float innerRadius = Math.max(2f, radius * 0.75f);
                paint.setStrokeWidth(Math.max(1f, strokeWidth * 0.65f));
                paint.setColor(getInnerRimColor(alpha, false));
                canvas.drawRoundRect(boundingBox.left + offset, boundingBox.top + offset, boundingBox.right - offset, boundingBox.bottom - offset, innerRadius, innerRadius, paint);

                float dotR = Math.max(1.5f, snappingSize * 0.25f * scale);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(Color.argb(Math.round(alpha * 0.30f), 220, 232, 255));
                canvas.drawCircle(boundingBox.centerX(), boundingBox.centerY(), dotR, paint);
                break;
            }
            case RADIAL_MENU: {
                float startAngle = 0;
                float cx = boundingBox.centerX();
                float cy = boundingBox.centerY();
                float innerRadius = boundingBox.width() * 0.5f + snappingSize * 0.5f;
                float outerRadius = boundingBox.width() + snappingSize * scale;
                float radius = boundingBox.width() * 0.5f;

                if (paths == null) {
                    Path path0 = new Path();
                    Path path1 = new Path();
                    RectF outerOval = new RectF(cx - outerRadius, cy - outerRadius, cx + outerRadius, cy + outerRadius);
                    RectF innerOval = new RectF(cx - innerRadius, cy - innerRadius, cx + innerRadius, cy + innerRadius);
                    float outerMargin = (float)Math.toRadians(2);
                    float innerMargin = outerMargin * (outerRadius / innerRadius);

                    for (int i = 0; i <= bindings.length; i++) {
                        float t = (float)i / bindings.length;
                        float endAngle = (float)(t * Math.PI * 2 + Math.PI * 1.5f);

                        if (i > 0) {
                            path0.moveTo((float)(cx + Math.cos(startAngle + innerMargin) * innerRadius), (float)(cy + Math.sin(startAngle + innerMargin) * innerRadius));
                            path0.lineTo((float)(cx + Math.cos(startAngle + outerMargin) * outerRadius), (float)(cy + Math.sin(startAngle + outerMargin) * outerRadius));
                            path0.arcTo(outerOval, (float)Math.toDegrees(startAngle + outerMargin), (float)Math.toDegrees(endAngle - startAngle - outerMargin * 2));
                            path0.lineTo((float)(cx + Math.cos(endAngle - innerMargin) * innerRadius), (float)(cy + Math.sin(endAngle - innerMargin) * innerRadius));
                            path0.arcTo(innerOval, (float)Math.toDegrees(endAngle - innerMargin), (float)-Math.toDegrees(endAngle - startAngle - innerMargin * 2));

                            float middleAngle = (startAngle + endAngle) * 0.5f;
                            float endX = (float)(cx + Math.cos(middleAngle) * radius * 0.5f);
                            float endY = (float)(cy + Math.sin(middleAngle) * radius * 0.5f);
                            path1.moveTo(cx, cy);
                            path1.lineTo(endX, endY);
                            path1.addCircle(endX, endY, snappingSize * 0.4f, Path.Direction.CW);
                        }

                        startAngle = endAngle;
                    }

                    paths = new Path[]{path0, path1};
                }

                paint.setStyle(Paint.Style.FILL);
                paint.setColor(getGlassFillColor(alpha, false));
                canvas.drawCircle(cx, cy, radius, paint);

                if (propertyFlags.isSet(FLAG_VISIBLE)) {
                    float minTextSize = snappingSize * 1.9f * scale;
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(getGlassFillColor(alpha, false));
                    canvas.drawPath(paths[0], paint);

                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(strokeWidth);
                    paint.setColor(getBorderColor(alpha, selected, false));
                    paint.setStrokeCap(Paint.Cap.SQUARE);
                    canvas.drawPath(paths[0], paint);
                    paint.setStrokeCap(Paint.Cap.BUTT);

                    float touchAreaRadius = (outerRadius - innerRadius) * 0.5f * 1.25f;

                    for (int i = 0, j = 0; i <= bindings.length; i++) {
                        float t = (float)i / bindings.length;
                        float endAngle = (float)(t * Math.PI * 2 + Math.PI * 1.5f);

                        if (i > 0) {
                            float middleAngle = (startAngle + endAngle) * 0.5f;
                            float touchAreaCenter = (innerRadius + outerRadius) * 0.5f;
                            float touchAreaX = (short)(cx + Math.cos(middleAngle) * touchAreaCenter);
                            float touchAreaY = (short)(cy + Math.sin(middleAngle) * touchAreaCenter);

                            canvas.save();
                            canvas.translate(touchAreaX, touchAreaY);
                            float textAngle = (float)Math.toDegrees(middleAngle + Math.PI * 0.5f) % 360;
                            if (textAngle > 90 && textAngle <= 270) textAngle += 180;
                            canvas.rotate(textAngle);
                            String text = getBindingTextAt(j++);
                            float textSize = Math.min(getTextSizeForWidth(paint, text, touchAreaRadius * 2), minTextSize);
                            configureLabelPaint(paint, alpha, textSize);
                            canvas.drawText(text, 0, -((paint.descent() + paint.ascent()) * 0.5f), paint);
                            resetLabelPaint(paint);
                            canvas.restore();
                        }

                        startAngle = endAngle;
                    }

                    drawIcon(canvas, cx, cy, boundingBox.width() * 0.4f, boundingBox.width() * 0.4f, 17, false);
                }
                else {
                    paint.setStyle(Paint.Style.FILL_AND_STROKE);
                    paint.setColor(lightColor);
                    canvas.drawPath(paths[1], paint);
                }

                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(strokeWidth);
                paint.setColor(getBorderColor(alpha, selected, false));
                canvas.drawCircle(cx, cy, radius, paint);
                break;
            }
            case ACTION_BAR:
            case COLLAPSIBLE_BAR: {
                boolean collapsible = isActionBarCollapsible();
                boolean expanded = !collapsible || actionBarExpanded;
                int cellCount = getActionBarCellCount();
                int columns = getActionBarColumns();
                int rows = getActionBarRows();
                float cellWidth = boundingBox.width() / (float)columns;
                float cellHeight = boundingBox.height() / (float)rows;
                float slotGap = Math.max(1.5f, Math.min(cellWidth, cellHeight) * 0.055f);
                float inset = strokeWidth * 0.5f + slotGap;

                for (int i = 0; i < cellCount; i++) {
                    boolean opener = collapsible && i == 0;
                    if (!opener && !expanded) continue;

                    Rect cellRect = getActionBarCellRect(i);
                    float left = cellRect.left + inset;
                    float top = cellRect.top + inset;
                    float right = cellRect.right - inset;
                    float bottom = cellRect.bottom - inset;
                    float cellW = right - left;
                    float cellH = bottom - top;
                    float cellCx = (left + right) * 0.5f;
                    float cellCy = (top + bottom) * 0.5f;
                    float radius = Math.min(cellW, cellH) * 0.22f;
                    boolean cellPressed = pressed && i == actionBarPressedIndex;

                    boolean saved = false;
                    if (cellPressed) {
                        canvas.save();
                        canvas.scale(0.93f, 0.93f, cellCx, cellCy);
                        saved = true;
                    }

                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(getGlassFillColor(alpha, cellPressed));
                    canvas.drawRoundRect(left, top, right, bottom, radius, radius, paint);

                    if (opener) {
                        Bitmap openerBmp = !customIcon.isEmpty() ? inputControlsView.getCustomIcon(customIcon) : null;
                        if (openerBmp != null) {
                            Path clipPath = new Path();
                            clipPath.addRoundRect(left, top, right, bottom, radius, radius, Path.Direction.CW);
                            canvas.save();
                            canvas.clipPath(clipPath);
                            drawCustomIcon(canvas, cellCx, cellCy, cellW, cellH, openerBmp, cellPressed, false);
                            canvas.restore();
                        }
                        else if (iconId > 0) {
                            drawIcon(canvas, cellCx, cellCy, cellW, cellH, iconId, false);
                        }
                        else {
                            paint.setStyle(Paint.Style.FILL);
                            paint.setColor(getLabelColor(alpha));
                            float size = Math.min(cellW, cellH) * 0.34f;
                            int arrowDirection = actionBarExpanded ? (actionBarDirection ^ 1) : actionBarDirection;
                            drawArrow(canvas, paint, cellCx, cellCy, size, arrowDirection);
                        }
                    }
                    else {
                        int bindingIndex = collapsible ? i - 1 : i;
                        String cellCustom = getCellCustomIcon(bindingIndex);
                        Bitmap cellBmp = !cellCustom.isEmpty() ? inputControlsView.getCustomIcon(cellCustom) : null;
                        byte cellIcon = getCellIconId(bindingIndex);
                        if (cellBmp != null) {
                            Path clipPath = new Path();
                            clipPath.addRoundRect(left, top, right, bottom, radius, radius, Path.Direction.CW);
                            canvas.save();
                            canvas.clipPath(clipPath);
                            drawCustomIcon(canvas, cellCx, cellCy, cellW, cellH, cellBmp, cellPressed, false);
                            if (cellPressed) {
                                paint.setStyle(Paint.Style.FILL);
                                paint.setColor(Color.argb(Math.round(alpha * 0.25f), 120, 195, 255));
                                canvas.drawRoundRect(left, top, right, bottom, radius, radius, paint);
                            }
                            canvas.restore();
                        }
                        else if (cellIcon > 0) {
                            drawIcon(canvas, cellCx, cellCy, cellW, cellH, cellIcon, false);
                        }
                        else {
                            String label = getBindingTextAt(bindingIndex);
                            if (!label.isEmpty()) {
                                float textSize = Math.min(getTextSizeForWidth(paint, label, cellW - strokeWidth * 2.5f), cellH * 0.44f);
                                configureLabelPaint(paint, alpha, textSize);
                                canvas.drawText(label, cellCx, cellCy - (paint.descent() + paint.ascent()) * 0.5f, paint);
                                resetLabelPaint(paint);
                            }
                        }
                    }

                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(Math.max(1f, strokeWidth * 0.55f));
                    paint.setColor(getInnerRimColor(alpha, cellPressed));
                    float rimInset = strokeWidth * 1.0f;
                    canvas.drawRoundRect(left + rimInset, top + rimInset, right - rimInset, bottom - rimInset, Math.max(1f, radius - rimInset * 0.5f), Math.max(1f, radius - rimInset * 0.5f), paint);

                    paint.setStrokeWidth(strokeWidth);
                    paint.setColor(getBorderColor(alpha, selected, cellPressed));
                    canvas.drawRoundRect(left, top, right, bottom, radius, radius, paint);

                    if (saved) canvas.restore();
                }
                break;
            }
        }
    }

    private static void drawArrow(Canvas canvas, Paint paint, float cx, float cy, float size, int direction) {
        float half = size * 0.5f;
        Path path = new Path();

        switch (direction) {
            case 0:
                path.moveTo(cx - half * 0.6f, cy - half);
                path.lineTo(cx + half * 0.8f, cy);
                path.lineTo(cx - half * 0.6f, cy + half);
                break;
            case 1:
                path.moveTo(cx + half * 0.6f, cy - half);
                path.lineTo(cx - half * 0.8f, cy);
                path.lineTo(cx + half * 0.6f, cy + half);
                break;
            case 2:
                path.moveTo(cx - half, cy - half * 0.6f);
                path.lineTo(cx, cy + half * 0.8f);
                path.lineTo(cx + half, cy - half * 0.6f);
                break;
            default:
                path.moveTo(cx - half, cy + half * 0.6f);
                path.lineTo(cx, cy - half * 0.8f);
                path.lineTo(cx + half, cy + half * 0.6f);
                break;
        }

        path.close();
        canvas.drawPath(path, paint);
    }

    private void drawIcon(Canvas canvas, float cx, float cy, float width, float height, int iconId, boolean automargin) {
        Paint paint = inputControlsView.getPaint();
        Bitmap icon = inputControlsView.getIcon((byte)iconId);
        if (icon == null || icon.isRecycled()) return;
        paint.setColorFilter(inputControlsView.getLightColorFilter());
        float snappingSize = inputControlsView.getSnappingSize();
        int margin = automargin ? (int)(snappingSize * (shape == Shape.CIRCLE || shape == Shape.SQUARE ? 2.0f : 1.0f) * scale) : (int)(Math.min(width, height) * 0.16f);
        int halfSize = Math.max(1, (int)((Math.min(width, height) - margin) * 0.5f));

        Rect srcRect = new Rect(0, 0, icon.getWidth(), icon.getHeight());
        Rect dstRect = new Rect((int)(cx - halfSize), (int)(cy - halfSize), (int)(cx + halfSize), (int)(cy + halfSize));
        canvas.drawBitmap(icon, srcRect, dstRect, paint);
        paint.setColorFilter(null);
    }

    private void drawCustomIcon(Canvas canvas, float cx, float cy, float width, float height, Bitmap icon, boolean pressed, boolean isButtonShape) {
        if (icon == null || icon.isRecycled()) return;
        int bmpW = icon.getWidth();
        int bmpH = icon.getHeight();
        if (bmpW <= 0 || bmpH <= 0) return;

        float insetRatio = (isButtonShape && shape == Shape.CIRCLE) ? 0.10f : 0.06f;
        float availW = Math.max(2.0f, width * (1.0f - insetRatio * 2.0f));
        float availH = Math.max(2.0f, height * (1.0f - insetRatio * 2.0f));
        float scaleRatio = Math.min(availW / bmpW, availH / bmpH);
        float drawW = bmpW * scaleRatio;
        float drawH = bmpH * scaleRatio;

        Paint paint = inputControlsView.getPaint();
        int oldAlpha = paint.getAlpha();
        paint.setColorFilter(null);
        paint.setFilterBitmap(true);
        paint.setAlpha(Math.max(48, getEffectiveAlpha()));

        Rect srcRect = new Rect(0, 0, bmpW, bmpH);
        RectF dstRect = new RectF(cx - drawW * 0.5f, cy - drawH * 0.5f, cx + drawW * 0.5f, cy + drawH * 0.5f);
        canvas.drawBitmap(icon, srcRect, dstRect, paint);
        paint.setAlpha(oldAlpha);
    }

    public JSONObject toJSONObject() {
        try {
            JSONObject elementJSONObject = new JSONObject();
            elementJSONObject.put("type", type.name());
            elementJSONObject.put("shape", shape.name());

            JSONArray bindingsJSONArray = new JSONArray();
            for (Binding binding : bindings) bindingsJSONArray.put(binding.name());

            elementJSONObject.put("bindings", bindingsJSONArray);
            elementJSONObject.put("scale", Float.valueOf(scale));
            if (opacity < 1.0f) elementJSONObject.put("opacity", Float.valueOf(opacity));
            elementJSONObject.put("x", (float)x / inputControlsView.getMaxWidth());
            elementJSONObject.put("y", (float)y / inputControlsView.getMaxHeight());
            elementJSONObject.put("toggleSwitch", propertyFlags.isSet(FLAG_TOGGLE_SWITCH));
            elementJSONObject.put("text", text);
            elementJSONObject.put("iconId", iconId);
            if (!customIcon.isEmpty()) elementJSONObject.put("customIcon", customIcon);

            if (type == Type.RANGE_BUTTON && range != null) {
                elementJSONObject.put("range", range.name());
            }
            if ((type == Type.RANGE_BUTTON || type == Type.ACTION_BAR) && orientation != 0) elementJSONObject.put("orientation", orientation);
            if (isActionBarType()) {
                elementJSONObject.put("collapsible", actionBarCollapsible);
                elementJSONObject.put("direction", actionBarDirection);
                if (!isActionBarCollapsible()) elementJSONObject.put("rows", actionBarRows);

                boolean hasCellCustom = false;
                if (cellCustomIcons != null) {
                    for (String icon : cellCustomIcons) {
                        if (icon != null && !icon.isEmpty()) {
                            hasCellCustom = true;
                            break;
                        }
                    }
                }
                if (hasCellCustom) {
                    JSONArray cellIconsArray = new JSONArray();
                    for (int i = 0; i < bindings.length; i++) cellIconsArray.put(getCellCustomIcon(i));
                    elementJSONObject.put("cellCustomIcons", cellIconsArray);
                }

                boolean hasCellIconIds = false;
                if (cellIconIds != null) {
                    for (byte id : cellIconIds) {
                        if (id > 0) {
                            hasCellIconIds = true;
                            break;
                        }
                    }
                }
                if (hasCellIconIds) {
                    JSONArray cellIconIdsArray = new JSONArray();
                    for (int i = 0; i < bindings.length; i++) cellIconIdsArray.put(getCellIconId(i));
                    elementJSONObject.put("cellIconIds", cellIconIdsArray);
                }
            }
            if (propertyFlags.isSet(FLAG_MOUSE_MOVE_MODE)) elementJSONObject.put("mouseMoveMode", true);

            return elementJSONObject;
        }
        catch (JSONException e) {
            return null;
        }
    }

    public boolean containsPoint(float x, float y) {
        if (type == Type.RADIAL_MENU && propertyFlags.isSet(FLAG_VISIBLE)) {
            float outerRadius = boundingBox.width() + inputControlsView.getSnappingSize() * scale;
            return Mathf.distance(boundingBox.centerX(), boundingBox.centerY(), x, y) < outerRadius;
        }
        else if (isActionBarType() && isActionBarCollapsible()) {
            return getActionBarIndexAt(x, y) >= 0;
        }
        else return getBoundingBox().contains((int)(x + 0.5f), (int)(y + 0.5f));
    }

    private boolean isKeepButtonPressedAfterMinTime() {
        Binding binding = getBindingAt(0);
        return !propertyFlags.isSet(FLAG_TOGGLE_SWITCH) && (binding == Binding.GAMEPAD_BUTTON_L3 || binding == Binding.GAMEPAD_BUTTON_R3);
    }

    public int getActionBarIndexAt(float x, float y) {
        Rect boundingBox = getBoundingBox();
        if (!boundingBox.contains((int)(x + 0.5f), (int)(y + 0.5f))) return -1;

        int columns = getActionBarColumns();
        int rows = getActionBarRows();
        int cellCount = getActionBarCellCount();
        int column = (int)((x - boundingBox.left) / (boundingBox.width() / (float)columns));
        int row = (int)((y - boundingBox.top) / (boundingBox.height() / (float)rows));
        column = Math.max(0, Math.min(columns - 1, column));
        row = Math.max(0, Math.min(rows - 1, row));
        int index = row * columns + column;

        if (!isActionBarCollapsible()) return index < cellCount ? index : -1;

        if (actionBarDirection == 1 || actionBarDirection == 3) index = cellCount - 1 - index;
        if (!actionBarExpanded) return index == 0 ? 0 : -1;
        return index < cellCount ? index : -1;
    }

    private int getActionBarBindingIndex(int cellIndex) {
        int bindingIndex = isActionBarCollapsible() ? cellIndex - 1 : cellIndex;
        return bindingIndex >= 0 && bindingIndex < bindings.length ? bindingIndex : -1;
    }

    public boolean handleTouchDown(int pointerId, float x, float y) {
        if (currentPointerId == -1 && containsPoint(x, y)) {
            currentPointerId = pointerId;
            if (type == Type.BUTTON) {
                if (isKeepButtonPressedAfterMinTime()) touchTime = System.currentTimeMillis();
                if (!propertyFlags.isSet(FLAG_TOGGLE_SWITCH) || !propertyFlags.isSet(FLAG_SELECTED)) inputControlsView.handleInputEvent(bindings, true);
                if (propertyFlags.isSet(FLAG_MOUSE_MOVE_MODE)) inputControlsView.getTouchpadView().mouseMove(x, y, MotionEvent.ACTION_DOWN);

                propertyFlags.set(FLAG_PRESSED);
                inputControlsView.invalidate();
                return true;
            }
            else if (type == Type.RANGE_BUTTON) {
                scroller.handleTouchDown(x, y);
                propertyFlags.set(FLAG_PRESSED);
                inputControlsView.invalidate();
                return true;
            }
            else if (type == Type.MIDI_KEY) {
                WinHandler winHandler = inputControlsView.getXServer().getWinHandler();
                if (winHandler != null) {
                    byte note = (byte)(12 + MIDIHandler.parseNoteNumber(text));
                    winHandler.getMIDIhandler().sendShortMsg((byte) MIDIHandler.CMD_NOTE_ON, (byte)0, note, Byte.MAX_VALUE);
                    propertyFlags.set(FLAG_PRESSED);
                    inputControlsView.invalidate();
                }
                return true;
            }
            else if (type == Type.RADIAL_MENU) {
                if (propertyFlags.isSet(FLAG_VISIBLE)) {
                    if (Mathf.distance(boundingBox.centerX(), boundingBox.centerY(), x, y) < (boundingBox.width() * 0.5f)) {
                        propertyFlags.unset(FLAG_VISIBLE);
                    }
                }
                else propertyFlags.set(FLAG_VISIBLE);
                inputControlsView.invalidate();
                return true;
            }
            else if (isActionBarType()) {
                actionBarPressedIndex = getActionBarIndexAt(x, y);
                actionBarOpenerPressed = isActionBarCollapsible() && actionBarPressedIndex == 0;
                if (actionBarPressedIndex >= 0) {
                    int bindingIndex = getActionBarBindingIndex(actionBarPressedIndex);
                    if (bindingIndex >= 0) {
                        Binding binding = getBindingAt(bindingIndex);
                        if (binding != Binding.NONE) {
                            inputControlsView.handleInputEvent(binding, true);
                            states[bindingIndex] = true;
                        }
                    }
                    propertyFlags.set(FLAG_PRESSED);
                }
                inputControlsView.invalidate();
                return true;
            }
            else {
                if (type == Type.TRACKPAD) {
                    if (currentPosition == null) currentPosition = new PointF();
                    currentPosition.set(x, y);
                }
                return handleTouchMove(pointerId, x, y);
            }
        }
        else return false;
    }

    public boolean handleTouchMove(int pointerId, float x, float y) {
        if (pointerId == currentPointerId && (type == Type.D_PAD || type == Type.STICK || type == Type.TRACKPAD)) {
            float deltaX, deltaY;
            Rect boundingBox = getBoundingBox();
            float radius = boundingBox.width() * 0.5f;
            TouchpadView touchpadView =  inputControlsView.getTouchpadView();

            if (type == Type.TRACKPAD) {
                if (currentPosition == null) currentPosition = new PointF();
                float[] deltaPoint = touchpadView.computeDeltaPoint(currentPosition.x, currentPosition.y, x, y);
                deltaX = deltaPoint[0];
                deltaY = deltaPoint[1];
                currentPosition.set(x, y);
            }
            else {
                float localX = x - boundingBox.left;
                float localY = y - boundingBox.top;
                float offsetX = localX - radius;
                float offsetY = localY - radius;

                float distance = Mathf.lengthSq(radius - localX, radius - localY);
                if (distance > radius * radius) {
                    float angle = (float)Math.atan2(offsetY, offsetX);
                    offsetX = (float)(Math.cos(angle) * radius);
                    offsetY = (float)(Math.sin(angle) * radius);
                }

                deltaX = Mathf.clamp(offsetX / radius, -1, 1);
                deltaY = Mathf.clamp(offsetY / radius, -1, 1);
            }

            if (type == Type.STICK) {
                if (currentPosition == null) currentPosition = new PointF();
                currentPosition.x = boundingBox.left + deltaX * radius + radius;
                currentPosition.y = boundingBox.top + deltaY * radius + radius;
                final boolean[] states = {deltaY <= -STICK_DEAD_ZONE, deltaX >= STICK_DEAD_ZONE, deltaY >= STICK_DEAD_ZONE, deltaX <= -STICK_DEAD_ZONE};

                for (byte i = 0; i < 4; i++) {
                    float value = i == 1 || i == 3 ? deltaX : deltaY;
                    Binding binding = getBindingAt(i);
                    if (binding.isGamepad()) {
                        value = Mathf.clamp(Math.max(0, Math.abs(value) - 0.01f) * Mathf.sign(value) * STICK_SENSITIVITY, -1, 1);
                        inputControlsView.handleInputEvent(binding, true, value);
                        this.states[i] = true;
                    }
                    else {
                        boolean state = binding.isMouseMove() ? (states[i] || states[(i+2)%4]) : states[i];
                        inputControlsView.handleInputEvent(binding, state, value);
                        this.states[i] = state;
                    }
                }

                inputControlsView.invalidate();
            }
            else if (type == Type.TRACKPAD) {
                final boolean[] states = {deltaY <= -TRACKPAD_MIN_SPEED, deltaX >= TRACKPAD_MIN_SPEED, deltaY >= TRACKPAD_MIN_SPEED, deltaX <= -TRACKPAD_MIN_SPEED};
                int cursorDx = 0;
                int cursorDy = 0;

                for (byte i = 0; i < 4; i++) {
                    float value = (i == 1 || i == 3 ? deltaX : deltaY);
                    Binding binding = getBindingAt(i);
                    if (binding.isGamepad()) {
                        if (interpolator == null) interpolator = new CubicBezierInterpolator();
                        if (Math.abs(value) > TRACKPAD_ACCELERATION_THRESHOLD) value *= STICK_SENSITIVITY;
                        interpolator.set(0.075f, 0.95f, 0.45f, 0.95f);
                        float interpolatedValue = interpolator.getInterpolation(Math.min(1.0f, Math.abs(value / TRACKPAD_MAX_SPEED)));
                        inputControlsView.handleInputEvent(binding, true, Mathf.clamp(interpolatedValue * Mathf.sign(value), -1, 1));
                        this.states[i] = true;
                    }
                    else {
                        if (Math.abs(value) > TouchpadView.CURSOR_ACCELERATION_THRESHOLD) value *= TouchpadView.CURSOR_ACCELERATION;
                        if (binding == Binding.MOUSE_MOVE_LEFT || binding == Binding.MOUSE_MOVE_RIGHT) {
                            cursorDx = Mathf.roundPoint(value);
                        }
                        else if (binding == Binding.MOUSE_MOVE_UP || binding == Binding.MOUSE_MOVE_DOWN) {
                            cursorDy = Mathf.roundPoint(value);
                        }
                        else {
                            inputControlsView.handleInputEvent(binding, states[i], value);
                            this.states[i] = states[i];
                        }
                    }
                }

                if (cursorDx != 0 || cursorDy != 0) inputControlsView.getXServer().injectPointerMoveDelta(cursorDx, cursorDy);
            }
            else {
                final boolean[] states = {deltaY <= -DPAD_DEAD_ZONE, deltaX >= DPAD_DEAD_ZONE, deltaY >= DPAD_DEAD_ZONE, deltaX <= -DPAD_DEAD_ZONE};

                for (byte i = 0; i < 4; i++) {
                    float value = i == 1 || i == 3 ? deltaX : deltaY;
                    Binding binding = getBindingAt(i);
                    boolean state = binding.isMouseMove() ? (states[i] || states[(i+2)%4]) : states[i];
                    inputControlsView.handleInputEvent(binding, state, value);
                    this.states[i] = state;
                }
                inputControlsView.invalidate();
            }

            return true;
        }
        else if (pointerId == currentPointerId && type == Type.RANGE_BUTTON) {
            scroller.handleTouchMove(x, y);
            if (scroller.isScrolling()) {
                propertyFlags.unset(FLAG_PRESSED);
                inputControlsView.invalidate();
            }
            return true;
        }
        else if (pointerId == currentPointerId && type == Type.BUTTON && propertyFlags.isSet(FLAG_MOUSE_MOVE_MODE)) {
            inputControlsView.getTouchpadView().mouseMove(x, y, MotionEvent.ACTION_MOVE);
            return true;
        }
        else if (pointerId == currentPointerId && isActionBarType()) {
            int index = getActionBarIndexAt(x, y);

            // While the bar is open, sliding from the opener onto a button must cancel the
            // opener press. While it is collapsed, a small finger drift must not cancel the tap.
            if (actionBarOpenerPressed && actionBarExpanded && index != 0) actionBarOpenerPressed = false;

            if (index != actionBarPressedIndex) {
                int oldBindingIndex = getActionBarBindingIndex(actionBarPressedIndex);
                if (oldBindingIndex >= 0 && states[oldBindingIndex]) {
                    inputControlsView.handleInputEvent(getBindingAt(oldBindingIndex), false);
                    states[oldBindingIndex] = false;
                }
                actionBarPressedIndex = index;
                propertyFlags.set(FLAG_PRESSED, index >= 0 || (actionBarOpenerPressed && !actionBarExpanded));
                int bindingIndex = getActionBarBindingIndex(index);
                if (bindingIndex >= 0) {
                    Binding binding = getBindingAt(bindingIndex);
                    if (binding != Binding.NONE) {
                        inputControlsView.handleInputEvent(binding, true);
                        states[bindingIndex] = true;
                    }
                }
                inputControlsView.invalidate();
            }
            return true;
        }
        else return false;
    }

    public boolean handleTouchUp(int pointerId, float x, float y) {
        if (pointerId == currentPointerId) {
            if (type == Type.BUTTON) {
                boolean selected = propertyFlags.isSet(FLAG_SELECTED);
                if (isKeepButtonPressedAfterMinTime() && touchTime != null) {
                    selected = (System.currentTimeMillis() - (long)touchTime) > BUTTON_MIN_TIME_TO_KEEP_PRESSED;
                    if (!selected) inputControlsView.handleInputEvent(bindings, false);
                    propertyFlags.set(FLAG_SELECTED, selected);
                    touchTime = null;
                }
                else if (!propertyFlags.isSet(FLAG_TOGGLE_SWITCH) || propertyFlags.isSet(FLAG_SELECTED)) {
                    inputControlsView.handleInputEvent(bindings, false);
                }

                if (propertyFlags.isSet(FLAG_TOGGLE_SWITCH)) propertyFlags.set(FLAG_SELECTED, !selected);
                if (propertyFlags.isSet(FLAG_MOUSE_MOVE_MODE)) inputControlsView.getTouchpadView().mouseMove(0, 0, MotionEvent.ACTION_UP);

                propertyFlags.unset(FLAG_PRESSED);
                inputControlsView.invalidate();
            }
            else if (type == Type.MIDI_KEY) {
                WinHandler winHandler = inputControlsView.getXServer().getWinHandler();
                if (winHandler != null) {
                    byte note = (byte)(12 + MIDIHandler.parseNoteNumber(text));
                    winHandler.getMIDIhandler().sendShortMsg((byte) MIDIHandler.CMD_NOTE_OFF, (byte)0, note, Byte.MAX_VALUE);
                    propertyFlags.unset(FLAG_PRESSED);
                    inputControlsView.invalidate();
                }
            }
            else if (type == Type.RADIAL_MENU) {
                if (propertyFlags.isSet(FLAG_VISIBLE)) handleRadialMenuClick(x, y);
                inputControlsView.invalidate();
            }
            else if (isActionBarType()) {
                int bindingIndex = getActionBarBindingIndex(actionBarPressedIndex);
                if (bindingIndex >= 0 && states[bindingIndex]) {
                    inputControlsView.handleInputEvent(getBindingAt(bindingIndex), false);
                    states[bindingIndex] = false;
                }
                if (actionBarOpenerPressed) {
                    actionBarExpanded = !actionBarExpanded;
                    actionBarOpenerPressed = false;
                }
                actionBarPressedIndex = -1;
                propertyFlags.unset(FLAG_PRESSED);
                inputControlsView.invalidate();
            }
            else if (type == Type.RANGE_BUTTON || type == Type.D_PAD || type == Type.STICK || type == Type.TRACKPAD) {
                for (byte i = 0; i < states.length; i++) {
                    if (states[i]) inputControlsView.handleInputEvent(getBindingAt(i), false);
                    states[i] = false;
                }

                if (type == Type.RANGE_BUTTON) {
                    scroller.handleTouchUp();
                    propertyFlags.unset(FLAG_PRESSED);
                    inputControlsView.invalidate();
                }
                else if (type == Type.STICK || type == Type.D_PAD) {
                    inputControlsView.invalidate();
                }

                if (currentPosition != null) currentPosition = null;
            }
            currentPointerId = -1;
            return true;
        }
        return false;
    }

    private void handleRadialMenuClick(float x, float y) {
        int snappingSize = inputControlsView.getSnappingSize();
        float cx = boundingBox.centerX();
        float cy = boundingBox.centerY();
        float innerRadius = boundingBox.width() * 0.5f + snappingSize * 0.5f;
        float outerRadius = boundingBox.width() + snappingSize * scale;
        float startAngle = 0;
        Binding clickedBinding = Binding.NONE;

        for (int i = 0, j = 0; i <= bindings.length; i++) {
            float t = (float)i / bindings.length;
            float endAngle = (float)(t * Math.PI * 2 + Math.PI * 1.5f);

            if (i > 0) {
                float middleAngle = (startAngle + endAngle) * 0.5f;
                float touchAreaCenter = (innerRadius + outerRadius) * 0.5f;
                float touchAreaX = (short)(cx + Math.cos(middleAngle) * touchAreaCenter);
                float touchAreaY = (short)(cy + Math.sin(middleAngle) * touchAreaCenter);

                float lineAx = (float)(cx + Math.cos(startAngle) * touchAreaCenter);
                float lineAy = (float)(cy + Math.sin(startAngle) * touchAreaCenter);
                float lineBx = (float)(cx + Math.cos(endAngle) * touchAreaCenter);
                float lineBy = (float)(cy + Math.sin(endAngle) * touchAreaCenter);

                if (Mathf.distance(touchAreaX, touchAreaY, x, y) <= Mathf.distance(lineAx, lineAy, lineBx, lineBy) * 0.5f &&
                    Mathf.distance(cx, cy, x, y) > innerRadius &&
                    Mathf.distance(cx, cy, x, y) <= outerRadius) {
                    clickedBinding = bindings[j];
                    break;
                }
                j++;
            }

            startAngle = endAngle;
        }

        if (clickedBinding != Binding.NONE) {
            propertyFlags.unset(FLAG_VISIBLE);
            final Binding finalBinding = clickedBinding;
            inputControlsView.handleInputEvent(finalBinding, true);
            inputControlsView.postDelayed(() -> inputControlsView.handleInputEvent(finalBinding, false), 30);
        }
    }

    public int getLightColor() {
        float opacity = inputControlsView.isEditMode() ? Math.max(0.15f, this.opacity) : this.opacity;
        return Color.argb((int)(opacity * inputControlsView.getOverlayOpacity() * 255), 255, 255, 255);
    }

    public int getDarkColor() {
        float opacity = inputControlsView.isEditMode() ? Math.max(0.15f, this.opacity) : this.opacity;
        return Color.argb((int)(opacity * inputControlsView.getOverlayOpacity() * 255), 0, 0, 0);
    }

    public int getHighlightColor() {
        return Color.argb((int)(inputControlsView.getOverlayOpacity() * 255), 2, 119, 189);
    }
}
