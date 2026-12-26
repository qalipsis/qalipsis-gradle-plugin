package io.qalipsis.gradle.bootstrap.tasks

import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.JavaExec
import org.gradle.api.tasks.OutputFile

/**
 * Writes the JSON Schema of the declarative scenarios, for the steps of the QALIPSIS plugins of the project, into
 * [schema]. IDEs use it to complete and verify the YAML and JSON scenarios that reference it, for example with the
 * first line `# yaml-language-server: $schema=../../../../build/qalipsis/scenario-schema.json` in
 * `src/main/resources/scenarios`.
 */
abstract class GenerateQalipsisScenarioSchema : JavaExec() {

    @get:OutputFile
    abstract val schema: RegularFileProperty

    init {
        group = "qalipsis"
        description = "Writes the JSON Schema of the declarative QALIPSIS scenarios for the plugins of the project."
        mainClass.set(QALIPSIS_MAIN_CLASS)
        schema.convention(project.layout.buildDirectory.file(DEFAULT_SCHEMA_PATH))
        argumentProviders.add { listOf("--scenario-schema", schema.get().asFile.absolutePath) }
    }

    internal companion object {

        /**
         * Path of the schema in the build directory, referenced by the scenarios of the projects.
         */
        const val DEFAULT_SCHEMA_PATH = "qalipsis/scenario-schema.json"
    }
}
