/*
 * Copyright the original author or authors.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package de.schildbach.oeffi.util.locationview;

import android.content.Context;
import android.graphics.Rect;
import android.os.Build;
import android.util.AttributeSet;

import androidx.annotation.NonNull;
import androidx.appcompat.widget.AppCompatAutoCompleteTextView;

public class AutoCompleteTextViewExt extends AppCompatAutoCompleteTextView {
    public AutoCompleteTextViewExt(@NonNull final Context context) {
        super(context);
        construct();
    }

    public AutoCompleteTextViewExt(@NonNull final Context context, @androidx.annotation.Nullable final AttributeSet attrs) {
        super(context, attrs);
        construct();
    }

    public AutoCompleteTextViewExt(@NonNull final Context context, @androidx.annotation.Nullable final AttributeSet attrs, final int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        construct();
    }

    private void construct() {
        setThreshold(1);
    }

    private boolean alwaysOpen;

    public void setAlwaysOpen(final boolean alwaysOpen) {
        this.alwaysOpen = alwaysOpen;
    }

    public boolean isAlwaysOpen() {
        return alwaysOpen;
    }

    @Override
    public void showDropDown() {
        if (!isPopupShowing())
            forceRefreshAutoCompleteResults();
        super.showDropDown();
    }

    public void forceUpdate() {
        if (isPopupShowing()) {
            forceRefreshAutoCompleteResults();
        }
    }

    public void forceRefreshAutoCompleteResults() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // as of Android 10 ...
            refreshAutoCompleteResults();
            return;
        }

        // work-around
        final int selectionStart = getSelectionStart();
        final int selectionEnd = getSelectionEnd();
        setText(getText());
        setSelection(selectionStart, selectionEnd);
    }

    @Override
    public boolean enoughToFilter() {
        return alwaysOpen || super.enoughToFilter();
    }

    @Override
    protected void onFocusChanged(final boolean focused, final int direction, final Rect previouslyFocusedRect) {
        super.onFocusChanged(focused, direction, previouslyFocusedRect);
        if (focused && getAdapter() != null && alwaysOpen) {
            performFiltering(getText(), 0);
            showDropDown();
        }
    }
}
