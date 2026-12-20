package com.muse.purelive.site

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DouyinAbogusTest {
    @Test fun `SM3 matches standard abc vector`() {
        assertEquals(
            "66c7f0f462eeedd9d1f2d46bdc10e4e24167c4875cf2f7a2297da02b8f4ba8e0",
            DouyinAbogus.sm3Hex("abc"),
        )
    }

    @Test fun `sign appends a_bogus to query`() {
        val signed = DouyinAbogus.sign("aid=6383&keyword=test")
        assertTrue(signed.startsWith("aid=6383&keyword=test&a_bogus="))
        assertTrue(signed.substringAfter("a_bogus=").length >= 32)
    }
}
