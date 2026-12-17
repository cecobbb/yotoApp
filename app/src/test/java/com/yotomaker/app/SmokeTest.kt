package com.yotomaker.app

import org.junit.Assert.assertEquals
import org.junit.Test

class SmokeTest {
    @Test
    fun `application id matches yoto maker package`() {
        assertEquals("com.yotomaker.app", YotoMakerApplication.APP_ID)
    }
}
