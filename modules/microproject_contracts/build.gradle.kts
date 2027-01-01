// MIT License
// Copyright (c) 2026 microProject
plugins {
    `java-library`
    jacoco
}

val mutationTools = configurations.create("mutationTools") {
    isCanBeConsumed = false
}

dependencies {
    testImplementation(platform(libs.junit.bom))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testImplementation("net.jqwik:jqwik-api:1.10.2")
    testRuntimeOnly("net.jqwik:jqwik-engine:1.10.2")
    testImplementation("org.assertj:assertj-core:3.27.7")
    testImplementation("com.tngtech.archunit:archunit:1.5.1")
    mutationTools("org.pitest:pitest-command-line:1.31.1")
    mutationTools("org.pitest:pitest-junit5-plugin:1.2.3")
}

tasks.compileJava {
    options.compilerArgs.addAll(listOf("--limit-modules", "java.base"))
}

jacoco { toolVersion = "0.8.16" }
tasks.test {
    enabled = true
    useJUnitPlatform()
    systemProperty("jqwik.database", layout.buildDirectory.file("jqwik-db").get().asFile.absolutePath)
}

tasks.jacocoTestReport {
    dependsOn(tasks.test)
    reports {
        xml.required.set(true)
        html.required.set(true)
    }
}

tasks.register<JavaExec>("mutationTest") {
    group = "verification"
    description = "Mutate immutable contract values using deterministic Jupiter examples."
    dependsOn(tasks.testClasses)
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(25)) })
    classpath = sourceSets.test.get().runtimeClasspath + mutationTools
    mainClass.set("org.pitest.mutationtest.commandline.MutationCoverageReport")
    args("--targetClasses", "com.microproject.model.gantt.GanttDrawing,com.microproject.ui.view.spreadsheet.command.TaskCommandResult",
        "--targetTests", "com.microproject.contracts.ValueContractTest",
        "--sourceDirs", file("src/main/java").absolutePath,
        "--reportDir", layout.buildDirectory.dir("reports/pit").get().asFile.absolutePath,
        "--outputFormats", "HTML,XML", "--threads", "2", "--failWhenNoMutations", "true")
}
