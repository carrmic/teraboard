// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard;

import android.content.Context;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.os.Build;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.ColorDrawable;
import android.util.TypedValue;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.CursorAnchorInfo;
import android.widget.PopupWindow;

import helium314.keyboard.latin.utils.KtxKt;

/**
 * A handle drawn under the caret while a space-bar hold is moving it.
 * The text field reports the caret; Android does not let the keyboard turn on its own handle.
 */
public final class CursorHandleOverlay {
    /** Last resort if the device theme has no handle color. */
    private static final int FALLBACK_COLOR = 0xFF1A73E8;

    public interface Refresher {
        void requestNow();
    }

    private static Refresher sRefresher;
    private static View sAnchor;
    private static boolean sTracking;
    private static PopupWindow sPopup;
    private static HandleView sHandle;
    /** Caret index the drag has asked for. The handle is not moved until the field reports it. */
    private static int sExpectedCaret = -1;
    /** Caret index of the report we last drew. An older report must not pull the handle back. */
    private static int sDrawnCaret = -1;
    /**
     * An existing highlight. The handle stays hidden until the drag picks an end,
     * so it is not drawn on the start of the selection before a direction exists.
     */
    private static boolean sWaitForDirection;
    /** Package of the field being typed in. Its caret color is not the phone-wide theme. */
    private static String sEditorPackage = "";
    private static String sResolvedPackage;
    private static int sResolvedAppColor;

    private CursorHandleOverlay() {}

    /** The app that owns the current field. Empty clears the remembered caret color. */
    public static void setEditorPackage(String packageName) {
        if (packageName == null) packageName = "";
        if (packageName.equals(sEditorPackage)) return;
        sEditorPackage = packageName;
        sResolvedPackage = null;
        sResolvedAppColor = 0;
    }

    public static void setRefresher(Refresher refresher) {
        sRefresher = refresher;
    }

    /** Show the handle for the rest of this hold, or remove it. */
    public static void setTracking(View anchor, boolean tracking) {
        sAnchor = anchor;
        sTracking = tracking;
        if (!tracking) {
            sWaitForDirection = false;
            sExpectedCaret = -1;
            sDrawnCaret = -1;
            dismiss();
            return;
        }
        applyHandleColor();
        // A highlight was already in the field. Stay hidden until the drag picks an end.
        if (sWaitForDirection) {
            dismiss();
            return;
        }
        if (sRefresher != null) sRefresher.requestNow();
    }

    /** Existing highlight. Do not draw until {@link #directionChosen(int)}. */
    public static void waitForDirection() {
        sWaitForDirection = true;
        sExpectedCaret = -1;
        sDrawnCaret = -1;
        dismiss();
    }

    /**
     * The drag picked an end. The handle stays hidden until the field reports that caret,
     * so a report from before the move cannot draw it on the other end.
     */
    public static void directionChosen(int caret) {
        sExpectedCaret = caret;
        if (!sTracking || !sWaitForDirection) return;
        if (sRefresher != null) sRefresher.requestNow();
    }

    public static void place(CursorAnchorInfo info) {
        if (!sTracking || info == null || sAnchor == null || sAnchor.getWindowToken() == null) {
            return;
        }
        // Hidden until the drag has picked an end and the field reports that caret.
        if (sWaitForDirection) {
            if (sExpectedCaret < 0 || !reportContains(info, sExpectedCaret)) return;
            sWaitForDirection = false;
        } else if (!isCatchingUp(info)) {
            return;
        }
        final float localX = info.getInsertionMarkerHorizontal();
        final float anchorY = caretBottom(info);
        if (Float.isNaN(localX) || Float.isNaN(anchorY)) {
            dismiss();
            return;
        }
        // While the field scrolls, the editor briefly reports the caret as invisible.
        // Leave the handle where it last was until a visible report arrives.
        final int flags = info.getInsertionMarkerFlags();
        if ((flags & CursorAnchorInfo.FLAG_HAS_VISIBLE_REGION) == 0
                && (flags & CursorAnchorInfo.FLAG_HAS_INVISIBLE_REGION) != 0) {
            return;
        }
        final float[] point = new float[] { localX, anchorY };
        info.getMatrix().mapPoints(point);
        final int drawn = cursorIndex(info);
        if (drawn >= 0) sDrawnCaret = drawn;
        showAt(point[0], point[1]);
    }

    /** The field has put the caret on this index, or the report has no index to check. */
    private static boolean reportContains(CursorAnchorInfo info, int caret) {
        if (Build.VERSION.SDK_INT < 33) return true;
        final int start = info.getSelectionStart();
        final int end = info.getSelectionEnd();
        if (start < 0 && end < 0) return true;
        return start == caret || end == caret;
    }

    /**
     * This report is the caret catching up to the drag, so its marker is where the cursor is.
     * A report from before the last one we drew is dropped.
     */
    private static boolean isCatchingUp(CursorAnchorInfo info) {
        final int index = cursorIndex(info);
        if (index < 0 || sDrawnCaret < 0 || sExpectedCaret < 0) return true;
        final int lo = Math.min(sDrawnCaret, sExpectedCaret);
        final int hi = Math.max(sDrawnCaret, sExpectedCaret);
        return index >= lo && index <= hi;
    }

    /** Index the caret is on in this report. A highlight uses the end nearest the drag. */
    private static int cursorIndex(CursorAnchorInfo info) {
        if (Build.VERSION.SDK_INT < 33) return -1;
        final int start = info.getSelectionStart();
        final int end = info.getSelectionEnd();
        if (start < 0) return end;
        if (end < 0 || start == end) return start;
        if (sExpectedCaret < 0) return end;
        return Math.abs(end - sExpectedCaret) <= Math.abs(start - sExpectedCaret) ? end : start;
    }

    /** Remember which caret the drag is aiming at. The handle moves only when the field reports it. */
    public static void movedTo(int caret, int visualStepsX, int lines) {
        sExpectedCaret = caret;
    }

    /**
     * Where the caret actually ends. Some editors report {@code insertionMarkerBottom}
     * at the bottom of the system handle's slot, a full handle below the caret.
     * Hanging ours from that number stacks it under theirs. A normal descent is only
     * a fraction of the ascent, so anything taller than that is the handle slot.
     */
    private static float caretBottom(CursorAnchorInfo info) {
        final float top = info.getInsertionMarkerTop();
        final float baseline = info.getInsertionMarkerBaseline();
        final float bottom = info.getInsertionMarkerBottom();
        if (Float.isNaN(baseline)) return bottom;
        if (Float.isNaN(top) || baseline <= top) return baseline;
        final float maxDescent = (baseline - top) * 0.35f;
        if (!Float.isNaN(bottom) && bottom >= baseline && bottom - baseline <= maxDescent) {
            return bottom;
        }
        return baseline + maxDescent;
    }

    private static void showAt(float screenX, float screenBottom) {
        ensurePopup();
        final int width = sHandle.getHandleWidth();
        final int height = sHandle.getHandleHeight();
        // The caret matrix is in screen coordinates. This window does not start at the
        // top of the screen (the status bar sits above it), and a popup is placed
        // relative to the window. Passing the screen number drops the handle by that gap.
        final int[] onScreen = new int[2];
        final int[] inWindow = new int[2];
        sAnchor.getLocationOnScreen(onScreen);
        sAnchor.getLocationInWindow(inWindow);
        final int originX = onScreen[0] - inWindow[0];
        final int originY = onScreen[1] - inWindow[1];
        final int x = Math.round(screenX - originX - width / 2f);
        final int y = Math.round(screenBottom - originY);
        try {
            if (sPopup.isShowing()) {
                sPopup.update(x, y, width, height);
            } else {
                sPopup.showAtLocation(sAnchor, Gravity.TOP | Gravity.START, x, y);
            }
        } catch (Throwable ignored) {
            dismiss();
        }
    }

    /**
     * The device's own handle picture. The keyboard view's theme does not have it, so this
     * reads the system resources directly. Names are tried in order: Samsung's handle, then
     * the tinted material handle, then the plain framework handle.
     */
    private static Drawable systemHandleDrawable() {
        final Resources sys = Resources.getSystem();
        final String[] names = {
                "sem_text_select_handle_middle_material",
                "text_select_handle_middle_material",
                "text_select_handle_middle"
        };
        for (String name : names) {
            final int id = sys.getIdentifier(name, "drawable", "android");
            if (id == 0) continue;
            try {
                final Drawable drawable = sys.getDrawable(id, null);
                if (drawable != null) return drawable.mutate();
            } catch (Throwable ignored) {}
        }
        return null;
    }

    /** A named color in the system resources, or 0. */
    private static int systemColor(String name) {
        final Resources sys = Resources.getSystem();
        final int id = sys.getIdentifier(name, "color", "android");
        if (id == 0) return 0;
        try {
            if (Build.VERSION.SDK_INT >= 23) return sys.getColor(id, null);
            return sys.getColor(id);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    /** A real handle color. White, black, and empty pixels are not one. */
    private static boolean usableColor(int color) {
        if (color == 0 || Color.alpha(color) < 200) return false;
        final int r = Color.red(color);
        final int g = Color.green(color);
        final int b = Color.blue(color);
        final int max = Math.max(r, Math.max(g, b));
        final int min = Math.min(r, Math.min(g, b));
        if (max > 245 && min > 230) return false;
        return max >= 16;
    }

    /**
     * Color of the system handle picture. One solid pixel from the middle of the drop.
     * Returns 0 when the picture has nothing to read.
     */
    private static int colorOfHandle(Drawable drawable) {
        Bitmap bitmap = null;
        try {
            int w = drawable.getIntrinsicWidth();
            int h = drawable.getIntrinsicHeight();
            if (w <= 0 || h <= 0) {
                w = 48;
                h = 48;
            }
            final int max = 96;
            if (w > max || h > max) {
                final float scale = max / (float) Math.max(w, h);
                w = Math.max(1, Math.round(w * scale));
                h = Math.max(1, Math.round(h * scale));
            }
            bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            final Canvas canvas = new Canvas(bitmap);
            drawable.setBounds(0, 0, w, h);
            drawable.draw(canvas);
            final int[] pixels = new int[w * h];
            bitmap.getPixels(pixels, 0, w, 0, 0, w, h);
            int left = w;
            int top = h;
            int right = -1;
            int bottom = -1;
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    if (Color.alpha(pixels[y * w + x]) < 200) continue;
                    if (x < left) left = x;
                    if (y < top) top = y;
                    if (x > right) right = x;
                    if (y > bottom) bottom = y;
                }
            }
            if (right < left || bottom < top) return 0;
            final int cx = (left + right) / 2;
            final int cy = (top + bottom) / 2;
            int best = 0;
            int bestDist = Integer.MAX_VALUE;
            for (int y = top; y <= bottom; y++) {
                for (int x = left; x <= right; x++) {
                    final int pixel = pixels[y * w + x];
                    if (Color.alpha(pixel) < 200) continue;
                    final int dx = x - cx;
                    final int dy = y - cy;
                    final int dist = dx * dx + dy * dy;
                    if (dist < bestDist) {
                        bestDist = dist;
                        best = pixel;
                    }
                }
            }
            if (best == 0) return 0;
            return best | 0xFF000000;
        } catch (Throwable ignored) {
            return 0;
        } finally {
            if (bitmap != null) bitmap.recycle();
        }
    }

    /** Accent color from the device theme, or 0 when that theme has none. */
    private static int accentColor(Context context) {
        try {
            final Context base = context.getApplicationContext() != null
                    ? context.getApplicationContext() : context;
            final Context themed = new ContextThemeWrapper(base, android.R.style.Theme_DeviceDefault);
            final TypedArray a = themed.getTheme().obtainStyledAttributes(
                    new int[] { android.R.attr.colorControlActivated });
            try {
                if (a.getType(0) == TypedValue.TYPE_NULL) return 0;
                return a.getColor(0, 0);
            } finally {
                a.recycle();
            }
        } catch (Throwable ignored) {
            return 0;
        }
    }

    /**
     * The open app's caret color, then the device handle picture, then the device's
     * named handle color, then the theme accent, then blue. The caret color changes
     * with the app, so the device picture is only the backup.
     */
    private static int handleColor(Context context) {
        final int app = appCursorColor(context);
        if (usableColor(app)) return app;
        final Drawable system = systemHandleDrawable();
        if (system != null) {
            final int sampled = colorOfHandle(system);
            if (usableColor(sampled)) return sampled;
        }
        final int named = systemColor("tw_color_control_activated");
        if (usableColor(named)) return named;
        final int accent = accentColor(context);
        if (usableColor(accent)) return accent;
        return FALLBACK_COLOR;
    }

    /** Repaint the drop when the field's app changes. The popup itself is kept. */
    private static void applyHandleColor() {
        if (sAnchor == null) return;
        ensurePopup();
        if (sHandle != null) sHandle.setColor(handleColor(sAnchor.getContext()));
    }

    /**
     * Color of the caret in {@link #sEditorPackage}. Reads that app's cursor picture
     * first, then the color it tints the caret with. A splash theme is stepped past
     * when the app names the theme that follows it. Returns 0 when the app has neither.
     */
    private static int appCursorColor(Context context) {
        if (sEditorPackage == null || sEditorPackage.isEmpty()) return 0;
        if (sEditorPackage.equals(context.getPackageName())) return 0;
        if (sEditorPackage.equals(sResolvedPackage)) return sResolvedAppColor;
        sResolvedPackage = sEditorPackage;
        sResolvedAppColor = readAppCursorColor(context, sEditorPackage);
        return sResolvedAppColor;
    }

    private static int readAppCursorColor(Context context, String pkg) {
        try {
            final Context app = context.createPackageContext(pkg, 0);
            final int appTheme = app.getApplicationInfo() != null ? app.getApplicationInfo().theme : 0;
            if (appTheme == 0) return 0;
            final int postSplash = postSplashTheme(app, pkg, appTheme);
            int color = cursorColorOfTheme(app, postSplash);
            if (!usableColor(color) && postSplash != appTheme) {
                color = cursorColorOfTheme(app, appTheme);
            }
            return usableColor(color) ? color : 0;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    /** The theme the app shows after its splash screen, or {@code appTheme} when it has none. */
    private static int postSplashTheme(Context app, String pkg, int appTheme) {
        final int attr = app.getResources().getIdentifier("postSplashScreenTheme", "attr", pkg);
        if (attr == 0) return appTheme;
        final Resources.Theme theme = app.getResources().newTheme();
        theme.applyStyle(appTheme, true);
        final TypedArray a = theme.obtainStyledAttributes(new int[] { attr });
        try {
            final int post = a.getResourceId(0, 0);
            return post != 0 ? post : appTheme;
        } finally {
            a.recycle();
        }
    }

    /** Painted cursor color for {@code themeId}, or the color that theme uses to tint the caret. */
    private static int cursorColorOfTheme(Context app, int themeId) {
        if (themeId == 0) return 0;
        final Context themed = new ContextThemeWrapper(app, themeId);
        final int sampled = sampleCursorDrawable(themed);
        if (usableColor(sampled)) return sampled;
        final TypedArray a = themed.getTheme().obtainStyledAttributes(
                new int[] { android.R.attr.colorControlActivated });
        try {
            if (a.getType(0) == TypedValue.TYPE_NULL) return 0;
            return a.getColor(0, 0);
        } finally {
            a.recycle();
        }
    }

    /** A cursor picture that already has its color, or 0 when it is only a tint target. */
    private static int sampleCursorDrawable(Context themed) {
        final TypedArray a = themed.getTheme().obtainStyledAttributes(
                new int[] { android.R.attr.textCursorDrawable });
        try {
            if (a.getType(0) == TypedValue.TYPE_NULL) return 0;
            final Drawable drawable = a.getDrawable(0);
            if (drawable == null) return 0;
            return colorOfHandle(drawable);
        } catch (Throwable ignored) {
            return 0;
        } finally {
            a.recycle();
        }
    }

    private static void ensurePopup() {
        if (sPopup != null) return;
        final Context context = sAnchor.getContext();
        // Our drop, painted with the device handle color. The system picture is only
        // the color source: drawing it directly was staying on the backup blue.
        sHandle = new HandleView(context, null, handleColor(context));
        sPopup = new PopupWindow(sHandle, sHandle.getHandleWidth(), sHandle.getHandleHeight());
        sPopup.setClippingEnabled(false);
        sPopup.setTouchable(false);
        sPopup.setFocusable(false);
        sPopup.setInputMethodMode(PopupWindow.INPUT_METHOD_NOT_NEEDED);
        sPopup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
    }

    private static void dismiss() {
        if (sPopup != null && sPopup.isShowing()) {
            try {
                sPopup.dismiss();
            } catch (Throwable ignored) {}
        }
    }

    /**
     * Same drop as the system handle: a point under the caret and a round bottom.
     * When the device drawable is available it is drawn as-is, color included.
     */
    private static final class HandleView extends View {
        private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path mDrop = new Path();
        private final Drawable mSystem;
        private final int mWidth;
        private final int mHeight;

        HandleView(Context context, Drawable system, int color) {
            super(context);
            mSystem = system;
            if (system != null) {
                mWidth = system.getIntrinsicWidth();
                mHeight = system.getIntrinsicHeight();
            } else {
                // Proportions taken from the system drop: wider than a stem, shorter than the old circle.
                final android.content.res.Resources res = context.getResources();
                mWidth = (int) KtxKt.dpToPx(18, res);
                mHeight = (int) KtxKt.dpToPx(22, res);
                mPaint.setStyle(Paint.Style.FILL);
                mPaint.setColor(color);
                buildDrop(mDrop, mWidth, mHeight);
            }
            setWillNotDraw(false);
        }

        int getHandleWidth() {
            return mWidth;
        }

        int getHandleHeight() {
            return mHeight;
        }

        void setColor(int color) {
            if (mSystem != null) return;
            mPaint.setColor(color);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (mSystem != null) {
                mSystem.setBounds(0, 0, mWidth, mHeight);
                mSystem.draw(canvas);
                return;
            }
            canvas.drawPath(mDrop, mPaint);
        }

        /** Point at the top, circle for the belly. Matches the system handle's outline. */
        private static void buildDrop(Path path, float w, float h) {
            final float cx = w / 2f;
            final float r = w / 2f;
            final float cy = h - r;
            path.moveTo(cx, 0f);
            path.cubicTo(cx + w * 0.06f, h * 0.22f, cx + r, cy - r * 0.15f, cx + r, cy);
            path.arcTo(new RectF(cx - r, cy - r, cx + r, cy + r), 0f, 180f, false);
            path.cubicTo(cx - r, cy - r * 0.15f, cx - w * 0.06f, h * 0.22f, cx, 0f);
            path.close();
        }
    }
}
