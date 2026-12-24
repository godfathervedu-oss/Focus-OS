plugins { id("org.jetbrains.kotlin.jvm") }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
dependencies {
    implementation(project(":core"))
    implementation(project(":session-engine"))
    implementation(project(":guard-rules"))
}

// Same dependency-free harness as the other logic modules: ./gradlew :config:runTests
tasks.register<JavaExec>("runTests") {
    group = "verification"
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("dev.focusos.config.ConfigTestsKt")
}
tasks.named("check") { dependsOn("runTests") }
