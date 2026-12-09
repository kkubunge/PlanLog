package com.kkubunge.planlog

import com.kkubunge.planlog.maps.GoogleMapsLinkParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class GoogleMapsLinkParserTest {

    @Test
    fun parseAtCoordinatesAndPlaceName() {
        val url = "https://www.google.com/maps/place/%EC%84%B1%EC%82%B0%EC%9D%BC%EC%B6%9C%EB%B4%89/@33.45806,126.9425,15z"
        val parsed = GoogleMapsLinkParser.parseStatic(url)
        assertNotNull(parsed)
        assertEquals("성산일출봉", parsed!!.title)
        assertEquals(33.45806, parsed.latitude!!, 0.0001)
        assertEquals(126.9425, parsed.longitude!!, 0.0001)
    }

    @Test
    fun parseBangCoordinatesPreferredOverCamera() {
        val url = "https://www.google.com/maps/place/Test/@37.1111,127.1111,14z/data=!3m1!4b1!4m5!3m4!1s0x0:0x0!8m2!3d37.5665!4d126.9780"
        val coords = GoogleMapsLinkParser.extractCoordinates(url)
        assertNotNull(coords)
        assertEquals(37.5665, coords!!.first, 0.0001)
        assertEquals(126.9780, coords.second, 0.0001)
    }

    @Test
    fun parseQueryCoordinatesFromSharedText() {
        val text = "용두암\n제주특별자치도 제주시\nhttps://maps.google.com/?q=33.51621,126.51205"
        val parsed = GoogleMapsLinkParser.parseStatic(text)
        assertNotNull(parsed)
        assertEquals("용두암", parsed!!.title)
        assertEquals("제주특별자치도 제주시", parsed.address)
        assertEquals(33.51621, parsed.latitude!!, 0.0001)
        assertEquals(126.51205, parsed.longitude!!, 0.0001)
    }

    @Test
    fun splitsInternationalAddressAttachedToTitle() {
        val text = "고텐바 프리미엄 아웃렛 1312 Fukasawa, Gotemba, Shizuoka 412-0023 일본\nhttps://maps.app.goo.gl/example"
        val parsed = GoogleMapsLinkParser.parseStatic(text)
        assertNotNull(parsed)
        assertEquals("고텐바 프리미엄 아웃렛", parsed!!.title)
        assertEquals("1312 Fukasawa, Gotemba, Shizuoka 412-0023 일본", parsed.address)
    }

    @Test
    fun splitsUrlEncodedPlaceNameAndAddressWithComma() {
        val url = "https://www.google.com/maps/place/%EA%B3%A0%ED%85%90%EB%B0%94+%ED%94%84%EB%A6%AC%EB%AF%B8%EC%97%84+%EC%95%84%EC%9B%83%EB%A0%9B,+1312+Fukasawa,+Gotemba,+Shizuoka+412-0023/@35.307,138.965,15z"
        val parsed = GoogleMapsLinkParser.parseStatic(url)
        assertNotNull(parsed)
        assertEquals("고텐바 프리미엄 아웃렛", parsed!!.title)
        assertEquals("1312 Fukasawa, Gotemba, Shizuoka 412-0023", parsed.address)
    }

    @Test
    fun extractsTitleAndAddressFromOgTitleAndSubject() {
        val (title1, addr1) = GoogleMapsLinkParser.extractTitleAndAddress(
            rawText = "https://maps.app.goo.gl/abc",
            resolvedUrl = "https://www.google.com/maps/place/Test/@35.307,138.965,15z",
            ogTitle = "고텐바 프리미엄 아웃렛 · 1312 Fukasawa, Gotemba, Shizuoka 412-0023 일본 - Google 지도",
        )
        assertEquals("고텐바 프리미엄 아웃렛", title1)
        assertEquals("1312 Fukasawa, Gotemba, Shizuoka 412-0023 일본", addr1)

        val (title2, addr2) = GoogleMapsLinkParser.splitPlaceNameAndAddress("경복궁 서울특별시 종로구 사직로 161")
        assertEquals("경복궁", title2)
        assertEquals("서울특별시 종로구 사직로 161", addr2)

        val (title3, addr3) = GoogleMapsLinkParser.splitPlaceNameAndAddress("스타벅스 1호점")
        assertEquals("스타벅스 1호점", title3)
        assertEquals("", addr3)
    }

    @Test
    fun extractsCoordinatesFromGoogleMapsHtmlOgImage() {
        val html = """
            <html><head>
              <meta property="og:title" content="고텐바 프리미엄 아웃렛 · 1312 Fukasawa, Gotemba, Shizuoka 412-0023 일본" />
              <meta property="og:image" content="https://maps.google.com/maps/api/staticmap?center=35.307022%2C138.965079&amp;zoom=15&amp;size=256x256" />
            </head></html>
        """.trimIndent()
        val coords = GoogleMapsLinkParser.extractCoordinatesFromHtml(html)
        assertNotNull(coords)
        assertEquals(35.307022, coords!!.first, 0.0001)
        assertEquals(138.965079, coords.second, 0.0001)
    }

    @Test
    fun invalidTextReturnsNull() {
        assertNull(GoogleMapsLinkParser.parseStatic("그냥 일반 텍스트입니다"))
    }
}
