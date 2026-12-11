// Copyright 2026 Nova Fork contributors
//
// Licensed under the Apache License, Version 2.0 (the "License");
package com.archos.mediacenter.video.utils;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;

import androidx.preference.PreferenceManager;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/**
 * Pins the remembered-external-player decision logic.
 * Production changes that would fail these: re-showing the system resolver
 * when a remembered/system-default player exists, or treating the Android
 * ResolverActivity itself as a usable default.
 *
 * <p>Note on runner: the decision/parse logic under test is pure string
 * logic; Robolectric is only needed for Context/SharedPreferences plumbing.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class ExternalPlayerChoiceTest {

    private static final String VLC = "org.videolan.vlc/org.videolan.vlc.gui.video.VideoPlayerActivity";
    private static final String RESOLVER = "android/com.android.internal.app.ResolverActivity";

    // ------------------------------------------------------------ decision

    @Test
    public void rememberedChoiceLaunchesDirectly() {
        assertEquals(ExternalPlayerChoice.Decision.DIRECT_REMEMBERED,
                ExternalPlayerChoice.decide(VLC, null));
        assertEquals(ExternalPlayerChoice.Decision.DIRECT_REMEMBERED,
                ExternalPlayerChoice.decide(VLC, RESOLVER));
    }

    @Test
    public void systemDefaultLaunchesDirectlyWhenNothingRemembered() {
        assertEquals(ExternalPlayerChoice.Decision.DIRECT_SYSTEM_DEFAULT,
                ExternalPlayerChoice.decide(null, VLC));
    }

    @Test
    public void resolverOrMissingDefaultShowsPicker() {
        assertEquals(ExternalPlayerChoice.Decision.SHOW_PICKER,
                ExternalPlayerChoice.decide(null, RESOLVER));
        assertEquals(ExternalPlayerChoice.Decision.SHOW_PICKER,
                ExternalPlayerChoice.decide(null, null));
        assertEquals(ExternalPlayerChoice.Decision.SHOW_PICKER,
                ExternalPlayerChoice.decide("", "not-a-component"));
    }

    // ------------------------------------------------------------ parsing

    @Test
    public void parseComponentSplitsPackageAndClass() {
        assertArrayEquals(new String[]{"org.videolan.vlc", "org.videolan.vlc.gui.video.VideoPlayerActivity"},
                ExternalPlayerChoice.parseComponent(VLC));
        assertEquals(VLC, ExternalPlayerChoice.formatComponent(
                "org.videolan.vlc", "org.videolan.vlc.gui.video.VideoPlayerActivity"));
    }

    @Test
    public void parseComponentRejectsMalformedValues() {
        assertNull(ExternalPlayerChoice.parseComponent(null));
        assertNull(ExternalPlayerChoice.parseComponent(""));
        assertNull(ExternalPlayerChoice.parseComponent("no-slash-here"));
        assertNull(ExternalPlayerChoice.parseComponent("/only.class.Here"));
        assertNull(ExternalPlayerChoice.parseComponent("org.example/"));
    }

    @Test
    public void usableDefaultRejectsResolverActivity() {
        assertTrue(ExternalPlayerChoice.isUsableDefault(VLC));
        assertFalse(ExternalPlayerChoice.isUsableDefault(RESOLVER));
        assertFalse(ExternalPlayerChoice.isUsableDefault(null));
    }

    // ------------------------------------------------------------ persistence

    @Test
    public void saveClearRoundTrip() {
        Application app = RuntimeEnvironment.getApplication();
        Context ctx = app;
        // Use a real in-memory prefs file via Robolectric shadows:
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(ctx);
        prefs.edit().clear().apply();

        assertNull(ExternalPlayerChoice.rememberedComponent(ctx));

        ExternalPlayerChoice.save(ctx, "org.videolan.vlc",
                "org.videolan.vlc.gui.video.VideoPlayerActivity", "VLC");
        assertEquals(VLC, ExternalPlayerChoice.rememberedComponent(ctx));
        assertEquals("VLC", ExternalPlayerChoice.rememberedLabel(ctx));
        assertEquals(ExternalPlayerChoice.Decision.DIRECT_REMEMBERED,
                ExternalPlayerChoice.decide(ExternalPlayerChoice.rememberedComponent(ctx), null));

        ExternalPlayerChoice.clear(ctx);
        assertNull(ExternalPlayerChoice.rememberedComponent(ctx));
        assertNull(ExternalPlayerChoice.rememberedLabel(ctx));
    }

    @Test
    public void malformedStoredComponentIsIgnored() {
        Application app = RuntimeEnvironment.getApplication();
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(app);
        prefs.edit().clear()
                .putString(ExternalPlayerChoice.PREF_COMPONENT, "garbage")
                .apply();
        assertNull(ExternalPlayerChoice.rememberedComponent(app));
        prefs.edit().clear().apply();
    }
}
