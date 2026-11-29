dependencies {
    implementation(libs.commons.lang3)
    implementation(libs.commons.collections4)
    implementation(libs.bundles.jaxb)
    implementation(libs.bundles.poi)
    implementation(libs.flatlaf)
    implementation(libs.flatlaf.extras)
    implementation(libs.groovy)
    implementation(libs.slf4j.api)
    testImplementation(platform(libs.junit.bom))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.jupiter:junit-jupiter-engine")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

val licenseDir = rootProject.file("packaging/licenses")

tasks.jar {
    archiveFileName.set("projectlibre-contrib.jar")
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    from(sourceSets.main.get().output)
    metaInf {
        from(licenseDir)
    }
}

tasks.test {
    enabled = true
    useJUnitPlatform()
}
