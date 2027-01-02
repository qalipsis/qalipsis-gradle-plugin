package io.qalipsis.gradle.bootstrap.tasks

import java.io.File
import java.nio.file.Files
import javax.inject.Inject
import org.graalvm.buildtools.gradle.dsl.NativeImageOptions
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileCollection
import org.gradle.api.file.FileSystemOperations
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations
import org.gradle.work.DisableCachingByDefault

/**
 * Compiles the project as a native executable for Linux in a container of GraalVM, which only requires Docker on the machine.
 *
 * The options are the ones of the local compilation: the files they refer to are copied into the folder mounted in the
 * container, and the arguments of the compiler refer to the copies.
 */
@DisableCachingByDefault(because = "The executables are too large for the build cache")
abstract class NativeCompileInContainer @Inject constructor(
    private val execOperations: ExecOperations,
    private val fileSystemOperations: FileSystemOperations
) : DefaultTask() {

    /**
     * Options of the native compilation, whose values are declared as inputs by the properties below.
     */
    @get:Internal
    abstract val options: Property<NativeImageOptions>

    @get:Classpath
    val classpath: FileCollection
        get() = options.get().classpath

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    val metadataDirectories: FileCollection
        get() = options.get().configurationFileDirectories

    /**
     * Arguments of the compiler that do not refer to any file of the machine.
     */
    @get:Input
    val compilerArguments: List<String>
        get() = with(options.get()) {
            listOf("--no-fallback") +
                    (if (quickBuild.getOrElse(false)) listOf("-Ob") else emptyList()) +
                    listOf("-o", "$OUTPUT/${imageName.get()}") +
                    systemProperties.get().map { (name, value) -> "-D$name=$value" } +
                    jvmArgs.get().map { "-J$it" } +
                    buildArgs.get() +
                    mainClass.get()
        }

    /**
     * Docker image providing the command `native-image`.
     */
    @get:Input
    abstract val builderImage: Property<String>

    /**
     * Folder receiving the executable and its libraries.
     */
    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    init {
        group = "build"
        description = "Compiles a native executable for Linux in a container of GraalVM."
    }

    @TaskAction
    fun compile() {
        val output = outputDirectory.get().asFile
        val inputs = File(temporaryDir, "inputs")
        fileSystemOperations.delete { it.delete(inputs, output.listFiles().orEmpty()) }

        val classpathPaths = copy(classpath.files, inputs, "classpath")
        val metadataPaths = copy(metadataDirectories.files, inputs, "metadata")
        File(inputs, ARGUMENTS_FILE).writeText(arguments(classpathPaths, metadataPaths).joinToString("\n", transform = ::quote))

        execOperations.exec {
            it.commandLine(
                listOf("docker", "run", "--rm", "-v", "$inputs:$INPUTS:ro", "-v", "$output:$OUTPUT") +
                        ownerOf(output) + listOf(builderImage.get(), "@$INPUTS/$ARGUMENTS_FILE")
            )
        }
    }

    /**
     * Copies the existing [files] and returns their paths in the container. The names start with their position because
     * several files can have the same name.
     */
    private fun copy(files: Collection<File>, inputs: File, folder: String): Map<File, String> =
        files.filter(File::exists).withIndex().associate { (index, file) ->
            val name = "$index-${file.name}"
            fileSystemOperations.copy { copy ->
                copy.from(file)
                if (file.isDirectory) {
                    copy.into(File(inputs, "$folder/$name"))
                } else {
                    copy.into(File(inputs, folder))
                    copy.rename { name }
                }
            }
            file to "$INPUTS/$folder/$name"
        }

    private fun arguments(classpath: Map<File, String>, metadata: Map<File, String>): List<String> = buildList {
        // The libraries whose embedded metadata are replaced are identified by their path.
        addAll(options.get().excludeConfigArgs.get().map { argument ->
            classpath.entries.fold(argument) { result, (file, path) -> result.replace(file.absolutePath, path) }
        })
        add("-cp")
        add(classpath.values.joinToString(":"))
        if (metadata.isNotEmpty()) {
            add("-H:ConfigurationFileDirectories=${metadata.values.joinToString(",")}")
        }
        addAll(compilerArguments)
    }

    /**
     * Without the Docker virtual machine of the desktops, the files created by the container belong to its user.
     */
    private fun ownerOf(directory: File): List<String> =
        if (System.getProperty("os.name").startsWith("Linux")) {
            val attributes = Files.readAttributes(directory.toPath(), "unix:uid,gid")
            listOf("--user", "${attributes["uid"]}:${attributes["gid"]}")
        } else {
            emptyList()
        }

    private fun quote(argument: String) = "\"${argument.replace("\\", "\\\\").replace("\"", "\\\"")}\""

    private companion object {

        const val ARGUMENTS_FILE = "native-image.args"

        const val INPUTS = "/inputs"

        const val OUTPUT = "/output"
    }
}
