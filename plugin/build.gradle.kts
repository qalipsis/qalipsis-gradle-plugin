import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    // Apply the Java Gradle plugin development plugin to add support for developing Gradle plugins
    `java-gradle-plugin`
    `java-test-fixtures`

    // Apply the Kotlin JVM plugin to add support for Kotlin.
    kotlin("jvm") version "2.4.10"
    publishing
    signing
    id("com.gradle.plugin-publish") version "2.2.1"
    id("com.gradleup.shadow") version "9.6.1"
}

group = "io.qalipsis.gradle"
version = rootProject.file("project.version").readText().trim()

repositories {
    // Use Maven Central for resolving dependencies.
    mavenCentral()
}


gradlePlugin {
    website.set("https://qalipsis.io")
    vcsUrl.set("https://github.com/qalipsis/qalipsis-gradle-plugin.git")

    plugins.create("bootstrap") {
        id = "io.qalipsis.bootstrap"
        displayName = "QALIPSIS Bootstrap Gradle Plugin"
        description = "Simplifies the creation of new QALIPSIS projects and integration into CI/CD pipelines"
        tags.set(
            listOf(
                "qalipsis",
                "qa",
                "test",
                "testing",
                "load",
                "load-test",
                "load-testing",
                "end-to-end-test",
                "end-to-end-testing",
                "performance",
                "performance-testing",
                "continuous-integration",
                "continuous-delivery",
                "ci",
                "cd",
            )
        )
        implementationClass = "io.qalipsis.gradle.bootstrap.QalipsisBootstrapPlugin"
    }
    plugins.create("cloud") {
        id = "io.qalipsis.cloud"
        displayName = "QALIPSIS Cloud Gradle Plugin"
        description = "Deploy and execute your QALIPSIS tests worldwide"
        tags.set(
            listOf(
                "qalipsis",
                "qa",
                "test",
                "testing",
                "load",
                "load-test",
                "load-testing",
                "end-to-end-test",
                "end-to-end-testing",
                "performance",
                "performance-testing",
                "continuous-integration",
                "continuous-delivery",
                "ci",
                "cd",
                "cloud",
            )
        )
        implementationClass = "io.qalipsis.gradle.cloud.QalipsisCloudPlugin"
    }
}

// Lowest version supported by the Gradle plugin of GraalVM. The plugin itself requires a later one, and tells it.
val target = JavaVersion.VERSION_17

java {
    sourceCompatibility = target
    targetCompatibility = target
}

val signingKeyId = "signing.keyId"
if (System.getProperty(signingKeyId) != null || System.getenv(signingKeyId) != null) {
    signing {
        publishing.publications.forEach { sign(it) }
    }
}

tasks {
    withType<KotlinCompile>().configureEach {
        compilerOptions {
            jvmTarget = JvmTarget.fromTarget(target.majorVersion)
            javaParameters = true
            // Keeps the plugin classes readable by the Kotlin embedded in the older supported versions of Gradle.
            languageVersion = KotlinVersion.KOTLIN_2_2
            apiVersion = KotlinVersion.KOTLIN_2_2
        }
    }

    val qalipsisVersion = project.property("qalipsisVersion") as String
    val replacedPropertiesInResources = mapOf(
        "project.version" to project.version,
        "qalipsis.version" to qalipsisVersion
    )
    withType<ProcessResources> {
        filter<org.apache.tools.ant.filters.ReplaceTokens>("tokens" to replacedPropertiesInResources)
    }

    named<com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar>("shadowJar") {
        mergeServiceFiles()
        archiveClassifier.set(null as String?)
    }

    jar.configure {
        archiveClassifier.set("default")
    }

}

dependencies {
    // Align versions of all Kotlin components
    implementation(platform("org.jetbrains.kotlin:kotlin-bom"))
    implementation(platform("com.squareup.okhttp3:okhttp-bom:4.10.0"))
    implementation("com.squareup.okhttp3:okhttp")
    implementation("com.squareup.okhttp3:logging-interceptor")
    implementation("com.squareup.okhttp3:okhttp-sse")
    implementation("com.squareup.okhttp3:okhttp-tls")
    implementation("com.squareup.okhttp3:okhttp-urlconnection")
    implementation(platform("com.fasterxml.jackson:jackson-bom:2.15.1"))
    implementation("com.fasterxml.jackson.datatype:jackson-datatype-jsr310")
    implementation("com.fasterxml.jackson.module:jackson-module-kotlin")

    // Use the Kotlin standard library.
    implementation("org.jetbrains.kotlin:kotlin-stdlib:2.4.10")
    implementation(platform("io.ktor:ktor-bom:3.1.1"))

    api("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.10")
    api("com.google.devtools.ksp:symbol-processing-gradle-plugin:2.3.16")
    api("org.graalvm.buildtools:native-gradle-plugin:1.1.21")

    // Use the Kotlin test library.
    testImplementation("org.apache.commons:commons-lang3:3.19.0")
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit")
    testImplementation("io.kotest:kotest-assertions-core:5.5.+")
    testImplementation("org.junit.jupiter:junit-jupiter-api:5.8.1")
    testImplementation("org.junit.jupiter:junit-jupiter-engine:5.9.2")
    testImplementation("org.junit.jupiter:junit-jupiter:5.9.2")
    testImplementation("org.mock-server:mockserver-junit-jupiter-no-dependencies:6.+")
    testImplementation("org.junit.platform:junit-platform-launcher:1.12.1")
    testImplementation("io.ktor:ktor-server-core")
    testImplementation("io.ktor:ktor-server-netty")
    testImplementation("io.ktor:ktor-server-sse")
    testImplementation("io.ktor:ktor-server-test-host")
    testImplementation("io.mockk:mockk:1.14.13")
    testImplementation("com.willowtreeapps.assertk:assertk-jvm:0.28.1")
    testImplementation(gradleTestKit())

    testFixturesImplementation(platform("io.ktor:ktor-bom:3.1.1"))
    testFixturesImplementation("io.ktor:ktor-server-core")
    testFixturesImplementation("io.ktor:ktor-server-netty")
    testFixturesImplementation("io.ktor:ktor-server-sse")
    testFixturesImplementation("io.ktor:ktor-server-test-host")
    testFixturesImplementation(gradleApi())

    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

// Add a source set for the functional test suite
val functionalTestSourceSet = sourceSets.create("functionalTest")

configurations["functionalTestImplementation"].extendsFrom(configurations["testImplementation"])

configurations.filter { it.name.contains("functional", true) }.forEach {
    project.logger.lifecycle("Configuration: ${it.name}: ${it.allDependencies.joinToString { "${it.group}:${it.name}:${it.version}" }}")
}

// Add a task to run the functional tests
val functionalTest = tasks.register<Test>("functionalTest") {
    group = "verification"
    testClassesDirs = functionalTestSourceSet.output.classesDirs
    classpath = functionalTestSourceSet.runtimeClasspath
    useJUnitPlatform()
}

tasks.withType(Test::class.java) {
    useJUnitPlatform()
}

gradlePlugin.testSourceSets(functionalTestSourceSet)

tasks.named<Task>("check") {
    // Run the functional tests as part of `check`
    dependsOn(functionalTest)
}

publishing {
    repositories {
        mavenLocal()
    }
}