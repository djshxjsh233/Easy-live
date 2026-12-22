package com.muse.purelive.ui

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class ImageUrlPolicyTest {
    @Test fun protocolRelativeGetsHttps() {
        assertEquals("https://i0.hdslb.com/a.jpg",
            ImageUrlPolicy.normalize("//i0.hdslb.com/a.jpg"))
        assertEquals("https://i0.hdslb.com/a.jpg",
            ImageUrlPolicy.normalize("  //i0.hdslb.com/a.jpg "))
    }

    @Test fun explicitSchemesUntouched() {
        assertEquals("https://a/b.jpg",
            ImageUrlPolicy.normalize("https://a/b.jpg"))
        // Cleartext is allowed; an http-only CDN must not be
        // force-upgraded to a TLS endpoint it may not have.
        assertEquals("http://a/b.jpg",
            ImageUrlPolicy.normalize("http://a/b.jpg"))
    }

    @Test fun blankBecomesNull() {
        assertNull(ImageUrlPolicy.normalize(null))
        assertNull(ImageUrlPolicy.normalize(""))
        assertNull(ImageUrlPolicy.normalize("   "))
    }
}
