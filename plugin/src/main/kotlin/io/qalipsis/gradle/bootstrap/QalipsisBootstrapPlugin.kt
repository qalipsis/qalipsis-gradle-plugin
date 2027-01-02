package io.qalipsis.gradle.bootstrap

import com.google.devtools.ksp.gradle.KspAATask
import io.qalipsis.gradle.bootstrap.QalipsisBootstrapExtension.DeploymentMode
import io.qalipsis.gradle.bootstrap.tasks.NativeCompileInContainer
import io.qalipsis.gradle.bootstrap.tasks.RunQalipsis
import java.net.URI
import org.graalvm.buildtools.gradle.NativeImagePlugin
import org.graalvm.buildtools.gradle.dsl.GraalVMExtension
import org.gradle.api.JavaVersion
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.repositories.MavenArtifactRepository
import org.gradle.api.plugins.ApplicationPlugin
import org.gradle.api.plugins.JavaApplication
import org.gradle.api.tasks.application.CreateStartScripts
import org.gradle.api.tasks.bundling.Zip
import org.gradle.jvm.toolchain.JavaLanguageVersion
import org.jetbrains.kotlin.gradle.dsl.KaptExtensionConfig
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmExtension
import org.jetbrains.kotlin.gradle.internal.Kapt3GradleSubplugin
import org.jetbrains.kotlin.gradle.plugin.KotlinPluginWrapper

/**
 * Plugin to configure a QALIPSIS Gradle project with the default settings.
 */
internal class QalipsisBootstrapPlugin : Plugin<Project> {

    override fun apply(project: Project) {
        // The processors run in the JVM of Gradle, and the ones of Micronaut are compiled for Java 25.
        check(JavaVersion.current() >= JAVA_VERSION) {
            "Gradle has to run with Java ${JAVA_VERSION.majorVersion} or later to build a QALIPSIS project, but it runs with Java ${JavaVersion.current()}"
        }
        val extension = project.extensions.create("qalipsis", QalipsisBootstrapExtension::class.java)
        project.tasks.register("qalipsisRunAllScenarios", RunQalipsis::class.java)

        project.pluginManager.apply(KotlinPluginWrapper::class.java)
        val processing = AnnotationProcessing.of(project)
        processing.apply(project)
        project.pluginManager.apply(ApplicationPlugin::class.java)

        configureKotlin(project, processing)
        configureApplication(project)
        configureDistribution(project)
        configureNativeCompilation(project)

        project.dependencies.apply {
            add("implementation", "io.qalipsis:qalipsis-api-processors")
            add(processing.configuration, "io.qalipsis:qalipsis-api-processors")
            processing.micronautProcessor?.let { add(processing.configuration, it) }

            add("implementation", "io.qalipsis:qalipsis-runtime")
            project.afterEvaluate {
                when (extension.deployment.get()) {
                    DeploymentMode.HEAD -> {
                        project.logger.lifecycle("Configuring QALIPSIS as a head only")
                        add("implementation", "io.qalipsis:qalipsis-head")
                    }

                    DeploymentMode.FACTORY -> {
                        project.logger.lifecycle("Configuring QALIPSIS as a factory only")
                        add("implementation", "io.qalipsis:qalipsis-factory")
                    }

                    else -> {
                        add("implementation", "io.qalipsis:qalipsis-head")
                        add("implementation", "io.qalipsis:qalipsis-factory")
                    }
                }
            }

            // For testing we anyway need all the dependencies.
            add("testImplementation", "io.qalipsis:qalipsis-head")
            add("testImplementation", "io.qalipsis:qalipsis-factory")
        }

        // Configuration of elements depending on the configuration.
        project.afterEvaluate {
            // Add the maven central repository if not done yet.
            if (!project.repositories.contains(project.repositories.mavenCentral())) {
                project.repositories.add(project.repositories.mavenCentral())
            }
            // Add the Jitpack repository if not done yet.
            if (project.repositories.none { (it as? MavenArtifactRepository)?.url == URI("https://jitpack.io") }) {
                project.repositories.add(project.repositories.maven {
                    it.name = "jitpack"
                    it.setUrl("https://jitpack.io")
                })
            }
            addConfiguredRepositoriesAndPlatform(project, extension, processing)
        }
    }

    private fun addConfiguredRepositoriesAndPlatform(
        project: Project,
        extension: QalipsisBootstrapExtension,
        processing: AnnotationProcessing
    ) {
        val qalipsisVersion = extension.version.get()

        project.logger.lifecycle("Using QALIPSIS $qalipsisVersion")

        if (qalipsisVersion.lowercase().endsWith("-snapshot", ignoreCase = true)
            || qalipsisVersion.lowercase().endsWith("-dev", ignoreCase = true)
        ) {
            // When the version to use is a snapshot, the convenient repository is added.
            project.repositories.add(project.repositories.maven {
                it.name = "qalipsis-oss-snapshots"
                it.setUrl("https://maven.qalipsis.com/repository/oss-snapshots")
                it.content {
                    it.includeGroup("io.qalipsis")
                    it.includeGroup("io.qalipsis.plugin")
                    it.includeGroup("io.qalipsis.gradle")
                }
            })
        }

        project.dependencies.apply {
            add("implementation", platform("io.qalipsis:qalipsis-platform:${qalipsisVersion}"))
            add(processing.configuration, platform("io.qalipsis:qalipsis-platform:${qalipsisVersion}"))

            if (extension.plugins.isPresent) {
                extension.plugins.get().requiredPluginsDependency.forEach { pluginDependency ->
                    add("implementation", pluginDependency)
                }
            }
        }
    }

    private fun configureApplication(project: Project) {
        project.extensions.configure<JavaApplication>("application") {
            it.mainClass.set("io.qalipsis.runtime.Qalipsis")
        }
    }

    /**
     * Configures the compilation of the project as a native executable, with the GraalVM of the variable `GRAALVM_HOME` or
     * in a container.
     */
    private fun configureNativeCompilation(project: Project) {
        project.pluginManager.apply(NativeImagePlugin::class.java)
        val graalVm = project.extensions.getByType(GraalVMExtension::class.java)
        graalVm.toolchainDetection.set(false)
        // The tests of the scenarios are executed in the JVM.
        graalVm.testSupport.set(false)
        val memory = project.providers.gradleProperty(NATIVE_MEMORY_PROPERTY).orElse(DEFAULT_NATIVE_MEMORY)
        graalVm.binaries.named("main") { binary ->
            binary.jvmArgs.add(memory.map { "-Xmx$it" })
            // Executable on any CPU of the architecture, not only on the one of the build machine.
            binary.buildArgs.add("-march=compatibility")
        }

        project.tasks.register("nativeCompileInContainer", NativeCompileInContainer::class.java) { task ->
            task.options.set(graalVm.binaries.named("main"))
            task.builderImage.convention(NATIVE_BUILDER_IMAGE)
            task.outputDirectory.convention(project.layout.buildDirectory.dir("native/nativeCompileInContainer"))
        }
    }

    /**
     * Overwrites the default start scripts to use the one from the distribution and add default configuration files.
     */
    private fun configureDistribution(project: Project) {
        project.tasks.withType(CreateStartScripts::class.java).configureEach { startScripts ->
            startScripts.enabled = false
        }

        val createQalipsisStartScripts = project.tasks.register("createQalipsisStartScripts") {
            it.doLast {
                copyDistributionFile(project, source = "config/logback.xml", target = "config/logback.xml")
                copyDistributionFile(project, source = "config/qalipsis.yml", target = "config/qalipsis.yml")
                copyDistributionFile(
                    project,
                    source = "start-scripts/unix.template",
                    target = "scripts/${project.name}",
                    executable = true
                )
                copyDistributionFile(
                    project,
                    source = "start-scripts/windows.template",
                    target = "scripts/${project.name}.bat",
                    executable = true
                )
            }
        }

        project.afterEvaluate {
            val buildDir = project.layout.buildDirectory.get().asFile

            project.tasks.withType(Zip::class.java).filter { it.name.contains("dist", true) }.forEach { zipTask ->
                zipTask.dependsOn(createQalipsisStartScripts)
                // Include config files
                zipTask.from("$buildDir/config") {
                    it.into("${project.name}-${project.version}/config")
                }
            }
        }
    }

    private fun copyDistributionFile(project: Project, source: String, target: String, executable: Boolean = false) {
        val targetFile = project.layout.buildDirectory.file(target).get().asFile
        if (!targetFile.exists()) {
            targetFile.parentFile.mkdirs()
            targetFile.createNewFile()
        }
        if (executable) {
            targetFile.setExecutable(true)
        }

        this::class.java.getResourceAsStream("/distribution/$source")!!.use { resource ->
            resource.copyTo(targetFile.outputStream())
        }
    }

    private fun configureKotlin(project: Project, processing: AnnotationProcessing) {
        project.extensions.configure(KotlinJvmExtension::class.java) {
            it.jvmToolchain { toolchain ->
                toolchain.languageVersion.set(JavaLanguageVersion.of(JAVA_VERSION.majorVersion))
            }
            it.compilerOptions {
                freeCompilerArgs.add("-Xemit-jvm-type-annotations")
                javaParameters.set(true)
            }
        }
        if (processing == AnnotationProcessing.KAPT) {
            project.extensions.configure(KaptExtensionConfig::class.java) {
                it.correctErrorTypes = true
                it.mapDiagnosticLocations = true
            }
        }
    }

    /**
     * Tool processing the annotations of the scenarios at compile time.
     *
     * @property configuration name of the configuration of the processors
     * @property micronautProcessor processor of Micronaut for the beans declared in the project, when not provided by
     * the processors of QALIPSIS
     */
    private enum class AnnotationProcessing(val configuration: String, val micronautProcessor: String?) {

        KSP("ksp", "io.micronaut:micronaut-inject-kotlin") {
            override fun apply(project: Project) {
                project.pluginManager.apply(KSP_PLUGIN_ID)
                // The processors of Micronaut keep a mutable state in static fields: sharing their class loader between the
                // modules compiled by the same daemon makes them generate erroneous beans.
                project.afterEvaluate {
                    project.tasks.withType(KspAATask::class.java).configureEach { task ->
                        task.kspConfig.cacheProcessorClassloader.set(false)
                    }
                }
            }
        },

        /**
         * Kept for one release to ease the migration of the projects, enabled with the Gradle property
         * [USE_KAPT_PROPERTY].
         */
        @Deprecated("KAPT is replaced by KSP and will be removed in the next release")
        KAPT("kapt", null) {
            override fun apply(project: Project) {
                project.logger.warn(
                    "QALIPSIS uses KAPT because of the property $USE_KAPT_PROPERTY: KAPT is deprecated and will no " +
                            "longer be supported in the next release, remove the property to use KSP."
                )
                project.pluginManager.apply(Kapt3GradleSubplugin::class.java)
            }
        };

        abstract fun apply(project: Project)

        companion object {

            @Suppress("DEPRECATION")
            fun of(project: Project) =
                if (project.providers.gradleProperty(USE_KAPT_PROPERTY).map(String::toBoolean).getOrElse(false)) {
                    KAPT
                } else {
                    KSP
                }
        }
    }

    private companion object {

        /**
         * Default version of Java as source and target.
         */
        val JAVA_VERSION = JavaVersion.VERSION_25

        const val KSP_PLUGIN_ID = "com.google.devtools.ksp"

        /**
         * Gradle property to keep processing the annotations with KAPT instead of KSP, for one release.
         */
        const val USE_KAPT_PROPERTY = "qalipsis.kapt"

        /**
         * Gradle property to set the maximal memory of the native compiler, such as `16g`.
         */
        const val NATIVE_MEMORY_PROPERTY = "qalipsis.native.memory"

        const val DEFAULT_NATIVE_MEMORY = "12g"

        const val NATIVE_BUILDER_IMAGE = "ghcr.io/graalvm/native-image-community:25"
    }
}
