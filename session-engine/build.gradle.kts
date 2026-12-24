plugins { id("org.jetbrains.kotlin.jvm") }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
dependencies { implementation(project(":core")) }

// Dependency-free test harness (plain main()); run with: ./gradlew :session-engine:runTests
tasks.register<JavaExec>("runTests") {
    group = "verification"
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("dev.focusos.session.SessionEngineTestsKt")
}
tasks.named("check") { dependsOn("runTests") }
