// Pure Kotlin/JVM: the app's rules (split and tax maths, save/delete checks, receipt dates, Gemini parsing).
// No Android dependencies, so `./gradlew :core:test` runs in seconds.
plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// Bytecode for Java 17 (same as the app), built with whatever JDK runs Gradle (21 locally and in CI).
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")

    testImplementation(kotlin("test"))
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
}

// Gemini evaluation: real API calls on made-up receipts (eval/receipts). Not part of `test`; needs GEMINI_API_KEY.
val eval = sourceSets.create("eval") {
    compileClasspath += sourceSets.main.get().output + configurations.runtimeClasspath.get()
    runtimeClasspath += output + compileClasspath
}
tasks.register<JavaExec>("evalGemini") {
    group = "verification"
    description = "Reads the made-up receipts in eval/receipts with the real Gemini API and compares the answers."
    classpath = eval.runtimeClasspath
    mainClass.set("GeminiEvalKt")
    workingDir = rootDir
}
