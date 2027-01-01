// MIT License
// Copyright (c) 2026 microProject
dependencies {
    testImplementation(platform(libs.junit.bom))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.compileJava {
    options.compilerArgs.addAll(listOf("--limit-modules", "java.base"))
}

tasks.test {
    enabled = true
    useJUnitPlatform()
}
