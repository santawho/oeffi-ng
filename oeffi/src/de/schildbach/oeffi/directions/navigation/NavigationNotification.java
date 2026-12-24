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

package de.schildbach.oeffi.directions.navigation;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.os.PowerManager;
import android.provider.Settings;
import android.service.notification.StatusBarNotification;
import android.view.View;
import android.widget.RemoteViews;

import androidx.annotation.Nullable;
import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.app.ServiceCompat;
import androidx.core.content.ContextCompat;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

import de.schildbach.oeffi.Application;
import de.schildbach.oeffi.OeffiActivity;
import de.schildbach.oeffi.R;
import de.schildbach.oeffi.directions.QueryTripRunnable;
import de.schildbach.oeffi.directions.TripDetailsActivity;
import de.schildbach.oeffi.directions.TripUtils;
import de.schildbach.oeffi.pebble.PebbleBridge;
import de.schildbach.oeffi.pebble.PebbleProtocol;
import de.schildbach.oeffi.tripeval.TripRenderer;
import de.schildbach.oeffi.util.ClockUtils;
import de.schildbach.oeffi.util.Formats;
import de.schildbach.oeffi.util.Objects;
import de.schildbach.oeffi.util.ResourceUri;
import de.schildbach.oeffi.util.ResourceUtil;
import de.schildbach.oeffi.util.TimeZoneSelector;
import de.schildbach.oeffi.util.ViewUtils;
import de.schildbach.pte.dto.Destination;
import de.schildbach.pte.provider.db.DbProvider;
import de.schildbach.pte.NetworkId;
import de.schildbach.pte.dto.JourneyRef;
import de.schildbach.pte.dto.Line;
import de.schildbach.pte.dto.Location;
import de.schildbach.pte.dto.PTDate;
import de.schildbach.pte.dto.Position;
import de.schildbach.pte.dto.Product;
import de.schildbach.pte.dto.Stop;
import de.schildbach.pte.dto.Trip;

public class NavigationNotification {
    public static final String PREFS_KEY_NAVIGATION_SOUND_CHANNEL_RIDE = "navigation_sound_channel_ride";
    public static final String PREFS_KEY_NAVIGATION_SOUND_CHANNEL_TRANSFER = "navigation_sound_channel_transfer";
    public static final String PREFS_KEY_NAVIGATION_SOUND_CHANNEL_DISPLAY_ON = "navigation_sound_channel_display_on";
    public static final String PREFS_KEY_NAVIGATION_SOUND_CHANNEL_HEADSET = "navigation_sound_channel_headset";
    public static final String PREFS_KEY_NAVIGATION_USE_SOUND_CHANNEL_DISPLAY_ON = "navigation_use_sound_channel_display_on";
    public static final String PREFS_KEY_NAVIGATION_USE_SOUND_CHANNEL_HEADSET = "navigation_use_sound_channel_headset";
    public static final String PREFS_KEY_NAVIGATION_SPEECH_OUTPUT = "navigation_speech_output";
    public static final String PREFS_KEY_NAVIGATION_REDUCED_SOUNDS = "navigation_reduced_sounds";
    public static final String PREFS_KEY_NAVIGATION_FULL_SOUNDS_WHEN_SPEAKING = "navigation_full_sounds_when_speaking";
    public static final String PREFS_KEY_NAVIGATION_REFRESH_BEEP = "navigation_refresh_beep";
    public static final String PREFS_KEY_NOTIFICATIONS_ENABLED = "navigation_notifications_enabled";
    public static final String PREFS_KEY_NOTIFICATIONS_SPEECH_LANGUAGE_AS_PROVIDER = "navigation_speech_language_as_provider";
    public static final String PREFS_KEY_NOTIFICATIONS_CHANGES_SHOW_WHEN = "navigation_notification_changes_show_when";
    public static final String PREFS_KEY_NOTIFICATIONS_CHANGES_REMOVE_WHEN = "navigation_notification_changes_remove_when";
    public static final String PREFS_KEY_NOTIFICATIONS_DIRECTIONS_SHOW_WHEN = "navigation_notification_directions_show_when";
    public static final String PREFS_KEY_NOTIFICATIONS_DIRECTIONS_REMOVE_WHEN = "navigation_notification_directions_remove_when";
    public static final String PREFS_KEY_NOTIFICATIONS_REMIND_2_MINUTES = "navigation_notifications_remind_2_minutes";
    public static final String PREFS_KEY_NOTIFICATIONS_REMIND_6_MINUTES = "navigation_notifications_remind_6_minutes";
    public static final String PREFS_KEY_NOTIFICATIONS_REMIND_2_MINUTES_PREVIEW = "navigation_notifications_remind_2_minutes_preview";
    public static final String PREFS_KEY_NOTIFICATIONS_REMIND_6_MINUTES_PREVIEW = "navigation_notifications_remind_6_minutes_preview";
    public static final String NOTIFICATION_GROUP_EVENTS = "events";
    public static final String NOTIFICATION_GROUP_GUIDES = "guides";

    private static final int SOUND_ALARM = R.raw.nav_alarm;
    private static final int SOUND_REMIND_VIA_NOTIFICATION = -1;
    private static final int SOUND_REMIND_NORMAL = R.raw.nav_remind_down;
    private static final int SOUND_REMIND_IMPORTANT = R.raw.nav_remind_downup;
    private static final int SOUND_REMIND_NEXTLEG = R.raw.nav_remind_up;
    private static final int SOUND_PREVIEW = 1001;
    private static String notificationTitleForChanges;
    private static String notificationTitleForDirections;

    private static int getActualSound(final int soundId, final boolean withSpeech) {
        int newId = soundId;
        if (soundId == SOUND_PREVIEW) {
            newId = 0;
        } else {
            final boolean reducedSounds =
                    prefs.getBoolean(PREFS_KEY_NAVIGATION_REDUCED_SOUNDS, false)
                    || (withSpeech && !prefs.getBoolean(PREFS_KEY_NAVIGATION_FULL_SOUNDS_WHEN_SPEAKING, false));
            if (reducedSounds) {
                if (soundId == SOUND_ALARM)
                    newId = R.raw.nav_lowvolume_alarm;
                else if (soundId == SOUND_REMIND_NORMAL)
                    newId = R.raw.nav_lowvolume_remind_down;
                else if (soundId == SOUND_REMIND_IMPORTANT)
                    newId = R.raw.nav_lowvolume_remind_downup;
                else if (soundId == SOUND_REMIND_NEXTLEG)
                    newId = R.raw.nav_lowvolume_remind_up;
            }
        }
        return newId;
    }

    private static final String CHANNEL_ID_FOREGROUND_SERVICE = "foregroundservice";
    private static final String CHANNEL_ID_GUIDE = "navigation";
    private static final String CHANNEL_ID_CHANGES = "navigation-changes-low";
    private static final String CHANNEL_ID_CHANGES_HIGH = "navigation-changes";
    private static final String CHANNEL_ID_DIRECTIONS = "navigation-directions";
    private static final String CHANNEL_ID_DIRECTIONS_HIGH = "navigation-directions-high";
    private static final String TAG_PREFIX_COMMON = NavigationNotification.class.getName() + ":";
    private static final String TAG_PREFIX_GUIDE = TAG_PREFIX_COMMON + "guide:";
    private static final String TAG_PREFIX_CHANGES = TAG_PREFIX_COMMON + "changes:";
    private static final String TAG_PREFIX_DIRECTIONS = TAG_PREFIX_COMMON + "directions:";

    private static final long KEEP_NOTIFICATION_FOR_MINUTES = 30;
    private static final long REMINDER_FIRST_MS = 6 * 60 * 1000;
    private static final long REMINDER_SECOND_MS = 2 * 60 * 1000;
    private static final long INHIBIT_FAST_REFRESH_MS = 10 * 1000;
    private static final int ACTION_REFRESH = 1;
    private static final int ACTION_DELETE = 2;
    private static final String INTENT_EXTRA_ACTION = NavigationNotification.class.getName() + ".action";
    private static final String EXTRA_INTENTDATA = NavigationNotification.class.getName() + ".intentdata";
    private static final String EXTRA_LASTNOTIFIED = NavigationNotification.class.getName() + ".lastnotified";
    private static final String EXTRA_CONFIGURATION = NavigationNotification.class.getName() + ".config";
    private static final String EXTRA_DATA = NavigationNotification.class.getName() + ".data";
    public static final String ACTION_UPDATE_TRIGGER = NavigationNotification.class.getName() + ".updatetrigger";
    private static final long[] VIBRATION_PATTERN_REMIND = { 0, 1000, 500, 1500 };
    private static final long[] VIBRATION_PATTERN_ALARM = { 0, 1000, 500, 1500, 1000, 1000, 500, 1500 };

    private static final Logger log = LoggerFactory.getLogger(NavigationNotification.class);

    private static boolean notificationChannelsCreated;

    private static SharedPreferences prefs;

    private static boolean useForegroundService;
    private static boolean showFixedForegroundNotification;
    private static boolean showChangesEventsWithHighPriority;
    private static boolean showDirectionEventsWithHighPriority;

    public static void startup(final Context context) {
        prefs = Application.getInstance().getSharedPreferences();
        // useForegroundService = Build.VERSION.SDK_INT >= 35
        //         ^ prefs.getBoolean("navigation_invert_use_foreground_service", false);
        useForegroundService = false;
        showFixedForegroundNotification = Build.VERSION.SDK_INT >= 35;

        createNotificationChannels(context);
        DeviceWakeupReceiver.register(context);
    }

    private static void createNotificationChannels(final Context context) {
        TravelAlarmManager.createNotificationChannels(context);
        if (notificationChannelsCreated)
            return;

        createForegroundServiceChannel(context);
        createInstructionsChannel(context);
        createChangesChannel(context);
        createDirectionsChannel(context);

        notificationTitleForChanges = context.getString(R.string.navigation_event_notify_changes_title);
        notificationTitleForDirections = context.getString(R.string.navigation_event_notify_directions_title);

        notificationChannelsCreated = true;
    }

    public static class DeviceWakeupReceiver extends BroadcastReceiver {
        public static void register(final Context context) {
            final IntentFilter intentFilter = new IntentFilter();
            intentFilter.addAction(Intent.ACTION_SCREEN_ON); // screen being turned on
            intentFilter.addAction(Intent.ACTION_USER_PRESENT); // screen being unlocked
            ContextCompat.registerReceiver(context, new DeviceWakeupReceiver(), intentFilter, ContextCompat.RECEIVER_EXPORTED);
        }

        @Override
        public void onReceive(final Context context, final Intent intent) {
            onDeviceWakingUp(context);
        }
    }

    private static void createForegroundServiceChannel(final Context context) {
        if (!showFixedForegroundNotification)
            return;

        final CharSequence name = context.getString(R.string.navigation_foreground_service_channel_name);
        final String description = context.getString(R.string.navigation_foreground_service_channel_description);
        final NotificationChannel channel = new NotificationChannel(CHANNEL_ID_FOREGROUND_SERVICE, name, NotificationManager.IMPORTANCE_LOW);
        channel.setDescription(description);
        channel.setSound(null, null);
        channel.setLockscreenVisibility(Notification.VISIBILITY_PRIVATE);
        getNotificationManager(context).createNotificationChannel(channel);
    }

    private static void createInstructionsChannel(final Context context) {
        final CharSequence name = context.getString(R.string.navigation_notification_channel_name);
        final String description = context.getString(R.string.navigation_notification_channel_description);
        final NotificationChannel channel = new NotificationChannel(CHANNEL_ID_GUIDE, name, NotificationManager.IMPORTANCE_HIGH);
        channel.setDescription(description);
        channel.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        // channel.enableVibration(true);
        channel.setVibrationPattern(VIBRATION_PATTERN_REMIND);
        if (SOUND_REMIND_VIA_NOTIFICATION >= 0) {
            final int usage = getAudioUsageForSound(context, SOUND_REMIND_VIA_NOTIFICATION, false);
            channel.setSound(ResourceUri.fromResource(context, SOUND_REMIND_VIA_NOTIFICATION),
                    new AudioAttributes.Builder().setUsage(usage).build());
        } else {
            channel.setSound(null, null);
        }
        getNotificationManager(context).createNotificationChannel(channel);
    }

    private static void createChangesChannel(final Context context) {
        showChangesEventsWithHighPriority = prefs.getBoolean("navigation_notifications_changes_high_priority", true);
        final NotificationManagerCompat notificationManager = getNotificationManager(context);

        final NotificationChannel channelHigh = new NotificationChannel(CHANNEL_ID_CHANGES_HIGH,
                context.getString(R.string.navigation_notification_channel_changes_high_name),
                NotificationManager.IMPORTANCE_HIGH);
        channelHigh.setDescription(context.getString(R.string.navigation_notification_channel_changes_high_description));
        channelHigh.setSound(null, null);
        channelHigh.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        // channel.setGroup(EVENT_NOTIFICATION_GROUP);
        notificationManager.createNotificationChannel(channelHigh);

        final NotificationChannel channelLow = new NotificationChannel(CHANNEL_ID_CHANGES,
                context.getString(R.string.navigation_notification_channel_changes_name),
                NotificationManager.IMPORTANCE_DEFAULT);
        channelLow.setDescription(context.getString(R.string.navigation_notification_channel_changes_description));
        channelLow.setSound(null, null);
        channelLow.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        // channel.setGroup(EVENT_NOTIFICATION_GROUP);
        notificationManager.createNotificationChannel(channelLow);
    }

    private static void createDirectionsChannel(final Context context) {
        showDirectionEventsWithHighPriority = prefs.getBoolean("navigation_notifications_direction_high_priority", false);
        final NotificationManagerCompat notificationManager = getNotificationManager(context);

        final NotificationChannel channelHigh = new NotificationChannel(CHANNEL_ID_DIRECTIONS_HIGH,
                context.getString(R.string.navigation_notification_channel_directions_high_name),
                NotificationManager.IMPORTANCE_HIGH);
        channelHigh.setDescription(context.getString(R.string.navigation_notification_channel_directions_high_description));
        channelHigh.setSound(null, null);
        channelHigh.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        // channel.setGroup(EVENT_NOTIFICATION_GROUP);
        notificationManager.createNotificationChannel(channelHigh);

        final NotificationChannel channelLow = new NotificationChannel(CHANNEL_ID_DIRECTIONS,
                context.getString(R.string.navigation_notification_channel_directions_name),
                NotificationManager.IMPORTANCE_DEFAULT);
        channelLow.setDescription(context.getString(R.string.navigation_notification_channel_directions_description));
        channelLow.setSound(null, null);
        channelLow.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        // channel.setGroup(EVENT_NOTIFICATION_GROUP);
        notificationManager.createNotificationChannel(channelLow);
    }

    private static NotificationManagerCompat getNotificationManager(final Context context) {
        // return (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        return NotificationManagerCompat.from(context);
    }

    private static int getAudioStreamForSound(final int soundId) {
        return AudioManager.STREAM_NOTIFICATION;
    }

    private static int getAudioUsageForSound(final Context context, final int soundId, final boolean onRide) {
        int usage = AudioAttributes.USAGE_NOTIFICATION_EVENT;
        String prefKey = null;
        final boolean useDisplayOnChannel;
        if (NavigationNotification.prefs.getBoolean(PREFS_KEY_NAVIGATION_USE_SOUND_CHANNEL_DISPLAY_ON, true)) {
            useDisplayOnChannel = !((KeyguardManager) context.getSystemService(Context.KEYGUARD_SERVICE)).isKeyguardLocked();
        } else {
            useDisplayOnChannel = false;
        }
        final boolean useHeadsetChannel;
        if (NavigationNotification.prefs.getBoolean(PREFS_KEY_NAVIGATION_USE_SOUND_CHANNEL_HEADSET, true)) {
            useHeadsetChannel = NotificationSoundManager.getInstance().isHeadsetConnected();
        } else {
            useHeadsetChannel = false;
        }
        if (useHeadsetChannel) {
            prefKey = PREFS_KEY_NAVIGATION_SOUND_CHANNEL_HEADSET;
        } else if (useDisplayOnChannel) {
            prefKey = PREFS_KEY_NAVIGATION_SOUND_CHANNEL_DISPLAY_ON;
        } else if (soundId == SOUND_REMIND_NORMAL
                || soundId == SOUND_REMIND_IMPORTANT
                || soundId == SOUND_ALARM
                || soundId == SOUND_PREVIEW) {
            prefKey = onRide
                    ? PREFS_KEY_NAVIGATION_SOUND_CHANNEL_RIDE
                    : PREFS_KEY_NAVIGATION_SOUND_CHANNEL_TRANSFER;
        } else if (soundId == SOUND_REMIND_NEXTLEG) {
            prefKey = PREFS_KEY_NAVIGATION_SOUND_CHANNEL_RIDE;
        }
        if (prefKey != null) {
            switch (prefKey) {
                case PREFS_KEY_NAVIGATION_SOUND_CHANNEL_HEADSET:
                    usage = AudioAttributes.USAGE_MEDIA;
                    break;
                case PREFS_KEY_NAVIGATION_SOUND_CHANNEL_DISPLAY_ON:
                    usage = AudioAttributes.USAGE_NOTIFICATION_EVENT;
                    break;
                case PREFS_KEY_NAVIGATION_SOUND_CHANNEL_RIDE:
                    usage = AudioAttributes.USAGE_NOTIFICATION_EVENT;
                    break;
                case PREFS_KEY_NAVIGATION_SOUND_CHANNEL_TRANSFER:
                    usage = AudioAttributes.USAGE_ALARM;
                    break;
            }
            final String usageName = NavigationNotification.prefs.getString(prefKey, null);
            if (usageName != null) {
                try {
                    usage = AudioAttributes.class.getField(usageName).getInt(null);
                } catch (final NoSuchFieldException | IllegalAccessException e) {
                    log.error("bad sound usage: {}", usageName, e);
                }
            }
        }
        return usage;
    }

    private static final String[] REQUIRED_PERMISSIONS = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ? new String[]{
            Manifest.permission.POST_NOTIFICATIONS,
//            Manifest.permission.SCHEDULE_EXACT_ALARM,
//            Manifest.permission.USE_EXACT_ALARM,
    } : new String[]{};

    public static boolean requestPermissions(final Activity activity, final int requestCode) {
        boolean all = true;
        for (final String permission : REQUIRED_PERMISSIONS) {
            if (ContextCompat.checkSelfPermission(activity, permission) != PackageManager.PERMISSION_GRANTED)
                all = false;
        }
        if (all)
            return true;
        ActivityCompat.requestPermissions(activity, REQUIRED_PERMISSIONS, requestCode);
        return false;
    }

    private static Notification getActiveNotification(final Context context, final String notificationTag) {
        log.info("looking for active notifications for tag={}", notificationTag);
        StatusBarNotification latestStatusBarNotification = null;
        final List<StatusBarNotification> activeNotifications =
                getNotificationManager(context).getActiveNotifications();
        for (final StatusBarNotification statusBarNotification : activeNotifications) {
            final int id = statusBarNotification.getId();
            final String tag = useForegroundService
                    ? notificationTagsById.get(id)
                    : statusBarNotification.getTag();
            if (tag == null || !tag.equals(notificationTag)) {
                log.info("found other notification with tag={}", tag);
            } else {
                log.info("found matching notification with posttime={}, id={}, key={}",
                        statusBarNotification.getPostTime(),
                        id,
                        statusBarNotification.getKey());
                if (latestStatusBarNotification == null
                        || latestStatusBarNotification.getPostTime() < statusBarNotification.getPostTime()) {
                    latestStatusBarNotification = statusBarNotification;
                }
            }
        }
        if (latestStatusBarNotification == null)
            return null;
        return latestStatusBarNotification.getNotification();
    }

    public static long refreshAllGuides(final Context context) {
        final AtomicLong minRefreshAt = new AtomicLong(Long.MAX_VALUE);
        forAllActiveNotifications(context, "refresh", navigationNotification -> {
            final long refreshAt = navigationNotification.refresh(false, false, false, 0);
            if (refreshAt > 0 && refreshAt < minRefreshAt.get())
                minRefreshAt.set(refreshAt);
            return true;
        });
        return minRefreshAt.get();
    }

    public static boolean requestAction(
            final Context context,
            final boolean speakInstruction,
            final boolean showInformation,
            final long delayMs) {
        final long delayUntil = delayMs <= 0 ? 0 : System.currentTimeMillis() + delayMs;
        final AtomicBoolean anythingDone = new AtomicBoolean();
        forAllActiveNotifications(context, "speak", navigationNotification -> {
            NavigationAlarmManager.runOnHandlerThread(() -> {
                navigationNotification.refresh(true, false, speakInstruction, delayUntil);
                // navigationNotification.update(null, speakInstruction, delayUntil);
            });
            if (showInformation) {
                context.startActivity(navigationNotification.getActivityIntent(
                        TripNavigatorActivity.DELETEREQUEST_NOT_REQUESTED,
                        TripDetailsActivity.Page.NEXT_EVENT,
                        null));
            }
            anythingDone.set(true);
            return false; // only the first
        });
        return anythingDone.get();
    }

    public static boolean isTripUnderNavigation(final Context context, final String aTripId) {
        final AtomicBoolean found = new AtomicBoolean(false);
        forAllActiveNotifications(context, "getTripIds", navigationNotification -> {
            final String tripId = navigationNotification.intentData.trip.getUniqueId();
            if (aTripId.equals(tripId)) {
                found.set(true);
                return false;
            }
            return true;
        });
        return found.get();
    }

    public static NavigationNotification findActive(final Context context) {
        final AtomicReference<NavigationNotification> found = new AtomicReference<>();
        forAllActiveNotifications(context, "findActive", navigationNotification -> {
            found.set(navigationNotification);
            return false;
        });
        return found.get();
    }

    /* Starts navigating a trip without opening TripNavigatorActivity, as that activity would do on its first update. */
    public static boolean startHeadless(final Context context, final NetworkId network, final Trip trip) {
        if (!NavigationAlarmManager.getInstance().checkPermission(null))
            return false;
        final QueryTripRunnable.TripRequestData requestData = new QueryTripRunnable.TripRequestData();
        requestData.from = trip.from;
        requestData.to = trip.to;
        requestData.date = trip.getMinTime();
        requestData.dep = true;
        final TripDetailsActivity.RenderConfig renderConfig = new TripDetailsActivity.RenderConfig();
        renderConfig.queryTripsRequestData = requestData;
        final Intent intent = TripNavigatorActivity.buildStartIntent(context, network, trip, renderConfig,
                TripNavigatorActivity.DELETEREQUEST_NOT_REQUESTED, TripDetailsActivity.Page.NEXT_EVENT, null, false);
        NavigationAlarmManager.runOnHandlerThread(() -> {
            final NavigationNotification navigationNotification = new NavigationNotification(intent);
            final Configuration configuration = Objects.clone(navigationNotification.getConfiguration());
            configuration.soundEnabled = true;
            navigationNotification.internUpdateFromForeground(trip, configuration);
        });
        return true;
    }

    public static void stopFromWatch(final Context context) {
        final NavigationNotification navigationNotification = findActive(context);
        NavigationAlarmManager.runOnHandlerThread(() -> {
            if (navigationNotification != null)
                navigationNotification.remove();
            PebbleBridge.onNavigationStoppedFromWatch(context,
                    navigationNotification != null ? navigationNotification.getTrip() : null);
        });
    }

    public static boolean refreshFromWatch(final Context context) {
        final NavigationNotification navigationNotification = findActive(context);
        if (navigationNotification == null)
            return false;
        NavigationAlarmManager.runOnHandlerThread(() ->
                navigationNotification.refresh(true, false, false, 0));
        return true;
    }

    private static void forAllActiveNotifications(
            final Context context,
            final String logText,
            final Function<NavigationNotification, Boolean> action) {
        final List<StatusBarNotification> activeNotifications =
                getNotificationManager(context).getActiveNotifications();
        for (final StatusBarNotification statusBarNotification : activeNotifications) {
            final int id = statusBarNotification.getId();
            final String tag = useForegroundService
                    ? notificationTagsById.get(id)
                    : statusBarNotification.getTag();
            if (tag == null || !tag.startsWith(TAG_PREFIX_GUIDE))
                continue;
            log.info("{} notification with tag={} posttime={}, id={}, key={}",
                    logText,
                    tag,
                    statusBarNotification.getPostTime(),
                    id,
                    statusBarNotification.getKey());
            final Notification notification = statusBarNotification.getNotification();
            final Bundle extras = notification.extras;
            if (extras == null)
                continue;
            if (!action.apply(new NavigationNotification(notification, tag, null)))
                break;
        }
    }

    public static void removeAllGuides(final Context context) {
        forAllActiveNotifications(context, "removeAll", navigationNotification -> {
            PebbleBridge.onNavigationEnded(context, navigationNotification.getTrip());
            return true;
        });
        final NotificationManagerCompat notificationManager = getNotificationManager(context);
        final List<StatusBarNotification> activeNotifications =
                notificationManager.getActiveNotifications();
        for (final StatusBarNotification statusBarNotification : activeNotifications) {
            final int id = statusBarNotification.getId();
            final String tag = useForegroundService
                    ? notificationTagsById.get(id)
                    : statusBarNotification.getTag();
            if (tag == null || !tag.startsWith(TAG_PREFIX_GUIDE))
                continue;
            notificationManager.cancel(null, id); // .cancel(tag, id);
        }
    }

    public static void remove(final OeffiActivity context, final Intent intent) {
        NavigationAlarmManager.runOnHandlerThread(() -> {
            final NavigationNotification navigationNotification = new NavigationNotification(intent);
            navigationNotification.remove();
            PebbleBridge.onNavigationEnded(context, navigationNotification.getTrip());
        });
    }

    private static final int NOTIFICATION_ID_BASE = 47110000;
    private static final Map<String, Integer> notificationIdsByTag = new HashMap<>();
    private static final Map<Integer, String> notificationTagsById = new HashMap<>();

    private static int getNotificationIdByTag(final String notificationTag, final boolean create) {
        if (notificationTag == null)
            return 0;
        synchronized (notificationIdsByTag) {
            final Integer id = notificationIdsByTag.get(notificationTag);
            if (id != null)
                return id;
            if (!create)
                return 0;
            int newId = NOTIFICATION_ID_BASE;
            while (notificationTagsById.get(newId) != null)
                newId += 1;
            notificationIdsByTag.put(notificationTag, newId);
            notificationTagsById.put(newId, notificationTag);
            return newId;
        }
    }

    public static class MediaPlaybackForegroundService extends Service {
        public static MediaPlaybackForegroundService instance;

        @Override
        public void onCreate() {
            instance = this;
            super.onCreate();
        }

        @Override
        public void onDestroy() {
            if (instance == this)
                instance = null;
            super.onDestroy();
        }

        @Nullable
        @Override
        public IBinder onBind(final Intent intent) {
            return null;
        }

        @Override
        public int onStartCommand(final Intent intent, final int flags, final int startId) {
            if (showFixedForegroundNotification && Build.VERSION.SDK_INT >= 35) {
                final String contentText = getString(R.string.navigation_foreground_service_notification_text);
                final Notification notification = new NotificationCompat.Builder(this, CHANNEL_ID_FOREGROUND_SERVICE)
                        .setOngoing(true)
                        .setSilent(true)
                        .setSmallIcon(R.drawable.ic_oeffi_directions_grey600_36dp)
                        .setStyle(new NotificationCompat.BigTextStyle().bigText(contentText))
                        .setContentIntent(PendingIntent.getActivity(
                                this,
                                0,
                                new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                                        .putExtra(Settings.EXTRA_APP_PACKAGE, this.getPackageName())
                                        .putExtra(Settings.EXTRA_CHANNEL_ID, CHANNEL_ID_FOREGROUND_SERVICE),
                                PendingIntent.FLAG_IMMUTABLE))
                        .build();
                try {
                    ServiceCompat.startForeground(MediaPlaybackForegroundService.instance,
                            NOTIFICATION_ID_BASE - 1, notification,
                            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
                } catch (final Exception e) {
                    log.error("error executing ServiceCompat.startForeground", e);
                }
            }

            return super.onStartCommand(intent, flags, startId);
        }
    }

    public static void startForegroundService(final Context context) {
        if (MediaPlaybackForegroundService.instance != null)
            return;
        if (useForegroundService || showFixedForegroundNotification) {
            context.startForegroundService(new Intent(context, MediaPlaybackForegroundService.class));
        }
    }

    private static final String S_ISSUE_NEVER = "never";
    private static final String S_ISSUE_WHEN_LOCKED = "when-locked";
    private static final String S_ISSUE_WHEN_UNLOCKED = "when-unlocked";
    private static final String S_ISSUE_WHEN_OFF = "when-off";
    private static final String S_ISSUE_WHEN_ON = "when-on";
    private static final String S_ISSUE_ALWAYS = "always";
    private static final int I_ISSUE_NEVER = 0;
    private static final int I_ISSUE_ALWAYS = -1;
    private static final int I_ISSUE_WHEN_LOCKED = -2;
    private static final int I_ISSUE_WHEN_OFF = -3;
    private static final int I_ISSUE_WHEN_ON = -4;
    private static final int I_ISSUE_WHEN_UNLOCKED = -5;

    private static int getIssueConfig(final String prefKey) {
        final String value = prefs.getString(prefKey, S_ISSUE_NEVER);
        if (S_ISSUE_WHEN_LOCKED.equals(value))
            return I_ISSUE_WHEN_LOCKED;
        if (S_ISSUE_WHEN_UNLOCKED.equals(value))
            return I_ISSUE_WHEN_UNLOCKED;
        if (S_ISSUE_WHEN_OFF.equals(value))
            return I_ISSUE_WHEN_OFF;
        if (S_ISSUE_WHEN_ON.equals(value))
            return I_ISSUE_WHEN_ON;
        if (S_ISSUE_ALWAYS.equals(value))
            return I_ISSUE_ALWAYS;
        return I_ISSUE_NEVER;
    }

    private static final String S_REMOVE_NEVER = "never";
    private static final String S_REMOVE_WHEN_UNLOCKED = "when-unlocked";
    private static final String S_REMOVE_WHEN_ON = "when-on";
    private static final int I_REMOVE_NEVER = 0;
    private static final int I_REMOVE_WHEN_UNLOCKED = -1;
    private static final int I_REMOVE_WHEN_ON = -2;

    private static int getRemoveConfig(final String prefKey) {
        if (prefs == null)
            return I_REMOVE_NEVER;
        final String value = prefs.getString(prefKey, S_REMOVE_NEVER);
        if (Character.isDigit(value.charAt(0)))
            return Integer.parseInt(value) * 1000;
        if (S_REMOVE_WHEN_UNLOCKED.equals(value))
            return I_REMOVE_WHEN_UNLOCKED;
        if (S_REMOVE_WHEN_ON.equals(value))
            return I_REMOVE_WHEN_ON;
        return I_REMOVE_NEVER;
    }

    private static void onDeviceWakingUp(final Context context) {
        // the screen has just either been turned on or unlocked
        final boolean isScreenOn = ((PowerManager) context.getSystemService(Context.POWER_SERVICE)).isInteractive();
        final boolean isUnlocked = !((KeyguardManager) context.getSystemService(Context.KEYGUARD_SERVICE)).isKeyguardLocked();
        log.info("device waking up, the screen now is {} {}", isScreenOn ? "on" : "off", isUnlocked ? "unlocked" : "locked");

        if (prefs.getBoolean(PREFS_KEY_NOTIFICATIONS_ENABLED, false))
            cleanupEventNotifications(context, isScreenOn, isUnlocked);
    }

    private static void cleanupEventNotifications(
            final Context context,
            final boolean isScreenOn,
            final boolean isUnlocked) {
        final int removeChangesWhen = getRemoveConfig(PREFS_KEY_NOTIFICATIONS_CHANGES_REMOVE_WHEN);
        final int removeDirectionsWhen = getRemoveConfig(PREFS_KEY_NOTIFICATIONS_DIRECTIONS_REMOVE_WHEN);

        final long now = System.currentTimeMillis();
        final NotificationManagerCompat notificationManager = getNotificationManager(context);
        final List<StatusBarNotification> activeNotifications =
                notificationManager.getActiveNotifications();
        for (final StatusBarNotification statusBarNotification : activeNotifications) {
            final String tag = statusBarNotification.getTag();
            if (tag == null)
                continue;

            final int removeWhen;
            if (tag.startsWith(TAG_PREFIX_CHANGES))
                removeWhen = removeChangesWhen;
            else if (tag.startsWith(TAG_PREFIX_DIRECTIONS))
                removeWhen = removeDirectionsWhen;
            else
                continue;

            if (removeWhen > 0) {
                if (now - statusBarNotification.getPostTime() < removeWhen)
                    continue;
            } else if (removeWhen == I_REMOVE_WHEN_UNLOCKED) {
                if (!isUnlocked)
                    continue;
            } else if (removeWhen == I_REMOVE_WHEN_ON) {
                if (!isScreenOn)
                    continue;
            } else {
                continue;
            }
            final int id = statusBarNotification.getId();
            notificationManager.cancel(tag, id);
        }
    }

    private static class EventNotificationData {
        final boolean isChangeEvent;
        final String title;
        final String message;

        EventNotificationData(
                final boolean isChangeEvent,
                final String title,
                final String message) {
            this.isChangeEvent = isChangeEvent;
            this.title = title;
            this.message = message;
        }

        static EventNotificationData changeEvent(final String message) {
            return new EventNotificationData(true, notificationTitleForChanges, message);
        }

        static EventNotificationData directionsEvent(final String message) {
            return new EventNotificationData(false, notificationTitleForDirections, message);
        }
    }

    private static int uniqueCounter;

    private void postEventNotifications(final List<EventNotificationData> dataList) {
        final boolean isScreenOff = !((PowerManager) context.getSystemService(Context.POWER_SERVICE)).isInteractive();
        final boolean isLocked = ((KeyguardManager) context.getSystemService(Context.KEYGUARD_SERVICE)).isKeyguardLocked();

        for (final EventNotificationData data : dataList) {
            final boolean isChangeEvent = data.isChangeEvent;
            final int showWhen = getIssueConfig(isChangeEvent
                    ? PREFS_KEY_NOTIFICATIONS_CHANGES_SHOW_WHEN
                    : PREFS_KEY_NOTIFICATIONS_DIRECTIONS_SHOW_WHEN);
            boolean doShow;
            if (showWhen == I_ISSUE_ALWAYS)
                doShow = true;
            else if (showWhen == I_ISSUE_WHEN_LOCKED)
                doShow = isLocked;
            else if (showWhen == I_ISSUE_WHEN_UNLOCKED)
                doShow = !isLocked;
            else if (showWhen == I_ISSUE_WHEN_OFF)
                doShow = isScreenOff;
            else if (showWhen == I_ISSUE_WHEN_ON)
                doShow = !isScreenOff;
            else
                doShow = false;

            final int removeWhen = getRemoveConfig(isChangeEvent
                    ? PREFS_KEY_NOTIFICATIONS_CHANGES_REMOVE_WHEN
                    : PREFS_KEY_NOTIFICATIONS_DIRECTIONS_REMOVE_WHEN);

            if (removeWhen == I_REMOVE_WHEN_ON) {
                if (!isScreenOff)
                    doShow = false;
            } else if (removeWhen == I_REMOVE_WHEN_UNLOCKED) {
                if (!isLocked)
                    doShow = false;
            }

            log.info("{}posting a {} notification, the screen now is {} {}",
                    doShow ? "" : "not ",
                    isChangeEvent ? "change" : "direction",
                    isScreenOff ? "off" : "on",
                    isLocked ? "locked" : "unlocked");

            if (!doShow)
                continue;

            final long now = System.currentTimeMillis();
            final long uniqueId = (now / 1000) * 10 + uniqueCounter;
            if (++uniqueCounter >= 10)
                uniqueCounter = 0;
            final String tag = (isChangeEvent ? TAG_PREFIX_CHANGES : TAG_PREFIX_DIRECTIONS) + uniqueId;

            final NotificationCompat.Builder notificationBuilder = new NotificationCompat.Builder(
                    context,
                    isChangeEvent
                            ? (showChangesEventsWithHighPriority ? CHANNEL_ID_CHANGES_HIGH : CHANNEL_ID_CHANGES)
                            : (showDirectionEventsWithHighPriority ? CHANNEL_ID_DIRECTIONS_HIGH : CHANNEL_ID_DIRECTIONS))
                    .setDefaults(NotificationCompat.DEFAULT_ALL)
                    .setPriority((isChangeEvent ? showChangesEventsWithHighPriority : showDirectionEventsWithHighPriority)
                            ? NotificationCompat.PRIORITY_HIGH : NotificationCompat.PRIORITY_DEFAULT)
                    .setSmallIcon(R.drawable.ic_oeffi_directions_grey600_36dp)
                    .setCategory(NotificationCompat.CATEGORY_EVENT)
                    .setGroup(NOTIFICATION_GROUP_EVENTS)
                    .setContentTitle(data.title)
                    .setContentText(data.message)
                    .setStyle(new NotificationCompat.BigTextStyle().bigText(data.message))
                    .setShowWhen(true)
                    .setUsesChronometer(true)
                    // .setAutoCancel(true)
                    .setTimeoutAfter(removeWhen > 0 ? removeWhen : 0)
                    .setSilent(!(isChangeEvent ? showChangesEventsWithHighPriority : showDirectionEventsWithHighPriority))
                    .setSound(null);
            if (ActivityCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                    == PackageManager.PERMISSION_GRANTED) {
                getNotificationManager(context).notify(tag, 0, notificationBuilder.build());
            }
        }
    }

    public static final class Configuration implements Serializable {
        private static final long serialVersionUID = -3466636027523660100L;

        public boolean soundEnabled;
        public long beginningOfNavigation;
        public long[] travelAlarmExplicitMsForLegDeparture;
        public long[] travelAlarmIdForLegDeparture;
        public long[] travelAlarmExplicitMsForLegArrival;
        public long[] travelAlarmIdForLegArrival;

        public Configuration(final int numLegSlots) {
            travelAlarmExplicitMsForLegDeparture = new long[numLegSlots];
            travelAlarmIdForLegDeparture = new long[numLegSlots];
            travelAlarmExplicitMsForLegArrival = new long[numLegSlots];
            travelAlarmIdForLegArrival = new long[numLegSlots];
            for (int i = 0; i < numLegSlots; i += 1) {
                travelAlarmExplicitMsForLegDeparture[i] = -1;
                travelAlarmIdForLegDeparture[i] = 2L * i + 1;
                travelAlarmExplicitMsForLegArrival[i] = -1;
                travelAlarmIdForLegArrival[i] = 2L * i + 2;
            }
        }

        public void setTravelAlarmExplicitMsForLegDeparture(final int index, final long timeMs) {
            travelAlarmExplicitMsForLegDeparture[index] = timeMs;
            travelAlarmIdForLegDeparture[index] = System.currentTimeMillis();
        }

        public void setTravelAlarmExplicitMsForLegArrival(final int index, final long timeMs) {
            travelAlarmExplicitMsForLegArrival[index] = timeMs;
            travelAlarmIdForLegArrival[index] = System.currentTimeMillis();
        }
    }

    public static final class ExtraData implements Serializable {
        private static final long serialVersionUID = -2218877489048279370L;

        public boolean refreshAllLegs;
        public long[] currentTravelAlarmAtMsForLegDeparture;
        public long[] currentTravelAlarmAtMsForLegArrival;
        public EventLogEntry[] eventLogEntries;

        public ExtraData(final int numLegSlots) {
            currentTravelAlarmAtMsForLegDeparture = new long[numLegSlots];
            currentTravelAlarmAtMsForLegArrival = new long[numLegSlots];
            eventLogEntries = new EventLogEntry[0];
        }
    }

    public static final class EventLogEntry implements Serializable {
        private static final long serialVersionUID = -4350168363141237103L;

        public enum Type {
            MESSAGE,
            START_STOP,
            SERVICES_CANCELLED,
            PUBLIC_LEG_START,
            PUBLIC_LEG_RESTART,
            PUBLIC_LEG_END,
            PUBLIC_LEG_END_REMINDER,
            TRANSFER_LEG_START,
            TRANSFER_LEG_RESTART,
            TRANSFER_LEG_END,
            FINAL_TRANSFER,
            TRANSFER_END_REMINDER,
            DEPARTURE_DELAY_CHANGE,
            ARRIVAL_DELAY_CHANGE,
            DEPARTURE_POSITION_CHANGE,
            ARRIVAL_POSITION_CHANGE,
            TRANSFER_CRITICAL;
        }

        public final long timestamp;

        public final Type type;

        public final String message;

        public EventLogEntry(final long timestamp, final Type type, final String message) {
            this.timestamp = timestamp;
            this.type = type;
            this.message = message;
        }

        public EventLogEntry(final Type type, final String message) {
            this(System.currentTimeMillis(), type, message);
        }
    }

    private final Application context;
    private final boolean isEventNotificationsEnabled;
    private final TravelAlarmManager travelAlarmManager;
    private final String notificationTag;
    private final TripDetailsActivity.IntentData intentData;
    private TripRenderer.NotificationData lastNotified;
    private Configuration configuration;
    private final ExtraData extraData;

    public NavigationNotification(final Intent intent) {
        this(null, null, new TripDetailsActivity.IntentData(intent));
    }

    private NavigationNotification(
            final Notification aNotification,
            final String aNotificationTag,
            final TripDetailsActivity.IntentData aIntentData
    ) {
        this.context = Application.getInstance();
        final Notification notification;
        if (aNotification != null) {
            notificationTag = aNotificationTag;
            notification = aNotification;
        } else {
            notificationTag = TAG_PREFIX_GUIDE + aIntentData.trip.getUniqueId();
            notification = getActiveNotification(context, notificationTag);
        }
        if (notification == null) {
            this.intentData = aIntentData;
            final int numLegSlots = 1 + aIntentData.trip.legs.size();
            final Configuration conf = new Configuration(numLegSlots);
            conf.beginningOfNavigation = System.currentTimeMillis();
            this.configuration = conf;
            this.extraData = new ExtraData(numLegSlots);
            this.lastNotified = null;
        } else {
            final Bundle extras = notification.extras;
            this.intentData = (TripDetailsActivity.IntentData) Objects.deserialize(extras.getByteArray(EXTRA_INTENTDATA));
            this.configuration = (Configuration) Objects.deserialize(extras.getByteArray(EXTRA_CONFIGURATION));
            this.extraData = (ExtraData) Objects.deserialize(extras.getByteArray(EXTRA_DATA));
            this.lastNotified = (TripRenderer.NotificationData) Objects.deserialize(extras.getByteArray(EXTRA_LASTNOTIFIED));
        }

        this.isEventNotificationsEnabled = prefs.getBoolean(PREFS_KEY_NOTIFICATIONS_ENABLED, false);
        this.travelAlarmManager = new TravelAlarmManager(context);
        final StringBuilder b = new StringBuilder();
        for (final Trip.Leg leg : this.intentData.trip.legs) {
            if (leg instanceof Trip.Public) {
                final Trip.Public publeg = (Trip.Public) leg;
                final JourneyRef journeyRef = publeg.journeyRef;
                b.append(" ");
                if (journeyRef == null) {
                    b.append("null");
                } else if (journeyRef instanceof DbProvider.DbJourneyRef) {
                    final DbProvider.DbJourneyRef dbJourneyRef = (DbProvider.DbJourneyRef) journeyRef;
                    b.append(",j=");
                    b.append(dbJourneyRef.journeyId);
                    final Line line = dbJourneyRef.line;
                    b.append(",n=");
                    b.append(line.operator);
                    b.append(",p=");
                    b.append(line.product);
                    b.append(",l=");
                    b.append(line.label);
                    b.append(",d=");
                    b.append(publeg.departureStop.location.id);
                } else {
                    b.append(journeyRef);
                }
            }
        }
        log.info("NOTIFICATION for TRIP:{}", b);
    }

    public NetworkId getNetwork() {
        return intentData == null ? null : intentData.network;
    }

    public Trip getTrip() {
        return intentData == null ? null : intentData.trip;
    }

    public Configuration getConfiguration() {
        return configuration;
    }

    public ExtraData getExtraData() {
        return extraData;
    }

    public static void requestRefreshTripFromUI(final Intent intent, final boolean refreshTripDetails) {
        NavigationAlarmManager.runOnHandlerThread(() -> {
            final NavigationNotification navigationNotification = new NavigationNotification(intent);
            navigationNotification.refresh(true, refreshTripDetails, false, 0);
        });
    }

    public static void updateFromForeground(
            final Activity contextActivity, final Intent intent,
            final Configuration configuration,
            final Runnable doneListener) {
        updateFromForeground(contextActivity, intent, null, configuration, doneListener);
    }

    public static void updateFromForeground(
            final Activity contextActivity, final Intent intent,
            final Trip trip, final Configuration configuration,
            final Runnable doneListener) {
        NavigationAlarmManager.runOnHandlerThread(() -> {
            final NavigationNotification navigationNotification = new NavigationNotification(intent);
            navigationNotification.internUpdateFromForeground(trip, configuration);
            if (doneListener != null)
                contextActivity.runOnUiThread(doneListener);
        });
    }

    private void internUpdateFromForeground(final Trip newTrip, final Configuration newConfiguration) {
        if (newConfiguration != null)
            this.configuration = newConfiguration;
        final Trip trip = newTrip != null ? newTrip : getTrip();
        update(false, trip, false, 0);
        if (lastNotified != null) {
            final long refreshAt = lastNotified.refreshNotificationRequiredAt;
            if (refreshAt > 0) {
                NavigationAlarmManager.getInstance().start(refreshAt,
                        getPendingActivityIntent(TripNavigatorActivity.DELETEREQUEST_NOT_REQUESTED,
                                TripDetailsActivity.Page.NEXT_EVENT,
                                trip));
            }
        }
    }

//    static Long pppp;

    private List<EventLogEntry> newEventLogEntries;
    private List<String> newSpeakTexts;
    private String speechLanguageCode;
    private Context speechResourcesContext;
    private List<EventNotificationData> newEventNotifications;

    @SuppressLint("ScheduleExactAlarm")
    private boolean update(
            final boolean forced,
            final Trip aTrip,
            final boolean speakPreview,
            final long delaySoundUntil) {
        final TimeZoneSelector systemTimeZoneSelector = Application.getInstance().getSystemTimeZoneSelector();
        final Trip trip = aTrip != null ? aTrip : getTrip();
        final Date tripUpdatedAtDate = trip.updatedAt;
        log.info("updating with {} trip updated at {}", aTrip != null ? "new" : "old", NavigationAlarmManager.LOG_TIME_FORMAT.format(tripUpdatedAtDate));
        this.newEventLogEntries = new ArrayList<>();
        this.newSpeakTexts = new ArrayList<>();
        this.newEventNotifications = new ArrayList<>();
        this.speechResourcesContext = ResourceUtil.getLanguageContext(context,
                prefs.getBoolean(PREFS_KEY_NOTIFICATIONS_SPEECH_LANGUAGE_AS_PROVIDER, false)
                        ? trip.from.language : null);
        this.speechLanguageCode = speechResourcesContext.getString(R.string.locale);
        // addEventOutputMessage(newEventLogEntries, "updating");
        final long tripUpdatedAt = tripUpdatedAtDate.getTime();
        final Date now = new Date();
        final long nowTime = now.getTime();
        final TripRenderer tripRenderer = new TripRenderer(null, trip, false, now);
        boolean refreshAllLegs = false;
        long nextRefreshTimeMs;
        String nextRefreshTimeReason;
        final long nextTripReloadTimeMs;
        final long travelAlarmAtMs;
        final boolean travelAlarmIsForDeparture;
        final boolean travelAlarmIsForJourneyStart;
        final int travelAlarmLegIndex;
        final String alarmTypeForLog;
        if (tripRenderer.nextEventEarliestTime != null) {
            if (tripRenderer.nextEventIsInitialIndividual) {
                travelAlarmIsForDeparture = true;
                travelAlarmIsForJourneyStart = true;
                final Trip.Leg firstLeg = trip.legs.isEmpty() ? null : trip.legs.get(0);
                final int walkMinutes;
                if (firstLeg instanceof Trip.Individual) {
                    walkMinutes = ((Trip.Individual) firstLeg).min;
                    travelAlarmLegIndex = 1;
                } else {
                    walkMinutes = 0;
                    travelAlarmLegIndex = 0;
                }
                travelAlarmAtMs = travelAlarmManager.getStartAlarm(
                        tripRenderer.nextEventEarliestTime.getTime(),
                        tripRenderer.nextEventEstimatedTime.getTime(),
                        configuration.travelAlarmExplicitMsForLegDeparture[travelAlarmLegIndex],
                        getNetwork(), trip.getFirstPublicLeg().departure.id, walkMinutes,
                        configuration.beginningOfNavigation, nowTime);
                alarmTypeForLog = "start";
            } else if (tripRenderer.nextEventTypeIsPublic) {
                travelAlarmLegIndex = tripRenderer.currentLeg.legIndex;
                travelAlarmIsForDeparture = false;
                travelAlarmIsForJourneyStart = false;
                travelAlarmAtMs = travelAlarmManager.getArrivalAlarm(
                        tripRenderer.nextEventEarliestTime.getTime(),
                        tripRenderer.nextEventEstimatedTime.getTime(),
                        configuration.travelAlarmExplicitMsForLegArrival[travelAlarmLegIndex],
                        tripRenderer.currentLeg.publicLeg.departureStop.getDepartureTime().getTime(), nowTime);
                alarmTypeForLog = "arrival";
            } else if (tripRenderer.currentLeg.transferTo != null) {
                travelAlarmLegIndex = tripRenderer.currentLeg.transferTo.legIndex;
                travelAlarmIsForDeparture = true;
                travelAlarmIsForJourneyStart = false;
                travelAlarmAtMs = travelAlarmManager.getDepartureAlarm(
                        tripRenderer.nextEventEarliestTime.getTime(),
                        tripRenderer.nextEventEstimatedTime.getTime(),
                        configuration.travelAlarmExplicitMsForLegDeparture[travelAlarmLegIndex],
                        tripRenderer.currentLeg.transferFrom.publicLeg.getArrivalTime().getTime(), nowTime);
                alarmTypeForLog = "departure";
            } else {
                travelAlarmAtMs = 0;
                alarmTypeForLog = "none";
                travelAlarmIsForDeparture = false;
                travelAlarmIsForJourneyStart = false;
                travelAlarmLegIndex = 0;
            }
            final long timeLeft = tripRenderer.nextEventEarliestTime.getTime() - nowTime;
            if (timeLeft < 240000) {
                // last 4 minutes and after, 30 secs refresh interval
                nextRefreshTimeReason = String.format("#1, timeLeft=%d", timeLeft);
                nextRefreshTimeMs = nowTime + 30000;
                nextTripReloadTimeMs = tripUpdatedAt + 60000;
            } else if (timeLeft < 600000) {
                // last 10 minutes and after, 60 secs refresh interval
                nextRefreshTimeReason = String.format("#2, timeLeft=%d", timeLeft);
                nextRefreshTimeMs = nowTime + 60000;
                nextTripReloadTimeMs = tripUpdatedAt + 120000;
            } else {
                final Date prevEventLatestTime = tripRenderer.prevEventLatestTime;
                final long prevEventLatestTimeValue = prevEventLatestTime != null ? prevEventLatestTime.getTime() : 0;
                final long timeOver = nowTime - prevEventLatestTimeValue;
                if (prevEventLatestTime != null && timeOver < 300000) {
                    // max 5 minutes after the beginning of the current action, 60 secs refresh interval
                    nextRefreshTimeReason = String.format("#3, timeLeft=%d, timeOver=%d, prevEventLatestTime=%s", timeLeft, timeOver, prevEventLatestTime);
                    nextRefreshTimeMs = nowTime + 60000;
                    nextTripReloadTimeMs = nextRefreshTimeMs;
                } else {
                    // approaching, refresh after 25% of the remaining time
                    nextRefreshTimeReason = String.format("#4, timeLeft=%d, timeOver=%d, prevEventLatestTime=%s", timeLeft, timeOver, prevEventLatestTime);
                    nextRefreshTimeMs = nowTime + ((timeLeft * 25) / 100);
                    nextTripReloadTimeMs = nextRefreshTimeMs;
                }
            }
        } else {
            final long lastArrivalTime = trip.getLastArrivalTime().getTime();
            final long timeOver = nowTime - lastArrivalTime;
            if (timeOver < 300000) {
                // max 5 minutes after the trip, 60 secs refresh interval
                nextRefreshTimeReason = String.format("#5, timeOver=%d, lastArrivalTime=%d", timeOver, lastArrivalTime);
                nextRefreshTimeMs = nowTime + 60000;
                nextTripReloadTimeMs = nextRefreshTimeMs;
            } else {
                // no refresh
                nextRefreshTimeReason = String.format("#6, timeOver=%d, lastArrivalTime=%d", timeOver, lastArrivalTime);
                nextRefreshTimeMs = 0;
                nextTripReloadTimeMs = 0;
            }
            travelAlarmAtMs = 0;
            alarmTypeForLog = "none";
            travelAlarmIsForDeparture = false;
            travelAlarmIsForJourneyStart = false;
            travelAlarmLegIndex = 0;
        }
//nextRefreshTimeMs = nowTime + 30000;
        final Date timeoutAt = new Date(trip.getLastArrivalTime().getTime() + KEEP_NOTIFICATION_FOR_MINUTES * 60000);
        final long duration = timeoutAt.getTime() - nowTime;
        if (duration <= 1000) {
            remove();
            PebbleBridge.onNavigationEnded(context, trip);
            return false;
        }
        final RemoteViews notificationLayout = new RemoteViews(context.getPackageName(), R.layout.navigation_notification);
        setupNotificationView(notificationLayout, tripRenderer, now);
        // final RemoteViews notificationLayoutExpanded = new RemoteViews(context.getPackageName(), R.layout.navigation_notification);
        // setupNotificationView(context, notificationLayoutExpanded, tripRenderer, now, newNotified);
        notificationLayout.setOnClickPendingIntent(R.id.navigation_notification_open_full,
                getPendingActivityIntent(TripNavigatorActivity.DELETEREQUEST_NOT_REQUESTED,
                        null, trip));
        notificationLayout.setOnClickPendingIntent(R.id.navigation_notification_next_event,
                getPendingActionIntent(ACTION_REFRESH, trip));

        final TripRenderer.NotificationData newNotified = tripRenderer.notificationData;
        boolean forceReminder = false;
        boolean timeChanged = false;
        boolean posChanged = false;
        boolean anyImportantIssues = false;
        int reminderSoundId = 0;
        final boolean onRide = tripRenderer.nextEventTypeIsPublic;
        final long nextEventTimeLeftMs = tripRenderer.nextEventTimeLeftMs;
        final long nextEventTimeLeftTo10MinsBoundaryMs = nowTime
                + nextEventTimeLeftMs - (nextEventTimeLeftMs / 600000) * 600000 + 2000;
        if (nextEventTimeLeftTo10MinsBoundaryMs < nextRefreshTimeMs) {
            nextRefreshTimeReason = String.format("#7, nextRefreshTimeMs=%d, nextEventTimeLeftTo10MinsBoundaryMs=%d", nextRefreshTimeMs, nextEventTimeLeftTo10MinsBoundaryMs);
            nextRefreshTimeMs = nextEventTimeLeftTo10MinsBoundaryMs;
        }
        if (lastNotified == null) {
            log.info("first notification !!");
            addEventOutputNavigationStarted();
        }
        if (newNotified.servicesCancelled) {
            addEventOutputServicesCancelled(lastNotified != null && lastNotified.servicesCancelled);
            anyImportantIssues = true;
        }
        final Trip.Public arrivalLeg = newNotified.publicArrivalLegIndex < 0 ? null :
                (Trip.Public) trip.legs.get(newNotified.publicArrivalLegIndex);
        final Trip.Public departureLeg = newNotified.publicDepartureLegIndex < 0 ? null :
                (Trip.Public) trip.legs.get(newNotified.publicDepartureLegIndex);
        if (lastNotified == null || newNotified.currentLegCIndex != lastNotified.currentLegCIndex) {
            final boolean goingBack;
            if (lastNotified == null) {
                lastNotified = new TripRenderer.NotificationData();
                goingBack = false;
            } else {
                log.info("switching leg from {} to {}", lastNotified.currentLegCIndex, newNotified.currentLegCIndex);
                if (newNotified.currentLegCIndex < 0) {
                    goingBack = false;
                } else if (lastNotified.currentLegCIndex < 0) {
                    goingBack = true;
                    addEventOutputNavigationRestarted();
                } else {
                    goingBack = newNotified.currentLegCIndex < lastNotified.currentLegCIndex;
                }
                reminderSoundId = SOUND_REMIND_NEXTLEG;
            }
            anyImportantIssues |= goingBack;
            lastNotified.leftTimeReminded = Long.MAX_VALUE;
            lastNotified.eventTime = newNotified.eventTime; // was .plannedEventTime but next announcement tells the change anyways
            if (newNotified.isTransfer) {
                // in transfer
                if (arrivalLeg != null) {
                    if (goingBack)
                        forceReminder = true;
                    else
                        addEventOutputPublicLegEnd(arrivalLeg);
                }

                if (departureLeg != null) {
                    if (goingBack) {
                        forceReminder = true;
                        addEventOutputTransferStillRunning(departureLeg, arrivalLeg);
                    } else {
                        addEventOutputTransferStart(nextEventTimeLeftMs, departureLeg, arrivalLeg);
                    }
                    lastNotified.departurePosition = newNotified.plannedDeparturePosition;
                } else {
                    addEventOutputFinalTransferStart(trip.to);
                }
            } else if (newNotified.currentLegCIndex >= 0) {
                // in public transport
                if (arrivalLeg != null) { // should never be null in this case
                    if (goingBack) {
                        addEventOutputPublicLegStillRunning(arrivalLeg);
                        forceReminder = true;
                    } else {
                        addEventOutputPublicLegStart(nextEventTimeLeftMs, arrivalLeg);
                    }
                }
                lastNotified.nextTransferCritical = false;
                lastNotified.departurePosition = newNotified.plannedDeparturePosition;
            } else {
                // finished
                if (arrivalLeg != null)
                    addEventOutputPublicLegEnd(arrivalLeg);
                addEventOutputNavigationEnded();
            }
        }
        if (newNotified.departurePosition != null && !newNotified.departurePosition.equals(lastNotified.departurePosition)) {
            log.info("switching departure position from {} to {}", lastNotified.departurePosition, newNotified.departurePosition);
            if (departureLeg != null)
                addEventOutputDeparturePositionChange(departureLeg, lastNotified.departurePosition);
            posChanged = true;
        }
        if (newNotified.eventTime != null && lastNotified.eventTime != null) {
            final long leftSecs = nextEventTimeLeftMs / 1000;
            final long diffSecs = Math.abs(newNotified.eventTime.getTime() - lastNotified.eventTime.getTime()) / 1000;
            if (leftSecs < 1800) {
                timeChanged = diffSecs >= 180; // 3 mins during last 30 mins
            } else if (leftSecs < 3600) {
                timeChanged = diffSecs >= 300; // 5 mins during last 60 mins
            } else {
                timeChanged = diffSecs >= 600; // 10 mins when more than 1 hour
            }
            if (timeChanged) {
                log.info("time changed: leftSecs={}, diffSecs={}, accepting new time", leftSecs, diffSecs);
                if (newNotified.isTransfer) {
                    if (departureLeg != null)
                        addEventOutputDepartureDelayChange(departureLeg);
                } else {
                    if (arrivalLeg != null) {
                        addEventOutputArrivalDelayChange(arrivalLeg);
                        lastNotified.nextTransferCritical = false; // force repetition of criticality announcement
                    }
                }
            } else {
                log.info("time not changed: leftSecs={}, diffSecs={}, keeping new time", leftSecs, diffSecs);
                newNotified.eventTime = lastNotified.eventTime;
            }
        }
        int numTransfersCriticalChanged = 0;
        if (!newNotified.transfersCritical.equals(lastNotified.transfersCritical)) {
            final String lastTransfersCritical = lastNotified.transfersCritical;
            final String nextTransfersCritical = newNotified.transfersCritical;
            log.info("criticalTransfers switching from {} to {}", lastTransfersCritical, nextTransfersCritical);
            final int length = nextTransfersCritical.length();
            if (lastTransfersCritical == null || length != lastTransfersCritical.length()) {
                for (int i = 0; i < length; i += 1) {
                    final char next = nextTransfersCritical.charAt(i);
                    if (next != '-')
                        numTransfersCriticalChanged += 1;
                }
            } else {
                for (int i = 0; i < length; i += 1) {
                    final char next = nextTransfersCritical.charAt(i);
                    if (next != '-' && next != lastTransfersCritical.charAt(i))
                        numTransfersCriticalChanged += 1;
                }
            }
        }
        boolean nextTransferCriticalChanged = false;
        if (newNotified.nextTransferCritical != lastNotified.nextTransferCritical) {
            log.info("transferCritical switching to {}", newNotified.nextTransferCritical);
            nextTransferCriticalChanged = newNotified.nextTransferCritical;
        }
        if (numTransfersCriticalChanged > 0) {
            if (!nextTransferCriticalChanged || numTransfersCriticalChanged > 1)
                addEventOutputAnyTransferCritical();
        }
        if (nextTransferCriticalChanged)
            addEventOutputNextTransferCritical(tripRenderer);
        newNotified.playedTravelAlarmId = lastNotified.playedTravelAlarmId;
        if (travelAlarmAtMs > 0) {
            if (travelAlarmAtMs <= nowTime) {
                final long travelAlarmId = travelAlarmIsForDeparture
                        ? configuration.travelAlarmIdForLegDeparture[travelAlarmLegIndex]
                        : configuration.travelAlarmIdForLegArrival[travelAlarmLegIndex];
                if (lastNotified.playedTravelAlarmId == travelAlarmId) {
                    log.info("travel alarm for {} at {} was at {}, but already fired before", alarmTypeForLog,
                            tripRenderer.nextEventTargetName, Formats.formatTime(systemTimeZoneSelector, travelAlarmAtMs, PTDate.SYSTEM_OFFSET));
                } else {
                    log.info("travel alarm for {} at {} should have been at {}, now firing", alarmTypeForLog,
                            tripRenderer.nextEventTargetName, Formats.formatTime(systemTimeZoneSelector, travelAlarmAtMs, PTDate.SYSTEM_OFFSET));
                    travelAlarmManager.fireAlarm(context, intentData, tripRenderer, travelAlarmIsForDeparture, travelAlarmIsForJourneyStart);
                    newNotified.playedTravelAlarmId = travelAlarmId;
                }
            } else {
                log.info("travel alarm for {} at {} set to {}", alarmTypeForLog,
                        tripRenderer.nextEventTargetName, Formats.formatTime(systemTimeZoneSelector, travelAlarmAtMs, PTDate.SYSTEM_OFFSET));
                if (travelAlarmAtMs < nextRefreshTimeMs) {
                    nextRefreshTimeReason = String.format("#8, nextRefreshTimeMs=%d, travelAlarmAtMs=%d", nextRefreshTimeMs, travelAlarmAtMs);
                    nextRefreshTimeMs = travelAlarmAtMs;
                }
            }
        }
        newNotified.leftTimeReminded = lastNotified.leftTimeReminded;
        long nextReminderTimeMs = 0;
        if (tripRenderer.currentLeg != null) {
            if (nextEventTimeLeftMs < REMINDER_SECOND_MS + 20000) {
                log.info("next event {} < 2 mins : already reminded {}", nextEventTimeLeftMs, lastNotified.leftTimeReminded);
                nextReminderTimeMs = nowTime + nextEventTimeLeftMs;
                if (lastNotified.leftTimeReminded > REMINDER_SECOND_MS) {
                    log.info("reminding 2 mins = {}", nextReminderTimeMs);
                    addEventOutputReminder(nextEventTimeLeftMs, newNotified, trip, tripRenderer, false);
                    reminderSoundId = SOUND_REMIND_IMPORTANT;
                    newNotified.leftTimeReminded = REMINDER_SECOND_MS;
                    forceReminder = false;
                }
            } else if (nextEventTimeLeftMs < REMINDER_FIRST_MS + 20000) {
                log.info("next event {} < 6 mins : already reminded {}", nextEventTimeLeftMs, lastNotified.leftTimeReminded);
                nextReminderTimeMs = nowTime + nextEventTimeLeftMs - REMINDER_SECOND_MS;
                if (lastNotified.leftTimeReminded > REMINDER_FIRST_MS) {
                    log.info("reminding 6 mins = {}", nextReminderTimeMs);
                    addEventOutputReminder(nextEventTimeLeftMs, newNotified, trip, tripRenderer, false);
                    reminderSoundId = SOUND_REMIND_NORMAL;
                    newNotified.leftTimeReminded = REMINDER_FIRST_MS;
                    forceReminder = false;

                    // this is a good time to update the whole trip during the next minute
                    refreshAllLegs = true;
                }
            } else if (nextEventTimeLeftMs < REMINDER_FIRST_MS + 120000) {
                log.info("next event {} > 6 mins but < 6+2 : already reminded {}", nextEventTimeLeftMs, lastNotified.leftTimeReminded);
                nextReminderTimeMs = nowTime + nextEventTimeLeftMs - REMINDER_FIRST_MS;
                if (lastNotified.leftTimeReminded <= REMINDER_SECOND_MS) {
                    log.info("resetting");
                    newNotified.leftTimeReminded = Long.MAX_VALUE;
                }
            } else {
                log.info("next event {} > 6+2 mins : already reminded {}", nextEventTimeLeftMs, lastNotified.leftTimeReminded);
                nextReminderTimeMs = nowTime + nextEventTimeLeftMs - REMINDER_FIRST_MS;
                log.info("resetting");
                newNotified.leftTimeReminded = Long.MAX_VALUE;
            }
            if (nextReminderTimeMs > 0 && nextReminderTimeMs < nextRefreshTimeMs + 20000) {
                nextRefreshTimeReason = String.format("#9, nextRefreshTimeMs=%d, nextReminderTimeMs=%d", nextRefreshTimeMs, nextReminderTimeMs);
                nextRefreshTimeMs = nextReminderTimeMs;
            }
            if (forceReminder) {
                addEventOutputReminder(nextEventTimeLeftMs, newNotified, trip, tripRenderer, false);
            }
        }

        anyImportantIssues |= timeChanged || posChanged || nextTransferCriticalChanged || numTransfersCriticalChanged > 0;
        log.info("timeChanged={}, posChanged={} nextTransferCriticalChanged={} numTransfersCriticalChanged={} reminderSoundId={}",
                timeChanged, posChanged, nextTransferCriticalChanged, numTransfersCriticalChanged, reminderSoundId);

        if (nextTripReloadTimeMs > 0 && nextTripReloadTimeMs < nextRefreshTimeMs) {
            nextRefreshTimeReason = String.format("#10, nextRefreshTimeMs=%d, nextTripReloadTimeMs=%d", nextRefreshTimeMs, nextTripReloadTimeMs);
            nextRefreshTimeMs = nextTripReloadTimeMs;
        }

        newNotified.refreshNotificationRequiredAt = nextRefreshTimeMs;
        newNotified.refreshTripRequiredAt = nextTripReloadTimeMs;
        newNotified.refreshedAt = nowTime;
        newNotified.refreshForcedAt = forced ? nowTime : lastNotified.refreshForcedAt;

        if (nextRefreshTimeMs > 0) {
            log.info("refreshing in {} secs at {} (reason: {}), reminder at {}, trip reload at {}",
                    (nextRefreshTimeMs - nowTime) / 1000,
                    NavigationAlarmManager.LOG_TIME_FORMAT.format(nextRefreshTimeMs),
                    nextRefreshTimeReason,
                    NavigationAlarmManager.LOG_TIME_FORMAT.format(nextReminderTimeMs),
                    NavigationAlarmManager.LOG_TIME_FORMAT.format(nextTripReloadTimeMs));
        } else {
            log.info("stop refreshing");
        }

        final Bundle extras = new Bundle();
        extras.putByteArray(EXTRA_INTENTDATA, Objects.serialize(
                new TripDetailsActivity.IntentData(intentData.network, trip, intentData.renderConfig)));
        extras.putByteArray(EXTRA_LASTNOTIFIED, Objects.serialize(newNotified));
        extras.putByteArray(EXTRA_CONFIGURATION, Objects.serialize(configuration));

        final ExtraData newExtraData = extraData != null ? Objects.clone(extraData) : new ExtraData(1 + trip.legs.size());
        newExtraData.refreshAllLegs = refreshAllLegs;
        if (travelAlarmIsForDeparture)
            newExtraData.currentTravelAlarmAtMsForLegDeparture[travelAlarmLegIndex] = travelAlarmAtMs;
        else
            newExtraData.currentTravelAlarmAtMsForLegArrival[travelAlarmLegIndex] = travelAlarmAtMs;

        final int newEventLogEntriesSize = newEventLogEntries.size();
        if (newEventLogEntriesSize > 0) {
            int offset = newExtraData.eventLogEntries.length;
            final EventLogEntry[] entries = Arrays.copyOf(newExtraData.eventLogEntries, offset + newEventLogEntriesSize);
            for (final EventLogEntry logEntry : newEventLogEntries)
                entries[offset++] = logEntry;
            newExtraData.eventLogEntries = entries;
        }

        extras.putByteArray(EXTRA_DATA, Objects.serialize(newExtraData));

        final NotificationCompat.Builder notificationBuilder = new NotificationCompat.Builder(context, CHANNEL_ID_GUIDE)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setGroup(notificationTag)
//                .setSmallIcon(R.drawable.ic_oeffi_directions)
//                .setSmallIcon(R.drawable.ic_oeffi_directions,1)
                .setSmallIcon(R.drawable.ic_oeffi_directions_grey600_36dp)
//                .setSmallIcon(R.mipmap.ic_oeffi_directions_color_48dp)
//                .setSmallIcon(IconCompat.createWithResource(context, R.mipmap.ic_oeffi_directions_color_48dp))
//                .setLargeIcon(BitmapFactory.decodeResource(context.getResources(), R.mipmap.ic_oeffi_directions_color_48dp))
                .setColorized(true).setColor(context.getColor(R.color.bg_trip_details_public_now))
                .setSubText(context.getString(R.string.navigation_notification_subtext,
                        trip.getLastPublicLeg().arrivalStop.location.uniqueShortName()))
                .setStyle(new NotificationCompat.DecoratedCustomViewStyle())
                .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
                .setContent(notificationLayout)
                // .setCustomContentView(notificationLayout)
                // .setCustomBigContentView(notificationLayoutExpanded)
                // .setContentIntent(getPendingActivityIntent(false, true))
                .setContentIntent(getPendingActionIntent(ACTION_REFRESH, trip))
                //.setDeleteIntent(getPendingActivityIntent(context, true))
                .setDeleteIntent(getPendingActionIntent(ACTION_DELETE, trip))
                .setAutoCancel(false)
                .setOngoing(true)
                .setLocalOnly(true)
                .setUsesChronometer(true)
                .setWhen(nowTime)
                .setTimeoutAfter(duration)
                .setExtras(extras)
                .addAction(R.drawable.ic_clear_white_24dp, context.getString(R.string.navigation_opennav_shownextevent),
                        getPendingActivityIntent(TripNavigatorActivity.DELETEREQUEST_NOT_REQUESTED,
                                TripDetailsActivity.Page.NEXT_EVENT, trip))
                .addAction(R.drawable.ic_navigation_white_24dp, context.getString(R.string.navigation_opennav_showtrip),
                        getPendingActivityIntent(TripNavigatorActivity.DELETEREQUEST_NOT_REQUESTED,
                                TripDetailsActivity.Page.ITINERARY, trip))
                .addAction(R.drawable.ic_clear_white_24dp, context.getString(R.string.navigation_stopnav_stop),
                        getPendingActivityIntent(TripNavigatorActivity.DELETEREQUEST_ASK,
                                TripDetailsActivity.Page.ITINERARY, trip));

        if (anyImportantIssues) {
            notificationBuilder.setSilent(true).setSound(null);
        } else if (reminderSoundId == SOUND_REMIND_VIA_NOTIFICATION) {
            notificationBuilder
                    .setSound(ResourceUri.fromResource(context, reminderSoundId), getAudioStreamForSound(reminderSoundId))
                    .setSilent(!configuration.soundEnabled)
                    .setVibrate(VIBRATION_PATTERN_REMIND);
        } else {
            notificationBuilder.setSilent(true).setSound(null);
        }

        final Notification notification = notificationBuilder.build();
        log.info("set notification with tag={}", notificationTag);
        if (ActivityCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED) {
            if (useForegroundService) {
                synchronized (notificationIdsByTag) {
                    final int notificationId = getNotificationIdByTag(notificationTag, true);
                    ServiceCompat.startForeground(MediaPlaybackForegroundService.instance,
                            notificationId, notification,
                            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
                }
            } else {
                getNotificationManager(context).notify(notificationTag, 0, notification);
            }
        }

        postEventNotifications(newEventNotifications);

        PebbleBridge.onNavigationUpdate(context, trip, tripRenderer,
                anyImportantIssues ? PebbleProtocol.VIBRATE_ALARM
                        : reminderSoundId != 0 ? PebbleProtocol.VIBRATE_REMINDER : 0);

        if (anyImportantIssues) {
            playAlarmSoundAndVibration(-1,
                    SOUND_ALARM,
                    VIBRATION_PATTERN_ALARM,
                    newSpeakTexts,
                    speechLanguageCode,
                    onRide,
                    delaySoundUntil);
        } else if (reminderSoundId != SOUND_REMIND_VIA_NOTIFICATION) {
            if (reminderSoundId != 0 || !newSpeakTexts.isEmpty()) {
                playAlarmSoundAndVibration(-1,
                        reminderSoundId,
                        reminderSoundId == 0 ? null : VIBRATION_PATTERN_REMIND,
                        newSpeakTexts,
                        speechLanguageCode,
                        onRide,
                        delaySoundUntil);
            } else if (speakPreview) {
                // create and speak preview
                addEventOutputReminder(nextEventTimeLeftMs, newNotified, trip, tripRenderer, true);
                playAlarmSoundAndVibration(-1,
                        SOUND_PREVIEW,
                        null,
                        newSpeakTexts,
                        speechLanguageCode,
                        onRide,
                        delaySoundUntil);
            }
        }

        lastNotified = newNotified;
        return anyImportantIssues || reminderSoundId != 0;
    }

    private void playAlarmSoundAndVibration(
            final int soundUsage,
            final int aSoundId,
            final long[] vibrationPattern,
            final List<String> speakTexts,
            final String languageCode,
            final boolean onRide,
            final long delayUntil) {
        final NotificationSoundManager soundManager = NotificationSoundManager.getInstance();
        boolean doSpeech = false;
        if (configuration.soundEnabled) {
            final String when = NavigationNotification.prefs.getString(PREFS_KEY_NAVIGATION_SPEECH_OUTPUT, "never");
            if ("always".equals(when) || ("headphones".equals(when) && soundManager.isHeadsetConnected()))
                doSpeech = true;
        }
        final int actualSoundId = !configuration.soundEnabled ? 0
                : getActualSound(aSoundId, doSpeech && speakTexts != null && !speakTexts.isEmpty());
        final int actualUsage = soundUsage >= 0 ? soundUsage : getAudioUsageForSound(context, aSoundId, onRide);
        if (delayUntil > 0) {
            final long sleepMs = delayUntil - System.currentTimeMillis();
            if (sleepMs > 50) {
                try {
                    Thread.sleep(sleepMs);
                } catch (final InterruptedException ie) {
                    // ignore
                }
            }
        }
        final long[] actualVibrationPattern =
                prefs.getBoolean("navigation_vibrate", false)
                || soundManager.isInCommunicationModeAndPreferenceSet("navigation_in_call_vibrate", true)
                        ? vibrationPattern : null;
        soundManager.playAlarmSoundAndVibration(
                actualUsage, actualSoundId,
                actualVibrationPattern,
                doSpeech ? speakTexts : null,
                languageCode);
    }

    public void remove() {
        if (useForegroundService) {
            synchronized (notificationIdsByTag) {
                final int notificationId = getNotificationIdByTag(notificationTag, false);
                notificationTagsById.remove(notificationId);
                if (notificationId != 0) {
                    ServiceCompat.stopForeground(MediaPlaybackForegroundService.instance, ServiceCompat.STOP_FOREGROUND_DETACH);
                    getNotificationManager(context).cancel(null, notificationId); // .cancel(notificationTag, 0);
                    notificationIdsByTag.remove(notificationTag);
                }
            }
        } else {
            getNotificationManager(context).cancel(notificationTag, 0);
        }
    }

    private PendingIntent getPendingActivityIntent(
            final int deleteRequest,
            final TripDetailsActivity.Page setShowPage,
            final Trip trip) {
        final Intent intent = getActivityIntent(deleteRequest, setShowPage, trip);
        return PendingIntent.getActivity(context,
                deleteRequest + (setShowPage == null ? 0 : (setShowPage.pageNum << 3)),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private Intent getActivityIntent(
            final int deleteRequest,
            final TripDetailsActivity.Page setShowPage,
            final Trip trip) {
        return TripNavigatorActivity.buildStartIntent(
                context,
                intentData.network,
                trip != null ? trip : getTrip(),
                intentData.renderConfig,
                deleteRequest,
                setShowPage,
                null,
                false);
    }

    public static class ActionReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(final Context context, final Intent intent) {
            NavigationAlarmManager.runOnHandlerThread(() -> {
                final NavigationNotification navigationNotification = new NavigationNotification(intent);
                switch (intent.getIntExtra(INTENT_EXTRA_ACTION, 0)) {
                    case ACTION_REFRESH:
                        navigationNotification.refresh(true, false, true, 0);
                        // navigationNotification.update(null, true);
                        break;
                    case ACTION_DELETE:
                        navigationNotification.remove();
                        navigationNotification.internUpdateFromForeground(null, null);
                        break;
                    default:
                        break;
                }
            });
        }
    }

    private PendingIntent getPendingActionIntent(final int action, final Trip trip) {
        final Intent intent = new Intent(context, ActionReceiver.class);
        intent.setData(new Uri.Builder()
                .scheme("data")
                .authority(ActionReceiver.class.getName())
                .path(intentData.network.name() + "/" + trip.getUniqueId())
                .build());
        intent.putExtra(TripDetailsActivity.INTENT_EXTRA_NETWORK_NAME, intentData.network.name());
        intent.putExtra(TripDetailsActivity.INTENT_EXTRA_TRIP, trip);
        intent.putExtra(TripDetailsActivity.INTENT_EXTRA_RENDERCONFIG, intentData.renderConfig);
        intent.putExtra(INTENT_EXTRA_ACTION, action);
        return PendingIntent.getBroadcast(context, action, intent, PendingIntent.FLAG_IMMUTABLE);
    }

    private long refresh(
            final boolean force,
            final boolean refreshTripDetails,
            final boolean speakPreview,
            final long delaySoundUntil) {
        log.info("refreshing notification");
        final Date now = new Date();
        final long nowTime = now.getTime();
        final long refreshNotificationRequiredAt = lastNotified == null ? 0 : lastNotified.refreshNotificationRequiredAt;
        if (nowTime < refreshNotificationRequiredAt) {
            final long refreshedAt = lastNotified == null ? 0 : force ? lastNotified.refreshForcedAt : lastNotified.refreshedAt;
            final long diff = nowTime - refreshedAt;
            if (diff < INHIBIT_FAST_REFRESH_MS) {
                log.warn("skipping refresh, last {}refresh was only {}ms ago", force ? "forced " : "", diff);
                if (speakPreview)
                    update(false, null, true, delaySoundUntil);
                if (force)
                    sendUpdateTriggerBroadcast();
                return refreshNotificationRequiredAt; // ignore multiple alarms in short time
            }
        }
        Trip newTrip = null;
        final long refreshTripRequiredAt = lastNotified == null ? 0 : lastNotified.refreshTripRequiredAt;
        final long refreshTripRequiredFromNow = refreshTripRequiredAt - nowTime;
        if (force || (refreshTripRequiredAt > 0 && refreshTripRequiredFromNow <= 0)) {
            log.info("refreshing trip");
            try {
                newTrip = TripUtils.refreshTrip(
                        intentData.network, getTrip(),
                        force || extraData.refreshAllLegs,
                        refreshTripDetails,
                        now, 30000);
            } catch (final IOException e) {
                log.error("error while refreshing trip", e);
            }
            if (newTrip != null) {
                final boolean alarmPlayed = update(force, newTrip, speakPreview, delaySoundUntil);
                sendUpdateTriggerBroadcast();
                if (!alarmPlayed && prefs.getBoolean(PREFS_KEY_NAVIGATION_REFRESH_BEEP, false)) {
                    playAlarmSoundAndVibration(
                            AudioAttributes.USAGE_NOTIFICATION, R.raw.nav_refresh_beep,
                            null, null, null, false, 0);
                }
            } else {
                if (force)
                    sendUpdateTriggerBroadcast();
                playAlarmSoundAndVibration(
                        AudioAttributes.USAGE_NOTIFICATION, R.raw.nav_refresh_error,
                        null, null, null, false, 0);
                update(force, null, speakPreview, delaySoundUntil);
            }
        } else {
            log.info("not refreshing trip, required in {} msec at {}",
                    refreshTripRequiredFromNow,
                    NavigationAlarmManager.LOG_TIME_FORMAT.format(refreshTripRequiredAt));
            update(force, null, speakPreview, delaySoundUntil);
            sendUpdateTriggerBroadcast();
        }
        return refreshNotificationRequiredAt;
    }

    private void sendUpdateTriggerBroadcast() {
        final Intent intent = new Intent()
                .setAction(ACTION_UPDATE_TRIGGER)
                .setPackage(Application.getApplicationId());
        context.sendBroadcast(intent);
    }

    private void setupNotificationView(
            final RemoteViews remoteViews,
            final TripRenderer tripRenderer, final Date now) {
        final int colorHighlight = context.getColor(R.color.bg_trip_details_public_now);
        final int colorNormal = context.getColor(R.color.bg_level0_default);
        final int colorHighIfPublic = tripRenderer.nextEventTypeIsPublic ? colorHighlight : colorNormal;
        final int colorHighIfChangeover = tripRenderer.nextEventTypeIsPublic ? colorNormal : colorHighlight;
        ViewUtils.remoteViewsSetBackgroundColor(remoteViews, R.id.navigation_notification_next_event_current_action, colorHighlight);
        ViewUtils.remoteViewsSetBackgroundColor(remoteViews, R.id.navigation_notification_next_event_next_action, colorNormal);
        ViewUtils.remoteViewsSetBackgroundColor(remoteViews, R.id.navigation_notification_next_event_time, colorHighlight);
        ViewUtils.remoteViewsSetBackgroundColor(remoteViews, R.id.navigation_notification_next_event_target, colorHighlight);
        ViewUtils.remoteViewsSetBackgroundColor(remoteViews, R.id.navigation_notification_next_event_positions_big, colorHighIfChangeover);
        ViewUtils.remoteViewsSetBackgroundColor(remoteViews, R.id.navigation_notification_next_event_positions_small, colorHighIfChangeover);
        ViewUtils.remoteViewsSetBackgroundColor(remoteViews, R.id.navigation_notification_next_event_departure, colorNormal);
        ViewUtils.remoteViewsSetBackgroundColor(remoteViews, R.id.navigation_notification_next_event_connection, colorHighIfChangeover);
        ViewUtils.remoteViewsSetBackgroundColor(remoteViews, R.id.navigation_notification_next_event_changeover, colorHighIfChangeover);

        if (tripRenderer.nextEventCurrentStringId > 0) {
            final String s = context.getString(tripRenderer.nextEventCurrentStringId);
            remoteViews.setTextViewText(R.id.navigation_notification_next_event_current_action, s);
            remoteViews.setViewVisibility(R.id.navigation_notification_next_event_current_action, View.VISIBLE);
        } else {
            remoteViews.setViewVisibility(R.id.navigation_notification_next_event_current_action, View.GONE);
        }

        if (tripRenderer.nextEventNextStringId > 0) {
            final String s = context.getString(tripRenderer.nextEventNextStringId);
            remoteViews.setTextViewText(R.id.navigation_notification_next_event_next_action, s);
            remoteViews.setViewVisibility(R.id.navigation_notification_next_event_next_action, View.VISIBLE);
        } else {
            remoteViews.setViewVisibility(R.id.navigation_notification_next_event_next_action, View.GONE);
        }

        final String chronoFormat = tripRenderer.nextEventTimeLeftChronometerFormat;
        String valueStr = tripRenderer.nextEventTimeLeftValue;
        if (valueStr == null) {
            remoteViews.setViewVisibility(R.id.navigation_notification_next_event_time, View.GONE);
            remoteViews.setViewVisibility(R.id.navigation_notification_next_event_finished, View.VISIBLE);
            ViewUtils.remoteViewsSetBackgroundColor(remoteViews, R.id.navigation_notification_next_event_finished, colorHighlight);
            remoteViews.setTextColor(R.id.navigation_notification_next_event_finished, context.getColor(R.color.fg_significant));
        } else {
            if (chronoFormat != null) {
                remoteViews.setViewVisibility(R.id.navigation_notification_next_event_time_value, View.GONE);
                remoteViews.setViewVisibility(R.id.navigation_notification_next_event_time_chronometer, View.VISIBLE);
                remoteViews.setChronometer(R.id.navigation_notification_next_event_time_chronometer,
                        ClockUtils.clockToElapsedTime(tripRenderer.nextEventEstimatedTime.getTime()),
                        chronoFormat, true);
                remoteViews.setChronometerCountDown(R.id.navigation_notification_next_event_time_chronometer, true);
                remoteViews.setTextColor(R.id.navigation_notification_next_event_time_chronometer,
                        context.getColor(tripRenderer.nextEventTimeLeftCritical ? R.color.fg_trip_next_event_important : R.color.fg_trip_next_event_normal));
            } else {
                if (TripRenderer.NO_TIME_LEFT_VALUE.equals(valueStr))
                    valueStr = context.getString(R.string.navigation_next_event_no_time_left);
                remoteViews.setViewVisibility(R.id.navigation_notification_next_event_time_value, View.VISIBLE);
                remoteViews.setViewVisibility(R.id.navigation_notification_next_event_time_chronometer, View.GONE);
                remoteViews.setTextViewText(R.id.navigation_notification_next_event_time_value, valueStr);
                remoteViews.setTextColor(R.id.navigation_notification_next_event_time_value,
                        context.getColor(tripRenderer.nextEventTimeLeftCritical ? R.color.fg_trip_next_event_important : R.color.fg_trip_next_event_normal));
            }
            remoteViews.setTextViewText(R.id.navigation_notification_next_event_time_unit, tripRenderer.nextEventTimeLeftUnit);
            remoteViews.setViewVisibility(R.id.navigation_notification_next_event_time_hourglass,
                    tripRenderer.nextEventTimeHourglassVisible ? View.VISIBLE : View.GONE);
            if (tripRenderer.nextEventTimeLeftExplainStr != null) {
                remoteViews.setViewVisibility(R.id.navigation_notification_next_event_time_explain, View.VISIBLE);
                remoteViews.setTextViewText(R.id.navigation_notification_next_event_time_explain, tripRenderer.nextEventTimeLeftExplainStr);
            } else {
                remoteViews.setViewVisibility(R.id.navigation_notification_next_event_time_explain, View.GONE);
            }
        }

        if (tripRenderer.nextEventTargetName != null) {
            remoteViews.setTextViewText(R.id.navigation_notification_next_event_target, tripRenderer.nextEventTargetName);
            remoteViews.setViewVisibility(R.id.navigation_notification_next_event_target, View.VISIBLE);
        } else {
            remoteViews.setViewVisibility(R.id.navigation_notification_next_event_target, View.GONE);
        }

        remoteViews.setViewVisibility(R.id.navigation_notification_next_event_positions_big, View.GONE);
        remoteViews.setViewVisibility(R.id.navigation_notification_next_event_positions_small, View.GONE);
        if (tripRenderer.nextEventPositionsAvailable) {
            final boolean isBigPositions = 7 <
                    (tripRenderer.nextEventArrivalPosName != null ? tripRenderer.nextEventArrivalPosName.length() : 0)
                            + (tripRenderer.nextEventDeparturePosName != null ? tripRenderer.nextEventDeparturePosName.length() : 0);

            remoteViews.setViewVisibility(isBigPositions
                            ? R.id.navigation_notification_next_event_positions_big
                            : R.id.navigation_notification_next_event_positions_small,
                    View.VISIBLE);

            final int id_navigation_notification_next_event_position_from = isBigPositions
                    ? R.id.navigation_notification_next_event_position_from_big
                    : R.id.navigation_notification_next_event_position_from_small;
            if (tripRenderer.nextEventArrivalPosName != null) {
                remoteViews.setViewVisibility(id_navigation_notification_next_event_position_from, View.VISIBLE);
                remoteViews.setTextViewText(id_navigation_notification_next_event_position_from, tripRenderer.nextEventArrivalPosName);
                ViewUtils.remoteViewsSetBackgroundColor(remoteViews, id_navigation_notification_next_event_position_from,
                        context.getColor(tripRenderer.nextEventArrivalPosChanged ? R.color.bg_position_changed : R.color.bg_position));
            } else {
                remoteViews.setViewVisibility(id_navigation_notification_next_event_position_from, View.GONE);
            }

            final int id_navigation_notification_next_event_position_to = isBigPositions
                    ? R.id.navigation_notification_next_event_position_to_big
                    : R.id.navigation_notification_next_event_position_to_small;
            if (tripRenderer.nextEventDeparturePosName != null) {
                remoteViews.setViewVisibility(id_navigation_notification_next_event_position_to, View.VISIBLE);
                remoteViews.setTextViewText(id_navigation_notification_next_event_position_to, tripRenderer.nextEventDeparturePosName);
                ViewUtils.remoteViewsSetBackgroundColor(remoteViews, id_navigation_notification_next_event_position_to,
                        context.getColor(tripRenderer.nextEventDeparturePosChanged ? R.color.bg_position_changed : R.color.bg_position));
            } else {
                remoteViews.setViewVisibility(id_navigation_notification_next_event_position_to, View.GONE);
            }

            final int id_navigation_notification_next_event_positions_walk_icon = isBigPositions
                    ? R.id.navigation_notification_next_event_positions_walk_icon_big
                    : R.id.navigation_notification_next_event_positions_walk_icon_small;
            final int id_navigation_notification_next_event_positions_from_walk_arrow = isBigPositions
                    ? R.id.navigation_notification_next_event_positions_from_walk_arrow_big
                    : R.id.navigation_notification_next_event_positions_from_walk_arrow_small;
            final int id_navigation_notification_next_event_positions_to_walk_arrow = isBigPositions
                    ? R.id.navigation_notification_next_event_positions_to_walk_arrow_big
                    : R.id.navigation_notification_next_event_positions_to_walk_arrow_small;
            final int iconId = tripRenderer.nextEventTransferIconId;
            if (tripRenderer.nextEventStopChange) {
                remoteViews.setImageViewResource(id_navigation_notification_next_event_positions_walk_icon,
                        iconId != 0 ? iconId : R.drawable.ic_directions_walk_grey600_24dp);
                remoteViews.setViewVisibility(id_navigation_notification_next_event_positions_walk_icon, View.VISIBLE);
                remoteViews.setViewVisibility(id_navigation_notification_next_event_positions_from_walk_arrow, View.VISIBLE);
                remoteViews.setViewVisibility(id_navigation_notification_next_event_positions_to_walk_arrow, View.VISIBLE);
            } else if (iconId == 0) {
                remoteViews.setViewVisibility(id_navigation_notification_next_event_positions_walk_icon, View.GONE);
                if (tripRenderer.nextEventDeparturePosName != null) {
                    remoteViews.setViewVisibility(id_navigation_notification_next_event_positions_to_walk_arrow, View.VISIBLE);
                    remoteViews.setViewVisibility(id_navigation_notification_next_event_positions_from_walk_arrow, View.GONE);
                } else {
                    remoteViews.setViewVisibility(id_navigation_notification_next_event_positions_to_walk_arrow, View.GONE);
                    remoteViews.setViewVisibility(id_navigation_notification_next_event_positions_from_walk_arrow,
                            tripRenderer.nextEventArrivalPosName != null ? View.VISIBLE : View.GONE);
                }
            } else {
                remoteViews.setImageViewResource(id_navigation_notification_next_event_positions_walk_icon, iconId);
                remoteViews.setViewVisibility(id_navigation_notification_next_event_positions_walk_icon, View.VISIBLE);
                remoteViews.setViewVisibility(id_navigation_notification_next_event_positions_to_walk_arrow,
                        tripRenderer.nextEventDeparturePosName != null ? View.VISIBLE : View.GONE);
                remoteViews.setViewVisibility(id_navigation_notification_next_event_positions_from_walk_arrow,
                        tripRenderer.nextEventArrivalPosName != null ? View.VISIBLE : View.GONE);
            }
        }

        if (tripRenderer.nextEventTransportLine == null) {
            remoteViews.setViewVisibility(R.id.navigation_notification_next_event_connection, View.GONE);
        } else {
            remoteViews.setViewVisibility(R.id.navigation_notification_next_event_connection, View.VISIBLE);

            remoteViews.setViewVisibility(R.id.navigation_notification_next_event_connection_line, View.VISIBLE);
            remoteViews.setTextViewText(R.id.navigation_notification_next_event_connection_line, tripRenderer.nextEventTransportLine.label);
            if (tripRenderer.nextEventTransportLine.style != null) {
                remoteViews.setTextColor(R.id.navigation_notification_next_event_connection_line,
                        tripRenderer.nextEventTransportLine.style.foregroundColor);
                ViewUtils.remoteViewsSetBackgroundColor(remoteViews, R.id.navigation_notification_next_event_connection_line,
                        tripRenderer.nextEventTransportLine.style.backgroundColor);
            }

            remoteViews.setTextViewText(R.id.navigation_notification_next_event_connection_to, tripRenderer.nextEventTransportDestinationName);
        }

        if (!tripRenderer.nextEventChangeOverAvailable) {
            remoteViews.setViewVisibility(R.id.navigation_notification_next_event_changeover, View.GONE);
        } else {
            remoteViews.setViewVisibility(R.id.navigation_notification_next_event_changeover, View.VISIBLE);

            if (tripRenderer.nextEventTransferAvailable) {
                remoteViews.setViewVisibility(R.id.navigation_notification_next_event_transfer, View.VISIBLE);
                remoteViews.setTextViewText(R.id.navigation_notification_next_event_transfer_value, tripRenderer.nextEventTransferLeftTimeValue);
                remoteViews.setTextColor(R.id.navigation_notification_next_event_transfer_value,
                        context.getColor(tripRenderer.nextEventTransferLeftTimeCritical
                                ? R.color.fg_trip_next_event_important
                                : R.color.fg_trip_next_event_normal));

                if (tripRenderer.nextEventTransferLeftTimeFromNowValue != null) {
                    remoteViews.setViewVisibility(R.id.navigation_notification_next_event_transfer_time, View.VISIBLE);
                    remoteViews.setTextViewText(R.id.navigation_notification_next_event_transfer_time_value, tripRenderer.nextEventTransferLeftTimeFromNowValue);
                } else {
                    remoteViews.setViewVisibility(R.id.navigation_notification_next_event_transfer_time, View.GONE);
                }

                if (tripRenderer.nextEventTransferExplain != null) {
                    remoteViews.setViewVisibility(R.id.navigation_notification_next_event_transfer_explain, View.VISIBLE);
                    remoteViews.setTextViewText(R.id.navigation_notification_next_event_transfer_explain, tripRenderer.nextEventTransferExplain);
                } else {
                    remoteViews.setViewVisibility(R.id.navigation_notification_next_event_transfer_explain, View.GONE);
                }
            } else {
                remoteViews.setViewVisibility(R.id.navigation_notification_next_event_transfer, View.GONE);
            }

            if (tripRenderer.nextEventTransferWalkAvailable) {
                remoteViews.setViewVisibility(R.id.navigation_notification_next_event_walk, View.VISIBLE);
                remoteViews.setTextViewText(R.id.navigation_notification_next_event_walk_value, tripRenderer.nextEventTransferWalkTimeValue);
                remoteViews.setImageViewResource(R.id.navigation_notification_next_event_walk_icon, tripRenderer.nextEventTransferIconId);
            } else {
                remoteViews.setViewVisibility(R.id.navigation_notification_next_event_walk, View.GONE);
            }
        }

        remoteViews.setTextViewText(R.id.navigation_notification_next_event_departure, tripRenderer.nextEventDepartureName);
        remoteViews.setViewVisibility(R.id.navigation_notification_next_event_departure,
                tripRenderer.nextEventDepartureName != null ? View.VISIBLE : View.GONE);

        remoteViews.setViewVisibility(R.id.navigation_notification_critical,
                tripRenderer.futureTransferCritical || tripRenderer.servicesCancelled
                        ? View.VISIBLE : View.GONE);
        remoteViews.setImageViewResource(R.id.navigation_notification_critical,
                tripRenderer.servicesCancelled
                        ? R.drawable.ic_no_transfer_black_24dp
                        : R.drawable.ic_warning_black_24px);
    }

    private TimeZoneSelector getNetworkTimeZoneSelector() {
        NetworkId network = getNetwork();
        if (network == null)
            network = context.prefsGetNetworkId(false);
        return context.getPreferredNetworkTimeZoneSelector(network);
    }

    private String platformForLogMessage(final Position prevPosition, final Position newPosition) {
        final String prevText = prevPosition == null ? "?" : prevPosition.toString();
        final String newText = newPosition == null ? "?" : newPosition.toString();
        if (prevText.equals(newText))
            return context.getString(R.string.navigation_event_log_position_unchanged_format, newText);
        return context.getString(R.string.navigation_event_log_position_changed_format, newText, prevText);
    }

    @SuppressLint("StringFormatMatches")
    private String platformForSpeakText(final boolean sayOn, final Position prevPosition, final Position newPosition) {
        final String prevText = makeSpeakablePlatformName(prevPosition);
        final String newText = makeSpeakablePlatformName(newPosition);
        if (prevPosition == null) {
            if (newPosition == null)
                return "";
            return speechResourcesContext.getString(
                    sayOn
                            ? R.string.navigation_event_speak_position_on_unchanged_format
                            : R.string.navigation_event_speak_position_to_unchanged_format,
                    newText);
        }
        if (newPosition == null || prevText.equals(newText)) {
            return speechResourcesContext.getString(
                    sayOn
                            ? R.string.navigation_event_speak_position_on_unchanged_format
                            : R.string.navigation_event_speak_position_to_unchanged_format,
                    prevText);
        }
        return speechResourcesContext.getString(
                sayOn
                        ? R.string.navigation_event_speak_position_on_changed_format
                        : R.string.navigation_event_speak_position_to_changed_format,
                newText, prevText);
    }

    private String makeSpeakablePlatformName(final Position position) {
        if (position == null)
            return null;
        return NotificationSoundManager.removeDisturbingInterpunctuationFromSpeakableName(position.toString());
    }

    private String platformForNotificationMessage(final Position prevPosition, final Position newPosition) {
        final String prevText = prevPosition == null ? "?" : prevPosition.toString();
        final String newText = newPosition == null ? prevText : newPosition.toString();
        if (prevText.equals(newText))
            return context.getString(R.string.navigation_event_notify_position_unchanged_format, newText);
        return context.getString(R.string.navigation_event_notify_position_changed_format, newText, prevText);
    }

    private String timesForSpeakText(
            final TimeZoneSelector timeZoneSelector,
            final PTDate plannedTime, final PTDate estimatedTime) {
        if (plannedTime == null) {
            if (estimatedTime == null)
                return "";
            final String speakableEstimatedTime = Formats.formatTime(timeZoneSelector, estimatedTime);
            return speechResourcesContext.getString(R.string.navigation_event_speak_times_nodelay_format,
                    speakableEstimatedTime);
        }
        final String speakablePlannedTime = Formats.formatTime(timeZoneSelector, plannedTime);
        if (estimatedTime == null) {
            return speechResourcesContext.getString(R.string.navigation_event_speak_times_planned_format,
                    speakablePlannedTime);
        }
        final String speakableEstimatedTime = Formats.formatTime(timeZoneSelector, estimatedTime);
        if (speakableEstimatedTime.equals(speakablePlannedTime)) {
            return speechResourcesContext.getString(R.string.navigation_event_speak_times_ontime_format,
                    speakableEstimatedTime);
        }
        return speechResourcesContext.getString(R.string.navigation_event_speak_times_delayed_format,
                speakablePlannedTime, speakableEstimatedTime,
                Long.toString((estimatedTime.getTime() - plannedTime.getTime()) / 60000L));
    }

    private String remainingTimeForSpeakTextAtEnd(final long remainingMillis) {
        if (remainingMillis < -50000)
            return speechResourcesContext.getString(R.string.navigation_event_speak_time_left_end_negative_format,
                    Long.toString((-remainingMillis + 10000) / 60000));
        if (remainingMillis < 50000)
            return speechResourcesContext.getString(R.string.navigation_event_speak_notime_left_end_format);
        return speechResourcesContext.getString(R.string.navigation_event_speak_time_left_end_format,
                Long.toString((remainingMillis + 10000) / 60000));
    }

    private String remainingTimeForSpeakText(final long remainingMillis) {
        if (remainingMillis < 50000)
            return speechResourcesContext.getString(R.string.navigation_event_speak_notime_left_front_format);
        return speechResourcesContext.getString(R.string.navigation_event_speak_time_left_front_format,
                Long.toString((remainingMillis + 10000) / 60000));
    }

    private String transferTimeForSpeakText(final TripRenderer tripRenderer) {
        String minutesText = tripRenderer.nextEventTransferLeftTimeValue;
        final int formatStringId;
        if (minutesText.startsWith("-")) {
            formatStringId = R.string.navigation_event_speak_transfer_time_missed_format;
            minutesText = minutesText.substring(1);
        } else if (tripRenderer.nextEventTransferLeftTimeExtremelyCritical) {
            formatStringId = R.string.navigation_event_speak_transfer_time_very_critical_format;
        } else if (tripRenderer.nextEventTransferLeftTimeCritical) {
            formatStringId = R.string.navigation_event_speak_transfer_time_critical_format;
        } else {
            formatStringId = R.string.navigation_event_speak_transfer_time_standard_format;
        }

        return speechResourcesContext.getString(formatStringId, minutesText);
    }

    private String remainingTimeForNotificationText(final long remainingMillis) {
        if (remainingMillis < 50000)
            return context.getString(R.string.navigation_event_notify_notime_left_front_format);
        return context.getString(R.string.navigation_event_notify_time_left_front_format,
                Long.toString((remainingMillis + 10000) / 60000));
    }

    private String remainingTimeForNotificationAtEnd(final long remainingMillis) {
        if (remainingMillis < -50000)
            return context.getString(R.string.navigation_event_notify_time_left_end_negative_format,
                    Long.toString((-remainingMillis + 10000) / 60000));
        if (remainingMillis < 50000)
            return context.getString(R.string.navigation_event_notify_notime_left_end_format);
        return context.getString(R.string.navigation_event_notify_time_left_end_format,
                Long.toString((remainingMillis + 10000) / 60000));
    }

    private String transferTimeForNotificationText(final TripRenderer tripRenderer) {
        final int formatStringId;
        if (tripRenderer.nextEventTransferLeftTimeExtremelyCritical)
            formatStringId = R.string.navigation_event_notify_transfer_time_missed_format;
        else if (tripRenderer.nextEventTransferLeftTimeCritical)
            formatStringId = R.string.navigation_event_notify_transfer_time_critical_format;
        else
            formatStringId = R.string.navigation_event_notify_transfer_time_standard_format;

        String minutesText = tripRenderer.nextEventTransferLeftTimeValue;
        if (minutesText.startsWith("-")) minutesText = minutesText;

        return context.getString(formatStringId, minutesText);
    }

    private void addEventLogMessage(final String text) {
        newEventLogEntries.add(new EventLogEntry(EventLogEntry.Type.MESSAGE, context.getString(
                R.string.navigation_event_log_entry_message,
                text)));
    }

    private void addEventOutputNavigationStarted() {
        newEventLogEntries.add(new EventLogEntry(EventLogEntry.Type.START_STOP, context.getString(
                R.string.navigation_event_log_entry_nav_start)));
        newSpeakTexts.add(speechResourcesContext.getString(
                R.string.navigation_event_speak_nav_start));
        if (isEventNotificationsEnabled) {
            newEventNotifications.add(EventNotificationData.directionsEvent(context.getString(
                    R.string.navigation_event_notify_nav_start)));
        }
    }

    private void addEventOutputNavigationRestarted() {
        newEventLogEntries.add(new EventLogEntry(EventLogEntry.Type.START_STOP, context.getString(
                R.string.navigation_event_log_entry_nav_restart)));
        newSpeakTexts.add(speechResourcesContext.getString(
                R.string.navigation_event_speak_nav_restart));
        if (isEventNotificationsEnabled) {
            newEventNotifications.add(EventNotificationData.directionsEvent(context.getString(
                    R.string.navigation_event_notify_nav_restart)));
        }
    }

    private void addEventOutputNavigationEnded() {
        newEventLogEntries.add(new EventLogEntry(EventLogEntry.Type.START_STOP, context.getString(
                R.string.navigation_event_log_entry_nav_end)));
        newSpeakTexts.add(speechResourcesContext.getString(
                R.string.navigation_event_speak_nav_end));
        if (isEventNotificationsEnabled) {
            newEventNotifications.add(EventNotificationData.directionsEvent(context.getString(
                    R.string.navigation_event_notify_nav_end)));
        }
    }

    private void addEventOutputServicesCancelled(final boolean alreadyNotified) {
        if (!alreadyNotified) {
            newEventLogEntries.add(new EventLogEntry(EventLogEntry.Type.SERVICES_CANCELLED, context.getString(
                    R.string.navigation_event_log_entry_services_cancelled)));
        }
        newSpeakTexts.add(speechResourcesContext.getString(
                R.string.navigation_event_speak_services_cancelled));
        if (isEventNotificationsEnabled) {
            newEventNotifications.add(EventNotificationData.directionsEvent(context.getString(
                    R.string.navigation_event_notify_services_cancelled)));
        }
    }

    @SuppressLint("StringFormatInvalid")
    private void addEventOutputTransferStart(
            final long timeLeftMs,
            final Trip.Public departureLeg,
            final Trip.Public arrivalLeg) {
        final TimeZoneSelector timeZoneSelector = getNetworkTimeZoneSelector();
        final Stop stop = departureLeg.departureStop;
        final PTDate predictedTime = stop.predictedDepartureTime;
        final PTDate plannedTime = stop.plannedDepartureTime;
        final Line line = departureLeg.line;
        final String plannedTimeString = Formats.formatTime(timeZoneSelector, plannedTime);
        final String predictedTimeString = Formats.formatTime(timeZoneSelector, predictedTime);
        final String locationName;
        final Location departureLocation = departureLeg.departure;
        if (arrivalLeg == null) {
            locationName = Formats.fullLocationName(departureLocation);
        } else {
            final Location arrivalLocation = arrivalLeg.arrival;
            if (departureLocation.id != null && arrivalLocation.hasId()
                    && departureLocation.id.equals(arrivalLocation.id)) {
                // within same station
                locationName = null;
            } else {
                locationName = Formats.fullLocationNameIfDifferentPlace(departureLocation, arrivalLocation);
            }
        }
        newEventLogEntries.add(new EventLogEntry(EventLogEntry.Type.TRANSFER_LEG_START, context.getString(
                R.string.navigation_event_log_entry_transfer_start,
                line.label,
                locationName,
                platformForLogMessage(stop.plannedDeparturePosition, stop.getDeparturePosition()),
                plannedTimeString,
                predictedTimeString,
                formatTimeSpan(plannedTime, predictedTime))));
        newSpeakTexts.add(speechResourcesContext.getString(
                locationName == null
                        ? R.string.navigation_event_speak_transfer_start_same_station
                        : R.string.navigation_event_speak_transfer_start,
                makeSpeakableLineName(line, departureLeg.destination, stop.location),
                NotificationSoundManager.makeSpeakableLocationName(locationName, departureLocation.language),
                platformForSpeakText(true, stop.plannedDeparturePosition, stop.getDeparturePosition()),
                timesForSpeakText(timeZoneSelector, plannedTime, predictedTime),
                remainingTimeForSpeakTextAtEnd(timeLeftMs)));
        if (isEventNotificationsEnabled) {
            newEventNotifications.add(EventNotificationData.directionsEvent(context.getString(
                    locationName == null
                            ? R.string.navigation_event_notify_transfer_start_same_station
                            : R.string.navigation_event_notify_transfer_start,
                    makeNotificationLineName(line, departureLeg.destination, stop.location),
                    locationName,
                    platformForNotificationMessage(stop.plannedDeparturePosition, stop.getDeparturePosition()),
                    plannedTimeString,
                    predictedTimeString,
                    formatTimeSpan(plannedTime, predictedTime),
                    remainingTimeForNotificationAtEnd(timeLeftMs))));
        }
    }

    private void addEventOutputTransferStillRunning(
            final Trip.Public departureLeg,
            final Trip.Public arrivalLeg) {
        final Location departureLocation = departureLeg.departure;
        final Location arrivalLocation = arrivalLeg == null ? null : arrivalLeg.arrival;
        final String locationName = Formats.fullLocationNameIfDifferentPlace(departureLocation, arrivalLocation);
        newEventLogEntries.add(new EventLogEntry(EventLogEntry.Type.TRANSFER_LEG_RESTART, context.getString(
                R.string.navigation_event_log_entry_transfer_still_running,
                locationName)));
        newSpeakTexts.add(speechResourcesContext.getString(
                R.string.navigation_event_speak_transfer_still_running,
                NotificationSoundManager.makeSpeakableLocationName(locationName, departureLocation.language)));
        if (isEventNotificationsEnabled) {
            newEventNotifications.add(EventNotificationData.directionsEvent(context.getString(
                    R.string.navigation_event_notify_transfer_still_running,
                    locationName)));
        }
    }

    private void addEventOutputNextTransferPreview(
            final TripRenderer tripRenderer,
            final Trip.Public departureLeg,
            final Trip.Public arrivalLeg,
            final boolean outputNotification) {
        final Location departureLocation = departureLeg.departure;
        final Location arrivalLocation = arrivalLeg == null ? null : arrivalLeg.arrival;
        final boolean sameLocation = departureLocation.equals(arrivalLocation);
        final Location originLocation = arrivalLeg == null ? null : arrivalLeg.departure;
        final Position departurePosition = departureLeg.getDeparturePosition();
        final String arrivalLocationName = Formats.fullLocationNameIfDifferentPlace(arrivalLocation, originLocation);
        final String speakableArrivalLocationName = NotificationSoundManager.makeSpeakableLocationName(arrivalLocationName, arrivalLocation.language);
        final String departureLocationName = Formats.fullLocationNameIfDifferentPlace(departureLocation, arrivalLocation);
        final Line departureLine = departureLeg.line;
        final String speakableDestination = makeSpeakableDestination(departureLine, departureLocationName, departureLocation.language);
        final String notificationDestination = makeNotificationDestination(departureLine, departureLocationName);
        if (sameLocation) {
            if (departurePosition != null) {
                newSpeakTexts.add(speechResourcesContext.getString(
                        R.string.navigation_event_speak_transfer_preview_same_location,
                        speakableArrivalLocationName,
                        speakableDestination,
                        platformForSpeakText(false, departureLeg.departureStop.plannedDeparturePosition, departurePosition),
                        transferTimeForSpeakText(tripRenderer)));
                if (isEventNotificationsEnabled && outputNotification) {
                    newEventNotifications.add(EventNotificationData.directionsEvent(context.getString(
                            R.string.navigation_event_notify_transfer_preview_same_location,
                            arrivalLocationName,
                            notificationDestination,
                            platformForNotificationMessage(departureLeg.departureStop.plannedDeparturePosition, departurePosition),
                            transferTimeForNotificationText(tripRenderer))));
                }
            }
        } else {
            if (departurePosition != null) {
                newSpeakTexts.add(speechResourcesContext.getString(
                        R.string.navigation_event_speak_transfer_preview_different_location,
                        speakableArrivalLocationName,
                        speakableDestination,
                        platformForSpeakText(false, departureLeg.departureStop.plannedDeparturePosition, departurePosition),
                        transferTimeForSpeakText(tripRenderer)));
                if (isEventNotificationsEnabled && outputNotification) {
                    newEventNotifications.add(EventNotificationData.directionsEvent(context.getString(
                            R.string.navigation_event_notify_transfer_preview_different_location,
                            arrivalLocationName,
                            notificationDestination,
                            platformForNotificationMessage(departureLeg.departureStop.plannedDeparturePosition, departurePosition),
                            transferTimeForNotificationText(tripRenderer))));
                }
            } else {
                newSpeakTexts.add(speechResourcesContext.getString(
                        R.string.navigation_event_speak_transfer_preview_different_location_no_position,
                        speakableArrivalLocationName,
                        speakableDestination,
                        transferTimeForSpeakText(tripRenderer)));
                if (isEventNotificationsEnabled && outputNotification) {
                    newEventNotifications.add(EventNotificationData.directionsEvent(context.getString(
                            R.string.navigation_event_notify_transfer_preview_different_location_no_position,
                            arrivalLocationName,
                            notificationDestination,
                            transferTimeForNotificationText(tripRenderer))));
                }
            }
        }
    }

    private void addEventOutputFinalWalkPreview(
            final TripRenderer tripRenderer,
            final Trip.Individual finalWalkLeg,
            final Trip.Public arrivalLeg,
            final boolean outputNotification) {
        final Location departureLocation = finalWalkLeg.departure;
        final Location arrivalLocation = finalWalkLeg.arrival;
        final String arrivalLocationName = Formats.fullLocationNameIfDifferentPlace(arrivalLocation, departureLocation);
        final String speakableArrivalLocationName = NotificationSoundManager.makeSpeakableLocationName(arrivalLocationName, arrivalLocation.language);
        final String speakableDestination = makeSpeakableDestination(null, arrivalLocationName, arrivalLocation.language);
        final String notificationDestination = makeNotificationDestination(null, arrivalLocationName);
        newSpeakTexts.add(speechResourcesContext.getString(
                R.string.navigation_event_speak_transfer_preview_different_location_no_position,
                speakableArrivalLocationName,
                speakableDestination,
                ""));
        if (isEventNotificationsEnabled && outputNotification) {
            newEventNotifications.add(EventNotificationData.directionsEvent(context.getString(
                    R.string.navigation_event_notify_transfer_preview_different_location_no_position,
                    arrivalLocationName,
                    notificationDestination,
                    "")));
        }
    }

    private void addEventOutputFinalTransferStart(
            final Location destination) {
        final String locationName = Formats.fullLocationName(destination);
        newEventLogEntries.add(new EventLogEntry(EventLogEntry.Type.FINAL_TRANSFER, context.getString(
                R.string.navigation_event_log_entry_final_transfer_start,
                locationName)));
        newSpeakTexts.add(speechResourcesContext.getString(
                R.string.navigation_event_speak_final_transfer_start,
                NotificationSoundManager.makeSpeakableLocationName(locationName, destination.language)));
        if (isEventNotificationsEnabled) {
            newEventNotifications.add(EventNotificationData.directionsEvent(context.getString(
                    R.string.navigation_event_notify_final_transfer_start,
                    locationName)));
        }
    }

    private void addEventOutputFinalTransferEndReminder(
            final long timeLeftMs,
            final Location destination,
            final boolean onlySpeak) {
        if (!onlySpeak) {
            newEventLogEntries.add(new EventLogEntry(EventLogEntry.Type.TRANSFER_END_REMINDER, context.getString(
                    R.string.navigation_event_log_entry_final_transfer_end_reminder,
                    formatTimeSpan(timeLeftMs),
                    Formats.fullLocationName(destination))));
        }
        // no spoken instruction
    }

    private void addEventOutputPublicLegStart(
            final long timeLeftMs,
            final Trip.Public publicLeg) {
        final TimeZoneSelector timeZoneSelector = getNetworkTimeZoneSelector();
        final Stop stop = publicLeg.arrivalStop;
        final PTDate predictedTime = stop.predictedArrivalTime;
        final PTDate plannedTime = stop.plannedArrivalTime;
        final Line line = publicLeg.line;
        final Location location = publicLeg.arrival;
        final String locationName = Formats.fullLocationName(location);
        final String plannedTimeString = Formats.formatTime(timeZoneSelector, plannedTime);
        final String predictedTimeString = Formats.formatTime(timeZoneSelector, predictedTime);
        newEventLogEntries.add(new EventLogEntry(EventLogEntry.Type.PUBLIC_LEG_START, context.getString(
                R.string.navigation_event_log_entry_public_leg_start,
                line.label,
                locationName,
                platformForLogMessage(stop.plannedArrivalPosition, stop.getArrivalPosition()),
                plannedTimeString,
                predictedTimeString,
                formatTimeSpan(plannedTime, predictedTime))));
        newSpeakTexts.add(speechResourcesContext.getString(
                R.string.navigation_event_speak_public_leg_start,
                makeSpeakableLineName(line, publicLeg.destination, publicLeg.departureStop.location),
                NotificationSoundManager.makeSpeakableLocationName(locationName, location.language),
                platformForSpeakText(true, stop.plannedArrivalPosition, stop.getArrivalPosition()),
                timesForSpeakText(timeZoneSelector, plannedTime, predictedTime),
                remainingTimeForSpeakTextAtEnd(timeLeftMs)));
        if (isEventNotificationsEnabled) {
            newEventNotifications.add(EventNotificationData.directionsEvent(context.getString(
                    R.string.navigation_event_notify_public_leg_start,
                    makeNotificationLineName(line, publicLeg.destination, publicLeg.departureStop.location),
                    locationName,
                    platformForNotificationMessage(stop.plannedArrivalPosition, stop.getArrivalPosition()),
                    plannedTimeString,
                    predictedTimeString,
                    formatTimeSpan(plannedTime, predictedTime),
                    remainingTimeForNotificationAtEnd(timeLeftMs))));
        }
    }

    private void addEventOutputPublicLegStillRunning(
            final Trip.Public publicLeg) {
        final Line line = publicLeg.line;
        final Location location = publicLeg.arrival;
        final String locationName = Formats.fullLocationName(location);
        newEventLogEntries.add(new EventLogEntry(EventLogEntry.Type.PUBLIC_LEG_RESTART, context.getString(
                R.string.navigation_event_log_entry_public_leg_still_running,
                line.label,
                locationName)));
        newSpeakTexts.add(speechResourcesContext.getString(
                R.string.navigation_event_speak_public_leg_still_running,
                makeSpeakableLineName(line, publicLeg.destination, publicLeg.departureStop.location),
                NotificationSoundManager.makeSpeakableLocationName(locationName, location.language)));
        if (isEventNotificationsEnabled) {
            newEventNotifications.add(EventNotificationData.directionsEvent(context.getString(
                    R.string.navigation_event_notify_public_leg_still_running,
                    makeNotificationLineName(line, publicLeg.destination, publicLeg.departureStop.location),
                    locationName)));
        }
    }

    private void addEventOutputPublicLegEnd(final Trip.Public publicLeg) {
        final Location location = publicLeg.arrival;
        final String locationName = Formats.fullLocationName(location);
        newEventLogEntries.add(new EventLogEntry(EventLogEntry.Type.PUBLIC_LEG_END, context.getString(
                R.string.navigation_event_log_entry_public_leg_end,
                locationName)));
        newSpeakTexts.add(speechResourcesContext.getString(
                R.string.navigation_event_speak_public_leg_end,
                NotificationSoundManager.makeSpeakableLocationName(locationName, location.language)));
        if (isEventNotificationsEnabled) {
            newEventNotifications.add(EventNotificationData.directionsEvent(context.getString(
                    R.string.navigation_event_notify_public_leg_end,
                    locationName)));
        }
    }

    private void addEventOutputReminder(
            final long nextEventTimeLeftMs,
            final TripRenderer.NotificationData newNotified,
            final Trip trip,
            final TripRenderer tripRenderer,
            final boolean onlySpeak) {
        final int departureLegIndex = newNotified.publicDepartureLegIndex;
        final Trip.Public departureLeg = departureLegIndex < 0 ? null : (Trip.Public) trip.legs.get(departureLegIndex);
        if (newNotified.isTransfer) {
            if (departureLeg != null)
                addEventOutputTransferEndReminder(nextEventTimeLeftMs, departureLeg, onlySpeak);
            else
                addEventOutputFinalTransferEndReminder(nextEventTimeLeftMs, trip.to, onlySpeak);
        } else {
            final int arrivalLegIndex = newNotified.publicArrivalLegIndex;
            if (arrivalLegIndex >= 0) {
                addEventOutputPublicLegEndReminder(
                        nextEventTimeLeftMs,
                        (Trip.Public) trip.legs.get(arrivalLegIndex),
                        departureLeg,
                        trip,
                        tripRenderer,
                        onlySpeak);
            }
        }
    }

    private int getReminderNotificationEnabled(final long timeLeftMs) {
        if (!isEventNotificationsEnabled)
            return 0;
        final boolean is2Minutes = timeLeftMs < 4 * 60000;
        if (!prefs.getBoolean(is2Minutes
                        ? PREFS_KEY_NOTIFICATIONS_REMIND_2_MINUTES
                        : PREFS_KEY_NOTIFICATIONS_REMIND_6_MINUTES,
                false))
            return 0;
        return prefs.getBoolean(is2Minutes
                        ? PREFS_KEY_NOTIFICATIONS_REMIND_2_MINUTES_PREVIEW
                        : PREFS_KEY_NOTIFICATIONS_REMIND_6_MINUTES_PREVIEW,
                false)
                ? 3 : 1;
    }

    private void addEventOutputPublicLegEndReminder(
            final long timeLeftMs,
            final Trip.Public arrivalLeg,
            final Trip.Public departureLeg,
            final Trip trip,
            final TripRenderer tripRenderer,
            final boolean onlySpeak) {
        final TimeZoneSelector timeZoneSelector = getNetworkTimeZoneSelector();
        final Stop stop = arrivalLeg.arrivalStop;
        final PTDate predictedTime = stop.predictedArrivalTime;
        final PTDate plannedTime = stop.plannedArrivalTime;
        final Location location = arrivalLeg.arrival;
        final String locationName = Formats.fullLocationName(location);
        final String plannedTimeString = Formats.formatTime(timeZoneSelector, plannedTime);
        final String predictedTimeString = Formats.formatTime(timeZoneSelector, predictedTime);
        if (!onlySpeak) {
            newEventLogEntries.add(new EventLogEntry(EventLogEntry.Type.PUBLIC_LEG_END_REMINDER, context.getString(
                    R.string.navigation_event_log_entry_public_leg_end_reminder,
                    locationName,
                    formatTimeSpan(timeLeftMs),
                    platformForLogMessage(stop.plannedArrivalPosition, stop.getArrivalPosition()),
                    plannedTimeString,
                    predictedTimeString,
                    formatTimeSpan(plannedTime, predictedTime))));
        }
        newSpeakTexts.add(speechResourcesContext.getString(
                R.string.navigation_event_speak_public_leg_end_reminder,
                remainingTimeForSpeakText(timeLeftMs),
                NotificationSoundManager.makeSpeakableLocationName(locationName, location.language),
                platformForSpeakText(true, stop.plannedDeparturePosition, stop.getDeparturePosition()),
                timesForSpeakText(timeZoneSelector, plannedTime, predictedTime)));
        final int notificationEnabled = getReminderNotificationEnabled(timeLeftMs);
        if (!onlySpeak && notificationEnabled > 0) {
            newEventNotifications.add(EventNotificationData.directionsEvent(context.getString(
                    R.string.navigation_event_notify_public_leg_end_reminder,
                    remainingTimeForNotificationText(timeLeftMs),
                    locationName,
                    platformForNotificationMessage(stop.plannedArrivalPosition, stop.getArrivalPosition()),
                    predictedTime == null ? plannedTimeString : predictedTimeString,
                    formatTimeSpan(plannedTime, predictedTime))));
        }
        if (departureLeg != null) {
            addEventOutputNextTransferPreview(
                    tripRenderer,
                    departureLeg,
                    arrivalLeg,
                    !onlySpeak && notificationEnabled > 1);
        } else {
            final Trip.Leg lastLeg = trip.legs.get(trip.legs.size() - 1);
            if (lastLeg instanceof Trip.Individual) {
                addEventOutputFinalWalkPreview(
                        tripRenderer,
                        (Trip.Individual) lastLeg,
                        arrivalLeg,
                        !onlySpeak && notificationEnabled > 1);
            }
        }
    }

    private void addEventOutputTransferEndReminder(
            final long timeLeftMs,
            final Trip.Public toPublicLeg,
            final boolean onlySpeak) {
        final TimeZoneSelector timeZoneSelector = getNetworkTimeZoneSelector();
        final Stop stop = toPublicLeg.departureStop;
        final PTDate predictedTime = stop.predictedDepartureTime;
        final PTDate plannedTime = stop.plannedDepartureTime;
        final Line line = toPublicLeg.line;
        final String plannedTimeString = Formats.formatTime(timeZoneSelector, plannedTime);
        final String predictedTimeString = Formats.formatTime(timeZoneSelector, predictedTime);
        if (!onlySpeak) {
            newEventLogEntries.add(new EventLogEntry(EventLogEntry.Type.TRANSFER_END_REMINDER, context.getString(
                    R.string.navigation_event_log_entry_transfer_end_reminder,
                    formatTimeSpan(timeLeftMs),
                    platformForLogMessage(stop.plannedDeparturePosition, stop.getDeparturePosition()),
                    line.label,
                    plannedTimeString,
                    predictedTimeString,
                    formatTimeSpan(plannedTime, predictedTime))));
        }
        newSpeakTexts.add(speechResourcesContext.getString(
                R.string.navigation_event_speak_transfer_end_reminder,
                remainingTimeForSpeakText(timeLeftMs),
                makeSpeakableLineName(line, toPublicLeg.destination, stop.location),
                platformForSpeakText(true, stop.plannedDeparturePosition, stop.getDeparturePosition()),
                timesForSpeakText(timeZoneSelector, plannedTime, predictedTime)));
        final int notificationEnabled = getReminderNotificationEnabled(timeLeftMs);
        if (!onlySpeak && notificationEnabled > 0) {
            newEventNotifications.add(EventNotificationData.directionsEvent(context.getString(
                    R.string.navigation_event_notify_transfer_end_reminder,
                    remainingTimeForNotificationText(timeLeftMs),
                    makeNotificationLineName(line, toPublicLeg.destination, stop.location),
                    platformForNotificationMessage(stop.plannedDeparturePosition, stop.getDeparturePosition()),
                    predictedTime == null ? plannedTimeString : predictedTimeString,
                    formatTimeSpan(plannedTime, predictedTime))));
        }
    }

    private void addEventOutputDepartureDelayChange(final Trip.Public publicLeg) {
        final TimeZoneSelector timeZoneSelector = getNetworkTimeZoneSelector();
        final Stop stop = publicLeg.departureStop;
        final Line line = publicLeg.line;
        final PTDate predictedTime = stop.predictedDepartureTime;
        final PTDate plannedTime = stop.plannedDepartureTime;
        final String plannedTimeString = Formats.formatTime(timeZoneSelector, plannedTime);
        final String predictedTimeString = Formats.formatTime(timeZoneSelector, predictedTime);
        final long timeLeftMs = predictedTime.getTime() - System.currentTimeMillis();
        newEventLogEntries.add(new EventLogEntry(EventLogEntry.Type.DEPARTURE_DELAY_CHANGE, context.getString(
                R.string.navigation_event_log_entry_departure_delay_change,
                line.label,
                Formats.fullLocationName(stop.location),
                formatTimeSpan(plannedTime, predictedTime),
                plannedTimeString,
                predictedTimeString)));
        newSpeakTexts.add(speechResourcesContext.getString(
                R.string.navigation_event_speak_departure_delay_change,
                timesForSpeakText(timeZoneSelector, plannedTime, predictedTime),
                remainingTimeForSpeakTextAtEnd(timeLeftMs)));
        if (isEventNotificationsEnabled) {
            newEventNotifications.add(EventNotificationData.changeEvent(context.getString(
                    R.string.navigation_event_notify_departure_delay_change,
                    makeNotificationLineName(line, publicLeg.destination, stop.location),
                    Formats.fullLocationName(stop.location),
                    formatTimeSpan(plannedTime, predictedTime),
                    predictedTime == null ? plannedTimeString : predictedTimeString,
                    remainingTimeForNotificationAtEnd(timeLeftMs))));
        }
    }

    private void addEventOutputArrivalDelayChange(
            final Trip.Public publicLeg) {
        final TimeZoneSelector timeZoneSelector = getNetworkTimeZoneSelector();
        final Stop stop = publicLeg.arrivalStop;
        final Line line = publicLeg.line;
        final PTDate predictedTime = stop.predictedArrivalTime;
        final PTDate plannedTime = stop.plannedArrivalTime;
        final String plannedTimeString = Formats.formatTime(timeZoneSelector, plannedTime);
        final String predictedTimeString = Formats.formatTime(timeZoneSelector, predictedTime);
        final long timeLeftMs = predictedTime.getTime() - System.currentTimeMillis();
        newEventLogEntries.add(new EventLogEntry(EventLogEntry.Type.ARRIVAL_DELAY_CHANGE, context.getString(
                R.string.navigation_event_log_entry_arrival_delay_change,
                line.label,
                Formats.fullLocationName(stop.location),
                formatTimeSpan(plannedTime, predictedTime),
                plannedTimeString,
                predictedTimeString)));
        newSpeakTexts.add(speechResourcesContext.getString(
                R.string.navigation_event_speak_arrival_delay_change,
                timesForSpeakText(timeZoneSelector, plannedTime, predictedTime),
                remainingTimeForSpeakTextAtEnd(timeLeftMs)));
        if (isEventNotificationsEnabled) {
            newEventNotifications.add(EventNotificationData.changeEvent(context.getString(
                    R.string.navigation_event_notify_arrival_delay_change,
                    makeNotificationLineName(line, publicLeg.destination, publicLeg.departureStop.location),
                    Formats.fullLocationName(stop.location),
                    formatTimeSpan(plannedTime, predictedTime),
                    predictedTime == null ? plannedTimeString : predictedTimeString,
                    remainingTimeForNotificationAtEnd(timeLeftMs))));
        }
    }

    private void addEventOutputDeparturePositionChange(
            final Trip.Public publicLeg,
            final Position prevPosition) {
        final TimeZoneSelector timeZoneSelector = getNetworkTimeZoneSelector();
        final Stop stop = publicLeg.departureStop;
        final Line line = publicLeg.line;
        final Position newPosition = stop.getDeparturePosition();
        final Position oldPosition = prevPosition != null ? prevPosition : stop.plannedDeparturePosition;
        newEventLogEntries.add(new EventLogEntry(EventLogEntry.Type.DEPARTURE_POSITION_CHANGE, context.getString(
                R.string.navigation_event_log_entry_departure_position_change,
                platformForLogMessage(oldPosition, newPosition),
                line.label,
                Formats.fullLocationName(stop.location),
                Formats.formatTime(timeZoneSelector, stop.getDepartureTime(true)))));
        newSpeakTexts.add(speechResourcesContext.getString(
                R.string.navigation_event_speak_departure_position_change,
                platformForSpeakText(true, oldPosition, newPosition)));
        if (isEventNotificationsEnabled) {
            newEventNotifications.add(EventNotificationData.changeEvent(context.getString(
                    R.string.navigation_event_notify_departure_position_change,
                    platformForNotificationMessage(oldPosition, newPosition),
                    makeNotificationLineName(line, publicLeg.destination, stop.location),
                    Formats.fullLocationName(stop.location),
                    Formats.formatTime(timeZoneSelector, stop.getDepartureTime(true)))));
        }
    }

    private void addEventOutputArrivalPositionChange(
            final Trip.Public publicLeg,
            final Position prevPosition) {
        final TimeZoneSelector timeZoneSelector = getNetworkTimeZoneSelector();
        final Stop stop = publicLeg.arrivalStop;
        final Position newPosition = stop.getArrivalPosition();
        final Position oldPosition = prevPosition != null ? prevPosition : stop.plannedArrivalPosition;
        newEventLogEntries.add(new EventLogEntry(EventLogEntry.Type.ARRIVAL_POSITION_CHANGE, context.getString(
                R.string.navigation_event_log_entry_arrival_position_change,
                platformForLogMessage(oldPosition, newPosition),
                publicLeg.line.label,
                Formats.fullLocationName(stop.location),
                Formats.formatTime(timeZoneSelector, stop.getArrivalTime(true)))));
        newSpeakTexts.add(speechResourcesContext.getString(
                R.string.navigation_event_speak_arrival_position_change,
                platformForSpeakText(true, oldPosition, newPosition)));
        if (isEventNotificationsEnabled) {
            newEventNotifications.add(EventNotificationData.changeEvent(context.getString(
                    R.string.navigation_event_notify_arrival_position_change,
                    platformForNotificationMessage(oldPosition, newPosition),
                    makeNotificationLineName(publicLeg.line, publicLeg.destination, publicLeg.departureStop.location),
                    Formats.fullLocationName(stop.location),
                    Formats.formatTime(timeZoneSelector, stop.getArrivalTime(true)))));
        }
    }

    private void addEventOutputNextTransferCritical(final TripRenderer tripRenderer) {
        newEventLogEntries.add(new EventLogEntry(EventLogEntry.Type.TRANSFER_CRITICAL, context.getString(
                R.string.navigation_event_log_entry_next_transfer_critical, tripRenderer.nextEventTransferLeftTimeValue)));
        newSpeakTexts.add(speechResourcesContext.getString(
                R.string.navigation_event_speak_next_transfer_critical,
                transferTimeForSpeakText(tripRenderer)));
        if (isEventNotificationsEnabled) {
            newEventNotifications.add(EventNotificationData.changeEvent(context.getString(
                    R.string.navigation_event_notify_next_transfer_critical,
                    transferTimeForNotificationText(tripRenderer))));
        }
    }

    private void addEventOutputAnyTransferCritical() {
        newEventLogEntries.add(new EventLogEntry(EventLogEntry.Type.TRANSFER_CRITICAL, context.getString(
                R.string.navigation_event_log_entry_any_transfer_critical)));
        newSpeakTexts.add(speechResourcesContext.getString(
                R.string.navigation_event_speak_any_transfer_critical));
        if (isEventNotificationsEnabled) {
            newEventNotifications.add(EventNotificationData.changeEvent(context.getString(
                    R.string.navigation_event_notify_any_transfer_critical)));
        }
    }

    private String formatTimeSpan(final Date earlier, final Date later) {
        return formatTimeSpan(earlier == null || later == null ? 0
                : later.getTime() - earlier.getTime(), "+");
    }

    private String formatTimeSpan(final long timeDiffMs) {
        return formatTimeSpan(timeDiffMs, "");
    }

    private String formatTimeSpan(final long timeDiffMs, final String positivePrefix) {
        long millis = timeDiffMs;
        final boolean isNegative = millis < 0;
        if (isNegative)
            millis = -millis;
        final long minutes = (millis / 1000 + 30) / 60;
        return (isNegative ? "-" : positivePrefix) + Long.toString(minutes) + " " + context.getString(R.string.time_minutes);
    }

    private static final Map<Product, Integer> notificationProducts = new HashMap<>();
    static {
        notificationProducts.put(Product.HIGH_SPEED_TRAIN, R.string.navigation_event_notify_product_highspeed_train);
        notificationProducts.put(Product.REGIONAL_TRAIN, R.string.navigation_event_notify_product_regional_train);
        notificationProducts.put(Product.SUBURBAN_TRAIN, R.string.navigation_event_notify_product_suburban_train);
        notificationProducts.put(Product.SUBWAY, R.string.navigation_event_notify_product_subway);
        notificationProducts.put(Product.TRAM, R.string.navigation_event_notify_product_tram);
        notificationProducts.put(Product.BUS, R.string.navigation_event_notify_product_bus);
        notificationProducts.put(Product.COACH, R.string.navigation_event_notify_product_coach);
        notificationProducts.put(Product.FERRY, R.string.navigation_event_notify_product_ferry);
        notificationProducts.put(Product.CABLECAR, R.string.navigation_event_notify_product_cablecar);
        notificationProducts.put(Product.ON_DEMAND, R.string.navigation_event_notify_product_ondemand);
        notificationProducts.put(Product.REPLACEMENT_SERVICE, R.string.navigation_event_notify_product_replacement);
    }

    private String makeNotificationLineName(final Line line, final Destination destination, final Location refLocation) {
        final String destinationName = destination == null ? null
                : Formats.fullLocationNameIfDifferentPlace(destination.location, refLocation);
        final Integer notificationProductResId = notificationProducts.get(line.product);
        final String notificationProduct = context.getString(notificationProductResId == null
                ? R.string.navigation_event_notify_product_unknown
                : notificationProductResId);
        return (notificationProduct.isEmpty() ? "" : (notificationProduct + " "))
                + line.label + "->" + destinationName;
    }

    private static final Map<Product, Integer> speakableProducts = new HashMap<>();
    static {
        speakableProducts.put(Product.HIGH_SPEED_TRAIN, R.string.navigation_event_speak_product_highspeed_train);
        speakableProducts.put(Product.REGIONAL_TRAIN, R.string.navigation_event_speak_product_regional_train);
        speakableProducts.put(Product.SUBURBAN_TRAIN, R.string.navigation_event_speak_product_suburban_train);
        speakableProducts.put(Product.SUBWAY, R.string.navigation_event_speak_product_subway);
        speakableProducts.put(Product.TRAM, R.string.navigation_event_speak_product_tram);
        speakableProducts.put(Product.BUS, R.string.navigation_event_speak_product_bus);
        speakableProducts.put(Product.COACH, R.string.navigation_event_speak_product_coach);
        speakableProducts.put(Product.FERRY, R.string.navigation_event_speak_product_ferry);
        speakableProducts.put(Product.CABLECAR, R.string.navigation_event_speak_product_cablecar);
        speakableProducts.put(Product.ON_DEMAND, R.string.navigation_event_speak_product_ondemand);
        speakableProducts.put(Product.REPLACEMENT_SERVICE, R.string.navigation_event_speak_product_replacement);
    }

    private String makeSpeakableLineName(final Line line, final Destination destination, final Location refLocation) {
        final Integer speakableProductResId = speakableProducts.get(line.product);
        final String speakableProduct = speechResourcesContext.getString(speakableProductResId == null
                ? R.string.navigation_event_speak_product_unknown
                : speakableProductResId);
        final String speakableLineName;
        String lineName = line.label;
        if (lineName == null || lineName.isEmpty()) {
            speakableLineName = "";
        } else {
            lineName = lineName.toLowerCase();
            final StringBuilder builder = new StringBuilder();
            if (lineName.startsWith("bus ")) {
                builder.append("Bus ");
                lineName = lineName.substring(4);
            }
            char prevChar = lineName.charAt(0);
            builder.append(prevChar);
            for (int pos = 1; pos < lineName.length(); ++pos) {
                final char ch = lineName.charAt(pos);
                if (ch == '-')
                    continue;
                if (Character.isAlphabetic(ch)) {
                    if (!Character.isSpaceChar(prevChar))
                        builder.append(Character.isAlphabetic(prevChar) ? '-' : ' ');
                } else {
                    if (!Character.isSpaceChar(ch) && Character.isAlphabetic(prevChar))
                        builder.append(' ');
                }
                builder.append(ch);
                prevChar = ch;
            }
            speakableLineName = builder.toString();
        }
        final String destinationName;
        if (destination == null) {
            destinationName = null;
        } else {
            final Location location = destination.location;
            final String locationName = Formats.fullLocationNameIfDifferentPlace(location, refLocation);
            destinationName = NotificationSoundManager.makeSpeakableLocationName(locationName, location.language);
        }
        return speechResourcesContext.getString(R.string.navigation_event_speak_linename,
                speakableProduct.isEmpty() ? "" : (speakableProduct + " "),
                speakableLineName,
                destinationName);
    }

    private static final Map<Product, Integer> notificationDestinations = new HashMap<>();
    static {
        notificationDestinations.put(Product.HIGH_SPEED_TRAIN, R.string.navigation_event_notify_to_station_highspeed_train);
        notificationDestinations.put(Product.REGIONAL_TRAIN, R.string.navigation_event_notify_to_station_regional_train);
        notificationDestinations.put(Product.SUBURBAN_TRAIN, R.string.navigation_event_notify_to_station_suburban_train);
        notificationDestinations.put(Product.SUBWAY, R.string.navigation_event_notify_to_station_subway);
        notificationDestinations.put(Product.TRAM, R.string.navigation_event_notify_to_station_tram);
        notificationDestinations.put(Product.BUS, R.string.navigation_event_notify_to_station_bus);
        notificationDestinations.put(Product.COACH, R.string.navigation_event_notify_to_station_coach);
        notificationDestinations.put(Product.FERRY, R.string.navigation_event_notify_to_station_ferry);
        notificationDestinations.put(Product.CABLECAR, R.string.navigation_event_notify_to_station_cablecar);
        notificationDestinations.put(Product.ON_DEMAND, R.string.navigation_event_notify_to_station_ondemand);
        notificationDestinations.put(Product.REPLACEMENT_SERVICE, R.string.navigation_event_notify_to_station_replacement);
    }

    private String makeNotificationDestination(final Line line, final String destinationName) {
        final Integer notificationDestinationFormatResId = line == null ? null : notificationDestinations.get(line.product);
        return context.getString(
                notificationDestinationFormatResId == null
                        ? R.string.navigation_event_notify_to_destination
                        : notificationDestinationFormatResId,
                destinationName);
    }

    private static final Map<Product, Integer> speakableDestinations = new HashMap<>();
    static {
        speakableDestinations.put(Product.HIGH_SPEED_TRAIN, R.string.navigation_event_speak_to_station_highspeed_train);
        speakableDestinations.put(Product.REGIONAL_TRAIN, R.string.navigation_event_speak_to_station_regional_train);
        speakableDestinations.put(Product.SUBURBAN_TRAIN, R.string.navigation_event_speak_to_station_suburban_train);
        speakableDestinations.put(Product.SUBWAY, R.string.navigation_event_speak_to_station_subway);
        speakableDestinations.put(Product.TRAM, R.string.navigation_event_speak_to_station_tram);
        speakableDestinations.put(Product.BUS, R.string.navigation_event_speak_to_station_bus);
        speakableDestinations.put(Product.COACH, R.string.navigation_event_speak_to_station_coach);
        speakableDestinations.put(Product.FERRY, R.string.navigation_event_speak_to_station_ferry);
        speakableDestinations.put(Product.CABLECAR, R.string.navigation_event_speak_to_station_cablecar);
        speakableDestinations.put(Product.ON_DEMAND, R.string.navigation_event_speak_to_station_ondemand);
        speakableDestinations.put(Product.REPLACEMENT_SERVICE, R.string.navigation_event_speak_to_station_replacement);
    }

    private String makeSpeakableDestination(final Line line, final String destinationName, final String language) {
        final Integer speakableDestinationFormatResId = line == null ? null : speakableDestinations.get(line.product);
        return speechResourcesContext.getString(
                speakableDestinationFormatResId == null
                        ? R.string.navigation_event_speak_to_destination
                        : speakableDestinationFormatResId,
                NotificationSoundManager.makeSpeakableLocationName(destinationName, language));
    }
}
