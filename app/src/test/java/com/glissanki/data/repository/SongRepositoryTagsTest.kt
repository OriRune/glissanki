package com.glissanki.data.repository

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * JVM unit tests for [normalizeTags] (M35c) — the pure tag-cleaning helper shared by
 * [SongRepository.createSong] and [SongRepository.setSongTags].
 */
class SongRepositoryTagsTest {

    @Test
    fun `trims whitespace from each tag`() {
        assertEquals(listOf("recital", "sight-reading"), normalizeTags(listOf("  recital  ", " sight-reading ")))
    }

    @Test
    fun `drops blank and whitespace-only entries`() {
        assertEquals(listOf("recital"), normalizeTags(listOf("recital", "", "   ")))
    }

    @Test
    fun `deduplicates case-insensitively keeping the first-seen casing`() {
        assertEquals(listOf("Recital"), normalizeTags(listOf("Recital", "recital", "RECITAL")))
    }

    @Test
    fun `preserves insertion order`() {
        assertEquals(listOf("gig", "recital", "sight-reading"), normalizeTags(listOf("gig", "recital", "sight-reading")))
    }

    @Test
    fun `empty input yields an empty list`() {
        assertEquals(emptyList<String>(), normalizeTags(emptyList()))
    }

    @Test
    fun `all-blank input yields an empty list`() {
        assertEquals(emptyList<String>(), normalizeTags(listOf("", "   ", "\t")))
    }
}
