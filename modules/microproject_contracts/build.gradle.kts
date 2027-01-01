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

val pit = tasks.register<JavaExec>("runContractPit") {
    val catalogue = providers.fileContents(layout.projectDirectory.file("mutations.tsv")).asText.get()
        .lineSequence().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }.toList()
    val production = fileTree("src/main/java").matching { include("**/*.java") }.files.map {
        it.relativeTo(file("src/main/java")).invariantSeparatorsPath.removeSuffix(".java").replace('/', '.')
    }
    require(catalogue.map { it.first() }.sorted() == production.sorted()) {
        "List each contract source exactly once in mutations.tsv"
    }
    catalogue.forEach { row ->
        require(row.size == 3 && row.none { it.isBlank() } && (row[1] == "-") != (row[2] == "-")) {
            "Specify a test or exclusion reason for ${row.first()}"
        }
    }
    val targets = catalogue.filter { it[1] != "-" }
    require(targets.isNotEmpty()) { "No mutation targets" }
    targets.forEach { require(file("src/test/java/" + it[1].replace('.', '/') + ".java").isFile) }
    val report = layout.buildDirectory.dir("reports/pit").get().asFile
    doFirst {
        listOf("mutations.xml", "summary.md", "details.json").forEach {
            val previous = report.resolve(it)
            check(!previous.exists() || previous.delete()) { "Cannot clear $previous" }
        }
    }

    group = "verification"
    description = "Mutate immutable contract values using deterministic Jupiter examples."
    dependsOn(tasks.testClasses)
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(25)) })
    classpath = sourceSets.test.get().runtimeClasspath + mutationTools
    mainClass.set("org.pitest.mutationtest.commandline.MutationCoverageReport")
    args("--targetClasses", targets.joinToString(",") { it[0] },
        "--targetTests", targets.map { it[1] }.distinct().joinToString(","),
        "--sourceDirs", file("src/main/java").absolutePath,
        "--reportDir", layout.buildDirectory.dir("reports/pit").get().asFile.absolutePath,
        "--outputFormats", "HTML,XML", "--threads", "2", "--failWhenNoMutations", "true")
}

tasks.register<Exec>("mutationTest") {
    group = "verification"
    description = "Verify and summarize selected contract mutations."
    dependsOn(pit)
    commandLine(if (System.getProperty("os.name").startsWith("Windows")) "python" else "python3",
        rootProject.file("scripts/mutation_summary.py"))
}
