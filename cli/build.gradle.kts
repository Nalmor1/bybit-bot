plugins {
    kotlin("jvm")
    application
    id("com.gradleup.shadow") version "8.3.11"
}
kotlin { jvmToolchain(17) }

dependencies {
    implementation(project(":core-model"))
    implementation(project(":exchange-bybit"))
    implementation(project(":data"))
    implementation(project(":backtest"))
}

application { mainClass.set("bot.cli.MainKt") }

tasks.shadowJar {
    archiveFileName.set("bot-cli.jar")
}
