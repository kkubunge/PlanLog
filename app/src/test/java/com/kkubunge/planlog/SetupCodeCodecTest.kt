package com.kkubunge.planlog

import com.kkubunge.planlog.model.SetupPayload
import com.kkubunge.planlog.util.SetupCodeCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SetupCodeCodecTest {

    @Test
    fun roundTripDeepLinkAndCode() {
        val original = SetupPayload(
            repo = "kkubunge/PlanLog-Data",
            branch = "main",
            token = "ghp_example_token_123456",
        )
        val code = SetupCodeCodec.encodeToCode(original)
        val link = SetupCodeCodec.encodeToDeepLink(original)

        val decodedFromCode = SetupCodeCodec.decode(code)
        val decodedFromLink = SetupCodeCodec.decode(link)

        assertNotNull(decodedFromCode)
        assertNotNull(decodedFromLink)
        assertEquals(original, decodedFromCode)
        assertEquals(original, decodedFromLink)
    }

    @Test
    fun decodeHashSetupUrlAndRawJson() {
        val payload = SetupPayload("kkubunge/PlanLog-Data", "main", "ghp_abc")
        val code = SetupCodeCodec.encodeToCode(payload)
        val hashUrl = "https://kkubunge.github.io/PlanLog/#setup=$code"

        val fromHash = SetupCodeCodec.decode(hashUrl)
        assertNotNull(fromHash)
        assertEquals("kkubunge/PlanLog-Data", fromHash!!.repo)
        assertEquals("ghp_abc", fromHash.token)

        val fromJson = SetupCodeCodec.decode("""{"repo":"kkubunge/PlanLog-Data","token":"ghp_xyz"}""")
        assertNotNull(fromJson)
        assertEquals("main", fromJson!!.branch)
        assertEquals("ghp_xyz", fromJson.token)

        assertNull(SetupCodeCodec.decode("invalid_random_text"))
    }
}
