import java.util.zip.ZipFile

plugins {
    alias(libs.plugins.hytale.mod)
    alias(libs.plugins.shadow)
}

group = "com.hexvane"
version = "0.1.5"

repositories { mavenCentral() }

// Libraries bundled into the release jar. Kept apart from `implementation`, which the Hytale plugin also
// uses for the server jar itself, so only these are shaded.
val shade: Configuration by configurations.creating
configurations.implementation { extendsFrom(shade) }

hytale {
    updateChannel = "pre-release"
    // hytale-mod 0.8.1 requires HytaleServer.aot or HytaleServer.aot.config in the server folder, but the
    // 0.8 pre-release no longer ships either and configuration fails. The plugin uses that folder only
    // for the AOT lookup, so pin the real server jar and point the lookup at a placeholder. runServer
    // drops the resulting -XX:AOTCache flag (see afterEvaluate below).
    val installedServer = serverDir.get().asFile
    if (listOf("HytaleServer.aot", "HytaleServer.aot.config").none { installedServer.resolve(it).exists() }) {
        serverJar = installedServer.resolve("HytaleServer.jar")
        val placeholder = layout.buildDirectory.dir("aot-placeholder").get().asFile
        placeholder.mkdirs()
        placeholder.resolve("HytaleServer.aot.config").createNewFile()
        serverDir = placeholder
    }
}

java {
    toolchain { languageVersion = JavaLanguageVersion.of(25) }
    withSourcesJar()
}

dependencies {
    // Shared storage for networks running several servers. Bundled and relocated into the release jar.
    shade(libs.jedis) {
        exclude(group = "com.google.code.gson") // the server already provides Gson
    }
    shade(libs.postgresql) {
        exclude(group = "org.checkerframework") // compile-time annotations only
    }
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.embedded.postgres)
    testRuntimeOnly(libs.junit.launcher)
}

tasks.withType<JavaCompile>().configureEach {
    options.compilerArgs.addAll(listOf("-Xlint:deprecation,removal", "-Werror"))
}

tasks.test {
    useJUnitPlatform()
    // HytaleLogger requires its log manager before any logging, as the server sets at startup.
    systemProperty("java.util.logging.manager", "com.hypixel.hytale.logger.backend.HytaleLogManager")
}

tasks.processResources {
    val props = mapOf(
        "plugin_version" to project.version.toString(),
        "server_version" to providers.gradleProperty("server_version").get(),
    )
    inputs.properties(props)
    filesMatching("manifest.json") { expand(props) }
}

// The release jar carries the database drivers under our own package, so another plugin bundling a
// different version of the same library can never clash with them.
val relocations = mapOf(
    "org.postgresql" to "postgresql",
    "redis.clients" to "redis",
    "org.apache.commons.pool2" to "pool2",
    "org.slf4j" to "slf4j",
    "org.json" to "json",
)
tasks.jar { archiveClassifier = "plain" }
tasks.shadowJar {
    archiveClassifier = ""
    configurations = listOf(shade)
    relocations.forEach { (from, to) -> relocate(from, "com.hexvane.snowballs.lib.$to") }
    mergeServiceFiles()
    exclude("META-INF/maven/**", "META-INF/versions/*/module-info.class", "module-info.class")
}
tasks.assemble { dependsOn(tasks.shadowJar) }

val verifyReleaseJar = tasks.register("verifyReleaseJar") {
    group = "verification"
    description = "Checks the release jar bundles no server classes and only relocated libraries."
    val jar = tasks.shadowJar.flatMap { it.archiveFile }
    inputs.file(jar)
    doLast {
        val forbidden = relocations.keys.map { it.replace('.', '/') + "/" } + listOf("com/google/gson/", "com/hypixel/")
        ZipFile(jar.get().asFile).use { zip ->
            check(zip.getEntry("manifest.json") != null) { "The release jar has no manifest.json." }
            val stray = zip.entries().asSequence().map { it.name }
                .firstOrNull { name -> name.endsWith(".jar") || forbidden.any { name.startsWith(it) } }
            check(stray == null) { "The release jar must not contain $stray: bundle only relocated libraries." }
        }
    }
}
tasks.check { dependsOn(verifyReleaseJar) }

val syncAssets = tasks.register<Copy>("syncAssets") {
    group = "hytale"
    description = "Copies assets edited in game back into source after runServer stops."
    from(layout.buildDirectory.dir("resources/main"))
    into("src/main/resources")
    exclude("manifest.json")
    duplicatesStrategy = DuplicatesStrategy.INCLUDE
}

afterEvaluate {
    val server = tasks.named<JavaExec>("runServer").get()
    // The launcher ships an AOT file for its bundled JVM, which our Java 25 toolchain may not match.
    server.jvmArgs = server.jvmArgs.filter { it.isNotBlank() && !it.startsWith("-XX:AOTCache=") }
    server.finalizedBy(syncAssets)
    tasks.register<JavaExec>("runServerNoSync") {
        group = "hytale"
        description = "Runs the server without copying build assets into source on exit."
        dependsOn(tasks.classes)
        classpath = server.classpath
        mainClass = server.mainClass
        mainModule = server.mainModule
        modularity.inferModulePath = server.modularity.inferModulePath
        jvmArgs = server.jvmArgs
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
        description = "Loads Snowballs with the installed server, validates all assets, then exits."
        dependsOn(tasks.classes)
        classpath = server.classpath
        mainClass = server.mainClass
        javaLauncher = server.javaLauncher
        jvmArgs = server.jvmArgs
        workingDir = layout.buildDirectory.dir("asset-validation").get().asFile
        doFirst { workingDir.mkdirs() }
        args = server.args + listOf("--validate-assets", "--shutdown-after-validate", "--disable-sentry", "--disable-cpb-build")
    }
}
