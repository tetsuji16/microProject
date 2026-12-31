import org.gradle.jvm.application.tasks.CreateStartScripts
import org.gradle.api.tasks.testing.Test

plugins {
    application
}

dependencies {
    implementation(project(":microproject_ribbon"))
    implementation(project(":microproject_contrib"))
    implementation(project(":microproject_core"))
    implementation(project(":microproject_application"))
    runtimeOnly(project(":microproject_exchange"))
    testImplementation(project(":microproject_exchange"))
    implementation(project(":microproject_reports"))
    implementation(libs.commons.csv)
	implementation(libs.commons.collections4)
	// UI uses these string libraries directly; other Commons dependencies come
	// through the core module.
	implementation(libs.commons.lang3)
	implementation(libs.commons.text)
	implementation(libs.flatlaf)
	implementation(libs.flatlaf.extras)
	// Approved exception to the dependency policy (issue #1978): the date
	// popup uses the maintained calendar panel instead of a hand-drawn grid.
	implementation(libs.lgooddatepicker)
	implementation(libs.openpdf)
	implementation(libs.jfreechart)
	implementation(libs.org.netbeans.swing.outline)
	implementation(libs.bundles.jaxb)
	implementation(libs.poi)
	implementation(libs.poi.ooxml)
	implementation(libs.slf4j.api)
	implementation(libs.slf4j.jdk14)
    testImplementation(platform(libs.junit.bom))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testImplementation(project(mapOf("path" to ":microproject_core", "configuration" to "testSupportElements")))
    testImplementation(libs.bundles.jackson3)
    testRuntimeOnly("org.junit.jupiter:junit-jupiter-engine")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

application {
    mainClass.set("com.microproject.ui.app.Main")
    applicationDefaultJvmArgs = listOf("--enable-native-access=ALL-UNNAMED")
}

tasks.named<CreateStartScripts>("startScripts") {
    doLast {
        // cmd.exe stops at a command line of 8191 characters. Naming every jar passes that
        // limit once the install folder's path is about 110 characters long, so the Windows
        // script uses the wildcard. The Unix script keeps the list that Gradle writes.
        val script = windowsScript
        val original = script.readText(Charsets.UTF_8)
        val classpathLine = Regex("""(?m)^set CLASSPATH=.*$""")
        check(classpathLine.containsMatchIn(original)) { "No CLASSPATH line in $script" }
        script.writeText(original.replace(classpathLine) { "set CLASSPATH=%APP_HOME%\\lib\\*" }, Charsets.UTF_8)
    }
}

tasks.processResources {
    from(rootProject.layout.projectDirectory.dir("packaging/licenses")) {
        into("license")
    }
}

tasks.register<JavaExec>("imeSandbox") {
    group = "application"
    description = "Launch the spreadsheet IME sandbox."
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("com.microproject.ui.view.spreadsheet.common.SpreadsheetImeSandbox")
    dependsOn(tasks.classes)
}

tasks.test {
    enabled = true
    useJUnitPlatform()
    // The full UI unit suite has exhausted Gradle's default test-worker heap on
    // hosted Linux (#2201, #3291), macOS (#2227) and Windows (#2353), and on local machines.
    // Keep application, daemon and GUI workers unchanged.
    maxHeapSize = "1280m"
    val ciRunnerOs = providers.environmentVariable("RUNNER_OS").orNull
    val runEnvironment = if (providers.environmentVariable("GITHUB_ACTIONS").orNull == "true" && ciRunnerOs != null) "$ciRunnerOs CI" else "local"
    val heapMessage = "$runEnvironment UI unit-test worker max heap: $maxHeapSize"
    doFirst { logger.lifecycle(heapMessage) }
    systemProperty("java.awt.headless", "true")
    systemProperty("java.util.prefs.PreferencesFactory", "com.microproject.ui.testsupport.InMemoryPreferencesFactory")
    // UiInputArchitectureTest reads the input-route inventory, so an edit to the
    // document must re-run the static checks that keep it honest.
    inputs.file(rootProject.file("docs/ui-input-routes.md"))
}

val guiTestSourceSet = sourceSets.create("guiTest") {
    java.srcDir("src/guiTest/java")
    resources.srcDir("src/guiTest/resources")
    compileClasspath += sourceSets.main.get().output + sourceSets.test.get().output + configurations.testRuntimeClasspath.get()
    runtimeClasspath += output + compileClasspath
}

configurations.named(guiTestSourceSet.implementationConfigurationName) {
    extendsFrom(configurations.testImplementation.get())
}
configurations.named(guiTestSourceSet.runtimeOnlyConfigurationName) {
    extendsFrom(configurations.testRuntimeOnly.get())
}

// The stable release splits the full GUI suite across several Windows desktops
// (-PguiTestShard=k/N, #2561). A class is never split, because each class runs in
// its own JVM (forkEvery = 1). The weight is the number of test methods plus one for
// the JVM that the class starts; the split is deterministic for a given source tree.
// Shards 1..N-1 include their classes; shard N excludes theirs and runs the rest.
val guiTestMethodAnnotation = Regex("""@(?:Test|ParameterizedTest|RepeatedTest|TestFactory)\b""")

// The unselected visual journey is selected only by the optional focused matrix.
val focusedOnlyUnselectedVisualClass = "com.microproject.ui.ribbon.RibbonUnselectedVisualGuiAcceptanceTest"

fun guiTestFullSuiteClassWeights(excludeResponsivenessSoak: Boolean): Map<String, Int> {
	val root = file("src/guiTest/java")
	val excluded = buildSet {
		// Same exclusions as the full suite in configureGuiRun.
		add("com.microproject.ui.testsupport.monkey.GuiMonkeyAcceptanceTest")
		add("com.microproject.ui.dialog.ScreenReviewGuiAcceptanceTest")
		add(focusedOnlyUnselectedVisualClass)
		if (providers.environmentVariable("MICROPROJECT_ISSUE967_WORKSPACE").orNull.isNullOrBlank())
			add("com.microproject.ui.frame.FreshProcessMpoRestartGuiAcceptanceTest")
		if (excludeResponsivenessSoak)
			add("com.microproject.ui.frame.ViewResponsivenessSoakGuiAcceptanceTest")
	}
	return fileTree(root) { include("**/*.java") }.files
		.associate { source ->
			source.relativeTo(root).invariantSeparatorsPath.removeSuffix(".java").replace('/', '.') to
				guiTestMethodAnnotation.findAll(source.readText()).count()
		}
		.filter { (name, methods) -> methods > 0 && name !in excluded }
		.mapValues { (_, methods) -> methods + 1 }
		.toSortedMap()
}

fun guiTestShardPlan(weights: Map<String, Int>, count: Int): List<List<String>> {
	require(count >= 1) { "GUI test shard count must be at least 1: $count" }
	val shards = List(count) { mutableListOf<String>() }
	val totals = IntArray(count)
	// Heaviest class first, each to the lightest shard so far; ties go to the lower shard.
	weights.entries
		.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
		.forEach { (name, weight) ->
			val target = totals.indices.minBy { totals[it] }
			shards[target] += name
			totals[target] += weight
		}
	return shards.map { it.sorted() }
}

// Shared by guiTest and guiScenario so the two cannot drift apart.
fun Test.configureGuiRun(onlyClass: String?) {
    enabled = true
    dependsOn(tasks.installDist)
    testClassesDirs = guiTestSourceSet.output.classesDirs
	// Run GUI acceptance against the packaged jar, as the installed launcher does.
	classpath = files(tasks.jar).plus(guiTestSourceSet.runtimeClasspath)
	useJUnitPlatform()
	val guiTestSuite = providers.gradleProperty("guiTestSuite").orElse("full").get()
	val guiTestFocusedRibbonMatrix = providers.gradleProperty("guiTestFocusedRibbonMatrix").orElse("false").get().toBooleanStrict()
	inputs.property("guiTestSuite", guiTestSuite)
	val excludeResponsivenessSoak = providers.gradleProperty("guiTestExcludeResponsivenessSoak").orElse("false").get().toBooleanStrict()
	inputs.property("guiTestExcludeResponsivenessSoak", excludeResponsivenessSoak)
	val guiTestJavaDir = file("src/guiTest/java")
	val journeyAnnotation = Regex("""@GuiJourney\(InputMechanism\.(\w+)\)""")
	val journeyJavaFiles = fileTree(guiTestJavaDir) { include("**/*.java") }.files
	val journeySource = file("src/guiTest/java/com/microproject/ui/testsupport/GuiJourney.java").readText()
	val mechanismEnumBody = Regex("""enum InputMechanism\s*\{([^}]*)\}""")
		.find(journeySource)?.groupValues?.get(1)
		?: error("Could not find GuiJourney.InputMechanism in GuiJourney.java")
	val declaredMechanisms = mechanismEnumBody.lineSequence()
		.mapNotNull { Regex("""^\s*([A-Z][A-Z0-9_]*)\s*[,;]?\s*$""").find(it)?.groupValues?.get(1) }
		.toList()
	val annotatedMechanisms = journeyJavaFiles.flatMap { source ->
		journeyAnnotation.findAll(source.readText()).map { it.groupValues[1] }.toList()
	}
	val mechanismCounts = annotatedMechanisms.groupingBy { it }.eachCount()
	val missingMechanisms = declaredMechanisms.filter { mechanismCounts[it] == null }
	val duplicateMechanisms = mechanismCounts.filterValues { it > 1 }.keys.sorted()
	val unknownMechanisms = mechanismCounts.keys - declaredMechanisms.toSet()
	require(missingMechanisms.isEmpty() && duplicateMechanisms.isEmpty() && unknownMechanisms.isEmpty()) {
		"Each GuiJourney.InputMechanism must annotate exactly one test. " +
			"Missing: ${missingMechanisms.sorted()}; duplicate: $duplicateMechanisms; " +
			"unknown: ${unknownMechanisms.sorted()}"
	}
	if (onlyClass != null) {
		// The scenario and monkey tasks each run only their own acceptance test.
		include(onlyClass)
	} else if (guiTestSuite == "smoke" || guiTestSuite == "journeys") {
		// smoke remains the workflow-compatible name for the per-input journey suite.
		val journeyClasses = journeyJavaFiles
			.filter { it.readText().contains("@GuiJourney(") }
			.map { it.relativeTo(guiTestJavaDir).invariantSeparatorsPath.removeSuffix(".java") + ".class" }
		require(journeyClasses.isNotEmpty()) { "No @GuiJourney tests found under $guiTestJavaDir" }
		include(journeyClasses)
		useJUnitPlatform { includeTags("gui-journey") }
	} else require(guiTestSuite == "full") {
		"guiTestSuite must be 'full', 'smoke' or 'journeys'"
	}
	if (onlyClass == null && excludeResponsivenessSoak) {
		// Stable release runs this complete acceptance class on its own Windows runner.
		filter {
			excludeTestsMatching("com.microproject.ui.frame.ViewResponsivenessSoakGuiAcceptanceTest")
		}
	}
	val excludeJapaneseIme = providers.gradleProperty("guiTestExcludeJapaneseIme").orElse("false").get().toBooleanStrict()
	inputs.property("guiTestExcludeJapaneseIme", excludeJapaneseIme)
	if (onlyClass == null && excludeJapaneseIme) {
		require(guiTestSuite == "full") { "guiTestExcludeJapaneseIme applies only to guiTestSuite=full" }
		filter {
			excludeTestsMatching("com.microproject.ui.frame.CanonicalProjectWindowGuiAcceptanceTest.robotTypesANewJapaneseTaskNameAndSurvivesMpoReload")
			excludeTestsMatching("com.microproject.ui.frame.CanonicalProjectWindowGuiAcceptanceTest.robotConvertReconvertsOrReportsUnsupportedImeOnBothSpreadsheetRoutes")
			excludeTestsMatching("com.microproject.ui.frame.CellInputGuiAcceptanceTest.nativeJapaneseImeTaskInformationCommitsOnlyConfirmedInput")
		}
	}
	val guiTestShard = providers.gradleProperty("guiTestShard").orNull
	inputs.property("guiTestShard", guiTestShard ?: "all")
	if (onlyClass == null && guiTestShard != null) {
		require(guiTestSuite == "full") { "guiTestShard applies only to guiTestSuite=full" }
		val shardMatch = Regex("""([1-9][0-9]*)/([1-9][0-9]*)""").matchEntire(guiTestShard)
			?: error("guiTestShard must be k/N, for example 2/4: $guiTestShard")
		val shardIndex = shardMatch.groupValues[1].toInt()
		val shardCount = shardMatch.groupValues[2].toInt()
		require(shardCount >= 2 && shardIndex <= shardCount) {
			"guiTestShard must name one of at least two shards, for example 2/4: $guiTestShard"
		}
		val weights = guiTestFullSuiteClassWeights(excludeResponsivenessSoak)
		val plan = guiTestShardPlan(weights, shardCount)
		val shardClasses = plan[shardIndex - 1]
		require(shardClasses.isNotEmpty()) { "GUI test shard $guiTestShard has no classes" }
		if (shardIndex < shardCount) {
			filter { shardClasses.forEach { includeTestsMatching(it) } }
		} else {
			// The last shard runs everything the other shards do not, so a test class
			// that the source scan above misses still runs once instead of nowhere.
			filter { plan.take(shardCount - 1).flatten().forEach { excludeTestsMatching(it) } }
		}
		val shardWeight = shardClasses.sumOf { weights.getValue(it) }
		val summary = "GUI test shard $guiTestShard: ${shardClasses.size} of ${weights.size} classes, " +
			"weight $shardWeight of ${weights.values.sum()}"
		doFirst { logger.lifecycle(summary) }
	}
	// The random run has its own task (guiMonkey) and a 30 minute budget per seed; it is not part of guiTest.
	if (onlyClass == null) exclude("com/microproject/ui/testsupport/monkey/GuiMonkeyAcceptanceTest.class")
	// The screen review has its own task (guiScreenReview) with one run for each language, theme and scale.
	if (onlyClass == null) exclude("com/microproject/ui/dialog/ScreenReviewGuiAcceptanceTest.class")
	// Ordinary full discovery and its shard weights must not gain an optional visual journey.
	if (onlyClass == null && !guiTestFocusedRibbonMatrix) exclude(focusedOnlyUnselectedVisualClass.replace('.', '/') + ".class")
	// This two-invocation acceptance case uses a shared temp workspace and a fresh
	// Gradle test worker per phase. Keep it out of ordinary full-suite discovery;
	// the dedicated driver supplies the workspace and requires phase markers.
	if (providers.environmentVariable("MICROPROJECT_ISSUE967_WORKSPACE").orNull.isNullOrBlank()) {
		exclude("com/microproject/ui/frame/FreshProcessMpoRestartGuiAcceptanceTest.class")
	}
	// Swing singletons (locale, menu factories, windows and focus state) are
	// process-wide. One acceptance class may not leave that state behind for
	// another class: doing so turns a real physical-route failure into a
	// test-order accident. Keep each GUI command family in its own JVM.
	forkEvery = 1
	systemProperty("java.awt.headless", "false")
	systemProperty("java.util.prefs.PreferencesFactory", "com.microproject.ui.testsupport.InMemoryPreferencesFactory")
	systemProperty("junit.jupiter.extensions.autodetection.enabled", "true")
	// A modal dialog, stale native window, or non-daemon AWT helper must fail
	// the owning acceptance method instead of hanging the Gradle worker.
	systemProperty("junit.jupiter.execution.timeout.mode", "enabled")
	systemProperty("junit.jupiter.execution.timeout.default", "120s")
	testLogging {
		events("started", "passed", "failed", "skipped")
		exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
		showExceptions = true
		showCauses = true
		showStackTraces = true
	}
    val guiTestLocale = providers.gradleProperty("guiTestLocale").orElse("ja").get()
    val guiTestUiScale = providers.gradleProperty("guiTestUiScale").orNull
    val guiTestGermanLane = providers.gradleProperty("guiTestGermanLane").orElse("false").get().toBoolean()
    require(!guiTestGermanLane || (guiTestLocale == "de" && guiTestUiScale == "1.0")) {
        "The German release lane requires de-DE at 100%."
    }
    inputs.property("guiTestGermanLane", guiTestGermanLane)
    systemProperty("microproject.gui.germanLane", guiTestGermanLane.toString())
    val guiTestArtifactsDir = providers.gradleProperty("guiTestArtifactsDir")
        .orElse(layout.buildDirectory.dir("reports/guiTest-artifacts").map { it.asFile.absolutePath }).get()
    val guiTestInvocationId = "${System.currentTimeMillis()}-${ProcessHandle.current().pid()}"
    val guiTestContentionMarker = providers.gradleProperty("guiTestContentionMarker")
        .orElse(layout.buildDirectory.file("reports/guiTest-artifacts/gui-test-contended-$guiTestInvocationId.txt")
            .map { it.asFile.absolutePath }).get()
    inputs.property("guiTestLocale", guiTestLocale)
    inputs.property("guiTestUiScale", guiTestUiScale ?: "default")
    inputs.property("guiTestArtifactsDir", guiTestArtifactsDir)
    inputs.property("guiTestContentionMarker", guiTestContentionMarker)
    systemProperty("user.language", guiTestLocale)
    systemProperty("user.country", when (guiTestLocale) {
        "ja" -> "JP"
        "de" -> "DE"
        else -> "US"
    })
    // Windows can report different display and regional-format locales. The German test
    // selection requests both; leave the established Japanese/English worker setup intact.
    if (guiTestLocale == "de") {
        systemProperty("user.language.display", "de")
        systemProperty("user.country.display", "DE")
        systemProperty("user.language.format", "de")
        systemProperty("user.country.format", "DE")
    }
    if (guiTestUiScale != null)
        systemProperty("sun.java2d.uiScale", guiTestUiScale)
    inputs.property("guiTestFocusedRibbonMatrix", guiTestFocusedRibbonMatrix)
    if (guiTestFocusedRibbonMatrix)
        systemProperty("microproject.gui.focusedRibbonMatrix", "true")
    systemProperty("microproject.gui.artifacts.dir", guiTestArtifactsDir)
    systemProperty("microproject.gui.failOnUncaught", providers.gradleProperty("guiTestFailOnUncaught").orElse("false").get())
    if (providers.gradleProperty("guiTestJfr").orNull == "true") {
        jvmArgs("-XX:StartFlightRecording=disk=true,dumponexit=true,filename=$guiTestArtifactsDir/jfr/")
    }
    finalizedBy("guiRunReport")
    // The run report summarises every runs/*/*/summary.json it finds, so a
    // record left by an earlier invocation would be reported as this one's.
    val guiRunRecords = file("$guiTestArtifactsDir/runs")
    doFirst { guiRunRecords.deleteRecursively() }
	systemProperty("microproject.gui.contentionMarker", guiTestContentionMarker)
	// GUI tests run from the generated install layout, not the repository root.
	// Expose the fixture root explicitly so sample-file acceptance routes test
	// the same release classpath without relying on a process working directory.
	systemProperty("microproject.project.dir", rootProject.projectDir.absolutePath)
	// AutoRecoveryStore resolves %LOCALAPPDATA%. A snapshot left in the real
	// profile opens a modal recovery prompt in every later GUI run and in the
	// user's own application, so each Gradle invocation starts from an empty one.
	val guiTestLocalAppData = layout.buildDirectory.dir("tmp/guiTest/localAppData").get().asFile
	environment("LOCALAPPDATA", guiTestLocalAppData.absolutePath)
	doFirst {
		guiTestLocalAppData.deleteRecursively()
		guiTestLocalAppData.mkdirs()
	}
    // -PguiScenarioDir=<directory> runs that directory's *.json scenarios instead of the checked-in ones.
    val guiScenarioDir = providers.gradleProperty("guiScenarioDir").orNull
    inputs.property("guiScenarioDir", guiScenarioDir ?: "default")
    if (guiScenarioDir != null)
        systemProperty("microproject.gui.scenarioDir", rootProject.file(guiScenarioDir).absolutePath)
    // GUI tests need the desktop and its timing to themselves, so no module's unit tests may overlap them.
    mustRunAfter(rootProject.subprojects.map { "${it.path}:test" })
    // The invocation id and contention marker above must be new for every run.
    notCompatibleWithConfigurationCache("computes a per-invocation id while it is configured")
}

tasks.register<Test>("guiTest") {
    group = "verification"
    description = "Runs non-headless Swing acceptance tests after regenerating installDist."
    configureGuiRun(null)
    providers.gradleProperty("guiTestSelectorsFile").orNull?.let { path ->
        require(providers.gradleProperty("guiTestSuite").orElse("full").get() == "full" &&
            !providers.gradleProperty("guiTestShard").isPresent) {
            "guiTestSelectorsFile requires guiTestSuite=full without sharding"
        }
        // StartParameter.taskNames also contains task arguments (public Gradle API).
        // Do not allow a second command-line filter to narrow this exact named-list run.
        require(gradle.startParameter.taskNames.none { it == "--tests" || it.startsWith("--tests=") }) {
            "guiTestSelectorsFile cannot be combined with --tests"
        }
        val selectorFile = rootProject.file(path)
        require(selectorFile.isFile) { "GUI selector file does not exist: $selectorFile" }
        inputs.file(selectorFile)
        val selectors = selectorFile.readLines(Charsets.UTF_8)
        // Match the writer's fully qualified class.method grammar; class-wide,
        // wildcards, whitespace and duplicate selectors must never expand discovery.
        val exactMethod = Regex("""com\.microproject(?:\.[a-z0-9_]+)+\.[A-Z][A-Za-z0-9_$]*\.[a-z_$][A-Za-z0-9_$]*""")
        require(selectors.isNotEmpty() && selectors.all { exactMethod.matches(it) }
            && selectors.toSet().size == selectors.size) {
            "GUI selector file must contain distinct fully qualified named test methods, one per line"
        }
        filter {
            selectors.forEach { includeTestsMatching(it) }
            setFailOnNoMatchingTests(true)
        }
        doFirst { logger.lifecycle("GUI selector file: ${selectors.size} test patterns") }
    }
}

tasks.register("guiTestShardPlan") {
	group = "verification"
	notCompatibleWithConfigurationCache("calls script functions at execution time")
	description = "Prints how -PguiTestShard=k/N splits the full GUI suite (-PguiTestShardCount=N, default 4)."
	val shardCount = providers.gradleProperty("guiTestShardCount").orElse("4").get().toInt()
	val excludeSoak = providers.gradleProperty("guiTestExcludeResponsivenessSoak").orElse("false").get().toBooleanStrict()
	doLast {
		val weights = guiTestFullSuiteClassWeights(excludeSoak)
		val plan = guiTestShardPlan(weights, shardCount)
		val assigned = plan.flatten()
		require(assigned.size == assigned.toSet().size && assigned.toSet() == weights.keys) {
			"GUI test shards must cover every full-suite class exactly once"
		}
		plan.forEachIndexed { index, classes ->
			println("shard ${index + 1}/$shardCount: ${classes.size} classes, weight ${classes.sumOf { weights.getValue(it) }}")
			classes.forEach { println("  $it ${weights.getValue(it)}") }
		}
		println("full suite: ${weights.size} classes, weight ${weights.values.sum()}")
	}
}

tasks.register<Test>("guiScenario") {
    group = "verification"
    description = "Runs the JSON GUI scenarios (src/guiTest/resources/scenarios, or -PguiScenarioDir) through the real ribbon."
    configureGuiRun("com/microproject/ui/testsupport/scenario/GuiScenarioAcceptanceTest.class")
}

tasks.register<Test>("guiMonkey") {
    group = "verification"
    description = "Runs seeded random GUI operations with invariant checks (-PguiMonkeySeed=<n> or -PguiMonkeySeeds=<n>, -PguiMonkeySteps=<n>)."
    configureGuiRun("com/microproject/ui/testsupport/monkey/GuiMonkeyAcceptanceTest.class")
    for ((property, systemName) in mapOf(
        "guiMonkeySeed" to "microproject.gui.monkey.seed",
        "guiMonkeySeeds" to "microproject.gui.monkey.seeds",
        "guiMonkeySteps" to "microproject.gui.monkey.steps")) {
        val value = providers.gradleProperty(property).orNull
        inputs.property(property, value ?: "default")
        if (value != null) systemProperty(systemName, value)
    }
}

// Pictures and checks of the main screens (docs/design-review.md). A person looks at the pictures of "review" only;
// the other variants keep a picture only when a check fails. Each variant needs its own language or theme, so its own JVM.
val guiScreenReviewVariants = mapOf(
    "review" to mapOf("user.language" to "ja", "user.country" to "JP"),
    "english" to mapOf("user.language" to "en", "user.country" to "US"),
    "dark" to mapOf("user.language" to "ja", "user.country" to "JP", "microproject.gui.review.dark" to "true"),
    "scale150" to mapOf("user.language" to "ja", "user.country" to "JP", "microproject.gui.review.scale" to "1.5"))
    .map { (variant, properties) ->
        tasks.register<Test>("guiScreenReview-$variant") {
            configureGuiRun("com/microproject/ui/dialog/ScreenReviewGuiAcceptanceTest.class")
            systemProperties(properties)
            systemProperty("microproject.gui.review.variant", variant)
            ignoreFailures = false
        }
    }

tasks.register("guiScreenReview") {
    group = "verification"
    description = "Paints the main screens for the design review and checks them in Japanese, English, dark and at 150%."
    dependsOn(guiScreenReviewVariants)
}

tasks.register<JavaExec>("guiScreenReviewSheets") {
    group = "verification"
    notCompatibleWithConfigurationCache("reads the script's source sets at execution time")
    description = "Puts the pictures of guiScreenReview on sheets and lists the screens that changed since -PscreenReviewBefore=<directory>."
    classpath = guiTestSourceSet.runtimeClasspath
    mainClass.set("com.microproject.ui.testsupport.review.ScreenReviewSheets")
    val now = providers.gradleProperty("guiTestArtifactsDir")
        .orElse(layout.buildDirectory.dir("reports/guiTest-artifacts").map { it.asFile.absolutePath }).map { "$it/screen-review" }
    val before = providers.gradleProperty("screenReviewBefore").map { rootProject.file(it).absolutePath }
    argumentProviders.add(CommandLineArgumentProvider { listOfNotNull(now.get(), before.orNull) })
    dependsOn(guiTestSourceSet.classesTaskName)
}

val guiTestArtifactsDirectory = providers.gradleProperty("guiTestArtifactsDir")
    .orElse(layout.buildDirectory.dir("reports/guiTest-artifacts").map { it.asFile.absolutePath })

tasks.register<JavaExec>("guiRunReport") {
    group = "verification"
    description = "Summarises the per-test GUI run records of the last guiTest run."
    classpath = guiTestSourceSet.runtimeClasspath
    mainClass.set("com.microproject.ui.testsupport.GuiRunReport")
    argumentProviders.add(CommandLineArgumentProvider { listOf(guiTestArtifactsDirectory.get()) })
    dependsOn(guiTestSourceSet.classesTaskName)
    notCompatibleWithConfigurationCache("reads script properties at execution time")
}
