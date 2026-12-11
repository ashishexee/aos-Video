// Copyright 2026 Nova Fork contributors
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//      http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.

package com.archos.mediacenter.video.utils;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.preference.PreferenceManager;

/**
 * Remembered external-player choice (Nova fork).
 *
 * <p>Stock external playback fires a bare {@code ACTION_VIEW} intent, so
 * Android's resolver runs on every tap — and its "Always" default is keyed
 * per mime type, so picking a player for mp4 does not stop the prompt for
 * mkv. This helper persists the user's player once (component + label) and
 * provides the pure decision logic for direct launch:
 * remembered component → launch it directly; else a usable system default →
 * launch it (and remember it); else show the in-app picker once.
 *
 * <p>Component values are stored as {@code "package/class"} strings
 * ({@link android.content.ComponentName#flattenToString()} format). All
 * parsing/decision logic here is plain string handling (unit-testable
 * without a device).
 */
public final class ExternalPlayerChoice {

    public static final String PREF_COMPONENT = "external_player_component";
    public static final String PREF_LABEL = "external_player_label";

    public enum Decision {
        DIRECT_REMEMBERED,
        DIRECT_SYSTEM_DEFAULT,
        SHOW_PICKER
    }

    private ExternalPlayerChoice() {
    }

    // ------------------------------------------------------------ decision logic

    public static Decision decide(String rememberedComponent, String systemDefaultComponent) {
        if (parseComponent(rememberedComponent) != null) {
            return Decision.DIRECT_REMEMBERED;
        }
        if (isUsableDefault(systemDefaultComponent)) {
            return Decision.DIRECT_SYSTEM_DEFAULT;
        }
        return Decision.SHOW_PICKER;
    }

    /** A system default is usable only if it is a real activity, not the resolver itself. */
    public static boolean isUsableDefault(String component) {
        String[] parsed = parseComponent(component);
        if (parsed == null) {
            return false;
        }
        String pkg = parsed[0];
        String cls = parsed[1];
        return !"android".equals(pkg) && !cls.contains("ResolverActivity");
    }

    /** @return {@code {package, class}} or {@code null} when malformed. */
    public static String[] parseComponent(String component) {
        if (component == null) {
            return null;
        }
        int slash = component.lastIndexOf('/');
        if (slash <= 0 || slash >= component.length() - 1) {
            return null;
        }
        String pkg = component.substring(0, slash);
        String cls = component.substring(slash + 1);
        if (pkg.isEmpty() || cls.isEmpty() || !pkg.contains(".")) {
            return null;
        }
        return new String[]{pkg, cls};
    }

    public static String formatComponent(String pkg, String cls) {
        return pkg + "/" + cls;
    }

    // ------------------------------------------------------------ persistence

    /** Stored remembered component, or {@code null} when absent/malformed. */
    public static String rememberedComponent(Context context) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        String stored = prefs.getString(PREF_COMPONENT, null);
        return parseComponent(stored) != null ? stored : null;
    }

    public static String rememberedLabel(Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context)
                .getString(PREF_LABEL, null);
    }

    public static void save(Context context, String pkg, String cls, String label) {
        PreferenceManager.getDefaultSharedPreferences(context).edit()
                .putString(PREF_COMPONENT, formatComponent(pkg, cls))
                .putString(PREF_LABEL, label)
                .apply();
    }

    public static void clear(Context context) {
        PreferenceManager.getDefaultSharedPreferences(context).edit()
                .remove(PREF_COMPONENT)
                .remove(PREF_LABEL)
                .apply();
    }
}
