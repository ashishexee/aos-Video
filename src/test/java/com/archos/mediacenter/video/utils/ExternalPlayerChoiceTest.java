// Copyright 2026 Nova Fork contributors
//
// Licensed under the Apache License, Version 2.0 (the "License");
package com.archos.mediacenter.video.utils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * Pins the launch-target decision: REX Player is THE external player;
 * the built-in Nova player is the fallback whenever external playback is
 * off or REX is not installed. Pure JVM test (no Android runtime needed).
 */
public class ExternalPlayerChoiceTest {

    @Test
    public void rexWhenExternalAllowedAndInstalled() {
        assertEquals(ExternalPlayerChoice.LaunchTarget.REX,
                ExternalPlayerChoice.decideLaunch(true, true));
    }

    @Test
    public void internalFallbackWhenRexMissing() {
        assertEquals(ExternalPlayerChoice.LaunchTarget.INTERNAL,
                ExternalPlayerChoice.decideLaunch(true, false));
    }

    @Test
    public void internalWhenExternalPlaybackDisabled() {
        assertEquals(ExternalPlayerChoice.LaunchTarget.INTERNAL,
                ExternalPlayerChoice.decideLaunch(false, true));
        assertEquals(ExternalPlayerChoice.LaunchTarget.INTERNAL,
                ExternalPlayerChoice.decideLaunch(false, false));
    }

    @Test
    public void instantLaunchOnlyForLocalRexPlayback() {
        assertTrue(ExternalPlayerChoice.shouldLaunchInstantly(true, true));
        // remote files keep the legacy async subtitle/DB path
        org.junit.Assert.assertFalse(ExternalPlayerChoice.shouldLaunchInstantly(true, false));
        // internal player path is never delayed by the instant branch
        org.junit.Assert.assertFalse(ExternalPlayerChoice.shouldLaunchInstantly(false, true));
        org.junit.Assert.assertFalse(ExternalPlayerChoice.shouldLaunchInstantly(false, false));
    }

    @Test
    public void rexConstantsPointAtStableRelease() {
        assertEquals("xyz.mpv.rex", ExternalPlayerChoice.REX_PACKAGE);
        assertEquals("xyz.mpv.rex.ui.player.PlayerActivity", ExternalPlayerChoice.REX_PLAYER_CLASS);
        assertTrue(ExternalPlayerChoice.REX_PLAYER_CLASS.startsWith(ExternalPlayerChoice.REX_PACKAGE + "."));
        assertEquals("https://github.com/mpvRex/REX-Player", ExternalPlayerChoice.REX_GITHUB_URL);
    }
}
