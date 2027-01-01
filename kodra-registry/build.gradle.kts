import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    application
}

java {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_11)
    }
}

application {
    applicationName = "kodra-registry"
    mainClass.set("com.kodra.registry.MainKt")
}

dependencies {
    implementation(project(":kodra-core"))
    testImplementation(libs.junit)
}
