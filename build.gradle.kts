import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("jvm") version "2.1.20"
    id("org.jetbrains.compose") version "1.7.3"
    id("org.jetbrains.kotlin.plugin.compose") version "2.1.20"
}

group = "com.app"
version = "0.0.2"

java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_21)
    }
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation("org.jetbrains.jewel:jewel-int-ui-standalone-243:0.27.0")

    // Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.1")

    // JDBC Drivers
    implementation("com.mysql:mysql-connector-j:9.2.0")
    implementation("org.mariadb.jdbc:mariadb-java-client:3.5.2")
    implementation("org.postgresql:postgresql:42.7.5")
    implementation("org.xerial:sqlite-jdbc:3.49.1.0")

    // SSH Tunneling (modern JSch fork supporting Ed25519 & RSA-SHA2)
    implementation("com.github.mwiede:jsch:0.2.23")

    // Connection Pooling & Logging
    implementation("com.zaxxer:HikariCP:6.2.1")
    implementation("org.slf4j:slf4j-simple:2.0.17")

    // Testing
    testImplementation(kotlin("test"))
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.1")
}

tasks.test {
    useJUnitPlatform()
}

compose.desktop {
    application {
        mainClass = "com.app.MainKt"

        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Exe, TargetFormat.Deb)
            packageName = "HaroDB"
            packageVersion = "1.0.0" // jpackage requires MAJOR > 0
            description = "Native Desktop Database Client with Cross-Connection Copy & SSH Tunneling"
            vendor = "HaroDB"

            modules("java.sql", "java.naming", "java.security.jgss", "jdk.crypto.ec")

            windows {
                menuGroup = "HaroDB"
                upgradeUuid = "9f4f2b8a-3b14-4d3e-8d12-71c8c5e3a101"
            }
        }
    }
}
