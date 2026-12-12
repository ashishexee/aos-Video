// Copyright 2026 Nova Fork contributors
//
// Licensed under the Apache License, Version 2.0 (the "License");
package com.archos.mediacenter.video.browser;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.net.Uri;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Pins the multi-delete batch optimizations (Nova fork):
 * season/show exported-artwork decisions (memoized per batch in Delete) and
 * chunked MediaStore row deletes. Production changes that would fail these:
 * changing the "only this episode/season left" semantics, or emitting a
 * malformed IN-selection.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class DeleteBatchLogicTest {

    @Test
    public void onlyEpisodeTrueWhenSoleEpisodeOrNone() {
        Uri u1 = Uri.parse("file:///sdcard/TV/Show/S01E01.mkv");
        assertTrue(Delete.isOnlyEpisode(Collections.singletonList(u1), u1));
        assertTrue(Delete.isOnlyEpisode(Collections.emptyList(), u1));
        assertTrue(Delete.isOnlyEpisode(null, u1));
    }

    @Test
    public void onlyEpisodeFalseWhenSiblingsRemain() {
        Uri u1 = Uri.parse("file:///sdcard/TV/Show/S01E01.mkv");
        Uri u2 = Uri.parse("file:///sdcard/TV/Show/S01E02.mkv");
        assertFalse(Delete.isOnlyEpisode(Arrays.asList(u1, u2), u1));
        assertFalse(Delete.isOnlyEpisode(Arrays.asList(u2, u1), u1));
    }

    @Test
    public void onlySeasonTrueWhenSoleSeasonOrNone() {
        assertTrue(Delete.isOnlySeason(Collections.singletonList(1), 1));
        assertTrue(Delete.isOnlySeason(Collections.emptyList(), 1));
        assertTrue(Delete.isOnlySeason(null, 1));
        assertFalse(Delete.isOnlySeason(Arrays.asList(1, 2), 1));
    }

    @Test
    public void inSelectionFormat() {
        assertEquals("_data IN (?)", Delete.inSelection(1));
        assertEquals("_data IN (?,?,?)", Delete.inSelection(3));
    }

    @Test
    public void chunkArgsSplitsAtLimit() {
        List<String> paths = new ArrayList<>();
        for (int i = 0; i < 250; i++) {
            paths.add("/sdcard/f" + i);
        }
        List<String[]> chunks = Delete.chunkArgs(paths, 100);
        assertEquals(3, chunks.size());
        assertEquals(100, chunks.get(0).length);
        assertEquals(100, chunks.get(1).length);
        assertEquals(50, chunks.get(2).length);
        assertEquals("/sdcard/f0", chunks.get(0)[0]);
        assertEquals("/sdcard/f249", chunks.get(2)[49]);
        assertTrue(Delete.chunkArgs(Collections.emptyList(), 100).isEmpty());
    }
}
