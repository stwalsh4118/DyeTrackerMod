package com.dyetracker.api

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** A link code must not reach the log through the server's error message (PBI 94). */
class LinkCodeErrorTest {

    @Test
    fun `an unusable code is reported without the code`() {
        for (error in listOf("LINK_CODE_EXPIRED", "LINK_CODE_NOT_FOUND")) {
            val body = """{"error":"$error","message":"Link code 'ABCD2345' has expired","status":410}"""
            assertFalse("ABCD2345" in ApiClient.linkCodeError(body, 410), error)
        }
    }

    @Test
    fun `other errors keep the server's message`() {
        val body = """{"error":"VERIFICATION_FAILED","message":"Verification timeout","status":400}"""
        assertEquals("Verification timeout", ApiClient.linkCodeError(body, 400))
    }
}
