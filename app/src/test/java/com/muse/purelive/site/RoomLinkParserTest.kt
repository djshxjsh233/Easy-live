package com.muse.purelive.site

import com.muse.purelive.site.RoomLinkParser.Result
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RoomLinkParserTest {
    @Test fun plainRoomIdUsesSelectedSite() {
        assertEquals(Result.Room("虎牙", "123456"), RoomLinkParser.parse(" 123456 ", "虎牙"))
        assertEquals(Result.Room("快手", "abc_DEF-1"), RoomLinkParser.parse("abc_DEF-1", "快手"))
    }

    @Test fun bilibiliLinks() {
        assertEquals(Result.Room("哔哩哔哩", "12345"),
            RoomLinkParser.parse("https://live.bilibili.com/12345?spm_id_from=333", "虎牙"))
        assertEquals(Result.Room("哔哩哔哩", "678"),
            RoomLinkParser.parse("https://live.bilibili.com/blanc/678", "哔哩哔哩"))
    }

    @Test fun douyuAndHuyaLinks() {
        assertEquals(Result.Room("斗鱼", "999"),
            RoomLinkParser.parse("https://www.douyu.com/999", "哔哩哔哩"))
        assertEquals(Result.Room("斗鱼", "888"),
            RoomLinkParser.parse("https://m.douyu.com/888", "斗鱼"))
        assertEquals(Result.Room("虎牙", "somehost"),
            RoomLinkParser.parse("https://www.huya.com/somehost", "哔哩哔哩"))
        assertEquals(Result.Room("虎牙", "123456"),
            RoomLinkParser.parse("huya.com/123456", "哔哩哔哩"))
    }

    @Test fun douyinAndKuaishouLinks() {
        assertEquals(Result.Room("抖音", "123456789012"),
            RoomLinkParser.parse("https://live.douyin.com/123456789012", "哔哩哔哩"))
        assertEquals(Result.Room("快手", "userId123"),
            RoomLinkParser.parse("https://live.kuaishou.com/u/userId123", "哔哩哔哩"))
    }

    @Test fun wwwAndApexHostsMatchSiteParsers() {
        assertEquals(Result.Room("抖音", "123456789012"),
            RoomLinkParser.parse("https://www.douyin.com/123456789012", "哔哩哔哩"))
        assertEquals(Result.Room("快手", "userId123"),
            RoomLinkParser.parse("https://www.kuaishou.com/u/userId123", "哔哩哔哩"))
        assertEquals(Result.Room("快手", "userId123"),
            RoomLinkParser.parse("https://kuaishou.com/u/userId123", "哔哩哔哩"))
        assertEquals(Result.Room("哔哩哔哩", "12345"),
            RoomLinkParser.parse("https://www.bilibili.com/12345", "虎牙"))
        assertEquals(Result.Room("抖音", "123456789012"),
            RoomLinkParser.parse("www.douyin.com/123456789012", "哔哩哔哩"))
        // Non-room www pages and short links stay rejected.
        assertTrue(RoomLinkParser.parse(
            "https://www.bilibili.com/video/BV1xx", "哔哩哔哩")
            is Result.Invalid)
        assertTrue(RoomLinkParser.parse(
            "https://www.douyin.com/video/123", "抖音") is Result.Invalid)
        assertTrue(RoomLinkParser.parse(
            "https://v.douyin.com/abc123/", "抖音") is Result.Invalid)
    }

    @Test fun streamUrls() {
        assertTrue(RoomLinkParser.parse("https://cdn.example.com/live/a.flv?token=x", "哔哩哔哩") is Result.Stream)
        assertTrue(RoomLinkParser.parse("http://cdn.example.com/live/a.m3u8", "哔哩哔哩") is Result.Stream)
    }

    @Test fun invalidInputsAreRejected() {
        assertTrue(RoomLinkParser.parse("", "哔哩哔哩") is Result.Invalid)
        assertTrue(RoomLinkParser.parse("hello world", "哔哩哔哩") is Result.Invalid)
        assertTrue(RoomLinkParser.parse("https://example.com/123", "哔哩哔哩") is Result.Invalid)
        assertTrue(RoomLinkParser.parse("https://live.bilibili.com/", "哔哩哔哩") is Result.Invalid)
        assertTrue(RoomLinkParser.parse("https://www.douyu.com/directory/all", "斗鱼") is Result.Invalid)
    }

    @Test fun shareTextAroundLinkIsExtracted() {
        assertEquals(Result.Room("抖音", "123456789012"),
            RoomLinkParser.parse(
                "【主播】正在直播 https://live.douyin.com/123456789012 复制打开抖音观看", "哔哩哔哩"))
        assertEquals(Result.Room("哔哩哔哩", "12345"),
            RoomLinkParser.parse("快来围观：https://live.bilibili.com/12345。", "虎牙"))
    }

    @Test fun wrapperSegmentsAreNotRoomIds() {
        assertEquals(Result.Room("哔哩哔哩", "12345"),
            RoomLinkParser.parse("https://live.bilibili.com/h5/12345", "哔哩哔哩"))
        assertEquals(Result.Room("斗鱼", "999"),
            RoomLinkParser.parse("https://m.douyu.com/room/999", "斗鱼"))
        assertTrue(RoomLinkParser.parse("https://live.bilibili.com/h5/", "哔哩哔哩")
            is Result.Invalid)
    }

    @Test fun uppercaseWrapperSegmentIsNotRoomId() {
        assertEquals(Result.Room("哔哩哔哩", "12345"),
            RoomLinkParser.parse("https://live.bilibili.com/H5/12345", "哔哩哔哩"))
        assertTrue(RoomLinkParser.parse("https://www.douyu.com/DIRECTORY/all", "斗鱼")
            is Result.Invalid)
    }

    @Test fun shareShortLinkGetsClearMessage() {
        val r = RoomLinkParser.parse("https://v.douyin.com/abc123/", "抖音")
        assertTrue(r is Result.Invalid && r.message.contains("短链"))
        val r2 = RoomLinkParser.parse("https://b23.tv/xyz", "哔哩哔哩")
        assertTrue(r2 is Result.Invalid && r2.message.contains("短链"))
    }

    @Test fun schemelessStreamUrl() {
        val r = RoomLinkParser.parse("cdn.example.com/live/a.flv?token=x", "哔哩哔哩")
        assertEquals(Result.Stream("https://cdn.example.com/live/a.flv?token=x"), r)
    }

    @Test fun categoryPagesAreNotRooms() {
        assertTrue(RoomLinkParser.parse(
            "https://live.douyin.com/categorynew/4_103", "抖音")
            is Result.Invalid)
        assertTrue(RoomLinkParser.parse(
            "https://live.douyin.com/categorynew", "抖音")
            is Result.Invalid)
        assertTrue(RoomLinkParser.parse(
            "https://live.douyin.com/category/103", "抖音")
            is Result.Invalid)
    }

    @Test fun zeroRoomIdsAreRejected() {
        assertTrue(RoomLinkParser.parse("0", "哔哩哔哩") is Result.Invalid)
        assertTrue(RoomLinkParser.parse("00", "哔哩哔哩") is Result.Invalid)
        assertTrue(RoomLinkParser.parse(
            "https://live.bilibili.com/00", "哔哩哔哩") is Result.Invalid)
        assertEquals(Result.Room("虎牙", "0abc"),
            RoomLinkParser.parse("0abc", "虎牙"))
    }

    @Test fun shareSuffixGluedWithoutSpaceIsStripped() {
        assertEquals(Result.Room("抖音", "123"),
            RoomLinkParser.parse(
                "https://live.douyin.com/123复制打开抖音", "哔哩哔哩"))
        assertEquals(Result.Room("抖音", "123"),
            RoomLinkParser.parse(
                "[https://live.douyin.com/123]", "哔哩哔哩"))
        assertEquals(Result.Room("哔哩哔哩", "456"),
            RoomLinkParser.parse(
                "{https://live.bilibili.com/456}快来围观", "虎牙"))
        assertEquals(Result.Room("虎牙", "somehost"),
            RoomLinkParser.parse(
                "<https://www.huya.com/somehost>", "哔哩哔哩"))
    }

    @Test fun schemelessMobileAndNonRoomPaths() {
        assertEquals(Result.Room("斗鱼", "123"),
            RoomLinkParser.parse("m.douyu.com/room/123", "哔哩哔哩"))
        assertTrue(RoomLinkParser.parse(
            "https://live.kuaishou.com/profile/abc", "快手") is Result.Invalid)
        assertTrue(RoomLinkParser.parse(
            "https://www.huya.com/g/lol", "虎牙") is Result.Invalid)
        assertTrue(RoomLinkParser.parse(
            "https://www.bilibili.com/read/cv123", "哔哩哔哩") is Result.Invalid)
    }

    @Test fun nonLiveSubdomainsRejected() {
        assertTrue(RoomLinkParser.parse(
            "https://space.bilibili.com/123", "哔哩哔哩") is Result.Invalid)
        assertTrue(RoomLinkParser.parse(
            "https://passport.bilibili.com/login", "哔哩哔哩") is Result.Invalid)
        assertTrue(RoomLinkParser.parse(
            "https://creator.douyin.com/123", "抖音") is Result.Invalid)
        assertTrue(RoomLinkParser.parse(
            "https://www.v.douyin.com/abc", "抖音") is Result.Invalid)
        assertEquals(Result.Room("抖音", "123"),
            RoomLinkParser.parse("https://live.douyin.com/123;", "抖音"))
    }

    @Test fun alphabeticSectionSegmentsAreNotNumericRooms() {
        assertTrue(RoomLinkParser.parse(
            "https://www.bilibili.com/anime/123", "哔哩哔哩") is Result.Invalid)
        assertTrue(RoomLinkParser.parse(
            "https://live.douyin.com/abc123", "抖音") is Result.Invalid)
        assertTrue(RoomLinkParser.parse(
            "https://www.douyu.com/topic/123", "斗鱼") is Result.Invalid)
        // Huya aliases stay alphanumeric.
        assertEquals(Result.Room("虎牙", "abc123"),
            RoomLinkParser.parse("https://www.huya.com/abc123", "虎牙"))
    }
    @Test fun kuaishouNonLiveSectionsRejected() {
        assertTrue(RoomLinkParser.parse(
            "https://www.kuaishou.com/short-video/3xabc", "快手") is Result.Invalid)
        assertTrue(RoomLinkParser.parse(
            "https://www.kuaishou.com/photo/3xabc", "快手") is Result.Invalid)
        assertEquals(Result.Room("快手", "3xabc"),
            RoomLinkParser.parse("https://live.kuaishou.com/u/3xabc", "快手"))
    }

    @Test fun kuaishouShortLinkAndProfile() {
        val short = RoomLinkParser.parse(
            "https://v.kuaishou.com/abc123", "快手")
        assertTrue(short is Result.Invalid)
        assertTrue((short as Result.Invalid).message.contains("短链"))
        assertEquals(Result.Room("快手", "author42"),
            RoomLinkParser.parse(
                "https://www.kuaishou.com/profile/author42", "哔哩哔哩"))
        assertEquals("author42",
            Kuaishou.parseAuthorId("https://www.kuaishou.com/profile/author42"))
    }
}
