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

    @ParameterizedTest(name = "{0}")
    @MethodSource("refusals")
    fun `given a refusal when it is described then it tells the user what to do`(
        @Suppress("UNUSED_PARAMETER") case: String,
        code: Int,
        body: String?,
        retryAfter: String?,
        expected: String?
    ) {
        val response = Response.Builder()
            .request(Request.Builder().url("http://localhost/scenarios").build())
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("Error")
            .apply { if (body != null) body(body.toResponseBody("application/json".toMediaType())) }
            .apply { if (retryAfter != null) header("Retry-After", retryAfter) }
            .build()

        assertThat(Helper.describeRefusal(response, "write")?.message).isEqualTo(expected)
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

        private const val AUTHENTICATION_ISSUE =
            "There was an authentication issue, please check the API token you configured as Gradle property " +
                    "`qalipsis.cloud.registry.token`. Is it still valid and has the permission to write scenarios?"

        @JvmStatic
        fun refusals() = listOf(
            Arguments.of("unauthorized", 401, null, null, AUTHENTICATION_ISSUE),
            Arguments.of("forbidden by the security", 403, """{"message":"Forbidden"}""", null, AUTHENTICATION_ISSUE),
            Arguments.of("forbidden without body", 403, null, null, AUTHENTICATION_ISSUE),
            Arguments.of(
                "forbidden by the plan",
                403,
                """{"message":"Publishing scenarios coded in Kotlin requires the Commercial plan or higher."}""",
                null,
                "Publishing scenarios coded in Kotlin requires the Commercial plan or higher."
            ),
            Arguments.of(
                "rate limit",
                429,
                """{"message":"Rate limit reached, please wait one minute and try again"}""",
                "42",
                "Rate limit reached, please wait one minute and try again (you can retry in 42 seconds)"
            ),
            Arguments.of("rate limit without body", 429, null, null, "Too many requests were sent to QALIPSIS."),
            Arguments.of("other error", 500, null, null, null),
        )
    }
}
