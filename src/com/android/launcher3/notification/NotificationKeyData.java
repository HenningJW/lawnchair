/*
 * Copyright (C) 2017 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.launcher3.notification;

import android.app.Notification;
import android.app.Person;
import android.graphics.Bitmap;
import android.os.Build.VERSION;
import android.os.Build.VERSION_CODES;
import android.service.notification.StatusBarNotification;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.android.launcher3.Utilities;

import java.util.ArrayList;

import app.lawnchair.notification.NotificationBadgeImages;

/**
 * The key data associated with the notification, used to determine what to include
 * in dots and stub popup views before they are populated.
 */
public class NotificationKeyData {
    public final String notificationKey;
    public final String shortcutId;
    @NonNull
    public final String[] personKeysFromNotification;
    public int count;
    /** Lawnchair: when the notification was posted or last updated. */
    public final long postTime;
    /** Lawnchair: the image for dynamic notification badges, if it has one. */
    @Nullable
    public final Bitmap badgeImage;

    @VisibleForTesting
    public NotificationKeyData(String notificationKey) {
        this(notificationKey, null, 1, new String[]{}, 0, null);
    }

    private NotificationKeyData(String notificationKey, String shortcutId, int count,
            String[] personKeysFromNotification, long postTime, @Nullable Bitmap badgeImage) {
        this.notificationKey = notificationKey;
        this.shortcutId = shortcutId;
        this.count = Math.max(1, count);
        this.personKeysFromNotification = personKeysFromNotification;
        this.postTime = postTime;
        this.badgeImage = badgeImage;
    }

    public static NotificationKeyData fromNotification(StatusBarNotification sbn) {
        Notification notif = sbn.getNotification();
        return new NotificationKeyData(sbn.getKey(), notif.getShortcutId(), notif.number,
                extractPersonKeyOnly(notif.extras.getParcelableArrayList(
                        Notification.EXTRA_PEOPLE_LIST)),
                sbn.getPostTime(), NotificationBadgeImages.get(sbn));
    }

    private static String[] extractPersonKeyOnly(@Nullable ArrayList<Person> people) {
        if (people == null || people.isEmpty()) {
            return Utilities.EMPTY_STRING_ARRAY;
        }
        if (Utilities.ATLEAST_P) {
            return people.stream().filter(person -> person.getKey() != null)
                    .map(Person::getKey).sorted().toArray(String[]::new);
        } else {
            return Utilities.EMPTY_STRING_ARRAY;
        }
    }

    @Override
    public boolean equals(Object obj) {
        if (!(obj instanceof NotificationKeyData)) {
            return false;
        }
        // Only compare the keys.
        return ((NotificationKeyData) obj).notificationKey.equals(notificationKey);
    }
}
