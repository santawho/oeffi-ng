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

package de.schildbach.oeffi.util;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.text.format.DateFormat;
import android.view.MotionEvent;
import android.view.View;
import android.widget.DatePicker;
import android.widget.FrameLayout;
import android.widget.TimePicker;

import androidx.annotation.NonNull;

import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.concurrent.atomic.AtomicBoolean;

import de.schildbach.oeffi.R;

public class TimeAndDatePicker {
    public interface FinishedListener {
        void onTimeAndDatePicked(long timeMillis, boolean timeIsToday);
    }

    private final Activity context;
    private final TimeZoneSelector timeZoneSelector;
    private final FinishedListener finishedListener;

    private long timeMillis;
    private boolean timeIsToday;

    public TimeAndDatePicker(
            final Activity context,
            final TimeZoneSelector timeZoneSelector,
            final long initialTimeMillis,
            final boolean initialTimeIsToday,
            final FinishedListener finishedListener) {
        this.context = context;
        this.finishedListener = finishedListener;
        this.timeMillis = initialTimeMillis;
        this.timeIsToday = initialTimeIsToday;
        this.timeZoneSelector = timeZoneSelector;
    }

    public void show(final boolean startWithDate, final boolean endWithTime) {
        if (startWithDate)
            promptDate(endWithTime);
        else
            promptTime();
    }

    private void promptDate(final boolean jumpToTimeOnOk) {
        final Calendar calendar = getTimePickerCalendar();
        final int year = calendar.get(Calendar.YEAR);
        final int month = calendar.get(Calendar.MONTH);
        final int day = calendar.get(Calendar.DAY_OF_MONTH);

        final DatePickerDialog datePickerDialog = new DatePickerDialog(
                context, 0, (view, year1, month1, day1) -> {
            calendar.set(Calendar.YEAR, year1);
            calendar.set(Calendar.MONTH, month1);
            calendar.set(Calendar.DAY_OF_MONTH, day1);
            timeMillis = calendar.getTimeInMillis();
            timeIsToday = false;
            if (jumpToTimeOnOk)
                promptTime();
            else if (finishedListener != null)
                finishedListener.onTimeAndDatePicked(timeMillis, timeIsToday);
        }, year, month, day) {
            @Override
            public void onDateChanged(@NonNull final DatePicker view, final int year, final int month, final int dayOfMonth) {
                super.onDateChanged(view, year, month, dayOfMonth);
                onClick(this, BUTTON_POSITIVE);
                dismiss();
            }
        };
        datePickerDialog.show();
    };

    private void promptTime() {
        final Calendar calendar = getTimePickerCalendar();
        final int hour = calendar.get(Calendar.HOUR_OF_DAY);
        final int minute = calendar.get(Calendar.MINUTE);

        final AtomicBoolean changeToDate = new AtomicBoolean();
        final TimePickerDialog timePickerDialog = new TimePickerDialog(
                context, 0,
                (view, hour1, minute1) -> {
                    calendar.set(Calendar.HOUR_OF_DAY, hour1);
                    calendar.set(Calendar.MINUTE, minute1);
                    long timeInMillis = calendar.getTimeInMillis();
                    if (timeIsToday && timeInMillis - System.currentTimeMillis() < -3601000L) {
                        // time for today would be more than 1 hour in the past
                        // so it seems the user wants tomorrow, add 24h
                        timeInMillis += 24 * 3600000L;
                    }
                    this.timeMillis = timeInMillis;
                    if (changeToDate.get())
                        promptDate(false);
                    else if (finishedListener != null)
                        finishedListener.onTimeAndDatePicked(timeMillis, timeIsToday);
                }, hour, minute, DateFormat.is24HourFormat(context)) {
            private boolean fingerIsDown;
            private boolean isMinuteChanged;

            private void fireOk() {
                onClick(this, BUTTON_POSITIVE);
                dismiss();
            }

            @Override
            public void onTimeChanged(final TimePicker view, final int newHourOfDay, final int newMinute) {
                super.onTimeChanged(view, newHourOfDay, newMinute);
                if (newMinute != minute) {
                    isMinuteChanged = true;
                    if (!fingerIsDown)
                        fireOk();
                }
            }

            @Override
            public void setView(final View timePickerView) {
                // need to wrap the time picker into another frame view
                // to be able to intercept the touch events
                // which is only possible by overloading onInterceptTouchEvent()
                // which requires a new class!
                super.setView(new FrameLayout(timePickerView.getContext()) {
                    {
                        addView(timePickerView);
                    }

                    @Override
                    public boolean onInterceptTouchEvent(final MotionEvent ev) {
                        final int action = ev.getAction();
                        switch (action) {
                            case MotionEvent.ACTION_DOWN:
                                fingerIsDown = true;
                                break;
                            case MotionEvent.ACTION_UP:
                                fingerIsDown = false;
                                if (isMinuteChanged)
                                    fireOk();
                                break;
                        }
                        return super.onInterceptTouchEvent(ev);
                    }
                });
            }
        };
        timePickerDialog.setButton(AlertDialog.BUTTON_NEUTRAL,
                context.getString(R.string.timeanddatepicker_date), (dialog, which) -> {
            changeToDate.set(true);
            timePickerDialog.onClick(dialog, AlertDialog.BUTTON_POSITIVE);
        });
        timePickerDialog.show();
    };

    private Calendar getTimePickerCalendar() {
        final Calendar calendar = new GregorianCalendar(timeZoneSelector.getInputTimeZone());
        calendar.setTimeInMillis(timeMillis);
        return calendar;
    }
}
