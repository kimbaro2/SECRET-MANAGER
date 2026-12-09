plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(ktorLibs.plugins.ktor)
    alias(libs.plugins.kotlin.serialization)
}

group = "kr.co"
version = "1.0.0-SNAPSHOT"

application {
    mainClass = "kr.co.MainKt"
    applicationDefaultJvmArgs = listOf(
        "-Xms256m",
        "-Xmx256m",
        "-XX:+UseG1GC",
        "-XX:MaxMetaspaceSize=128m",
        "-XX:MaxDirectMemorySize=64m",
        "-XX:-HeapDumpOnOutOfMemoryError",
    )
}

kotlin {
    jvmToolchain(21)
}
dependencies {
    implementation(ktorLibs.serialization.kotlinx.json)
    implementation(ktorLibs.server.auth)
    implementation(ktorLibs.server.auth.jwt)
    implementation(ktorLibs.server.cio)
    implementation(ktorLibs.server.contentNegotiation)
    implementation("org.bouncycastle:bcpkix-jdk18on:1.86")
    implementation("org.yaml:snakeyaml:2.4")
    implementation(ktorLibs.server.core)
    implementation(ktorLibs.server.swagger)
    implementation(libs.logback.classic)

    testImplementation(kotlin("test"))
    testImplementation(ktorLibs.server.testHost)
}
