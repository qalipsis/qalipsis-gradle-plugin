package io.qalipsis.gradle.bootstrap.tasks

import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.JavaExec
import org.gradle.api.tasks.OutputFile

/**
 * Loads and verifies the scenarios of the project, declarative (YAML and JSON files in `src/main/resources/scenarios`)
 * and compiled, without running any campaign. The build fails when a scenario is not valid, and QALIPSIS prints
 * the location of the error in its file.
 */
abstract class ValidateQalipsisScenarios : JavaExec() {

    /**
     * File written when all the scenarios are valid, which keeps the task up-to-date until the classpath changes.
     */
    @get:OutputFile
    abstract val marker: RegularFileProperty

    init {
        group = "verification"
        description = "Verifies the QALIPSIS scenarios of the project without running them."
        mainClass.set(QALIPSIS_MAIN_CLASS)
        args("--validate")
        marker.convention(project.layout.buildDirectory.file("qalipsis/scenarios-validated"))
        doLast { marker.get().asFile.writeText("The scenarios are valid.\n") }
    }
}
