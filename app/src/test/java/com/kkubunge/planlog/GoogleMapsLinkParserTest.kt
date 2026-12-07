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
        assertEquals(33.51621, parsed.latitude!!, 0.0001)
        assertEquals(126.51205, parsed.longitude!!, 0.0001)
    }

    @Test
    fun invalidTextReturnsNull() {
        assertNull(GoogleMapsLinkParser.parseStatic("그냥 일반 텍스트입니다"))
    }
}
