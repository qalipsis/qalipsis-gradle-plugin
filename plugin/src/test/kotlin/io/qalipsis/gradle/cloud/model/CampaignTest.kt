package io.qalipsis.gradle.cloud.model

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.prop
import com.fasterxml.jackson.module.kotlin.readValue
import io.qalipsis.gradle.cloud.tasks.Helper
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.time.Instant

internal class CampaignTest {

    @ParameterizedTest
    @ValueSource(
        strings = [
            "2026-12-06T21:34:41Z",
            "2026-12-06T21:34:41.674Z",
            "2026-12-06T21:34:41.674846Z",
            "2026-12-06T21:34:41.674846123Z",
        ]
    )
    fun `given a date with any precision when the campaign is read then the dates are parsed`(date: String) {
        val json = """
            {
              "version": "$date",
              "key": "my-campaign",
              "creation": "$date",
              "name": "My campaign",
              "speedFactor": 1.0,
              "scheduledMinions": 10,
              "softTimeout": "$date",
              "hardTimeout": "$date",
              "start": "$date",
              "end": null,
              "status": "IN_PROGRESS",
              "configurerName": "user",
              "scenarios": [{"name": "my-scenario", "minionsCount": 10, "version": "$date"}]
            }
        """.trimIndent()

        val campaign = Helper.jsonMapper.readValue<Campaign>(json)

        val instant = Instant.parse(date)
        assertThat(campaign).prop(Campaign::version).isEqualTo(instant)
        assertThat(campaign).prop(Campaign::creation).isEqualTo(instant)
        assertThat(campaign).prop(Campaign::softTimeout).isEqualTo(instant)
        assertThat(campaign).prop(Campaign::hardTimeout).isEqualTo(instant)
        assertThat(campaign).prop(Campaign::start).isEqualTo(instant)
        assertThat(campaign.scenarios.map(CampaignScenario::version)).containsExactly(instant)
    }
}
