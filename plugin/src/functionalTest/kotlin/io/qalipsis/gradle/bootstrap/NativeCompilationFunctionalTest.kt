package io.qalipsis.gradle.bootstrap

import io.kotest.matchers.collections.shouldContainAll
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.readLines
import kotlin.io.path.writeText
import org.gradle.testkit.runner.GradleRunner
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir

/**
 * Verifies the native compilation with a minimal program, the one of a real project being too long.
 */
internal class NativeCompilationFunctionalTest {

    @TempDir
    lateinit var projectFolder: Path

    @Test
    fun `should configure the native compilation with the default values`() {
        // given
        writeProject(
            """
gradle.projectsEvaluated {
    val binary = graalvmNative.binaries["main"]
    println("Native: ${'$'}{binary.mainClass.get()} ${'$'}{binary.imageName.get()} ${'$'}{binary.jvmArgs.get()} ${'$'}{binary.buildArgs.get()}")
}
"""
        )

        // when
        val output = run("help")

        // then
        output shouldContain "Native: io.qalipsis.runtime.Qalipsis my-scenarios [-Xmx12g] [-march=compatibility]"
    }

    @Test
    @EnabledOnOs(OS.LINUX, OS.MAC, disabledReason = "Requires Docker with Linux containers")
    fun `should compile in a container with the options of the local compilation`() {
        // given
        writeProject(
            """
// The libraries of QALIPSIS are not required by the program, and would make its compilation longer.
afterEvaluate { configurations.configureEach { dependencies.removeIf { it.group == "io.qalipsis" } } }
tasks.configureEach { if (name == "kspKotlin") enabled = false }
dependencies { runtimeOnly("org.slf4j:slf4j-api:2.0.17") }

application { mainClass.set("Hello") }

graalvmNative.binaries.named("main") {
    quickBuild.set(true)
    buildArgs.add("-H:+UnlockExperimentalVMOptions")
    systemProperties.put("quoted", "a \"quoted\" value")
    configurationFileDirectories.from("my-metadata")
}
"""
        )
        projectFolder.resolve("gradle.properties").writeText("qalipsis.native.memory=4g")
        // The resource is only embedded into the executable when the metadata are used.
        projectFolder.resolve("my-metadata").createDirectories().resolve("reachability-metadata.json")
            .writeText("""{ "resources": [ { "glob": "greeting.txt" } ] }""")
        projectFolder.resolve("src/main/resources").createDirectories().resolve("greeting.txt").writeText("Hello from the resource")
        projectFolder.resolve("src/main/java").createDirectories().resolve("Hello.java").writeText(
            """
public class Hello {
    public static void main(String[] arguments) throws Exception {
        try (var greeting = Hello.class.getClassLoader().getResourceAsStream(arguments[0])) {
            System.out.println(new String(greeting.readAllBytes()) + " on " + System.getProperty("os.name"));
        }
    }
}
"""
        )

        // when
        run("nativeCompileInContainer")

        // then
        val inputs = projectFolder.resolve("build/tmp/nativeCompileInContainer/inputs")
        val arguments = inputs.resolve("native-image.args").readLines()
        arguments.single { "slf4j-api-2.0.17.jar" in it } shouldContain "/inputs/classpath/"
        arguments shouldContainAll listOf("\"-J-Xmx4g\"", "\"-Ob\"", "\"-march=compatibility\"")
        arguments.joinToString() shouldNotContain projectFolder.toString()

        val process = ProcessBuilder(
            "docker", "run", "--rm", "-v", "${projectFolder.toRealPath()}/build/native/nativeCompileInContainer:/app:ro",
            "ubuntu:24.04", "/app/my-scenarios", "greeting.txt"
        ).redirectError(ProcessBuilder.Redirect.INHERIT).start()
        process.inputStream.reader().readText().trim() shouldBe "Hello from the resource on Linux"
    }

    private fun writeProject(configuration: String) {
        projectFolder.resolve("settings.gradle.kts").writeText("rootProject.name = \"my-scenarios\"")
        projectFolder.resolve("build.gradle.kts").writeText("plugins {\n    id(\"io.qalipsis.bootstrap\")\n}\n$configuration")
    }

    private fun run(vararg arguments: String): String = GradleRunner.create()
        .withProjectDir(projectFolder.toFile())
        .forwardOutput()
        .withPluginClasspath()
        .withArguments(*arguments, "--stacktrace")
        .build()
        .output
}
