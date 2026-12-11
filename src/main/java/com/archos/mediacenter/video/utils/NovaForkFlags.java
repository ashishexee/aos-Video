// Copyright 2026 Nova Fork contributors
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//      http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the Apache License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.

package com.archos.mediacenter.video.utils;

import android.content.Context;

import androidx.preference.PreferenceManager;

/**
 * Fork-local feature flags (Nova local-only fork).
 *
 * <p>{@code nova_local_only} defaults to {@code true} in this fork: shared
 * folders, media servers, network shortcuts and cloud/provider entries are
 * hidden from both UIs, and the Network-shares + Trakt settings screens are
 * hidden from Settings. (Torrent settings intentionally remain available —
 * they serve local files and were not part of the deload list.) The
 * underlying code, manifest components and database schema are untouched —
 * setting the flag to {@code false} (e.g. via adb / `run-as` shared_prefs
 * edit) restores every entry exactly as in stock NOVA.
 */
public final class NovaForkFlags {

    public static final String PREF_NOVA_LOCAL_ONLY = "nova_local_only";

    private NovaForkFlags() {
    }

    public static boolean localOnly(Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context)
                .getBoolean(PREF_NOVA_LOCAL_ONLY, true);
    }
}
