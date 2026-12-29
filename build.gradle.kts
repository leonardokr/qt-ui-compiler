plugins {
    id("java")
    id("org.jetbrains.kotlin.jvm") version "2.3.21"
    id("org.jetbrains.intellij.platform") version "2.20.1"
}

group = "com.ziondev"
version = findProperty("pluginVersion")?.toString() ?: "0.0.0-dev"

val envFile = file(".env")
if (envFile.exists()) {
    envFile.readLines().forEach { line ->
        val parts = line.split("=", limit = 2)
        if (parts.size == 2) {
            val key = parts[0].trim()
            val value = parts[1].trim()
            if (key.isNotEmpty()) {
                System.setProperty(key, value)
            }
        }
    }
}

fun getEnvOrProperty(key: String): String? = System.getenv(key) ?: System.getProperty(key)

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

dependencies {
    testImplementation("org.junit.jupiter:junit-jupiter:5.10.0")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testImplementation("org.assertj:assertj-core:3.24.2")
    testImplementation("io.mockk:mockk:1.13.8")

    intellijPlatform {
        // Compile against the oldest supported IDE to preserve binary compatibility.
        intellijIdeaCommunity("2024.2")
    }
}

intellijPlatform {
    pluginConfiguration {
        ideaVersion {
            sinceBuild.set("242")
            untilBuild.set("263.*")
        }
    }

    signing {
        certificateChain.set(getEnvOrProperty("CERTIFICATE_CHAIN"))
        privateKey.set(getEnvOrProperty("PRIVATE_KEY"))
        password.set(getEnvOrProperty("PRIVATE_KEY_PASSWORD"))
    }

    publishing {
        token.set(getEnvOrProperty("PUBLISH_TOKEN"))
    }

    pluginVerification {
        useBundledRuntime.set(true)
        ides {
            current()
            create("IU", "2026.3.0.1")
        }
    }
}

kotlin {
    jvmToolchain(21)
    compilerOptions {
        // IntelliJ 2024.2 bundles Kotlin stdlib 1.9.24.
        languageVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_1_9)
        apiVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_1_9)
    }
}

tasks {
    test {
        useJUnitPlatform()
        inputs.property("uicExecutable", providers.environmentVariable("QT_UI_COMPILER_UIC").orElse(""))
    }
}
