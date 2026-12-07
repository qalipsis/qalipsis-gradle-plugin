package io.qalipsis.gradle.cloud.tasks

import assertk.assertThat
import assertk.assertions.isEqualTo
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource

internal class HelperTest {

    @ParameterizedTest(name = "{0}")
    @MethodSource("errorBodies")
    fun `given an error response when the message is built then it describes the error and the HTTP status`(
        @Suppress("UNUSED_PARAMETER") case: String,
        code: Int,
        body: String?,
        expected: String
    ) {
        val response = Response.Builder()
            .request(Request.Builder().url("http://localhost/campaigns").build())
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("Error")
            .apply { if (body != null) body(body.toResponseBody("application/json".toMediaType())) }
            .build()

        assertThat(Helper.errorMessage(response)).isEqualTo(expected)
    }

    companion object {

        @JvmStatic
        fun errorBodies() = listOf(
            Arguments.of(
                "list of messages",
                400,
                """{"errors":["The scenario e2e-does-not-exist does not exist"]}""",
                "The scenario e2e-does-not-exist does not exist (HTTP status 400)"
            ),
            Arguments.of(
                "validation errors",
                400,
                """{"errors":[{"property":"campaign.name","message":"must not be blank"},{"property":"campaign.speedFactor","message":"must be greater than 0"}]}""",
                "Property campaign.name must not be blank,\nProperty campaign.speedFactor must be greater than 0 (HTTP status 400)"
            ),
            Arguments.of("single message", 404, """{"message":"Not Found"}""", "Not Found (HTTP status 404)"),
            Arguments.of("raw text", 500, "Internal failure", "Internal failure (HTTP status 500)"),
            Arguments.of("unknown JSON", 409, """{"status":"conflict"}""", """{"status":"conflict"} (HTTP status 409)"""),
            Arguments.of("no body", 500, null, "(HTTP status 500)"),
        )
    }
}
