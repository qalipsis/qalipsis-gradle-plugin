package io.qalipsis.gradle.cloud.tasks

import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule
import com.fasterxml.jackson.module.kotlin.jsonMapper
import com.fasterxml.jackson.module.kotlin.kotlinModule
import io.qalipsis.gradle.cloud.QalipsisCloudPlugin
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.gradle.api.Project
import org.gradle.configurationcache.extensions.capitalized
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Contains utility methods to help with sending and converting of HTTP requests and responses.
 */
internal object Helper {

    val httpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .writeTimeout(5, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.SECONDS)
            .build()
    }

    val jsonMapper by lazy {
        jsonMapper {
            addModule(kotlinModule())
            addModule(JavaTimeModule())
            configure(DeserializationFeature.FAIL_ON_IGNORED_PROPERTIES, false)
            configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
        }
    }

    /**
     * Provides the configured or default root URL to use to access to the factory builder.
     */
    fun buildUrl(project: Project, uri: String = ""): String {
        val urlBuilder = if (project.hasProperty("qalipsis.cloud.registry.url")) {
            project.property("qalipsis.cloud.registry.url").toString().toHttpUrl()
        } else {
            QalipsisCloudPlugin.DEFAULT_SCENARIOS_API_ROOT_URL
        }.newBuilder()

        if (uri.isNotEmpty()) {
            urlBuilder.addPathSegment(uri)
        }

        if (project.hasProperty("qalipsis.cloud.registry.parameters")) {
            project.property("qalipsis.cloud.registry.parameters").toString().split('&')
                .forEach {
                    val (key, value) = it.split('=')
                    urlBuilder.addQueryParameter(key, value)
                }
        }

        return urlBuilder.build().toString()
    }

    /**
     * Provides the configured or default root URL to use to access to the factory builder.
     */
    fun Request.Builder.authenticate(project: Project): Request.Builder {
        require(project.hasProperty("qalipsis.cloud.registry.token")) {
            """|The property 'qalipsis.cloud.registry.token' is not set. 
               |  1. Create a token on your QALIPSIS GUI or with the API, with the permissions `read:scenario` and `write:scenario`.
               |  2. Add its value to your Gradle build as the property `qalipsis.cloud.registry.token`.""".trimMargin()
        }
        val authentication = project.property("qalipsis.cloud.registry.token").toString()
        return this.addHeader("Authorization", "Bearer $authentication")
    }

    /**
     * Describes the refusals of QALIPSIS that the user can act on: authentication, plan of the tenant and rate limit.
     * Returns null for any other status. The body of [response] is consumed.
     *
     * @param permission the permission required by the operation, `read` or `write`
     */
    fun describeRefusal(response: Response, permission: String): IOException? = when (response.code) {
        HTTP_UNAUTHORIZED -> IOException(authenticationIssue(permission))
        // A 403 with an explicit message comes from a refusal of the plan of the tenant, other ones from the security.
        HTTP_FORBIDDEN -> IOException(
            serverMessage(response)?.takeUnless { it.equals(FORBIDDEN_DEFAULT_MESSAGE, ignoreCase = true) }
                ?: authenticationIssue(permission)
        )
        HTTP_TOO_MANY_REQUESTS -> IOException(
            listOfNotNull(
                serverMessage(response) ?: "Too many requests were sent to QALIPSIS.",
                response.header("Retry-After")?.let { "(you can retry in $it seconds)" }
            ).joinToString(" ")
        )
        else -> null
    }

    private fun authenticationIssue(permission: String) =
        "There was an authentication issue, please check the API token you configured as Gradle property " +
                "`qalipsis.cloud.registry.token`. Is it still valid and has the permission to $permission scenarios?"

    private fun serverMessage(response: Response): String? = response.body?.string()
        ?.let { body -> runCatching { jsonMapper.readTree(body).path("message").asText() }.getOrNull() }
        ?.takeIf(String::isNotBlank)

    private const val HTTP_UNAUTHORIZED = 401

    private const val HTTP_FORBIDDEN = 403

    private const val HTTP_TOO_MANY_REQUESTS = 429

    private const val FORBIDDEN_DEFAULT_MESSAGE = "Forbidden"

    /**
     * Describes the error returned by QALIPSIS in [response], always with its HTTP status.
     * The body is read only once: the known error formats are parsed, any other body is returned as is.
     */
    fun errorMessage(response: Response): String {
        val body = response.body?.string().orEmpty()
        val details = runCatching { describeErrors(jsonMapper.readTree(body)) }.getOrNull()
            ?: body.takeIf(String::isNotBlank)
        return listOfNotNull(details, "(HTTP status ${response.code})").joinToString(" ")
    }

    /**
     * Extracts the messages of `{"errors": ["..."]}`, `{"errors": [{"property": "...", "message": "..."}]}`
     * and `{"message": "..."}`.
     */
    private fun describeErrors(node: JsonNode): String? = when {
        node.path("errors").isArray -> node.path("errors").joinToString(separator = ",\n") { error ->
            when {
                error.isTextual -> error.asText()
                error.hasNonNull("property") -> "Property ${error["property"].asText()} ${error.path("message").asText()}"
                else -> error.path("message").asText()
            }
        }.takeIf(String::isNotBlank)

        node.hasNonNull("message") -> node["message"].asText()
        else -> null
    }

    fun camelCaseScenarioName(scenarioName: String): String {
        return scenarioName.split(Regex("[^a-z0-9]")).joinToString(separator = "") {
            it.capitalized()
        }
    }
}