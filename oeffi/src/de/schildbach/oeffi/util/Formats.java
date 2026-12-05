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

import android.annotation.SuppressLint;
import android.content.Context;
import android.text.format.DateFormat;
import android.text.format.DateUtils;

import de.schildbach.oeffi.Constants;
import de.schildbach.oeffi.R;
import de.schildbach.pte.dto.Line;
import de.schildbach.pte.dto.Location;
import de.schildbach.pte.dto.Position;
import de.schildbach.pte.dto.PTDate;

import java.text.DecimalFormatSymbols;
import java.util.Calendar;
import java.util.Date;
import java.util.GregorianCalendar;

public final class Formats {
    public static int parseInt(final String s, final int fallback) {
        try {
            return Integer.parseInt(s);
        } catch (final NumberFormatException nfe) {
            return fallback;
        }
    }

    public static String formatDate(final TimeZoneSelector timeZoneSelector, final PTDate timestamp) {
        return formatDate(timeZoneSelector, timestamp.getTime(), timestamp.getOffset());
    }

    public static String formatDate(final TimeZoneSelector timeZoneSelector, final Date date, final int offset) {
        return formatDate(timeZoneSelector, date.getTime(), offset);
    }

    public static String formatDate(final TimeZoneSelector timeZoneSelector, final long time, final int offset) {
        // return DateUtils.formatDateTime(context, time,
        //         DateUtils.FORMAT_SHOW_WEEKDAY | DateUtils.FORMAT_ABBREV_WEEKDAY
        //                 | DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_ABBREV_MONTH);
        return getDateFormat(timeZoneSelector, time, offset).format(time);
    }

    public static java.text.DateFormat getDateFormat(final TimeZoneSelector timeZoneSelector, final long time, final int offset) {
        final java.text.DateFormat dateFormat = DateFormat.getDateFormat(timeZoneSelector.context);
        dateFormat.setTimeZone(timeZoneSelector.getTimeZoneForOffset(time, offset));
        return dateFormat;
    }

    public static String formatDate(
            final TimeZoneSelector timeZoneSelector, final long now, final Date date, final int offset,
            final boolean abbreviate, final String todayString) {
        return formatDate(timeZoneSelector, now, date.getTime(), offset, abbreviate, todayString);
    }


    public static String formatDate(
            final TimeZoneSelector timeZoneSelector, final long now, final PTDate timestamp,
            final boolean abbreviate, final String todayString) {
        return formatDate(timeZoneSelector, now, timestamp.getTime(), timestamp.getOffset(), abbreviate, todayString);
    }

    public static String formatDate(
            final TimeZoneSelector timeZoneSelector, final long now, final long time, final int offset,
            final boolean abbreviate, final String todayString) {
        final Calendar timeCalendar = new GregorianCalendar(timeZoneSelector.getTimeZoneForOffset(time, offset));
        timeCalendar.setTimeInMillis(time);
        final int dayOfTime = timeCalendar.get(Calendar.DAY_OF_YEAR) + timeCalendar.get(Calendar.YEAR) * 1000;

        final Calendar nowCalendar = new GregorianCalendar();
        nowCalendar.setTimeInMillis(now);
        final int dayOfNow = nowCalendar.get(Calendar.DAY_OF_YEAR) + nowCalendar.get(Calendar.YEAR) * 1000;

        final int dayDiff = dayOfTime - dayOfNow;
        if (dayDiff == 0)
            return todayString;

        if (dayDiff == 1) // tomorrow
            return timeZoneSelector.context.getString(abbreviate ? R.string.time_tomorrow_abbrev : R.string.time_tomorrow);

        if (dayDiff == -1) // yesterday
            return timeZoneSelector.context.getString(abbreviate ? R.string.time_yesterday_abbrev : R.string.time_yesterday);

        if (-3 <= dayDiff && dayDiff <= 3) {
            // next or previous several days
            int flags = DateUtils.FORMAT_SHOW_WEEKDAY;
            if (abbreviate)
                flags |= DateUtils.FORMAT_ABBREV_WEEKDAY;
            return DateUtils.formatDateTime(timeZoneSelector.context, now + dayDiff * Constants.DAY_IN_MILLIS, flags);
        }

        // default
        return formatDate(timeZoneSelector, time, offset);
    }

    public static String formatDate(final TimeZoneSelector timeZoneSelector, final long now, final PTDate timestamp) {
        return formatDate(timeZoneSelector, now, timestamp, timestamp.getOffset());
    }

    public static String formatDate(final TimeZoneSelector timeZoneSelector, final long now, final Date date, final int offset) {
        return formatDate(timeZoneSelector, now, date.getTime(), offset);
    }

    public static String formatDate(final TimeZoneSelector timeZoneSelector, final long now, final long time, final int offset) {
        return formatDate(timeZoneSelector, now, time, offset, false);
    }

    public static String formatDate(final TimeZoneSelector timeZoneSelector, final long now, final long time, final int offset, final boolean abbreviate) {
        return formatDate(timeZoneSelector, now, time, offset, abbreviate, timeZoneSelector.context.getString(R.string.time_today));
    }

    public static String formatTime(final TimeZoneSelector timeZoneSelector, final Date date, final int offset) {
        if (date == null)
            return "?";
        return formatTime(timeZoneSelector, date.getTime(), offset);
    }

    public static String formatTime(final TimeZoneSelector timeZoneSelector, final PTDate timestamp) {
        if (timestamp == null)
            return "?";
        return formatTime(timeZoneSelector, timestamp.getTime(), timestamp.getOffset());
    }

    public static String formatTime(final TimeZoneSelector timeZoneSelector, final long time, final int offset) {
        return getTimeFormat(timeZoneSelector, time, offset).format(time);
    }

    public static java.text.DateFormat getTimeFormat(final TimeZoneSelector timeZoneSelector, final long time, final int offset) {
        final java.text.DateFormat timeFormat = DateFormat.getTimeFormat(timeZoneSelector.context);
        timeFormat.setTimeZone(timeZoneSelector.getTimeZoneForOffset(time, offset));
        return timeFormat;
    }

    public static String formatTime(final TimeZoneSelector timeZoneSelector, final long now, final long time, final int offset) {
        final String timeString = formatTime(timeZoneSelector, time, offset);

        final long diff = time - now;
        if (diff < -8 * 3600000 || diff > 8 * 3600000)
            return formatDate(timeZoneSelector, now, time, offset) + " " + timeString;

        return timeString;
    }

    public static String formatTimeDiff(final Context context, final Date from, final Date to) {
        return formatTimeDiff(context, from, to, true);
    }

    public static String formatTimeDiff(final Context context, final long from, final long to) {
        return formatTimeDiff(context, from, to, true);
    }

    public static String formatTimeDiff(final Context context, final Date from, final Date to, final boolean refIsNow) {
        if (to == null || from == null)
            return "?";
        return formatTimeDiff(context, from.getTime(), to.getTime(), refIsNow, false, true);
    }

    public static String formatTimeDiff(final Context context, final long from, final long to, final boolean refIsNow) {
        return formatTimeDiff(context, to - from, refIsNow);
    }

    public static String formatTimeDiff(
            final Context context,
            final long from, final long to,
            final boolean refIsNow,
            final boolean shortFormat, final boolean longFormat) {
        return formatTimeDiff(context, to - from, refIsNow, shortFormat, longFormat);
    }

    public static String formatTimeDiff(final Context context, final long diff) {
        return formatTimeDiff(context, diff, true, false, true);
    }

    public static String formatTimeDiff(final Context context, final long diff, final boolean refIsNow) {
        return formatTimeDiff(context, diff, refIsNow, false, false);
    }

    public static String formatTimeDiff(
            final Context context,
            final long diff, final boolean refIsNow,
            final boolean shortFormat, final boolean longFormat) {
        final long rel = Math.round(((float) diff) / Constants.MINUTE_IN_MILLIS);
        if (refIsNow) {
            if (rel >= 60) {
                if (shortFormat) {
                    if (rel > 24 * 60)
                        return context.getString(R.string.time_days, (rel + 720) / 1440);
                    else
                        return context.getString(R.string.time_hours, (rel + 30) / 60);
                } else {
                    final long mins = rel % 60;
                    final String s;
                    if (mins == 0)
                        s = context.getString(R.string.time_hours, rel / 60);
                    else
                        s = context.getString(R.string.time_hours_mins, rel / 60, mins);
                    if (longFormat)
                        return context.getString(R.string.time_long, s);
                    else
                        return s;
                }
            } else if (rel > 0) {
                if (shortFormat) {
                    return context.getString(R.string.time_min_short, rel);
                } else {
                    final String s = context.getString(R.string.time_min, rel);
                    if (longFormat)
                        return context.getString(R.string.time_long, s);
                    else
                        return s;
                }
            } else if (rel == 0) {
                return context.getString(R.string.time_now);
            } else {
                return context.getString(R.string.time_ago, -rel);
            }
        } else {
            if (rel >= 0)
                return context.getString(R.string.time_after, rel);
            else
                return context.getString(R.string.time_before, -rel);
        }
    }

    @SuppressLint("DefaultLocale")
    public static String formatTimeSpanHM(final long millis, final boolean forcePlus) {
        final long mins = Math.abs(millis) / Constants.MINUTE_IN_MILLIS;
        return String.format("%s%d:%02d", millis < 0 ? "-" : forcePlus ? "+" : "", mins / 60, mins % 60);
    }

    @SuppressLint("DefaultLocale")
    public static String formatTimeSpanMS(final long millis, final boolean forcePlus) {
        final long secs = Math.abs(millis) / Constants.SECOND_IN_MILLIS;
        return String.format("%s%d:%02d", millis < 0 ? "-" : forcePlus ? "+" : "", secs / 60, secs % 60);
    }

    @SuppressLint("DefaultLocale")
    public static String formatTimeSpanMorS(final long millis, final boolean forcePlus) {
        final long secs = Math.abs(millis) / Constants.SECOND_IN_MILLIS;
        final String sign = millis < 0 ? "-" : forcePlus ? "+" : "";
        if (secs > 90)
            return String.format("%s%d min", sign, secs / 60);
        return String.format("%s%d sec", sign, secs);
    }

    private static final String METER_SUFFIX = Constants.CHAR_HAIR_SPACE + "m";
    private static final String KILOMETER_SUFFIX = Constants.CHAR_HAIR_SPACE + "km";
    private static final String ZEROES = "000000000";

    public static String formatDistance(final double meters, final boolean forceKilometers) {
        if (forceKilometers)
            return formatDistanceExact(meters, forceKilometers);
        return formatDistanceEasyRead(meters);
    }

    public static String formatDistanceEasyRead(final double meters) {
        final boolean isNegative = meters < 0.0d;
        final int metersInt = (int) (isNegative ? -meters : meters);
        final String prefix = isNegative ? "-" : "";
        int exponent = 0;
        int mantissa = metersInt;
        while (mantissa >= 1000) {
            mantissa = mantissa / 10;
            exponent += 1;
        }
        while (mantissa >= 100) {
            mantissa = (mantissa + 5) / 10;
            exponent += 1;
        }

        if (exponent == 0)
            return prefix + String.valueOf(metersInt) + METER_SUFFIX;

        final String shortMantissa = String.valueOf(mantissa);
        if (exponent < 2)
            return prefix + shortMantissa.substring(0, 2) + ZEROES.substring(0, exponent) + METER_SUFFIX;
        else if (exponent < 3)
            return prefix + shortMantissa.substring(0, 1) + DecimalFormatSymbols.getInstance().getDecimalSeparator() + shortMantissa.substring(1, 2) + KILOMETER_SUFFIX;
        else
            return prefix + shortMantissa.substring(0, 2) + ZEROES.substring(0, exponent - 3) + KILOMETER_SUFFIX;
    }

    public static String formatDistanceExact(final double meters, final boolean forceKilometers) {
        final boolean isNegative = meters < 0.0d;
        final int metersInt = (int) (isNegative ? -meters : meters);
        final String prefix = isNegative ? "-" : "";
        if (!forceKilometers && metersInt < 1000)
            return prefix + String.valueOf(metersInt) + METER_SUFFIX;
        else if (metersInt < 1000 * 100)
            return prefix + String.valueOf(metersInt / 1000) + '.' + String.valueOf((metersInt % 1000) / 100) + KILOMETER_SUFFIX;
        else
            return prefix + String.valueOf(metersInt / 1000) + KILOMETER_SUFFIX;
    }

    public static String makeBreakablePositionName(final String originalName) {
        if (originalName == null) return null;
        if (originalName.length() <= 4) return originalName;
        // "\u200B" is a breakable whitespace with zero width
        return originalName
                .replaceAll("[ .]+", "\u200B")
                .replaceFirst("([-A-Z]*)([-0-9a-b]+)([-A-Z]*)", "$1\u200B$2\u200B$3")
                .replaceAll("\u200B+", "\u200B")
                .replaceAll("^\u200B", "")
                .replaceAll("\u200B$", "");
    }

    public static String makeBreakableStationName(final String originalName) {
        if (originalName == null) return null;
        // "\u200B" is a breakable whitespace with zero width
        return originalName
                .replaceAll("([-,.)])", "$1\u200B")
                .replaceAll("([(])", "\u200B$1");
    }

    public static String fullLocationNameIfDifferentPlace(final Location location, final Location refLocation) {
        return fullLocationNameIfDifferentPlace(location, refLocation, false);
    }

    public static String fullLocationNameIfDifferentPlace(final Location location, final Location refLocation, final boolean placeLast) {
        if (location == null)
            return null;
        if (refLocation != null
                && refLocation.place != null && location.place != null
                && location.name != null
                && location.place.equals(refLocation.place)) {
            return location.name;
        }
        return fullLocationName(location, placeLast);
    }

    public static String fullLocationName(final Location location) {
        return fullLocationName(location, false);
    }

    public static String fullLocationName(final Location location, final boolean placeLast) {
        return location == null ? null
                : location.place == null || location.name == null
                ? location.uniqueShortName()
                : placeLast
                ? location.name + ", " + location.place
                : location.place + ", " + location.name;
    }

    public static String formatPosition(final Context context, final Position position, final Line line) {
        // position: use german translation "Gleis" only for trains, otherwise use "Steig"
        return context.getString(
                line.isTrain() ? R.string.position_platform_train : R.string.position_platform,
                position);
    }
}
