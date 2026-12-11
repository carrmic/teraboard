/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package helium314.keyboard.latin;

import android.graphics.Matrix;
import android.graphics.RectF;
import android.os.Build;
import android.view.inputmethod.CursorAnchorInfo;
import android.view.inputmethod.HandwritingGesture;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.SelectRangeGesture;

import androidx.annotation.RequiresApi;

/**
 * Android 14 no longer opens the selection menu for startSelectingText.
 * A select-range handwriting gesture still does, and it keeps the range the rects cover.
 */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
final class SelectionMenuOn34 {
    private SelectionMenuOn34() {}

    static void show(InputConnection ic, CursorAnchorInfo info, int start, int end) {
        if (ic == null || info == null || start < 0 || end <= start) return;
        final RectF startArea = screenBounds(info, start);
        final RectF endArea = screenBounds(info, end - 1);
        if (startArea == null || endArea == null) return;
        pad(startArea);
        pad(endArea);
        final SelectRangeGesture gesture = new SelectRangeGesture.Builder()
                .setGranularity(HandwritingGesture.GRANULARITY_CHARACTER)
                .setSelectionStartArea(startArea)
                .setSelectionEndArea(endArea)
                .build();
        ic.performHandwritingGesture(gesture, command -> command.run(), result -> { });
    }

    private static RectF screenBounds(CursorAnchorInfo info, int index) {
        final RectF local = info.getCharacterBounds(index);
        if (local == null) return null;
        final RectF screen = new RectF(local);
        final Matrix matrix = info.getMatrix();
        if (matrix != null) matrix.mapRect(screen);
        return screen;
    }

    private static void pad(RectF area) {
        if (area.width() < 2f) area.inset(-2f, 0f);
        if (area.height() < 2f) area.inset(0f, -2f);
        area.inset(-1f, -1f);
    }
}
