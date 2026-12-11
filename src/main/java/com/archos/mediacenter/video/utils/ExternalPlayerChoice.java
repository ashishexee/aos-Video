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

/**
 * External-player targeting (Nova fork).
 *
 * <p>REX Player ({@code xyz.mpv.rex}, https://github.com/mpvRex/REX-Player)
 * is THE external player for this fork: when external playback is enabled
 * and REX is installed, every media opens in REX directly (explicit
 * component, no Android resolver). When REX is not installed — or external
 * playback is off — playback falls back to the built-in Nova player.
 * Package/activity verified against the REX Player repository
 * (app/build.gradle.kts applicationId + AndroidManifest PlayerActivity).
 */
public final class ExternalPlayerChoice {

    /** Stable-release REX Player package id (preview/debug variants use suffixes and are ignored). */
    public static final String REX_PACKAGE = "xyz.mpv.rex";

    /** REX Player's exported VIEW/video activity. */
    public static final String REX_PLAYER_CLASS = "xyz.mpv.rex.ui.player.PlayerActivity";

    public static final String REX_GITHUB_URL = "https://github.com/mpvRex/REX-Player";

    public enum LaunchTarget {
        REX,
        INTERNAL
    }

    private ExternalPlayerChoice() {
    }

    /**
     * @param externalAllowed user settings toggle ("use external player")
     * @param rexInstalled    REX Player (stable package) present on the device
     */
    public static LaunchTarget decideLaunch(boolean externalAllowed, boolean rexInstalled) {
        return (externalAllowed && rexInstalled) ? LaunchTarget.REX : LaunchTarget.INTERNAL;
    }

    /**
     * Instant-launch fast path: local files played in REX skip the async
     * subtitle-prefetch and DB-resume gates entirely (REX/mpv ignores the
     * VLC/MX resume extras the DB lookup exists for, and local subtitles are
     * passed synchronously or auto-loaded by mpv from the same folder).
     * Remote files keep the legacy async path.
     */
    public static boolean shouldLaunchInstantly(boolean useRex, boolean localFile) {
        return useRex && localFile;
    }
}
