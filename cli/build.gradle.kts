plugins {
    kotlin("jvm")
    application
    id("com.github.johnrengelman.shadow") version "8.1.1"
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
