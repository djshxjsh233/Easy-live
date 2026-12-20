package com.muse.purelive.ui

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SearchSessionPolicyTest {
    @Test fun `editing during an in-flight search invalidates it`() {
        assertTrue(SearchSessionPolicy.invalidateOnEdit(searching = true, hasResults = false))
    }

    @Test fun `editing after results are shown invalidates them`() {
        assertTrue(SearchSessionPolicy.invalidateOnEdit(searching = false, hasResults = true))
        assertTrue(SearchSessionPolicy.invalidateOnEdit(searching = true, hasResults = true))
    }

    @Test fun `editing an idle empty dialog invalidates nothing`() {
        assertFalse(SearchSessionPolicy.invalidateOnEdit(searching = false, hasResults = false))
    }

    @Test fun `pasted links are link-like, anchor names are keywords`() {
        assertTrue(SearchSessionPolicy.isLinkLikeInput(
            "https://live.douyin.com/123456"))
        assertTrue(SearchSessionPolicy.isLinkLikeInput(
            "live.bilibili.com/123"))
        assertTrue(SearchSessionPolicy.isLinkLikeInput(
            "https://cdn.example.com/live/a.flv?token=x"))
        assertTrue(SearchSessionPolicy.isLinkLikeInput("b23.tv/abc"))
        assertFalse(SearchSessionPolicy.isLinkLikeInput("主播名"))
        assertFalse(SearchSessionPolicy.isLinkLikeInput("anchor123"))
        assertFalse(SearchSessionPolicy.isLinkLikeInput("  "))
    }

    @Test fun `bare flv keyword and schemeless text stay keywords`() {
        assertFalse(SearchSessionPolicy.isLinkLikeInput("xxx.flv"))
        assertFalse(SearchSessionPolicy.isLinkLikeInput("主播.m3u8"))
        assertFalse(SearchSessionPolicy.isLinkLikeInput("a://b"))
        assertTrue(SearchSessionPolicy.isLinkLikeInput("cdn.example.com/a.flv"))
        assertTrue(SearchSessionPolicy.isLinkLikeInput("https://example.com/x"))
    }

    @Test fun `only latest search writes the cache`() {
        assertTrue(SearchSessionPolicy.canWriteCache(seq = 5, latestSeq = 5))
        assertFalse(SearchSessionPolicy.canWriteCache(seq = 4, latestSeq = 5))
        // Unsequenced smoke/self-test path always may write.
        assertTrue(SearchSessionPolicy.canWriteCache(seq = 0, latestSeq = 5))
    }

    @Test fun `superseded search is detected`() {
        assertTrue(SearchSessionPolicy.isSuperseded(seq = 4, latestSeq = 5))
        assertFalse(SearchSessionPolicy.isSuperseded(seq = 5, latestSeq = 5))
        assertFalse(SearchSessionPolicy.isSuperseded(seq = 0, latestSeq = 5))
    }

    @Test fun `www links are link-like`() {
        assertTrue(SearchSessionPolicy.isLinkLikeInput(
            "https://www.douyin.com/123456"))
        assertTrue(SearchSessionPolicy.isLinkLikeInput(
            "www.kuaishou.com/u/abc"))
    }

    @Test fun `search results expand beyond first page`() {
        assertEquals(30, SearchSessionPolicy.visibleResultCount(80, false))
        assertEquals(80, SearchSessionPolicy.visibleResultCount(80, true))
        assertEquals(12, SearchSessionPolicy.visibleResultCount(12, false))
        assertTrue(SearchSessionPolicy.canExpandResults(80, false))
        assertFalse(SearchSessionPolicy.canExpandResults(80, true))
        assertFalse(SearchSessionPolicy.canExpandResults(30, false))
    }
}
