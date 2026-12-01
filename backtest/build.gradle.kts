plugins { kotlin("jvm") }
kotlin { jvmToolchain(17) }

dependencies {
    api(project(":core-model"))
    api(project(":data"))
    testImplementation(kotlin("test-junit5"))
    testRuntimeOnly("org.junit.jupiter:junit-jupiter-engine:5.11.3")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test { useJUnitPlatform() }
