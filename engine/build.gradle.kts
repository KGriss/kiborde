plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    testImplementation(libs.junit)
    testImplementation(libs.kotlin.test)
}

tasks.test {
    // The quality benchmark (tagged via system property) can be heavy; keep the default run fast.
    maxHeapSize = "2g"
    testLogging { events("failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}

// Quality benchmark (not part of `test`), writes engine/BENCHMARK.md: ./gradlew :engine:benchmark [-Pargs="--limit 1000 --modes fr"]
tasks.register<JavaExec>("benchmark") {
    group = "verification"
    description = "Runs the French correction/prediction quality benchmark (see engine/BENCHMARK.md)."
    dependsOn("testClasses")
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("dev.kiborde.engine.benchmark.BenchmarkMainKt")
    workingDir = projectDir
    maxHeapSize = "3g"
    args = (project.findProperty("args") as String?)?.split(" ")?.filter { it.isNotBlank() } ?: emptyList()
}
