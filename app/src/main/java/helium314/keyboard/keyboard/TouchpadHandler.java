// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard;

import android.content.res.Resources;
import android.os.SystemClock;

import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode;
import helium314.keyboard.latin.settings.Settings;
import helium314.keyboard.latin.utils.KtxKt;
import helium314.keyboard.latin.settings.SettingsValues;

public class TouchpadHandler {
    private KeyboardActionListener mListener;
    private final android.os.Handler mHandler = new android.os.Handler(android.os.Looper.getMainLooper());

    private static boolean sTouchpadModeActive = false;
    private boolean mInTouchpadMode = false;
    private boolean mHasVibrated = false;
    private boolean mIsScrolling = false;
    /** Spacebar hold starts on the bottom row; don't treat that as an edge-scroll. */
    private boolean mSkipEdgeScroll = false;
    /** True once this hold has actually stepped the cursor. */
    private boolean mMovedCursor = false;
    /** Finger moved far enough that this hold stays cursor movement. */
    private boolean mCursorDragLocked = false;
    /** Finger has moved far enough that an edge can keep the caret going. */
    private boolean mEdgeReady = false;
    /** Finger has left the bottom edge, so returning there may scroll down. */
    private boolean mLeftBottomEdge = false;
    /** Edge repeat is extending a highlight rather than moving a caret. */
    private boolean mEdgeSelects = false;
    private int mPromoteGeneration = 0;
    private int mHoldOriginX, mHoldOriginY;

    private static final float EDGE_THRESHOLD_PERCENTAGE = 0.1f;        // Screen edge threshold percentage
    private static final float TOUCHPAD_ACCELERATION_FACTOR = 50.0f;    // Lower = more acceleration
    private static final float EDGE_ACCELERATION_FACTOR = 0.95f;
    private static final int MIN_EDGE_ACCELERATION_DELAY = 20;

    private long mTouchpadActivationTime;
    private int mTouchpadLastX, mTouchpadLastY;
    private long mCurrentScrollDelay;
    /** Shortest gap this repeat is allowed to reach. A smaller gap is a faster pace. */
    private long mEdgeFloorDelay;

    // Accumulators for fractional movement
    private int mTouchpadAccX = 0;
    private int mTouchpadAccY = 0;

    private static final int DIRECTION_UP = 1;
    private static final int DIRECTION_DOWN = 2;
    private static final int DIRECTION_LEFT = 3;
    private static final int DIRECTION_RIGHT = 4;
    private int mCurrentScrollDirection = 0;

    public static void setTouchpadModeActive(boolean active) {
        sTouchpadModeActive = active;
    }

    public static boolean isActive() {
        return sTouchpadModeActive;
    }

    /** The cursor stepped during this hold, so releasing the key should not type a space. */
    public boolean consumedCursorMove() {
        return mMovedCursor;
    }

    /** Spacebar long-press: enter cursor-drag immediately (the hold delay already elapsed). */
    public void activateAfterLongPress(int x, int y, KeyboardActionListener listener) {
        sTouchpadModeActive = true;
        mListener = listener;
        mInTouchpadMode = true;
        mHasVibrated = true;
        mTouchpadLastX = x;
        mTouchpadLastY = y;
        mTouchpadAccX = 0;
        mTouchpadAccY = 0;
        mMovedCursor = false;
        mCursorDragLocked = false;
        mEdgeReady = false;
        mLeftBottomEdge = false;
        mHoldOriginX = x;
        mHoldOriginY = y;
        mSkipEdgeScroll = true;
        stopEdgeScrolling();
        mTouchpadActivationTime = SystemClock.elapsedRealtime()
                - Settings.getValues().mKeyLongpressTimeout;
        listener.onCustomRequest(KeyboardActionListener.CustomAction.TOUCHPAD_ON);
    }

    /** If the finger stays inside a small slop for [delayMs], [promote] starts highlight mode. */
    public void armHighlightIfStill(long delayMs, Runnable promote) {
        final int generation = ++mPromoteGeneration;
        mHandler.postDelayed(() -> {
            if (generation != mPromoteGeneration || mCursorDragLocked) return;
            promote.run();
        }, delayMs);
    }

    public void cancelHighlightPromotion() {
        mPromoteGeneration++;
    }

    /** A real drag keeps this hold in cursor mode. A still finger can still become a highlight. */
    public void noteCursorHoldMove(int x, int y) {
        if (mCursorDragLocked) return;
        final int slop = KtxKt.dpToPx(10, Resources.getSystem());
        if (Math.abs(x - mHoldOriginX) >= slop || Math.abs(y - mHoldOriginY) >= slop) {
            mCursorDragLocked = true;
            mEdgeReady = true;
            cancelHighlightPromotion();
        }
    }

    /** Leave cursor routing without restoring the keyboard. Highlight mode keeps the dim. */
    public void endCursorRouting() {
        cancelHighlightPromotion();
        stopEdgeScrolling();
        stopHapticRunnable();
        mInTouchpadMode = false;
        mSkipEdgeScroll = false;
        mEdgeReady = false;
        mLeftBottomEdge = false;
        sTouchpadModeActive = false;
        mListener = null;
    }

    /** While a highlight is dragged, the same edge rule keeps the selection moving. */
    public void maybeRepeatSelection(int x, int y, KeyboardActionListener listener) {
        if (!Settings.getValues().mSpacebarCursorEdge) {
            stopEdgeScrolling();
            return;
        }
        mListener = listener;
        mEdgeSelects = true;
        if (!handleSpacebarEdge(x, y)) {
            mEdgeSelects = false;
        }
    }

    public void disableTouchpadMode() {
        cancelHighlightPromotion();
        stopEdgeScrolling();
        mEdgeSelects = false;
        if (!mInTouchpadMode) return;
        stopHapticRunnable();
        mInTouchpadMode = false;
        mSkipEdgeScroll = false;
        mEdgeReady = false;
        mLeftBottomEdge = false;
        mMovedCursor = false;
        sTouchpadModeActive = false;
        mListener.onCustomRequest(KeyboardActionListener.CustomAction.TOUCHPAD_OFF);
        mListener = null;
    }

    public void enableTouchpadMove(int x, int y, KeyboardActionListener listener) {
        if (!sTouchpadModeActive) return;

        // Initialize
        if (!mInTouchpadMode) {
            mListener = listener;
            mInTouchpadMode = true;
            mHasVibrated = false;
            mTouchpadLastX = x;
            mTouchpadLastY = y;
            mMovedCursor = false;
            mTouchpadActivationTime = SystemClock.elapsedRealtime();
            mListener.onCustomRequest(KeyboardActionListener.CustomAction.TOUCHPAD_ON);
            SettingsValues sv = Settings.getValues();
            mHandler.postDelayed(mHapticRunnable, sv.mKeyLongpressTimeout);
            return;
        }

        onMove(x, y);
    }

    private void onMove(int x, int y) {
        SettingsValues sv = Settings.getValues();

        // Debounce
        if (SystemClock.elapsedRealtime() - mTouchpadActivationTime < sv.mKeyLongpressTimeout) {
            mTouchpadLastX = x;
            mTouchpadLastY = y;
            return;
        }

        // A space-bar drag follows the finger. Edge repeat is a separate choice, and the
        // press itself sits on the bottom row so it does not count as reaching that edge.
        if (mSkipEdgeScroll) {
            mEdgeSelects = false;
            if (sv.mSpacebarCursorEdge && mEdgeReady && handleSpacebarEdge(x, y)) {
                return;
            }
            stopEdgeScrolling();
            followFinger(x, y);
            return;
        }

        // Edge Scrolling
        if (sv.mTouchpadEdgeScroll && handleEdgeScrolling(x, y, false)) {
            return;
        }

        int deltaX = x - mTouchpadLastX;
        int deltaY = y - mTouchpadLastY;

        mTouchpadLastX = x;
        mTouchpadLastY = y;

        float accFactorX = 1.0f + (Math.abs(deltaX) / TOUCHPAD_ACCELERATION_FACTOR);
        mTouchpadAccX += (int) (deltaX * accFactorX);
        float accFactorY = 1.0f + (Math.abs(deltaY) / TOUCHPAD_ACCELERATION_FACTOR);
        mTouchpadAccY += (int) (deltaY * accFactorY);

        // Calculate dynamic threshold based on sensitivity setting (0-100)
        // Higher sensitivity = Lower threshold (faster cursor)
        // 0 -> 70px (Very Slow)
        // 50 -> 40px (Default)
        // 100 -> 10px (Very Fast)
        int sensitivity = Settings.getInstance().getCurrent().mTouchpadSensitivity;
        int moveThreshold = 70 - (int) (sensitivity * 0.6f);

        // Handle horizontal movement with accumulator
        while (Math.abs(mTouchpadAccX) >= moveThreshold) {
            boolean positive = mTouchpadAccX > 0;
            int direction = positive ? KeyCode.ARROW_RIGHT : KeyCode.ARROW_LEFT;
            stepCursor(direction);
            mTouchpadAccX -= (positive ? moveThreshold : -moveThreshold);
        }

        // Handle vertical movement with accumulator
        while (Math.abs(mTouchpadAccY) >= moveThreshold) {
            boolean positive = mTouchpadAccY > 0;
            int direction = positive ? KeyCode.ARROW_DOWN : KeyCode.ARROW_UP;
            stepCursor(direction);
            mTouchpadAccY -= (positive ? moveThreshold : -moveThreshold);
        }
    }

    private final Runnable mHapticRunnable = () -> {
        if (!mHasVibrated) {
            mListener.onCustomRequest(KeyboardActionListener.CustomAction.PERFORM_HAPTIC);
            mHasVibrated = true;
        }
    };

    private void stopHapticRunnable() {
        mHasVibrated = false;
        mHandler.removeCallbacks(mHapticRunnable);
    }

    private final Runnable mScrollRunnable = new Runnable() {
        @Override
        public void run() {
            if (mIsScrolling && mListener != null) {
                if (mEdgeSelects) {
                    int stepsX = 0;
                    int stepsY = 0;
                    switch (mCurrentScrollDirection) {
                        case DIRECTION_LEFT -> stepsX = -1;
                        case DIRECTION_RIGHT -> stepsX = 1;
                        case DIRECTION_UP -> stepsY = -1;
                        case DIRECTION_DOWN -> stepsY = 1;
                        default -> {
                        }
                    }
                    if (stepsX != 0 || stepsY != 0) {
                        mListener.onShiftSpaceSelectMove(stepsX, stepsY);
                    }
                } else {
                    stepCursor(getKeyCodeForDirection(mCurrentScrollDirection));
                }

                mCurrentScrollDelay = Math.max(mEdgeFloorDelay, (long) (mCurrentScrollDelay * EDGE_ACCELERATION_FACTOR));

                mHandler.postDelayed(this, mCurrentScrollDelay);
            }
        }
    };

    /**
     * Space-bar hold. Left and right can repeat once the finger has moved. Down waits
     * until the finger has left the bottom row, because the hold starts there.
     */
    private boolean handleSpacebarEdge(int x, int y) {
        Keyboard currentKeyboard = KeyboardSwitcher.getInstance().getKeyboard();
        if (currentKeyboard == null) return false;
        int keyboardHeight = currentKeyboard.mBaseHeight;
        int keyboardWidth = currentKeyboard.mBaseWidth;
        int thresholdX = (int) (keyboardWidth * EDGE_THRESHOLD_PERCENTAGE);
        int thresholdY = (int) (keyboardHeight * EDGE_THRESHOLD_PERCENTAGE);
        boolean atBottom = y >= (keyboardHeight - thresholdY);
        if (!atBottom) mLeftBottomEdge = true;
        if (atBottom && !mLeftBottomEdge) {
            if (x <= thresholdX) {
                mCurrentScrollDirection = DIRECTION_LEFT;
                startEdgeScrolling(true);
                return true;
            } else if (x >= (keyboardWidth - thresholdX)) {
                mCurrentScrollDirection = DIRECTION_RIGHT;
                startEdgeScrolling(true);
                return true;
            }
            stopEdgeScrolling();
            return false;
        }
        return handleEdgeScrolling(x, y, true);
    }

    private boolean handleEdgeScrolling(int x, int y, boolean spacebarPace) {
        Keyboard currentKeyboard = KeyboardSwitcher.getInstance().getKeyboard();
        if (currentKeyboard == null) return false;

        int keyboardHeight = currentKeyboard.mBaseHeight;
        int keyboardWidth = currentKeyboard.mBaseWidth;
        int thresholdX = (int) (keyboardWidth * EDGE_THRESHOLD_PERCENTAGE);
        int thresholdY = (int) (keyboardHeight * EDGE_THRESHOLD_PERCENTAGE);

        if (y <= thresholdY) {
            mCurrentScrollDirection = DIRECTION_UP;
            startEdgeScrolling(spacebarPace);
            return true;
        } else if (y >= (keyboardHeight - thresholdY)) {
            mCurrentScrollDirection = DIRECTION_DOWN;
            startEdgeScrolling(spacebarPace);
            return true;
        } else if (x <= thresholdX) {
            mCurrentScrollDirection = DIRECTION_LEFT;
            startEdgeScrolling(spacebarPace);
            return true;
        } else if (x >= (keyboardWidth - thresholdX)) {
            mCurrentScrollDirection = DIRECTION_RIGHT;
            startEdgeScrolling(spacebarPace);
            return true;
        } else {
            stopEdgeScrolling();
            return false;
        }
    }

    private void startEdgeScrolling(boolean spacebarPace) {
        if (!mIsScrolling) {
            mIsScrolling = true;
            if (spacebarPace) {
                final SettingsValues sv = Settings.getValues();
                final long start = sv.mSpacebarCursorEdgeStart;
                final long top = sv.mSpacebarCursorEdgeTop;
                mCurrentScrollDelay = start;
                // The smaller gap is the faster pace. Never slow down to a slower ceiling.
                mEdgeFloorDelay = Math.min(start, top);
            } else {
                mCurrentScrollDelay = getBaseScrollDelay();
                mEdgeFloorDelay = MIN_EDGE_ACCELERATION_DELAY;
            }
            mHandler.removeCallbacks(mScrollRunnable);
            mHandler.post(mScrollRunnable);
        }
    }

    private void stopEdgeScrolling() {
        mIsScrolling = false;
        mHandler.removeCallbacks(mScrollRunnable);
    }

    private long getBaseScrollDelay() {
        int sensitivity = Settings.getInstance().getCurrent().mTouchpadSensitivity;

        // Calculates the base scroll delay based on user sensitivity (range: 0-100).
        // Maps sensitivity 0 to 300ms (slowest) and 100 to 50ms (fastest).
        return 300 - (long) (sensitivity * 2.5f);
    }

    /** One character per step across, or two steps up and down. No acceleration. */
    private void followFinger(int x, int y) {
        final int stepX = Settings.getValues().spacebarCursorStepXPx();
        final int stepY = stepX * 2;
        if (stepX <= 0) return;
        mTouchpadAccX += x - mTouchpadLastX;
        mTouchpadAccY += y - mTouchpadLastY;
        mTouchpadLastX = x;
        mTouchpadLastY = y;
        while (Math.abs(mTouchpadAccX) >= stepX) {
            final boolean positive = mTouchpadAccX > 0;
            stepCursor(positive ? KeyCode.ARROW_RIGHT : KeyCode.ARROW_LEFT);
            mTouchpadAccX -= positive ? stepX : -stepX;
        }
        while (Math.abs(mTouchpadAccY) >= stepY) {
            final boolean positive = mTouchpadAccY > 0;
            stepCursor(positive ? KeyCode.ARROW_DOWN : KeyCode.ARROW_UP);
            mTouchpadAccY -= positive ? stepY : -stepY;
        }
    }

    private void stepCursor(int keyCode) {
        if (mListener == null || keyCode == KeyCode.UNSPECIFIED) return;
        // Stay inside the editor. An Up key on the first line leaves the field and the caret is gone.
        mListener.onTouchpadCursorStep(keyCode);
        mMovedCursor = true;
    }

    private int getKeyCodeForDirection(int direction) {
        return switch (direction) {
            case DIRECTION_UP -> KeyCode.ARROW_UP;
            case DIRECTION_DOWN -> KeyCode.ARROW_DOWN;
            case DIRECTION_LEFT -> KeyCode.ARROW_LEFT;
            case DIRECTION_RIGHT -> KeyCode.ARROW_RIGHT;
            default -> KeyCode.UNSPECIFIED;
        };
    }
}
