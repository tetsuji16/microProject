dependencies {
    implementation(project(":microproject_ccpm"))
    api(project(":microproject_contracts"))
    implementation(project(":microproject_contrib"))
    // Core sources use these libraries directly; do not rely on contrib's
    // implementation classpath to leak them transitively.
    implementation(libs.bundles.commons.runtime)
    implementation(libs.commons.csv)
        implementation(libs.commons.text)
        implementation(libs.commons.collections4)
        implementation(libs.bundles.jackson3)
        implementation(libs.bundles.jaxb)
        implementation(libs.groovy)
    // slf4j-jdk14 sends library logs to java.util.logging, the application's own logging system,
    // so both reach the same redacted error log. commons-logging 1.3.x routes through slf4j;
    // log4j2/logback are excluded project-wide (see root build.gradle.kts) because they
    // recurse via StackWalker on modern JDKs and break Configuration.getInstance()/.pod load.
    implementation(libs.slf4j.jdk14)
    testImplementation(platform(libs.junit.bom))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.jupiter:junit-jupiter-engine")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

// Test helpers (for example OpenedProjectContext) are shared with other modules' tests through this
// variant. java-test-fixtures is not used: it puts the main jar on core's own test classpath, which
// breaks the tests that scan compiled class and resource directories.
val testSupportElements by configurations.creating {
    isCanBeConsumed = true
    isCanBeResolved = false
}
artifacts {
    add("testSupportElements", tasks.compileTestJava.flatMap { it.destinationDirectory }) {
        builtBy(tasks.compileTestJava)
    }
}

val developmentBuild = !providers.gradleProperty("releaseVersion").isPresent

tasks.test {
    enabled = true
    useJUnitPlatform()
    systemProperty("projectlibre.test.releaseVersion", rootProject.version.toString())
    systemProperty("projectlibre.test.developmentBuild", developmentBuild)
    System.getProperties().stringPropertyNames().filter { it.startsWith("microproject.profile") }
        .forEach { systemProperty(it, System.getProperty(it)) }
}

tasks.processResources {
    // Copy the values into locals: the configuration cache cannot store a reference to the script or project.
    val versionProperties = mapOf("version" to rootProject.version.toString(), "developmentBuild" to developmentBuild)
    inputs.property("releaseVersion", versionProperties.getValue("version"))
    inputs.property("developmentBuild", versionProperties.getValue("developmentBuild"))
    filesMatching("com/microproject/version/version.properties") {
        expand(versionProperties)
    }
}
