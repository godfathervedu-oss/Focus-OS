plugins { id("org.jetbrains.kotlin.jvm") }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

// Dependency-free test harness (plain main()); run with: ./gradlew :guard-rules:runTests
tasks.register<JavaExec>("runTests") {
    group = "verification"
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("dev.focusos.guards.GuardTestsKt")
}
tasks.named("check") { dependsOn("runTests") }
