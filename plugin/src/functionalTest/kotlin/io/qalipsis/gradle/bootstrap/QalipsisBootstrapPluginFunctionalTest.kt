package io.qalipsis.gradle.bootstrap

import io.kotest.assertions.asClue
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import org.gradle.testkit.runner.GradleRunner
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.nio.file.Path
import kotlin.io.path.writeText
import org.apache.commons.lang3.RandomStringUtils

private const val GRADLE_BUILD_FILE = "build.gradle.kts"

internal class QalipsisBootstrapPluginFunctionalTest {

    /**
     * Kotlin snippet that list all the dependencies of a project.
     */
    private val listDependencies =
        this::class.java.getResourceAsStream("/listAllDependencies.kt.txt")!!.reader().readText()

    @Nested
    inner class General {

        @Test
        fun `should load the plugin with the default version`(@TempDir tempFolder: Path) {
            // Given
            val buildFile = tempFolder.resolve(GRADLE_BUILD_FILE)
            buildFile.writeText(
                """
plugins {
    id("io.qalipsis.bootstrap")
}

afterEvaluate {
    $listDependencies
}
"""
            )

            // When
            val runner = GradleRunner.create()
                .withProjectDir(tempFolder.toFile())
                .forwardOutput()
                .withPluginClasspath()
                .withDebug(true)
                .withArguments("--stacktrace")
            val result = runner.build()

            // Then
            val output = result.output
            output shouldContain "Using QALIPSIS 0.+"
            output shouldContain """
implementation: 
 - io.qalipsis:qalipsis-api-processors:<unspecified>:<unspecified>
 - io.qalipsis:qalipsis-runtime:<unspecified>:<unspecified>
 - io.qalipsis:qalipsis-head:<unspecified>:<unspecified>
 - io.qalipsis:qalipsis-factory:<unspecified>:<unspecified>
 - (platform) io.qalipsis:qalipsis-platform:0.+:<unspecified>
ksp: 
 - io.qalipsis:qalipsis-api-processors:<unspecified>:<unspecified>
 - io.micronaut:micronaut-inject-kotlin:<unspecified>:<unspecified>
 - (platform) io.qalipsis:qalipsis-platform:0.+:<unspecified>
        """.trimIndent()
        }

        @Test
        fun `should not share the class loader of the processors between the modules`(@TempDir tempFolder: Path) {
            // Given
            tempFolder.resolve(GRADLE_BUILD_FILE).writeText(
                """
plugins {
    id("io.qalipsis.bootstrap")
}

gradle.projectsEvaluated {
    tasks.withType<com.google.devtools.ksp.gradle.KspAATask>().forEach {
        println("${'$'}{it.name} shares the class loader: ${'$'}{it.kspConfig.cacheProcessorClassloader.get()}")
    }
}
"""
            )

            // When
            val output = GradleRunner.create()
                .withProjectDir(tempFolder.toFile())
                .forwardOutput()
                .withPluginClasspath()
                .withArguments("--stacktrace")
                .build()
                .output

            // Then
            output shouldContain "kspKotlin shares the class loader: false"
            output shouldContain "kspTestKotlin shares the class loader: false"
        }

        @Test
        fun `should keep processing the annotations with KAPT when the property is set`(@TempDir tempFolder: Path) {
            // Given
            tempFolder.resolve("gradle.properties").writeText("qalipsis.kapt=true")
            val buildFile = tempFolder.resolve(GRADLE_BUILD_FILE)
            buildFile.writeText(
                """
plugins {
    id("io.qalipsis.bootstrap")
}

afterEvaluate {
    $listDependencies
}
"""
            )

            // When
            val runner = GradleRunner.create()
                .withProjectDir(tempFolder.toFile())
                .forwardOutput()
                .withPluginClasspath()
                .withArguments("--stacktrace")
            val result = runner.build()

            // Then
            val output = result.output
            output shouldContain "KAPT is deprecated"
            output shouldContain """
kapt: 
 - io.qalipsis:qalipsis-api-processors:<unspecified>:<unspecified>
 - (platform) io.qalipsis:qalipsis-platform:0.+:<unspecified>
        """.trimIndent()
            output shouldNotContain "ksp: "
        }

        @Test
        fun `should load the plugin with the version specified as extension`(@TempDir tempFolder: Path) {
            // Given
            val buildFile = tempFolder.resolve(GRADLE_BUILD_FILE)
            buildFile.writeText(
                """
plugins {
    id("io.qalipsis.bootstrap")
}
    
qalipsis {
    version("the-version")
}

$listDependencies
"""
            )

            // When
            val runner = GradleRunner.create()
                .forwardOutput()
                .withPluginClasspath()
                .withProjectDir(tempFolder.toFile())
                .withDebug(true)
                .withArguments("--stacktrace")
            val result = runner.build()

            // Then
            result.output shouldContain "Using QALIPSIS the-version"
            result.tasks.filter { it.path.startsWith("qalipsis") }.asClue {
                it shouldHaveSize 0
            }
        }

        @Test
        fun `should load the plugin with the version specified as property`(@TempDir tempFolder: Path) {
            // Given
            val propertiesFile = tempFolder.resolve("gradle.properties")
            propertiesFile.writeText("qalipsis.version=my-version")
            val buildFile = tempFolder.resolve(GRADLE_BUILD_FILE)
            buildFile.writeText(
                """
plugins {
    id("io.qalipsis.bootstrap")
}
"""
            )

            // When
            val runner = GradleRunner.create()
                .forwardOutput()
                .withPluginClasspath()
                .withProjectDir(tempFolder.toFile())
                .withDebug(true)
                .withArguments("--stacktrace")
            val result = runner.build()

            // Then
            result.output shouldContain "Using QALIPSIS my-version"
            result.tasks.filter { it.path.startsWith("qalipsis") }.asClue {
                it shouldHaveSize 0
            }
        }

        @Test
        fun `should load the plugin with dependencies and plugins`(@TempDir tempFolder: Path) {
            // Given
            val buildFile = tempFolder.resolve(GRADLE_BUILD_FILE)
            buildFile.writeText(
                """
plugins {
    id("io.qalipsis.bootstrap")
}

qalipsis {
    plugins {
        apacheKafka()
        elasticsearch()
        netty()
    }
}

dependencies {
    // Add your own dependencies.
    implementation(group = "io.netty", name = "netty-transport-native-kqueue", classifier = "osx-x86_64")
    implementation("org.slf4j:slf4j-api:1.7.36")

    runtimeOnly(group = "io.netty", name = "netty-transport-native-kqueue", classifier = "osx-x86_64")
}

afterEvaluate {
$listDependencies
}
"""
            )

            // When
            val runner = GradleRunner.create()
                .withProjectDir(tempFolder.toFile())
                .forwardOutput()
                .withPluginClasspath()
                .withDebug(true)
                .withArguments("--stacktrace")
            val result = runner.build()

            // Then
            val output = result.output
            output shouldContain "Using QALIPSIS 0.+"
            output shouldContain """
implementation: 
 - io.qalipsis:qalipsis-api-processors:<unspecified>:<unspecified>
 - io.qalipsis:qalipsis-runtime:<unspecified>:<unspecified>
 - io.netty:netty-transport-native-kqueue:<unspecified>:osx-x86_64
 - org.slf4j:slf4j-api:1.7.36:<unspecified>
 - io.qalipsis:qalipsis-head:<unspecified>:<unspecified>
 - io.qalipsis:qalipsis-factory:<unspecified>:<unspecified>
 - (platform) io.qalipsis:qalipsis-platform:0.+:<unspecified>
 - io.qalipsis.plugin:qalipsis-plugin-kafka:<unspecified>:<unspecified>
 - io.qalipsis.plugin:qalipsis-plugin-elasticsearch:<unspecified>:<unspecified>
 - io.qalipsis.plugin:qalipsis-plugin-netty:<unspecified>:<unspecified>
ksp: 
 - io.qalipsis:qalipsis-api-processors:<unspecified>:<unspecified>
 - io.micronaut:micronaut-inject-kotlin:<unspecified>:<unspecified>
 - (platform) io.qalipsis:qalipsis-platform:0.+:<unspecified>
runtimeOnly: 
 - io.netty:netty-transport-native-kqueue:<unspecified>:osx-x86_64
testImplementation: 
 - io.qalipsis:qalipsis-head:<unspecified>:<unspecified>
 - io.qalipsis:qalipsis-factory:<unspecified>:<unspecified>
        """.trimIndent()
        }

        @Test
        fun `should load the plugin with the default version and as a head only`(@TempDir tempFolder: Path) {
            // Given
            val buildFile = tempFolder.resolve(GRADLE_BUILD_FILE)
            buildFile.writeText(
                """
plugins {
    id("io.qalipsis.bootstrap")
}

qalipsis {
    asHead()
}

afterEvaluate {
    $listDependencies
}
"""
            )

            // When
            val runner = GradleRunner.create()
                .withProjectDir(tempFolder.toFile())
                .forwardOutput()
                .withPluginClasspath()
                .withDebug(true)
                .withArguments("--stacktrace")
            val result = runner.build()

            // Then
            val output = result.output
            output shouldContain "Using QALIPSIS 0.+"
            output shouldContain """
implementation: 
 - io.qalipsis:qalipsis-api-processors:<unspecified>:<unspecified>
 - io.qalipsis:qalipsis-runtime:<unspecified>:<unspecified>
 - io.qalipsis:qalipsis-head:<unspecified>:<unspecified>
 - (platform) io.qalipsis:qalipsis-platform:0.+:<unspecified>
ksp: 
 - io.qalipsis:qalipsis-api-processors:<unspecified>:<unspecified>
 - io.micronaut:micronaut-inject-kotlin:<unspecified>:<unspecified>
 - (platform) io.qalipsis:qalipsis-platform:0.+:<unspecified>
testImplementation: 
 - io.qalipsis:qalipsis-head:<unspecified>:<unspecified>
 - io.qalipsis:qalipsis-factory:<unspecified>:<unspecified>
        """.trimIndent()
        }

        @Test
        fun `should load the plugin with the default version and as a factory only`(@TempDir tempFolder: Path) {
            // Given
            val buildFile = tempFolder.resolve(GRADLE_BUILD_FILE)
            buildFile.writeText(
                """
plugins {
    id("io.qalipsis.bootstrap")
}

qalipsis {
    asFactory()
}

afterEvaluate {
    $listDependencies
}
"""
            )

            // When
            val runner = GradleRunner.create()
                .withProjectDir(tempFolder.toFile())
                .forwardOutput()
                .withPluginClasspath()
                .withDebug(true)
                .withArguments("--stacktrace")
            val result = runner.build()

            // Then
            val output = result.output
            output shouldContain "Using QALIPSIS 0.+"
            output shouldContain """
implementation: 
 - io.qalipsis:qalipsis-api-processors:<unspecified>:<unspecified>
 - io.qalipsis:qalipsis-runtime:<unspecified>:<unspecified>
 - io.qalipsis:qalipsis-factory:<unspecified>:<unspecified>
 - (platform) io.qalipsis:qalipsis-platform:0.+:<unspecified>
ksp: 
 - io.qalipsis:qalipsis-api-processors:<unspecified>:<unspecified>
 - io.micronaut:micronaut-inject-kotlin:<unspecified>:<unspecified>
 - (platform) io.qalipsis:qalipsis-platform:0.+:<unspecified>
        """.trimIndent()
        }
    }

    @Nested
    inner class PluginIntegration {

        @ParameterizedTest
        @CsvSource(
            value = [
                "apacheCassandra,qalipsis-plugin-cassandra",
                "apacheKafka,qalipsis-plugin-kafka",
                "elasticsearch,qalipsis-plugin-elasticsearch",
                "graphite,qalipsis-plugin-graphite",
                "http,qalipsis-plugin-http",
                "influxDb,qalipsis-plugin-influxdb",
                "jackson,qalipsis-plugin-jackson",
                "jms,qalipsis-plugin-jms",
                "jakartaMessaging,qalipsis-plugin-jakarta-ee-messaging",
                "mail,qalipsis-plugin-mail",
                "mongoDb,qalipsis-plugin-mongodb",
                "netty,qalipsis-plugin-netty",
                "r2dbcJasync,qalipsis-plugin-r2dbc-jasync",
                "rabbitMq,qalipsis-plugin-rabbitmq",
                "redisLettuce,qalipsis-plugin-redis-lettuce",
                "slack,qalipsis-plugin-slack",
                "sql,qalipsis-plugin-sql",
                "timescaleDb,qalipsis-plugin-timescaledb",
            ]
        )
        fun `should load the plugins`(pluginExtension: String, pluginDependency: String, @TempDir tempFolder: Path) {
            // Given
            val buildFile = tempFolder.resolve(GRADLE_BUILD_FILE)
            buildFile.writeText(
                """
plugins {
    id("io.qalipsis.bootstrap")
}

qalipsis {
    plugins {
        $pluginExtension()
    }
}

afterEvaluate {
$listDependencies
}
"""
            )

            // When
            val runner = GradleRunner.create()
                .withProjectDir(tempFolder.toFile())
                .forwardOutput()
                .withPluginClasspath()
                .withDebug(true)
                .withArguments("--stacktrace")
            val result = runner.build()

            // Then
            val output = result.output
            output shouldContain "Using QALIPSIS 0.+"
            output shouldContain """
implementation: 
 - io.qalipsis:qalipsis-api-processors:<unspecified>:<unspecified>
 - io.qalipsis:qalipsis-runtime:<unspecified>:<unspecified>
 - io.qalipsis:qalipsis-head:<unspecified>:<unspecified>
 - io.qalipsis:qalipsis-factory:<unspecified>:<unspecified>
 - (platform) io.qalipsis:qalipsis-platform:0.+:<unspecified>
 - io.qalipsis.plugin:$pluginDependency:<unspecified>:<unspecified>
ksp: 
 - io.qalipsis:qalipsis-api-processors:<unspecified>:<unspecified>
 - io.micronaut:micronaut-inject-kotlin:<unspecified>:<unspecified>
 - (platform) io.qalipsis:qalipsis-platform:0.+:<unspecified>
        """.trimIndent()
        }


        @ParameterizedTest
        @CsvSource(
            value = [
                "apacheCassandra,qalipsis-plugin-cassandra",
                "apacheKafka,qalipsis-plugin-kafka",
                "elasticsearch,qalipsis-plugin-elasticsearch",
                "graphite,qalipsis-plugin-graphite",
                "http,qalipsis-plugin-http",
                "influxDb,qalipsis-plugin-influxdb",
                "jackson,qalipsis-plugin-jackson",
                "jms,qalipsis-plugin-jms",
                "jakartaMessaging,qalipsis-plugin-jakarta-ee-messaging",
                "mail,qalipsis-plugin-mail",
                "mongoDb,qalipsis-plugin-mongodb",
                "netty,qalipsis-plugin-netty",
                "r2dbcJasync,qalipsis-plugin-r2dbc-jasync",
                "rabbitMq,qalipsis-plugin-rabbitmq",
                "redisLettuce,qalipsis-plugin-redis-lettuce",
                "slack,qalipsis-plugin-slack",
                "sql,qalipsis-plugin-sql",
                "timescaleDb,qalipsis-plugin-timescaledb",
            ]
        )
        fun `should load the plugins with the specified version`(pluginExtension: String, pluginDependency: String, @TempDir tempFolder: Path) {
            // Given
            val buildFile = tempFolder.resolve(GRADLE_BUILD_FILE)
            val pluginVersion = RandomStringUtils.secure().nextAlphanumeric(6)
            buildFile.writeText(
                """
plugins {
    id("io.qalipsis.bootstrap")
}

qalipsis {
    plugins {
        $pluginExtension("$pluginVersion")
    }
}

afterEvaluate {
$listDependencies
}
"""
            )

            // When
            val runner = GradleRunner.create()
                .withProjectDir(tempFolder.toFile())
                .forwardOutput()
                .withPluginClasspath()
                .withDebug(true)
                .withArguments("--stacktrace")
            val result = runner.build()

            // Then
            val output = result.output
            output shouldContain "Using QALIPSIS 0.+"
            output shouldContain """
implementation: 
 - io.qalipsis:qalipsis-api-processors:<unspecified>:<unspecified>
 - io.qalipsis:qalipsis-runtime:<unspecified>:<unspecified>
 - io.qalipsis:qalipsis-head:<unspecified>:<unspecified>
 - io.qalipsis:qalipsis-factory:<unspecified>:<unspecified>
 - (platform) io.qalipsis:qalipsis-platform:0.+:<unspecified>
 - io.qalipsis.plugin:$pluginDependency:$pluginVersion:<unspecified>
ksp: 
 - io.qalipsis:qalipsis-api-processors:<unspecified>:<unspecified>
 - io.micronaut:micronaut-inject-kotlin:<unspecified>:<unspecified>
 - (platform) io.qalipsis:qalipsis-platform:0.+:<unspecified>
        """.trimIndent()
        }

        @Test
        fun `should load all the plugins at once`(@TempDir tempFolder: Path) {
            // Given
            val buildFile = tempFolder.resolve(GRADLE_BUILD_FILE)
            buildFile.writeText(
                """
plugins {
    id("io.qalipsis.bootstrap")
}

qalipsis {
    plugins {
        apacheCassandra()
        apacheKafka()
        elasticsearch()
        graphite()
        http()
        influxDb()
        jackson()
        jms()
        jakartaMessaging()
        mail()
        mongoDb()
        netty()
        r2dbcJasync()
        rabbitMq()
        redisLettuce()
        slack()
        sql()
        timescaleDb()
    }
}

afterEvaluate {
$listDependencies
}
"""
            )

            // When
            val runner = GradleRunner.create()
                .withProjectDir(tempFolder.toFile())
                .forwardOutput()
                .withPluginClasspath()
                .withDebug(true)
                .withArguments("--stacktrace")
            val result = runner.build()

            // Then
            val output = result.output
            output shouldContain "Using QALIPSIS 0.+"
            output shouldContain """
implementation: 
 - io.qalipsis:qalipsis-api-processors:<unspecified>:<unspecified>
 - io.qalipsis:qalipsis-runtime:<unspecified>:<unspecified>
 - io.qalipsis:qalipsis-head:<unspecified>:<unspecified>
 - io.qalipsis:qalipsis-factory:<unspecified>:<unspecified>
 - (platform) io.qalipsis:qalipsis-platform:0.+:<unspecified>
 - io.qalipsis.plugin:qalipsis-plugin-cassandra:<unspecified>:<unspecified>
 - io.qalipsis.plugin:qalipsis-plugin-kafka:<unspecified>:<unspecified>
 - io.qalipsis.plugin:qalipsis-plugin-elasticsearch:<unspecified>:<unspecified>
 - io.qalipsis.plugin:qalipsis-plugin-graphite:<unspecified>:<unspecified>
 - io.qalipsis.plugin:qalipsis-plugin-http:<unspecified>:<unspecified>
 - io.qalipsis.plugin:qalipsis-plugin-influxdb:<unspecified>:<unspecified>
 - io.qalipsis.plugin:qalipsis-plugin-jackson:<unspecified>:<unspecified>
 - io.qalipsis.plugin:qalipsis-plugin-jms:<unspecified>:<unspecified>
 - io.qalipsis.plugin:qalipsis-plugin-jakarta-ee-messaging:<unspecified>:<unspecified>
 - io.qalipsis.plugin:qalipsis-plugin-mail:<unspecified>:<unspecified>
 - io.qalipsis.plugin:qalipsis-plugin-mongodb:<unspecified>:<unspecified>
 - io.qalipsis.plugin:qalipsis-plugin-netty:<unspecified>:<unspecified>
 - io.qalipsis.plugin:qalipsis-plugin-r2dbc-jasync:<unspecified>:<unspecified>
 - io.qalipsis.plugin:qalipsis-plugin-rabbitmq:<unspecified>:<unspecified>
 - io.qalipsis.plugin:qalipsis-plugin-redis-lettuce:<unspecified>:<unspecified>
 - io.qalipsis.plugin:qalipsis-plugin-slack:<unspecified>:<unspecified>
 - io.qalipsis.plugin:qalipsis-plugin-sql:<unspecified>:<unspecified>
 - io.qalipsis.plugin:qalipsis-plugin-timescaledb:<unspecified>:<unspecified>
ksp: 
 - io.qalipsis:qalipsis-api-processors:<unspecified>:<unspecified>
 - io.micronaut:micronaut-inject-kotlin:<unspecified>:<unspecified>
 - (platform) io.qalipsis:qalipsis-platform:0.+:<unspecified>
        """.trimIndent()
        }

        @Test
        fun `should load all the plugins individually`(@TempDir tempFolder: Path) {
            // Given
            val buildFile = tempFolder.resolve(GRADLE_BUILD_FILE)
            buildFile.writeText(
                """
plugins {
    id("io.qalipsis.bootstrap")
}

qalipsis {
    plugins {
        all()
    }
}

afterEvaluate {
$listDependencies
}
"""
            )

            // When
            val runner = GradleRunner.create()
                .withProjectDir(tempFolder.toFile())
                .forwardOutput()
                .withPluginClasspath()
                .withDebug(true)
                .withArguments("--stacktrace")
            val result = runner.build()

            // Then
            val output = result.output
            output shouldContain "Using QALIPSIS 0.+"
            output shouldContain """
implementation: 
 - io.qalipsis:qalipsis-api-processors:<unspecified>:<unspecified>
 - io.qalipsis:qalipsis-runtime:<unspecified>:<unspecified>
 - io.qalipsis:qalipsis-head:<unspecified>:<unspecified>
 - io.qalipsis:qalipsis-factory:<unspecified>:<unspecified>
 - (platform) io.qalipsis:qalipsis-platform:0.+:<unspecified>
 - io.qalipsis.plugin:qalipsis-plugin-cassandra:<unspecified>:<unspecified>
 - io.qalipsis.plugin:qalipsis-plugin-kafka:<unspecified>:<unspecified>
 - io.qalipsis.plugin:qalipsis-plugin-elasticsearch:<unspecified>:<unspecified>
 - io.qalipsis.plugin:qalipsis-plugin-graphite:<unspecified>:<unspecified>
 - io.qalipsis.plugin:qalipsis-plugin-http:<unspecified>:<unspecified>
 - io.qalipsis.plugin:qalipsis-plugin-influxdb:<unspecified>:<unspecified>
 - io.qalipsis.plugin:qalipsis-plugin-jackson:<unspecified>:<unspecified>
 - io.qalipsis.plugin:qalipsis-plugin-jms:<unspecified>:<unspecified>
 - io.qalipsis.plugin:qalipsis-plugin-jakarta-ee-messaging:<unspecified>:<unspecified>
 - io.qalipsis.plugin:qalipsis-plugin-mail:<unspecified>:<unspecified>
 - io.qalipsis.plugin:qalipsis-plugin-mongodb:<unspecified>:<unspecified>
 - io.qalipsis.plugin:qalipsis-plugin-netty:<unspecified>:<unspecified>
 - io.qalipsis.plugin:qalipsis-plugin-r2dbc-jasync:<unspecified>:<unspecified>
 - io.qalipsis.plugin:qalipsis-plugin-rabbitmq:<unspecified>:<unspecified>
 - io.qalipsis.plugin:qalipsis-plugin-redis-lettuce:<unspecified>:<unspecified>
 - io.qalipsis.plugin:qalipsis-plugin-slack:<unspecified>:<unspecified>
 - io.qalipsis.plugin:qalipsis-plugin-sql:<unspecified>:<unspecified>
 - io.qalipsis.plugin:qalipsis-plugin-timescaledb:<unspecified>:<unspecified>
ksp: 
 - io.qalipsis:qalipsis-api-processors:<unspecified>:<unspecified>
 - io.micronaut:micronaut-inject-kotlin:<unspecified>:<unspecified>
 - (platform) io.qalipsis:qalipsis-platform:0.+:<unspecified>
        """.trimIndent()
        }
    }

    @Nested
    inner class Tasks {

        @Test
        fun `should run qalipsis without configuration`(@TempDir tempFolder: Path) {
            // Given
            val buildFile = tempFolder.resolve(GRADLE_BUILD_FILE)
            buildFile.writeText(
                """
plugins {
    id("io.qalipsis.bootstrap")
}
"""
            )

            // When
            val runner = GradleRunner.create()
                .withProjectDir(tempFolder.toFile())
                .forwardOutput()
                .withPluginClasspath()
                .withDebug(true)
                .withArguments("qalipsisRunAllScenarios", "--debug")
            val result = runner.buildAndFail()

            // Then
            val output = result.output
            output shouldContain "No enabled scenario could be found"
            output shouldContain "QALIPSIS could not start"
        }


        @Test
        fun `should run qalipsis with configuration`(@TempDir tempFolder: Path) {
            // Given
            val buildFile = tempFolder.resolve(GRADLE_BUILD_FILE)
            buildFile.writeText(
                """
import io.qalipsis.gradle.bootstrap.tasks.RunQalipsis  
                    
plugins {
    id("io.qalipsis.bootstrap")
}
    
tasks {
    named<RunQalipsis>("qalipsisRunAllScenarios") {
        scenarios("scenario-1", "scenario-2")
        configuration(
            "configuration1" to "true",
            "configuration2" to "a-value"
        )
    }
}
"""
            )

            // When
            val runner = GradleRunner.create()
                .withProjectDir(tempFolder.toFile())
                .forwardOutput()
                .withPluginClasspath()
                .withDebug(true)
                .withArguments("qalipsisRunAllScenarios", "--debug")
            val result = runner.buildAndFail()

            // Then
            val output = result.output
            output shouldContain "Executing QALIPSIS: [--autostart, -s, scenario-1, scenario-2"
            output shouldContain "-c, report.export.console.enabled=true, -c, report.export.console.target=file, -c, report.export.console.folder="
            output shouldContain "-c, report.export.html.enabled=true, -c, report.export.html.folder="
            output shouldContain "-c, report.export.junit.enabled=true, -c, report.export.junit.folder="
            output shouldContain "-c, configuration1=true, -c, configuration2=a-value]"
        }
    }
}

