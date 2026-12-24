dependencies {
    implementation(project(":microproject_contrib"))
    implementation(project(":microproject_core"))
    implementation(libs.mpxj) {
        // Only the org.mpxj.explorer desktop tool uses this, and the application never opens it.
        exclude(module = "jgoodies-binding")
    }
    implementation(libs.bundles.jaxb)
    implementation(libs.bundles.jackson3)
    implementation(libs.commons.lang3)
    implementation(libs.bundles.poi)
    // Route MPXJ/POI's Log4j API calls to the existing SLF4J backend instead
    // of emitting "could not find a logging provider" on packaged imports.
    implementation(libs.log4j.to.slf4j)
    testImplementation(project(mapOf("path" to ":microproject_core", "configuration" to "testSupportElements")))
    testImplementation(platform(libs.junit.bom))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.jupiter:junit-jupiter-engine")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    enabled = true
    useJUnitPlatform()
    systemProperty("java.awt.headless", "true")
    // Fixtures are read at runtime, so a fixture-only edit must rerun the tests.
    inputs.dir("testdata")
    inputs.dir(rootProject.file("samples"))
    // Regenerates testdata/persisted-classes.txt: .\gradlew.bat :microproject_exchange:test --tests "*PersistedClassInventoryTest" -Dmicroproject.updatePersistedClasses=true
    providers.systemProperty("microproject.updatePersistedClasses").orNull?.let { systemProperty("microproject.updatePersistedClasses", it) }
    // Force commons-logging to the JDK logger. Auto-discovery of log4j2 / logback
    // triggers a StackWalker recursion (StackOverflowError) on modern JDKs and breaks
    // Configuration.getInstance() (Digester config parse) -> .pod loading. See issue #154.
    systemProperty("org.apache.commons.logging.Log", "org.apache.commons.logging.impl.Jdk14Logger")
    testLogging {
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

// Experimental standalone export. Pass input and new output paths with --args.
tasks.register<JavaExec>("exportMpp14") {
    group = "application"
    description = "Export a project using the experimental MPP14 writer"
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("com.microproject.exchange.mpp.Mpp14Export")
}
