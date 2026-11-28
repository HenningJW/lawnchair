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

package com.android.launcher3.dot;

import android.graphics.Bitmap;
import android.util.Pair;
import android.view.ViewDebug;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.launcher3.Utilities;
import com.android.launcher3.notification.NotificationKeyData;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/**
 * Subclass of DotInfo that only contains the dot count, which is
 * the sum of all the Folder's items' notifications (each counts as 1).
 */
public class FolderDotInfo extends DotInfo {

    private static final int MIN_COUNT = 0;

    private int mNumNotifications;

    // Lawnchair: dynamic notification badge images with their post times.
    private final List<Pair<Bitmap, Long>> mBadgeEntries = new ArrayList<>();
    private final Set<DotInfo> mBadgeSources = Collections.newSetFromMap(new IdentityHashMap<>());

    public void reset() {
        mNumNotifications = 0;
        mBadgeEntries.clear();
        mBadgeSources.clear();
    }

    public void addDotInfo(DotInfo dotToAdd) {
        addDotInfo(dotToAdd, null);
    }

    /** Lawnchair: appIcon stands in for notifications without an image; null when off. */
    public void addDotInfo(DotInfo dotToAdd, @Nullable Bitmap appIcon) {
        if (dotToAdd == null) {
            return;
        }
        mNumNotifications += dotToAdd.getNotificationKeys().size();
        mNumNotifications = Utilities.boundToRange(
                mNumNotifications, MIN_COUNT, DotInfo.MAX_COUNT);

        if (appIcon == null || !mBadgeSources.add(dotToAdd)) {
            return;
        }
        boolean hasNotificationWithoutImage = false;
        long newestWithoutImage = 0;
        for (NotificationKeyData key : dotToAdd.getNotificationKeys()) {
            if (key.badgeImage != null) {
                mBadgeEntries.add(Pair.create(key.badgeImage, key.postTime));
            } else if (!hasNotificationWithoutImage || key.postTime > newestWithoutImage) {
                hasNotificationWithoutImage = true;
                newestWithoutImage = key.postTime;
            }
        }
        if (hasNotificationWithoutImage) {
            mBadgeEntries.add(Pair.create(appIcon, newestWithoutImage));
        }
    }

    @NonNull
    @Override
    public List<Bitmap> getBadgeImages() {
        if (mBadgeEntries.isEmpty()) {
            return Collections.emptyList();
        }
        List<Pair<Bitmap, Long>> sorted = new ArrayList<>(mBadgeEntries);
        sorted.sort((a, b) -> Long.compare(b.second, a.second));
        List<Bitmap> images = new ArrayList<>(sorted.size());
        for (Pair<Bitmap, Long> entry : sorted) {
            images.add(entry.first);
        }
        return images;
    }

    @Override
    public int getNotificationCount() {
        return mNumNotifications;
    }

    @ViewDebug.ExportedProperty(category = "launcher")
    public boolean hasDot() {
        return mNumNotifications > 0;
    }
}
