plugins { id("org.jetbrains.kotlin.jvm") }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

// Dependency-free test harness (plain main()); run with: ./gradlew :usage-monitor:runTests
tasks.register<JavaExec>("runTests") {
    group = "verification"
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("dev.focusos.usage.UsageTestsKt")
}
tasks.named("check") { dependsOn("runTests") }
