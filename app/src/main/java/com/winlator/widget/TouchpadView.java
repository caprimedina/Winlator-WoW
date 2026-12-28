package com.winlator.widget;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import com.winlator.core.AppUtils;
import com.winlator.math.Mathf;
import com.winlator.math.XForm;
import com.winlator.renderer.ViewTransformation;
import com.winlator.winhandler.MouseEventFlags;
import com.winlator.winhandler.WinHandler;
import com.winlator.xserver.Pointer;
import com.winlator.xserver.XServer;

public class TouchpadView extends View implements View.OnCapturedPointerListener {
    // Android asigna pointer ids entre 0 y 31; indexamos por pointerId para no perder dedos si el id es >= 4.
    private static final byte MAX_FINGERS = 32;
    private static final int FOUR_FINGERS_TAP_COUNT = 4;
    private static final short MAX_TWO_FINGERS_SCROLL_DISTANCE = 350;
    public static final byte MAX_TAP_TRAVEL_DISTANCE = 10;
    public static final short MAX_TAP_MILLISECONDS = 200;
    public static final float CURSOR_ACCELERATION = 1.5f;
    public static final byte CURSOR_ACCELERATION_THRESHOLD = 6;
    private static final float MOUSELOOK_SCALE = 1.4f;
    private static final float MOUSELOOK_SMOOTHING = 0.9f;
    private static final float MAX_MOUSELOOK_STEP = 90.0f;
    private static final int MAX_RAW_PIXEL_JUMP = 250;
    private static final long MOUSELOOK_INITIAL_SETTLE_MS = 12L;
    private static final long MOUSELOOK_WARMUP_MS = 28L;
    private static final long MOUSELOOK_PAUSE_RESET_MS = 120L;
    private static final long MOUSELOOK_SEND_INTERVAL_MS = 8L;
    // Cada cuánto verificamos que el dedo que sostiene el drag-mouselook siga realmente pulsado.
    private static final long MOUSELOOK_WATCHDOG_INTERVAL_MS = 120L;
    // Margen para que el juego registre un clic antes de soltar el botón.
    private static final long TAP_RELEASE_DELAY_MS = 30L;
    private static final long TAP_PRESS_DELAY_MS = 15L;
    private static final long DOUBLE_TAP_TIMEOUT_MS = 230L;
    private static final float DOUBLE_TAP_MAX_DISTANCE = 80.0f;
    private Runnable pendingSingleTap = null;
    private final Finger[] fingers = new Finger[MAX_FINGERS];
    private byte numFingers = 0;
    private float sensitivity = 1.0f;
    private Finger mouseMoveFinger = null;
    private boolean pointerButtonLeftEnabled = true;
    private boolean pointerButtonRightEnabled = true;
    private boolean moveCursorToTouchpoint = false;
    private Finger fingerPointerButtonLeft;
    private Finger fingerPointerButtonRight;
    // Token por botón: una liberación diferida solo suelta el botón si nadie lo volvió a pulsar después.
    // Evita que el release de un tap suelte el clic derecho que está sosteniendo el drag-mouselook.
    private int leftButtonToken = 0;
    private int rightButtonToken = 0;
    // Generación de clics diferidos: se invalida al cancelar el gesto o entrar en drag-mouselook.
    private int clickGeneration = 0;
    private float scrollAccumY = 0;
    private float accumDx = 0f;
    private float accumDy = 0f;
    private float smoothDx = 0f;
    private float smoothDy = 0f;
    private long lastMouseSendTime = 0L;
    private long lastTapTime = 0L;
    private int lastTapX = 0;
    private int lastTapY = 0;
    private boolean scrolling = false;
    private boolean dragMouselookEnabled = false;
    private boolean dragMouselookActive = false;
    private Finger dragMouselookFinger = null;
    private final Runnable mouselookWatchdog = new Runnable() {
        @Override
        public void run() {
            if (!dragMouselookActive) return;
            if (!isAttachedToWindow() || !isEnabled() || !isTrackedFinger(dragMouselookFinger)) {
                releaseDragMouselookButton();
                return;
            }
            postDelayed(this, MOUSELOOK_WATCHDOG_INTERVAL_MS);
        }
    };
    private final XServer xServer;
    private Runnable fourFingersTapCallback;
    private final float[] xform = XForm.getInstance();

    public TouchpadView(Context context, XServer xServer, boolean capturePointerOnExternalMouse) {
        super(context);
        this.xServer = xServer;
        setLayoutParams(new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setBackground(createTransparentBackground());
        setClickable(true);
        setFocusable(true);
        setFocusableInTouchMode(capturePointerOnExternalMouse);
        updateXform(AppUtils.getScreenWidth(), AppUtils.getScreenHeight(), xServer.screenInfo.width, xServer.screenInfo.height);

        if (capturePointerOnExternalMouse) {
            setOnCapturedPointerListener(this);
            setOnClickListener(view -> {
                if (requestFocus()) requestPointerCapture();
            });
        }
    }

    private static StateListDrawable createTransparentBackground() {
        StateListDrawable stateListDrawable = new StateListDrawable();
        ColorDrawable focusedDrawable = new ColorDrawable(Color.TRANSPARENT);
        ColorDrawable defaultDrawable = new ColorDrawable(Color.TRANSPARENT);

        stateListDrawable.addState(new int[]{android.R.attr.state_focused}, focusedDrawable);
        stateListDrawable.addState(new int[0], defaultDrawable);
        return stateListDrawable;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        updateXform(w, h, xServer.screenInfo.width, xServer.screenInfo.height);
    }

    private void updateXform(int outerWidth, int outerHeight, int innerWidth, int innerHeight) {
        ViewTransformation viewTransformation = new ViewTransformation();
        viewTransformation.update(outerWidth, outerHeight, innerWidth, innerHeight);

        float invAspect = 1.0f / viewTransformation.aspect;
        if (!xServer.getRenderer().isFullscreen()) {
            XForm.makeTranslation(xform, -viewTransformation.viewOffsetX, -viewTransformation.viewOffsetY);
            XForm.scale(xform, invAspect, invAspect);
        }
        else XForm.makeScale(xform, invAspect, invAspect);
    }

    private class Finger {
        private final int pointerId;
        private int x;
        private int y;
        private final int startX;
        private final int startY;
        private int lastX;
        private int lastY;
        private float carryX = 0;
        private float carryY = 0;
        private final long touchTime;

        public Finger(int pointerId, float x, float y) {
            this.pointerId = pointerId;
            float[] transformedPoint = XForm.transformPoint(xform, x, y);
            this.x = this.startX = this.lastX = (int)transformedPoint[0];
            this.y = this.startY = this.lastY = (int)transformedPoint[1];
            touchTime = System.currentTimeMillis();
        }

        public void update(float x, float y) {
            float[] transformedPoint = XForm.transformPoint(xform, x, y);
            int newX = (int)transformedPoint[0];
            int newY = (int)transformedPoint[1];
            if (Math.abs(newX - this.x) > 300 || Math.abs(newY - this.y) > 300) {
                lastX = newX;
                lastY = newY;
            }
            else {
                lastX = this.x;
                lastY = this.y;
            }
            this.x = newX;
            this.y = newY;
        }

        private int deltaX() {
            float dx = (x - lastX) * sensitivity;
            if (Math.abs(dx) > CURSOR_ACCELERATION_THRESHOLD) {
                dx *= CURSOR_ACCELERATION;
            }
            carryX += dx;
            int delta = Mathf.roundPoint(carryX);
            carryX -= delta;
            return delta;
        }

        private int deltaY() {
            float dy = (y - lastY) * sensitivity;
            if (Math.abs(dy) > CURSOR_ACCELERATION_THRESHOLD) {
                dy *= CURSOR_ACCELERATION;
            }
            carryY += dy;
            int delta = Mathf.roundPoint(carryY);
            carryY -= delta;
            return delta;
        }

        private boolean isTap() {
            return (System.currentTimeMillis() - touchTime) < MAX_TAP_MILLISECONDS && travelDistance() < MAX_TAP_TRAVEL_DISTANCE;
        }

        private float travelDistance() {
            return (float)Math.hypot(x - startX, y - startY);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int actionIndex = event.getActionIndex();
        int pointerId = event.getPointerId(actionIndex);
        int actionMasked = event.getActionMasked();

        if (actionMasked == MotionEvent.ACTION_CANCEL) {
            releaseAllTouchState();
            return true;
        }
        if (pointerId >= MAX_FINGERS && actionMasked != MotionEvent.ACTION_MOVE) return true;

        switch (actionMasked) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN:
                if (event.isFromSource(InputDevice.SOURCE_MOUSE)) return true;
                releaseDragMouselookButton();
                if (actionMasked == MotionEvent.ACTION_DOWN && event.getPointerCount() == 1) {
                    dropAllTrackedFingers();
                    resetMouselookAccumulators();
                    lastMouseSendTime = 0L;
                }
                scrollAccumY = 0;
                scrolling = false;
                // Si el pointerId choca con un dedo viejo que quedó colgado, lo descartamos antes de reemplazarlo.
                if (fingers[pointerId] != null) dropStaleFinger(fingers[pointerId]);
                fingers[pointerId] = new Finger(pointerId, event.getX(actionIndex), event.getY(actionIndex));
                numFingers++;
                break;
            case MotionEvent.ACTION_MOVE:
                if (event.isFromSource(InputDevice.SOURCE_MOUSE)) {
                    float[] transformedPoint = XForm.transformPoint(xform, event.getX(), event.getY());
                    if (isEnabled()) xServer.injectPointerMove((int)transformedPoint[0], (int)transformedPoint[1]);
                }
                else {
                    for (byte i = 0; i < MAX_FINGERS; i++) {
                        if (fingers[i] != null) {
                            int pointerIndex = event.findPointerIndex(i);
                            if (pointerIndex >= 0) {
                                if (moveCursorToTouchpoint && (System.currentTimeMillis() - fingers[i].touchTime) < MOUSELOOK_INITIAL_SETTLE_MS) {
                                    fingers[i].update(event.getX(pointerIndex), event.getY(pointerIndex));
                                    fingers[i].lastX = fingers[i].x;
                                    fingers[i].lastY = fingers[i].y;
                                    continue;
                                }
                                int historySize = event.getHistorySize();
                                for (int h = 0; h < historySize; h++) {
                                    fingers[i].update(event.getHistoricalX(pointerIndex, h), event.getHistoricalY(pointerIndex, h));
                                    handleFingerMove(fingers[i]);
                                }
                                fingers[i].update(event.getX(pointerIndex), event.getY(pointerIndex));
                                handleFingerMove(fingers[i]);
                            }
                            else {
                                // El dedo desapareció del evento sin ACTION_UP: lo tratamos como levantado
                                // (libera drag-mouselook y botones asociados sin sintetizar taps).
                                dropStaleFinger(fingers[i]);
                            }
                        }
                    }
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
                if (fingers[pointerId] != null) {
                    Finger finger = fingers[pointerId];
                    finger.update(event.getX(actionIndex), event.getY(actionIndex));
                    if (actionMasked == MotionEvent.ACTION_UP) handleFingerMove(finger);
                    handleFingerUp(finger);
                    if (fingers[pointerId] == finger) {
                        fingers[pointerId] = null;
                        numFingers--;
                    }
                }
                break;
        }

        return true;
    }

    private void handleFingerUp(Finger finger1) {
        boolean draggedLook = finger1 == dragMouselookFinger || dragMouselookActive;
        // Si el drag-mouselook sigue activo al levantarse un dedo, soltamos SIEMPRE el botón derecho.
        if (dragMouselookActive) releaseDragMouselookButton();

        if (!draggedLook) {
            switch (numFingers) {
                case 1:
                    if (finger1.isTap()) {
                        long now = System.currentTimeMillis();
                        boolean canDoubleTapRightClick = moveCursorToTouchpoint;
                        boolean isDoubleTap = canDoubleTapRightClick && lastTapTime > 0 &&
                                              (now - lastTapTime) <= DOUBLE_TAP_TIMEOUT_MS &&
                                              Math.hypot(finger1.x - lastTapX, finger1.y - lastTapY) <= DOUBLE_TAP_MAX_DISTANCE;
                        if (isDoubleTap) {
                            cancelPendingSingleTap();
                            lastTapTime = 0L;
                            if (moveCursorToTouchpoint && !xServer.pointer.isButtonPressed(Pointer.Button.BUTTON_RIGHT)) {
                                xServer.injectPointerMove(finger1.x, finger1.y);
                            }
                            triggerRightClick(xServer.isRelativeMouseMovement() && moveCursorToTouchpoint);
                            break;
                        }

                        lastTapTime = now;
                        lastTapX = finger1.x;
                        lastTapY = finger1.y;

                        if (moveCursorToTouchpoint) {
                            boolean buttonAlreadyPressed = xServer.pointer.isButtonPressed(Pointer.Button.BUTTON_LEFT) ||
                                                           xServer.pointer.isButtonPressed(Pointer.Button.BUTTON_RIGHT);
                            if (!buttonAlreadyPressed) {
                                final int tapX = finger1.x;
                                final int tapY = finger1.y;
                                cancelPendingSingleTap();
                                pendingSingleTap = () -> {
                                    pendingSingleTap = null;
                                    if (!isAttachedToWindow() || !isEnabled() || dragMouselookActive) return;
                                    boolean pressedNow = xServer.pointer.isButtonPressed(Pointer.Button.BUTTON_LEFT) ||
                                                         xServer.pointer.isButtonPressed(Pointer.Button.BUTTON_RIGHT);
                                    if (pressedNow) return;
                                    xServer.injectPointerMove(tapX, tapY);
                                    if (xServer.isRelativeMouseMovement()) {
                                        tapClickAtTouchpoint(Pointer.Button.BUTTON_LEFT, true);
                                    }
                                    else {
                                        final int token = ++leftButtonToken;
                                        xServer.injectPointerButtonPress(Pointer.Button.BUTTON_LEFT);
                                        postDelayed(() -> releaseTimedButton(Pointer.Button.BUTTON_LEFT, token), TAP_RELEASE_DELAY_MS);
                                    }
                                };
                                postDelayed(pendingSingleTap, DOUBLE_TAP_TIMEOUT_MS);
                                break;
                            }
                        }
                        pressPointerButtonLeft(finger1);
                    }
                    else {
                        cancelPendingSingleTap();
                        lastTapTime = 0L;
                    }
                    break;
                case 2:
                    cancelPendingSingleTap();
                    lastTapTime = 0L;
                    Finger finger2 = findSecondFinger(finger1);
                    if (finger2 != null && finger1.isTap()) pressPointerButtonRight(finger1);
                    break;
                case 4:
                    cancelPendingSingleTap();
                    lastTapTime = 0L;
                    if (fourFingersTapCallback != null) {
                        int tapCount = 0;
                        boolean allTaps = true;
                        for (byte i = 0; i < MAX_FINGERS; i++) {
                            if (fingers[i] != null) {
                                tapCount++;
                                if (!fingers[i].isTap()) allTaps = false;
                            }
                        }
                        if (allTaps && tapCount == FOUR_FINGERS_TAP_COUNT) fourFingersTapCallback.run();
                    }
                    break;
            }
        }
        else {
            cancelPendingSingleTap();
            lastTapTime = 0L;
        }

        releasePointerButtonLeft(finger1);
        releasePointerButtonRight(finger1);
    }

    private void cancelPendingSingleTap() {
        clickGeneration++;
        if (pendingSingleTap != null) {
            removeCallbacks(pendingSingleTap);
            pendingSingleTap = null;
        }
    }

    public void releaseDragMouselookButton() {
        if (!dragMouselookActive) return;
        dragMouselookActive = false;
        dragMouselookFinger = null;
        removeCallbacks(mouselookWatchdog);
        resetMouselookAccumulators();
        lastMouseSendTime = System.currentTimeMillis() + 50L;
        // Invalida cualquier liberación diferida anterior para que no suelte este botón antes de tiempo.
        rightButtonToken++;
        xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_RIGHT);
    }

    private void resetMouselookAccumulators() {
        accumDx = 0f;
        accumDy = 0f;
        smoothDx = 0f;
        smoothDy = 0f;
    }

    private void injectRelativeMove(int dx, int dy) {
        if (dx == 0 && dy == 0) return;
        if (xServer.isRelativeMouseMovement()) {
            xServer.getWinHandler().mouseEvent(MouseEventFlags.MOVE, dx, dy, 0);
        }
        else xServer.injectPointerMoveDelta(dx, dy);
    }

    private boolean isTrackedFinger(Finger finger) {
        if (finger == null) return false;
        for (byte i = 0; i < MAX_FINGERS; i++) {
            if (fingers[i] == finger) return true;
        }
        return false;
    }

    // Suelta un botón solo si sigue siendo la pulsación que programó esta liberación diferida.
    private void releaseTimedButton(Pointer.Button button, int token) {
        int currentToken = button == Pointer.Button.BUTTON_LEFT ? leftButtonToken : rightButtonToken;
        if (token != currentToken) return;
        if (xServer.pointer.isButtonPressed(button)) xServer.injectPointerButtonRelease(button);
    }

    private void dropStaleFinger(Finger finger) {
        if (finger == null) return;
        if (finger == dragMouselookFinger) releaseDragMouselookButton();
        releasePointerButtonLeft(finger);
        releasePointerButtonRight(finger);
        for (byte i = 0; i < MAX_FINGERS; i++) {
            if (fingers[i] == finger) {
                fingers[i] = null;
                if (numFingers > 0) numFingers--;
            }
        }
    }

    private void dropAllTrackedFingers() {
        for (byte i = 0; i < MAX_FINGERS; i++) {
            Finger finger = fingers[i];
            if (finger != null) {
                releasePointerButtonLeft(finger);
                releasePointerButtonRight(finger);
                fingers[i] = null;
            }
        }
        numFingers = 0;
        scrolling = false;
        scrollAccumY = 0;
    }

    // Suelta de inmediato todo lo que el touchpad tenga pulsado (botones, drag-mouselook, taps pendientes).
    private void releaseAllTouchState() {
        if (fingers == null) return;
        cancelPendingSingleTap();
        lastTapTime = 0L;
        mouseMoveFinger = null;
        releaseDragMouselookButton();
        for (byte i = 0; i < MAX_FINGERS; i++) fingers[i] = null;
        numFingers = 0;
        scrolling = false;
        scrollAccumY = 0;
        resetMouselookAccumulators();

        if (fingerPointerButtonLeft != null) {
            fingerPointerButtonLeft = null;
            leftButtonToken++;
            if (xServer.pointer.isButtonPressed(Pointer.Button.BUTTON_LEFT)) {
                xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_LEFT);
            }
        }
        if (fingerPointerButtonRight != null) {
            fingerPointerButtonRight = null;
            rightButtonToken++;
            if (xServer.pointer.isButtonPressed(Pointer.Button.BUTTON_RIGHT)) {
                xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_RIGHT);
            }
        }
    }

    /**
     * Protección contra clics "pegados": InputControlsView consume algunos toques (barra de acción,
     * joystick, botones en pantalla) sin reenviarlos a TouchpadView. Este método reconcilia el estado
     * del touchpad con el evento real para detectar dedos que se levantaron sin que llegara su ACTION_UP
     * y soltar de inmediato el botón derecho del drag-mouselook.
     */
    public void reconcilePointers(MotionEvent event) {
        if (fingers == null || event == null) return;
        int actionMasked = event.getActionMasked();

        if (actionMasked == MotionEvent.ACTION_CANCEL) {
            releaseAllTouchState();
            return;
        }

        if (actionMasked == MotionEvent.ACTION_DOWN) {
            // Un ACTION_DOWN siempre inicia un gesto nuevo: cualquier dedo que creamos tener pulsado ya no existe.
            if (dragMouselookActive) releaseDragMouselookButton();
            if (numFingers > 0) {
                cancelPendingSingleTap();
                lastTapTime = 0L;
                dropAllTrackedFingers();
                resetMouselookAccumulators();
            }
            return;
        }

        if (actionMasked == MotionEvent.ACTION_POINTER_DOWN) {
            int downPointerId = event.getPointerId(event.getActionIndex());
            // El id se está pulsando justo ahora: si lo teníamos ocupado por un dedo obsoleto, lo descartamos.
            if (downPointerId >= 0 && downPointerId < MAX_FINGERS && fingers[downPointerId] != null) {
                dropStaleFinger(fingers[downPointerId]);
            }
        }

        for (byte i = 0; i < MAX_FINGERS; i++) {
            Finger finger = fingers[i];
            if (finger != null && event.findPointerIndex(i) < 0) dropStaleFinger(finger);
        }

        if (dragMouselookActive && !isTrackedFinger(dragMouselookFinger)) releaseDragMouselookButton();
    }

    private void tapClickAtTouchpoint(final Pointer.Button button, final boolean requireLeftEnabled) {
        final int generation = clickGeneration;
        postDelayed(() -> {
            if (generation != clickGeneration) return;
            if (!isAttachedToWindow() || !isEnabled()) return;
            if (button == Pointer.Button.BUTTON_LEFT && requireLeftEnabled && !pointerButtonLeftEnabled) return;
            if (button == Pointer.Button.BUTTON_RIGHT && dragMouselookActive) return;
            if (xServer.pointer.isButtonPressed(button)) return;
            final int token = button == Pointer.Button.BUTTON_LEFT ? ++leftButtonToken : ++rightButtonToken;
            xServer.injectPointerButtonPress(button);
            postDelayed(() -> releaseTimedButton(button, token), TAP_RELEASE_DELAY_MS);
        }, TAP_PRESS_DELAY_MS);
    }

    private void triggerRightClick(boolean delayForRelativeSync) {
        if (!isEnabled()) return;
        if (delayForRelativeSync) {
            tapClickAtTouchpoint(Pointer.Button.BUTTON_RIGHT, false);
        }
        else if (!dragMouselookActive && !xServer.pointer.isButtonPressed(Pointer.Button.BUTTON_RIGHT)) {
            final int token = ++rightButtonToken;
            xServer.injectPointerButtonPress(Pointer.Button.BUTTON_RIGHT);
            postDelayed(() -> releaseTimedButton(Pointer.Button.BUTTON_RIGHT, token), TAP_RELEASE_DELAY_MS);
        }
    }

    private void handleFingerMove(Finger finger1) {
        if (!isEnabled()) return;
        boolean skipPointerMove = false;

        Finger finger2 = numFingers == 2 ? findSecondFinger(finger1) : null;
        if (finger2 != null) {
            final float resolutionScale = 1000.0f / Math.min(xServer.screenInfo.width, xServer.screenInfo.height);
            float currDistance = (float)Math.hypot(finger1.x - finger2.x, finger1.y - finger2.y) * resolutionScale;

            if (currDistance < MAX_TWO_FINGERS_SCROLL_DISTANCE) {
                scrollAccumY += ((finger1.y + finger2.y) * 0.5f) - (finger1.lastY + finger2.lastY) * 0.5f;

                if (scrollAccumY < -100) {
                    xServer.injectPointerButtonPress(Pointer.Button.BUTTON_SCROLL_DOWN);
                    xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_SCROLL_DOWN);
                    scrollAccumY = 0;
                }
                else if (scrollAccumY > 100) {
                    xServer.injectPointerButtonPress(Pointer.Button.BUTTON_SCROLL_UP);
                    xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_SCROLL_UP);
                    scrollAccumY = 0;
                }
                scrolling = true;
            }
            else if (currDistance >= MAX_TWO_FINGERS_SCROLL_DISTANCE && !xServer.pointer.isButtonPressed(Pointer.Button.BUTTON_LEFT) &&
                     finger2.travelDistance() < MAX_TAP_TRAVEL_DISTANCE) {
                pressPointerButtonLeft(finger1);
                skipPointerMove = true;
            }
        }

        if (dragMouselookActive && (numFingers != 1 || scrolling || skipPointerMove)) {
            releaseDragMouselookButton();
        }

        if (!scrolling && numFingers <= 2 && !skipPointerMove) {
            if (dragMouselookActive && finger1 != dragMouselookFinger) return;

            if (dragMouselookEnabled && moveCursorToTouchpoint && numFingers == 1 && finger1 != mouseMoveFinger) {
                boolean buttonPressed = xServer.pointer.isButtonPressed(Pointer.Button.BUTTON_RIGHT) ||
                                        xServer.pointer.isButtonPressed(Pointer.Button.BUTTON_LEFT);
                if (dragMouselookActive || buttonPressed) {
                    sendMouselookDelta(finger1);
                }
                else if (finger1.travelDistance() > MAX_TAP_TRAVEL_DISTANCE) {
                    enterDragMouselook(finger1);
                }
                else {
                    finger1.lastX = finger1.x;
                    finger1.lastY = finger1.y;
                }
                return;
            }

            if (moveCursorToTouchpoint && !xServer.isRelativeMouseMovement() && numFingers == 1) {
                xServer.injectPointerMove(finger1.x, finger1.y);
            }
            else {
                injectRelativeMove(finger1.deltaX(), finger1.deltaY());
            }
        }
    }

    private void enterDragMouselook(Finger finger) {
        if (!xServer.isRelativeMouseMovement()) {
            xServer.injectPointerMove(finger.startX, finger.startY);
        }
        // Cancela taps diferidos (p. ej. el clic derecho de un doble tap) para que su liberación
        // programada no suelte el botón derecho que estamos empezando a sostener ahora.
        cancelPendingSingleTap();
        rightButtonToken++;
        xServer.injectPointerButtonPress(Pointer.Button.BUTTON_RIGHT);
        dragMouselookActive = true;
        dragMouselookFinger = finger;
        finger.lastX = finger.x;
        finger.lastY = finger.y;
        resetMouselookAccumulators();
        lastMouseSendTime = System.currentTimeMillis();
        removeCallbacks(mouselookWatchdog);
        postDelayed(mouselookWatchdog, MOUSELOOK_WATCHDOG_INTERVAL_MS);
    }

    private void sendMouselookDelta(Finger finger) {
        long now = System.currentTimeMillis();

        if (lastMouseSendTime > 0 && (now - lastMouseSendTime) > MOUSELOOK_PAUSE_RESET_MS) {
            finger.lastX = finger.x;
            finger.lastY = finger.y;
            resetMouselookAccumulators();
            lastMouseSendTime = now;
            return;
        }

        // Absorb the initial button-press and touch jitter before forwarding camera deltas.
        if (now - finger.touchTime < MOUSELOOK_WARMUP_MS) {
            finger.lastX = finger.x;
            finger.lastY = finger.y;
            resetMouselookAccumulators();
            return;
        }

        int pixelDx = finger.x - finger.lastX;
        int pixelDy = finger.y - finger.lastY;
        if (Math.abs(pixelDx) > MAX_RAW_PIXEL_JUMP || Math.abs(pixelDy) > MAX_RAW_PIXEL_JUMP) {
            finger.lastX = finger.x;
            finger.lastY = finger.y;
            smoothDx = 0f;
            smoothDy = 0f;
            return;
        }

        float rawStepX = pixelDx * sensitivity * MOUSELOOK_SCALE;
        float rawStepY = pixelDy * sensitivity * MOUSELOOK_SCALE;
        if (Math.abs(rawStepX) > CURSOR_ACCELERATION_THRESHOLD) rawStepX *= CURSOR_ACCELERATION;
        if (Math.abs(rawStepY) > CURSOR_ACCELERATION_THRESHOLD) rawStepY *= CURSOR_ACCELERATION;

        smoothDx = smoothDx * (1f - MOUSELOOK_SMOOTHING) + rawStepX * MOUSELOOK_SMOOTHING;
        smoothDy = smoothDy * (1f - MOUSELOOK_SMOOTHING) + rawStepY * MOUSELOOK_SMOOTHING;

        accumDx += Mathf.clamp(smoothDx, -MAX_MOUSELOOK_STEP, MAX_MOUSELOOK_STEP);
        accumDy += Mathf.clamp(smoothDy, -MAX_MOUSELOOK_STEP, MAX_MOUSELOOK_STEP);

        finger.lastX = finger.x;
        finger.lastY = finger.y;

        if (now - lastMouseSendTime >= MOUSELOOK_SEND_INTERVAL_MS) {
            int dx = Mathf.roundPoint(accumDx);
            int dy = Mathf.roundPoint(accumDy);

            if (dx != 0 || dy != 0) {
                accumDx -= dx;
                accumDy -= dy;
                lastMouseSendTime = now;
                injectRelativeMove(dx, dy);
            }
        }
    }

    public void mouseMove(float x, float y, int action) {
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                mouseMoveFinger = new Finger(-1, x, y);
                break;
            case MotionEvent.ACTION_MOVE:
                if (mouseMoveFinger != null) {
                    mouseMoveFinger.update(x, y);
                    handleFingerMove(mouseMoveFinger);
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                mouseMoveFinger = null;
                break;
        }
    }

    private Finger findSecondFinger(Finger finger) {
        for (byte i = 0; i < MAX_FINGERS; i++) {
            if (fingers[i] != null && fingers[i] != finger) return fingers[i];
        }
        return null;
    }

    private void pressPointerButtonLeft(Finger finger) {
        if (isEnabled() && pointerButtonLeftEnabled && !xServer.pointer.isButtonPressed(Pointer.Button.BUTTON_LEFT)) {
            leftButtonToken++;
            xServer.injectPointerButtonPress(Pointer.Button.BUTTON_LEFT);
            fingerPointerButtonLeft = finger;
        }
    }

    private void pressPointerButtonRight(Finger finger) {
        if (isEnabled() && pointerButtonRightEnabled && !xServer.pointer.isButtonPressed(Pointer.Button.BUTTON_RIGHT)) {
            rightButtonToken++;
            xServer.injectPointerButtonPress(Pointer.Button.BUTTON_RIGHT);
            fingerPointerButtonRight = finger;
        }
    }

    private void releasePointerButtonLeft(final Finger finger) {
        if (finger == null || finger != fingerPointerButtonLeft) return;
        fingerPointerButtonLeft = null;
        final int token = ++leftButtonToken;
        postDelayed(() -> releaseTimedButton(Pointer.Button.BUTTON_LEFT, token), TAP_RELEASE_DELAY_MS);
    }

    private void releasePointerButtonRight(final Finger finger) {
        if (finger == null || finger != fingerPointerButtonRight) return;
        fingerPointerButtonRight = null;
        final int token = ++rightButtonToken;
        postDelayed(() -> releaseTimedButton(Pointer.Button.BUTTON_RIGHT, token), TAP_RELEASE_DELAY_MS);
    }

    public void setSensitivity(float sensitivity) {
        this.sensitivity = sensitivity;
    }

    public boolean isPointerButtonLeftEnabled() {
        return pointerButtonLeftEnabled;
    }

    public void setPointerButtonLeftEnabled(boolean pointerButtonLeftEnabled) {
        this.pointerButtonLeftEnabled = pointerButtonLeftEnabled;
    }

    public boolean isPointerButtonRightEnabled() {
        return pointerButtonRightEnabled;
    }

    public void setPointerButtonRightEnabled(boolean pointerButtonRightEnabled) {
        this.pointerButtonRightEnabled = pointerButtonRightEnabled;
    }

    public void setFourFingersTapCallback(Runnable fourFingersTapCallback) {
        this.fourFingersTapCallback = fourFingersTapCallback;
    }

    public boolean isMoveCursorToTouchpoint() {
        return moveCursorToTouchpoint;
    }

    public void setMoveCursorToTouchpoint(boolean moveCursorToTouchpoint) {
        this.moveCursorToTouchpoint = moveCursorToTouchpoint;
        if (!moveCursorToTouchpoint) releaseDragMouselookButton();
    }

    public boolean isDragMouselookEnabled() {
        return dragMouselookEnabled;
    }

    public void setDragMouselookEnabled(boolean dragMouselookEnabled) {
        this.dragMouselookEnabled = dragMouselookEnabled;
        if (!dragMouselookEnabled) releaseDragMouselookButton();
    }

    @Override
    public void setEnabled(boolean enabled) {
        if (!enabled) releaseAllTouchState();
        super.setEnabled(enabled);
    }

    @Override
    protected void onDetachedFromWindow() {
        releaseAllTouchState();
        super.onDetachedFromWindow();
    }

    @Override
    public void onWindowFocusChanged(boolean hasWindowFocus) {
        super.onWindowFocusChanged(hasWindowFocus);
        if (!hasWindowFocus) releaseAllTouchState();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility != VISIBLE) releaseAllTouchState();
    }

    public boolean onExternalMouseEvent(MotionEvent event) {
        boolean handled = false;
        if (isEnabled() && event.isFromSource(InputDevice.SOURCE_MOUSE)) {
            int actionButton = event.getActionButton();
            switch (event.getAction()) {
                case MotionEvent.ACTION_BUTTON_PRESS:
                    if (actionButton == MotionEvent.BUTTON_PRIMARY) {
                        xServer.injectPointerButtonPress(Pointer.Button.BUTTON_LEFT);
                    }
                    else if (actionButton == MotionEvent.BUTTON_SECONDARY) {
                        xServer.injectPointerButtonPress(Pointer.Button.BUTTON_RIGHT);
                    }
                    handled = true;
                    break;
                case MotionEvent.ACTION_BUTTON_RELEASE:
                    if (actionButton == MotionEvent.BUTTON_PRIMARY) {
                        xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_LEFT);
                    }
                    else if (actionButton == MotionEvent.BUTTON_SECONDARY) {
                        xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_RIGHT);
                    }
                    handled = true;
                    break;
                case MotionEvent.ACTION_HOVER_MOVE:
                    float[] transformedPoint = XForm.transformPoint(xform, event.getX(), event.getY());
                    xServer.injectPointerMove((int)transformedPoint[0], (int)transformedPoint[1]);
                    handled = true;
                    break;
                case MotionEvent.ACTION_SCROLL:
                    float scrollY = event.getAxisValue(MotionEvent.AXIS_VSCROLL);
                    if (scrollY <= -1.0f) {
                        xServer.injectPointerButtonPress(Pointer.Button.BUTTON_SCROLL_DOWN);
                        xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_SCROLL_DOWN);
                    }
                    else if (scrollY >= 1.0f) {
                        xServer.injectPointerButtonPress(Pointer.Button.BUTTON_SCROLL_UP);
                        xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_SCROLL_UP);
                    }
                    handled = true;
                    break;
            }
        }
        return handled;
    }

    public float[] computeDeltaPoint(float lastX, float lastY, float x, float y) {
        final float[] result = {0, 0};

        XForm.transformPoint(xform, lastX, lastY, result);
        lastX = result[0];
        lastY = result[1];

        XForm.transformPoint(xform, x, y, result);
        x = result[0];
        y = result[1];

        result[0] = x - lastX;
        result[1] = y - lastY;
        return result;
    }

    @Override
    public boolean onCapturedPointer(View view, MotionEvent event) {
        if (event.getAction() == MotionEvent.ACTION_MOVE) {
            float dx = event.getX() * sensitivity;
            if (Math.abs(dx) > CURSOR_ACCELERATION_THRESHOLD) dx *= CURSOR_ACCELERATION;

            float dy = event.getY() * sensitivity;
            if (Math.abs(dy) > CURSOR_ACCELERATION_THRESHOLD) dy *= CURSOR_ACCELERATION;

            xServer.injectPointerMoveDelta(Mathf.roundPoint(dx), Mathf.roundPoint(dy));
            return true;
        }
        else {
            event.setSource(event.getSource() | InputDevice.SOURCE_MOUSE);
            return onExternalMouseEvent(event);
        }
    }
}
