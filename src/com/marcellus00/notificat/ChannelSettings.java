package com.marcellus00.notificat;

import static android.app.NotificationManager.IMPORTANCE_DEFAULT;
import static android.app.NotificationManager.IMPORTANCE_HIGH;
import static android.app.NotificationManager.IMPORTANCE_LOW;
import static android.app.NotificationManager.IMPORTANCE_MIN;
import static android.app.NotificationManager.IMPORTANCE_NONE;

import android.app.Notification;
import android.app.NotificationChannel;
import android.net.Uri;
import java.util.Objects;

final class ChannelSettings {
    static final int KEEP = 0;
    static final int ON = 1;
    static final int OFF = 2;
    private static final int VISIBILITY_NO_OVERRIDE = -1000;
    private static final int[] LOCK_VISIBILITIES = {VISIBILITY_NO_OVERRIDE, VISIBILITY_NO_OVERRIDE,
            Notification.VISIBILITY_PRIVATE, Notification.VISIBILITY_SECRET};

    final int show;
    final int mode;
    final int popup;
    final int minimize;
    final int vibration;
    final int badge;
    final int lockScreen;
    final int bypass;
    final boolean changeSound;
    final Uri sound;

    ChannelSettings(int[] choices, boolean changeSound, Uri sound) {
        if (choices.length != 8) throw new IllegalArgumentException("Expected eight choices");
        for (int index = 0; index < choices.length; index++) {
            int maximum = index == 6 ? LOCK_VISIBILITIES.length - 1 : OFF;
            if (choices[index] < KEEP || choices[index] > maximum) {
                throw new IllegalArgumentException("Invalid notification setting");
            }
        }
        show = choices[0];
        mode = choices[1];
        popup = choices[2];
        minimize = choices[3];
        vibration = choices[4];
        badge = choices[5];
        lockScreen = choices[6];
        bypass = choices[7];
        this.changeSound = changeSound;
        this.sound = sound;
    }

    int[] choices() {
        return new int[]{show, mode, popup, minimize, vibration, badge, lockScreen, bypass};
    }

    boolean hasChanges() {
        return changeSound || show != KEEP || mode != KEEP || popup != KEEP || minimize != KEEP
                || vibration != KEEP || badge != KEEP || lockScreen != KEEP || bypass != KEEP;
    }

    boolean conflicts() {
        return (popup == ON && (mode == OFF || minimize == ON))
                || (minimize == ON && mode == ON);
    }

    boolean matches(NotificationChannel current, int expectedImportance) {
        return current != null && current.getImportance() == expectedImportance
                && (!changeSound || Objects.equals(current.getSound(), sound))
                && (vibration == KEEP || current.shouldVibrate() == (vibration == ON))
                && (badge == KEEP || current.canShowBadge() == (badge == ON))
                && (lockScreen == KEEP || current.getLockscreenVisibility() == LOCK_VISIBILITIES[lockScreen])
                && (bypass == KEEP || current.canBypassDnd() == (bypass == ON));
    }

    NotificationChannel apply(NotificationChannel channel) {
        channel.setImportance(importance(channel.getImportance()));
        if (changeSound) channel.setSound(sound, channel.getAudioAttributes());
        if (vibration != KEEP) channel.enableVibration(vibration == ON);
        if (badge != KEEP) channel.setShowBadge(badge == ON);
        if (lockScreen != KEEP) channel.setLockscreenVisibility(LOCK_VISIBILITIES[lockScreen]);
        if (bypass != KEEP) channel.setBypassDnd(bypass == ON);
        return channel;
    }

    int importance(int current) {
        if (show == OFF || (show == KEEP && current == IMPORTANCE_NONE)) return IMPORTANCE_NONE;
        if (current == IMPORTANCE_NONE) current = IMPORTANCE_DEFAULT;
        if (popup == ON) return Math.max(current, IMPORTANCE_HIGH);
        if (minimize == ON) return IMPORTANCE_MIN;
        if (mode == ON && current < IMPORTANCE_DEFAULT) current = IMPORTANCE_DEFAULT;
        if (mode == OFF && current >= IMPORTANCE_DEFAULT) current = IMPORTANCE_LOW;
        if (popup == OFF && current >= IMPORTANCE_HIGH) current = IMPORTANCE_DEFAULT;
        if (minimize == OFF && current == IMPORTANCE_MIN) current = IMPORTANCE_LOW;
        return current;
    }
}
