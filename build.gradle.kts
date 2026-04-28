import org.gradle.nativeplatform.platform.internal.DefaultNativePlatform

plugins {
    java
    `maven-publish`
}

group = "com.pganalyze"
version = "5.2.0"

// ─── Platform detection ────────────────────────────────────────────────────
val os   = DefaultNativePlatform.getCurrentOperatingSystem()
val arch = DefaultNativePlatform.getCurrentArchitecture()

val archName = arch.name.replace("-", "_") // "x86-64" → "x86_64"

val platformDir: String = when {
    os.isLinux   && (archName.contains("x86_64") || archName.contains("amd64"))  -> "linux-x86_64"
    os.isLinux   && archName.contains("aarch64") -> "linux-aarch64"
    os.isMacOsX  && archName.contains("aarch64") -> "macos-aarch64"
    os.isMacOsX                                  -> "macos-x86_64"
    os.isWindows                                 -> "windows-x86_64"
    else -> throw GradleException("Unsupported platform: ${os.name} / ${arch.name}")
}

val libName: String = when {
    os.isWindows -> "pg_query_java.dll"
    os.isMacOsX  -> "libpg_query_java.dylib"
    else         -> "libpg_query_java.so"
}

// ─── Directories ───────────────────────────────────────────────────────────
val libpgQueryDir  = rootDir.resolve("libpg_query")
val nativeOutDir   = layout.buildDirectory.dir("native").get().asFile
// Output native libs to the build directory; they are added as a generated resource below.
val nativeResDir   = layout.buildDirectory.dir("native-resources/native/$platformDir").get().asFile

// ─── JDK include directories ───────────────────────────────────────────────
fun findJdkInclude(): String {
    // Prefer JAVA_HOME, then walk /usr/lib/jvm for the newest JDK
    val javaHome = System.getenv("JAVA_HOME")
        ?: System.getProperty("java.home")?.let {
            // java.home may point to jre/ inside the JDK
            File(it).let { f -> if (f.resolve("include/jni.h").exists()) it else f.parent }
        }
    if (javaHome != null && File(javaHome).resolve("include/jni.h").exists()) {
        return javaHome
    }
    // Fallback: scan /usr/lib/jvm
    val jvmRoot = File("/usr/lib/jvm")
    if (jvmRoot.exists()) {
        val best = jvmRoot.listFiles()
            ?.filter { it.resolve("include/jni.h").exists() }
            ?.maxByOrNull { it.name }
        if (best != null) return best.absolutePath
    }
    throw GradleException("Cannot locate JDK include directory. Set JAVA_HOME.")
}

// ─── Task: build libpg_query.a ─────────────────────────────────────────────
val buildLibpgQuery = tasks.register<Exec>("buildLibpgQuery") {
    description = "Compile libpg_query into a static library"
    group = "native"
    onlyIf { !libpgQueryDir.resolve("libpg_query.a").exists() }
    workingDir = libpgQueryDir
    // Use all available CPUs; fall back to 4
    val cpus = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
    commandLine("make", "-j$cpus")
}

// ─── Task: generate JNI header from compiled class files ───────────────────
// Runs javac -h against the already-compiled .class files so that the C
// function signatures are always in sync with the Java native declarations.
// If you add/rename a native method in PgQuery.java, this task regenerates
// the header and the subsequent compileNative step will fail fast on mismatch.
val compileJava by tasks.getting(JavaCompile::class)

val generateJniHeader = tasks.register<Exec>("generateJniHeader") {
    description = "Generate JNI C header from PgQuery.java source"
    group = "native"
    dependsOn(compileJava)
    val headerDir  = nativeOutDir.resolve("include")
    val classesDir = compileJava.destinationDirectory.get().asFile
    // Use the JDK javac that matches the toolchain so it can handle the source.
    val jdkHome    = findJdkInclude()
    val javacBin   = File(jdkHome).resolve("bin/javac").takeIf { it.exists() }
        ?: File("/usr/bin/javac")
    // Output .class files to a throwaway directory so the toolchain-compiled
    // classes (Java 11 bytecode) in classesDir are not overwritten.
    val throwawayDir = nativeOutDir.resolve("javac-throwaway")
    doFirst {
        headerDir.mkdirs()
        throwawayDir.mkdirs()
    }
    commandLine(
        javacBin.absolutePath,
        "-h", headerDir.absolutePath,
        "-classpath", classesDir.absolutePath,
        "-d", throwawayDir.absolutePath,
        rootDir.resolve("src/main/java/com/pganalyze/pg_query/PgQuery.java").absolutePath
    )
    inputs.file(rootDir.resolve("src/main/java/com/pganalyze/pg_query/PgQuery.java"))
    outputs.dir(headerDir)
}

// ─── Task: compile JNI shared library ──────────────────────────────────────
val compileNative = tasks.register<Exec>("compileNative") {
    description = "Compile pg_query_jni.c into $libName"
    group = "native"
    dependsOn(buildLibpgQuery, generateJniHeader)
    doFirst { nativeResDir.mkdirs() }

    val jdkHome   = findJdkInclude()
    val outLib    = nativeResDir.resolve(libName)
    val srcFile   = rootDir.resolve("src/main/c/pg_query_jni.c")
    val headerDir = nativeOutDir.resolve("include")

    val cmd: MutableList<String> = mutableListOf(
        "gcc",
        "-fPIC", "-O2", "-std=gnu11",
        "-I${libpgQueryDir.absolutePath}",
        "-I${headerDir.absolutePath}",   // generated header — catch sig mismatches
        "-I$jdkHome/include",
        "-I$jdkHome/include/linux",
        "-shared",
        "-o", outLib.absolutePath,
        srcFile.absolutePath,
        "${libpgQueryDir.absolutePath}/libpg_query.a",
        "-lpthread"
    )
    commandLine(cmd)

    inputs.file(srcFile)
    inputs.files(generateJniHeader.get().outputs.files)
    inputs.file(libpgQueryDir.resolve("libpg_query.a"))
    outputs.file(outLib)
}

// ─── Wire native build into processResources and sourcesJar ───────────────
tasks.processResources {
    dependsOn(compileNative)
}

tasks.withType<Jar>().configureEach {
    dependsOn(compileNative)
}

// ─── Java configuration ────────────────────────────────────────────────────
java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(11)
    }
    withSourcesJar()
}

sourceSets.main {
    resources.srcDirs(
        "src/main/resources",
        // Generated native libraries live outside src/ to avoid duplicate-entry errors
        layout.buildDirectory.dir("native-resources").get().asFile
    )
}

repositories {
    mavenCentral()
}

val junitVersion = "5.11.0"

dependencies {
    testImplementation("org.junit.jupiter:junit-jupiter:$junitVersion")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
    testLogging {
        events("passed", "skipped", "failed")
        showStandardStreams = true
    }
}

// ─── Publishing ────────────────────────────────────────────────────────────
publishing {
    publications {
        create<MavenPublication>("maven") {
            from(components["java"])
            groupId    = "com.pganalyze"
            artifactId = "pg_query_java"
            version    = project.version.toString()
        }
    }
    repositories {
        mavenLocal()
    }
}
