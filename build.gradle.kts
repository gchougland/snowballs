import java.util.zip.ZipFile

plugins {
    `maven-publish`
    id("hytale-mod") version "0.+"
}

group = "com.hexvane"
version = "0.1.5"

repositories { mavenCentral() }

hytale { updateChannel = "pre-release" }

java {
    toolchain { languageVersion = JavaLanguageVersion.of(25) }
    withSourcesJar()
}

dependencies {
    compileOnly(libs.jetbrains.annotations)
    compileOnly(libs.jspecify)
    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test { useJUnitPlatform() }

tasks.processResources {
    val props = mapOf("plugin_version" to project.version.toString(),
        "server_version" to providers.gradleProperty("server_version").get())
    inputs.properties(props)
    filesMatching("manifest.json") { expand(props) }
}

val syncAssets = tasks.register<Copy>("syncAssets") {
    group = "hytale"
    description = "Copies assets edited in the game back into source after runServer stops."
    from(layout.buildDirectory.dir("resources/main"))
    into("src/main/resources")
    exclude("manifest.json")
    duplicatesStrategy = DuplicatesStrategy.INCLUDE
}

afterEvaluate {
    val server = tasks.named<JavaExec>("runServer").get()
    // The launcher ships an AOT file for its bundled JVM. Our Java 25 toolchain may differ.
    server.jvmArgs = server.jvmArgs.filter { it.isNotBlank() && !it.startsWith("-XX:AOTCache=") }
    server.finalizedBy(syncAssets)
    tasks.register<JavaExec>("runServerNoSync") {
        group = "hytale"
        description = "Runs the pre-release server without copying build assets into source on exit."
        dependsOn(tasks.classes)
        classpath = server.classpath
        mainClass = server.mainClass
        mainModule = server.mainModule
        modularity.inferModulePath = server.modularity.inferModulePath
        jvmArgs = server.jvmArgs.filter { it.isNotBlank() }
        workingDir = server.workingDir
        args = server.args
        systemProperties = server.systemProperties
        environment = server.environment
        standardInput = System.`in`
        isIgnoreExitValue = server.isIgnoreExitValue
        javaLauncher = server.javaLauncher
        enableAssertions = server.enableAssertions
    }
    tasks.register<JavaExec>("validateAssets") {
        group = "verification"
        description = "Loads Snowballs with the pre-release server, validates all assets, then exits."
        dependsOn(tasks.classes)
        classpath = server.classpath
        mainClass = server.mainClass
        javaLauncher = server.javaLauncher
        jvmArgs = server.jvmArgs.filter { it.isNotBlank() }
        workingDir = layout.buildDirectory.dir("asset-validation").get().asFile
        doFirst { workingDir.mkdirs() }
        args = server.args + listOf("--validate-assets", "--shutdown-after-validate", "--disable-sentry", "--disable-cpb-build")
    }
}

tasks.register("verifyReleaseJar") {
    group = "verification"
    dependsOn(tasks.jar)
    doLast {
        ZipFile(tasks.jar.get().archiveFile.get().asFile).use { zip ->
            check(zip.getEntry("manifest.json") != null)
            check(zip.entries().asSequence().none { it.name.startsWith("com/hypixel/") || it.name.endsWith(".jar") }) {
                "The mod must not bundle Hytale server classes or nested dependency jars."
            }
        }
    }
}
tasks.check { dependsOn("verifyReleaseJar") }
