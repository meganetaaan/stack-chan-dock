package jp.stackchan.localvoicepoc.mcp

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class McpProfileValidationTest {
    @Test
    fun validatesConnectorId() {
        assertTrue(McpProfileValidation.validId("home-tools_2"))
        assertFalse(McpProfileValidation.validId(""))
        assertFalse(McpProfileValidation.validId("home tools"))
    }

    @Test
    fun rejectsInvalidUrlsWithoutThrowing() {
        listOf("", "not a URL", "/mcp", "https://", "https://host:bad").forEach {
            assertNotNull(McpProfileValidation.urlError(it, true))
        }
    }

    @Test
    fun cleartextIsOptInOnlyForLocalHosts() {
        assertNull(McpProfileValidation.urlError("https://example.org/mcp", false))
        assertNotNull(McpProfileValidation.urlError("http://example.org/mcp", true))
        listOf("localhost", "127.0.0.1", "10.0.2.2").forEach {
            val url = "http://$it:8080/mcp"
            assertNotNull(McpProfileValidation.urlError(url, false))
            assertNull(McpProfileValidation.urlError(url, true))
        }
    }
}
