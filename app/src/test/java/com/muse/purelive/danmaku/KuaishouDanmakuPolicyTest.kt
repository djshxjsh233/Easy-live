package com.muse.purelive.danmaku

import org.json.JSONObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test

class KuaishouDanmakuPolicyTest {
    @Test fun `empty server cursor keeps previous cursor`() {
        assertEquals("abc", KuaishouDanmakuPolicy.mergeCursor("abc", ""))
        assertEquals("def", KuaishouDanmakuPolicy.mergeCursor("abc", "def"))
    }

    @Test fun `identical content from different users is not deduped away`() {
        val a = KuaishouDanmakuPolicy.dedupeKey("", 0L, "", "甲", "666")
        val b = KuaishouDanmakuPolicy.dedupeKey("", 0L, "", "乙", "666")
        assertNotEquals(a, b)
        // Nothing to tell messages apart: do not dedupe at all.
        assertNull(KuaishouDanmakuPolicy.dedupeKey("", 0L, "", "", "666"))
        assertEquals("42", KuaishouDanmakuPolicy.dedupeKey("42", 0L, "", "", "666"))
    }

    @Test fun `empty raw author name never dedupes`() {
        // Display fallback ("快手用户") must not be fed to dedupe:
        // with the raw empty name identical anonymous messages pass.
        assertNull(KuaishouDanmakuPolicy.dedupeKey("", 0L, "", "", "666"))
    }

    @Test fun `payload supports nested JSON string data`() {
        val nested = JSONObject("""{"result":1,"cursor":"abc","pullCycleSeconds":2}""")
        val root = JSONObject().put("data", nested.toString())
        val payload = KuaishouDanmakuPolicy.payload(root)
        assertSame(nested, KuaishouDanmakuPolicy.payload(nested))
        assertEquals("abc", payload.optString("cursor"))
        assertEquals(2_000L, KuaishouDanmakuPolicy.pollDelayMs(payload))
    }

    @Test fun `poll interval is clamped`() {
        assertEquals(1_000L, KuaishouDanmakuPolicy.pollDelayMs(JSONObject().put("pullCycleSeconds", 0.1)))
        assertEquals(10_000L, KuaishouDanmakuPolicy.pollDelayMs(JSONObject().put("pullCycleSeconds", 99.0)))
        assertEquals(3_000L, KuaishouDanmakuPolicy.pollDelayMs(JSONObject()))
    }

    @Test fun `all-zero feed id is not a dedupe key`() {
        // "0" is the missing-field placeholder: keying on it
        // showed only the first such message in the room.
        assertNull(KuaishouDanmakuPolicy.dedupeKey("0", 0L, "", "", "666"))
        assertNull(KuaishouDanmakuPolicy.dedupeKey("00", 0L, "", "", "666"))
    }

    @Test fun `parseBody peels double-encoded string body`() {
        // v0.9.74 smoke: body itself was a JSON string literal, so
        // JSONObject(body) threw on every poll.
        val inner = JSONObject().put("result", 1).put("cursor", "abc")
            .put("liveStreamFeeds", org.json.JSONArray())
        val doubleEncoded = org.json.JSONArray().put(inner.toString())
            .toString().removeSurrounding("[", "]")
        val parsed = KuaishouDanmakuPolicy.parseBody(doubleEncoded)
        assertEquals(1, parsed.optInt("result"))
        assertEquals("abc", parsed.optString("cursor"))
        // Plain object body still parses as-is.
        assertEquals(1, KuaishouDanmakuPolicy.parseBody(inner.toString())
            .optInt("result"))
    }

    @Test fun `feeds array supports escaped JSON string`() {
        val root = JSONObject().put("liveStreamFeeds", """[{"type":"comment","content":"hi"}]""")
        val feeds = KuaishouDanmakuPolicy.feedsArray(root)
        assertEquals(1, feeds?.length())
        assertEquals("hi", feeds?.optJSONObject(0)?.optString("content"))
    }
}
