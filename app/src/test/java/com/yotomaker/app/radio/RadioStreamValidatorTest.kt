package com.yotomaker.app.radio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioStreamValidatorTest {

    private val validator = RadioStreamValidator()

    @Test
    fun `RadioStreamValidator accepts valid https mp3 or aac stream URL`() {
        val briefley = validator.validateCustomStreamUrl(
            url = "  https://listen.radioking.com/radio/772229/stream/839543  ",
            allowExperimentalHttp = false,
        )
        assertTrue(briefley.isSuccess)
        assertEquals("https://listen.radioking.com/radio/772229/stream/839543", briefley.getOrThrow())
    }

    @Test
    fun `RadioStreamValidator rejects m3u, pls, html and non-URL strings`() {
        assertTrue(validator.validateCustomStreamUrl("https://radio.bg/live.m3u", true).isFailure)
        assertTrue(validator.validateCustomStreamUrl("https://radio.bg/live.m3u8", true).isFailure)
        assertTrue(validator.validateCustomStreamUrl("https://radio.bg/listen.pls", true).isFailure)
        assertTrue(validator.validateCustomStreamUrl("https://radio.bg/player.html", true).isFailure)
        assertTrue(validator.validateCustomStreamUrl("not a url", true).isFailure)
        assertTrue(validator.validateCustomStreamUrl("   ", true).isFailure)
    }

    @Test
    fun `RadioStreamValidator rejects http URL when allowExperimentalHttp is false and allows it when true`() {
        val bnrUrl = "http://stream.bnr.bg:8013/detskoto-bnr.aac"

        val blocked = validator.validateCustomStreamUrl(bnrUrl, allowExperimentalHttp = false)
        val allowed = validator.validateCustomStreamUrl(bnrUrl, allowExperimentalHttp = true)

        assertTrue(blocked.isFailure)
        assertTrue(blocked.exceptionOrNull()?.message.orEmpty().contains("http://"))
        assertTrue(allowed.isSuccess)
        assertEquals(bnrUrl, allowed.getOrThrow())
    }
}
