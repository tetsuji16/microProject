import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.api.tasks.Sync
import org.gradle.api.tasks.Copy
import org.gradle.api.tasks.Exec
import org.gradle.api.tasks.bundling.Zip
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.jvm.toolchain.JavaLanguageVersion
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.io.File
import java.util.zip.ZipFile

// Policy functions are ordinary Kotlin object members, not methods on the Gradle script.
// Task actions only consume declared managed properties, so they do not retain Project/script instances.
object ArchitectureRules {
    fun architectureSourceBoundaryViolations(sourceFile: File, forbiddenPackages: List<String>): List<String> {
        return sourceFile.readLines().mapIndexedNotNull { index, line ->
            val code = line.substringBefore("//")
            forbiddenPackages.firstOrNull { forbidden ->
                Regex("(?<![A-Za-z0-9_$])${Regex.escape(forbidden)}(?:[A-Za-z0-9_$.]*)(?![A-Za-z0-9_$])")
                    .containsMatchIn(code)
            }?.let { forbidden ->
                "${sourceFile}:${index + 1}: forbidden package '$forbidden': $line"
            }
        }
    }

    // Only declarations in production sources are forbidden; historical names in
    // persistence compatibility maps remain valid string data.
    fun retiredMainPackage(sourceFile: File): String? {
        val declaration = Regex("(?m)^\\s*package\\s+([A-Za-z_$][A-Za-z0-9_$.]*)\\s*;?")
            .find(sourceFile.readText())?.groupValues?.get(1) ?: return null
        val retired = listOf("com.microproject.pm", "com.microproject.grouping.core",
            "com.microproject.server", "com.microproject.offline_graphics")
        return declaration.takeIf { name -> retired.any { name == it || name.startsWith("$it.") } }
    }

    fun presentationReferences(sourceFile: File, sourceRoot: File, presentationType: Regex): Set<String> {
        val relativePath = sourceFile.relativeTo(sourceRoot).invariantSeparatorsPath
        return sourceFile.readLines().flatMap { line ->
            presentationType.findAll(line.substringBefore("//")).map { match ->
                "$relativePath\t${match.value}"
            }.toList()
        }.toSet()
    }

    fun corePresentationReferences(sourceFile: File, sourceRoot: File): Set<String> =
        presentationReferences(sourceFile, sourceRoot,
            Regex("(?<![A-Za-z0-9_$])(?:javax\\.swing|java\\.awt|com\\.microproject\\.(?:view\\.configuration|print|dialog))(?:[A-Za-z0-9_$.]*)(?![A-Za-z0-9_$])"))

    /** Swing and AWT references in an adapter module (exchange, reports); UI packages are rejected by the module graph. */
    fun adapterPresentationReferences(sourceFile: File, sourceRoot: File): Set<String> =
        presentationReferences(sourceFile, sourceRoot,
            Regex("(?<![A-Za-z0-9_$])(?:javax\\.swing|java\\.awt)(?:[A-Za-z0-9_$.]*)(?![A-Za-z0-9_$])"))

    data class CorePresentationDebt(
        val references: Set<String>,
        val undocumented: List<String>,
    )

    /** Reads the debt ledger: every entry must follow a reason line explaining why the reference stays in core. */
    fun corePresentationDebt(debtFile: File): CorePresentationDebt {
        val references = mutableSetOf<String>()
        val undocumented = mutableListOf<String>()
        var reason: String? = null
        debtFile.readLines().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty()) return@forEach
            if (line.startsWith("#")) {
                val comment = line.removePrefix("#").trim()
                if (comment.startsWith("reason:")) {
                    val text = comment.removePrefix("reason:").trim()
                    reason = text.takeIf { it.length >= 20 }
                }
                return@forEach
            }
            val reference = line.substringBefore("#").trim()
            if (reference.isEmpty()) return@forEach
            if (reason == null) undocumented.add(reference) else references.add(reference)
        }
        return CorePresentationDebt(references, undocumented)
    }

    fun corePresentationBoundaryViolations(
        actual: Set<String>,
        allowed: Set<String>,
        scope: String = "core",
        ledger: String = "docs/architecture/core-presentation-debt.txt",
    ): List<String> {
        val newReferences = actual - allowed
        val removedReferences = allowed - actual
        return buildList {
            if (newReferences.isNotEmpty()) {
                add("New $scope presentation references:")
                addAll(newReferences.sorted().map { "  + $it" })
            }
            if (removedReferences.isNotEmpty()) {
                add("Remove migrated references from $ledger:")
                addAll(removedReferences.sorted().map { "  - $it" })
            }
        }
    }

    fun requireArchitectureSet(label: String, module: String, expected: Set<String>, actual: Set<String>) {
        require(actual == expected) {
            "Unexpected $label for $module: expected=${expected.sorted()}, actual=${actual.sorted()}"
        }
    }

    // Shrinking ratchet: dependencies outside the allowlist fail; dropping an
    // allowlisted dependency passes and returns the entries that can be removed.
    fun requireArchitectureSubset(label: String, module: String, allowed: Set<String>, actual: Set<String>): Set<String> {
        val added = actual - allowed
        require(added.isEmpty()) {
            "Unexpected $label for $module: not allowlisted=${added.sorted()}, allowed=${allowed.sorted()}, actual=${actual.sorted()}"
        }
        return allowed - actual
    }

    val moduleCountWords = mapOf(
        1 to "one", 2 to "two", 3 to "three", 4 to "four", 5 to "five", 6 to "six",
        7 to "seven", 8 to "eight", 9 to "nine", 10 to "ten", 11 to "eleven", 12 to "twelve"
    )

    // Modules named in ADR-0001's numbered Decision list.
    fun adrNumberedModules(adrText: String): Set<String> =
        Regex("(?m)^\\d+\\.\\s+`(microproject_[A-Za-z0-9_]+)`").findAll(adrText).map { it.groupValues[1] }.toSet()

    // Module-count drift between settings.gradle.kts and README/ADR-0001.
    fun moduleDocumentationDrift(configured: Set<String>, readmeText: String, adrText: String): List<String> {
        val problems = mutableListOf<String>()
        val word = moduleCountWords[configured.size] ?: configured.size.toString()
        val readmeCount = Regex("The Gradle build has (\\w+) production modules").find(readmeText)?.groupValues?.get(1)
        if (readmeCount != word) {
            problems += "README.md says '$readmeCount' production modules; settings.gradle.kts has $word"
        }
        val adrModules = adrNumberedModules(adrText)
        if (adrModules != configured) {
            problems += "ADR-0001 lists ${adrModules.sorted()}; settings.gradle.kts has ${configured.sorted()}"
        }
        val adrCount = Regex("source of truth for the (\\w+) production modules").find(adrText)?.groupValues?.get(1)
        if (adrCount != word) {
            problems += "ADR-0001 says '$adrCount' production modules; settings.gradle.kts has $word"
        }
        return problems
    }

    // Blanks comments, string/char literals and text blocks, keeping line breaks so
    // that line numbers still match the source.
    fun javaCodeOnly(text: String): String {
        val out = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            val next = if (i + 1 < text.length) text[i + 1] else '\u0000'
            when {
                c == '/' && next == '/' -> {
                    while (i < text.length && text[i] != '\n') { out.append(' '); i++ }
                }
                c == '/' && next == '*' -> {
                    out.append("  "); i += 2
                    while (i < text.length && !(text[i] == '*' && i + 1 < text.length && text[i + 1] == '/')) {
                        out.append(if (text[i] == '\n') '\n' else ' '); i++
                    }
                    if (i < text.length) { out.append("  "); i += 2 }
                }
                text.startsWith("\"\"\"", i) -> {
                    out.append("   "); i += 3
                    while (i < text.length && !text.startsWith("\"\"\"", i)) {
                        if (text[i] == '\\' && i + 1 < text.length) { out.append(' '); i++ }
                        out.append(if (text[i] == '\n') '\n' else ' '); i++
                    }
                    if (i < text.length) { out.append("   "); i += 3 }
                }
                c == '"' || c == '\'' -> {
                    out.append(' '); i++
                    while (i < text.length && text[i] != c && text[i] != '\n') {
                        if (text[i] == '\\' && i + 1 < text.length) { out.append(' '); i++ }
                        out.append(' '); i++
                    }
                    if (i < text.length && text[i] == c) { out.append(' '); i++ }
                }
                else -> { out.append(c); i++ }
            }
        }
        return out.toString()
    }

    private val colorKeeper = Regex("""\b(?:set(?:Background|Foreground|GridColor|SelectionBackground|SelectionForeground|SelectedTextColor|SelectionColor)|createLineBorder|createMatteBorder|LineBorder|MatteBorder|FlatLineBorder)\s*\(""")
    private val roleColor = Regex("""\bThemeColor\s*\.\s*of\s*\(""")

    fun closingParenthesis(code: String, start: Int): Int {
        var depth = 1
        for (index in start until code.length) {
            if (code[index] == '(') depth++
            if (code[index] == ')' && --depth == 0) return index
        }
        return code.length
    }

    /** Theme colors handed by value to something that keeps them; `ThemeColor.of` keeps the role instead. */
    fun keptThemeColorViolations(sourceFile: File, colorGetters: Set<String>): List<String> {
        val code = javaCodeOnly(sourceFile.readText())
        val getters = colorGetters.joinToString("|")
        val owner = if (sourceFile.name == "FlatUiSupport.java") """(?<![\w.])""" else """\bFlatUiSupport\s*\.\s*"""
        val themeRead = Regex("""\bUIManager\s*\.\s*getColor\b|\btokens\s*(?:\(\s*\)|\.\s*\w+\s*\()|$owner(?:$getters)\s*\(""")
        fun withoutRoles(expression: String): String {
            val role = roleColor.find(expression) ?: return expression
            return withoutRoles(expression.removeRange(role.range.first, minOf(closingParenthesis(expression, role.range.last + 1) + 1, expression.length)))
        }
        val copies = Regex("""\bColor\s+(\w+)\s*=\s*([^;]*);""").findAll(code)
            .filter { themeRead.containsMatchIn(withoutRoles(it.groupValues[2])) }
            .map { it.groupValues[1] }.toSet()
        return colorKeeper.findAll(code).filter { call ->
            val kept = withoutRoles(code.substring(call.range.last + 1, closingParenthesis(code, call.range.last + 1)))
            themeRead.containsMatchIn(kept) || copies.any { Regex("\\b$it\\b").containsMatchIn(kept) }
        }.map { call ->
            val line = code.substring(0, call.range.first).count { it == '\n' } + 1
            "${sourceFile.path.replace('\\', '/')}:$line: ${call.value.trim()}...) keeps a theme color by value; use ThemeColor.of"
        }.toList()
    }

    fun themeColorGetters(flatUiSupport: String): Set<String> =
        Regex("""\bstatic\s+Color\s+(\w+)\s*\(""").findAll(flatUiSupport).map { it.groupValues[1] }.toSet() - setOf("blend", "color")

    // Leaf packages must not refer to higher-level packages in code (imports or
    // fully qualified names). Literals are ignored: resource bundle base names
    // such as "com.microproject.configuration.meta" are data, not type references.
    fun packageLayerViolations(sourceFile: File, forbiddenPackages: List<String>): List<String> {
        val originalLines = sourceFile.readLines()
        return javaCodeOnly(sourceFile.readText().replace("\r\n", "\n")).split('\n').mapIndexedNotNull { index, code ->
            forbiddenPackages.firstOrNull { forbidden ->
                Regex("(?<![A-Za-z0-9_$])${Regex.escape(forbidden)}(?:[A-Za-z0-9_$.]*)(?![A-Za-z0-9_$])")
                    .containsMatchIn(code)
            }?.let { forbidden ->
                "${sourceFile}:${index + 1}: forbidden package '$forbidden': ${originalLines.getOrElse(index) { "" }}"
            }
        }
    }

    // Core infrastructure packages that must stay leaves of the core package graph (#1869).
    val coreLeafPackages = listOf("util", "datatype", "i18n")
    val coreLeafForbiddenPackages = listOf(
        "com.microproject.model", "com.microproject.schedule", "com.microproject.field",
        "com.microproject.node", "com.microproject.configuration"
    )

    // Module-internal leaf packages (#2023).  The reports text and model packages
    // measure and lay out report rows, so rendering must not reach back into them.
    // The exchange writer registry and value converters name no format package,
    // so a format adapter cannot become a dependency of them.
    data class ModuleLeafRule(val packageRoot: String, val leaves: Map<String, List<String>>)

    val moduleLeafRules = mapOf(
        "microproject_ui" to ModuleLeafRule(
            "com.microproject.ui",
            mapOf(
                "theme" to listOf("com.microproject.ui.frame.", "com.microproject.ui.view."),
                "util" to listOf("com.microproject.ui.dialog.", "com.microproject.ui.frame.", "com.microproject.ui.view."),
                "i18n" to listOf("com.microproject.ui.dialog.", "com.microproject.ui.util.")
            )
        ),
        "microproject_reports" to ModuleLeafRule(
            "com.microproject.reports",
            mapOf(
                "model" to listOf("com.microproject.reports.render"),
                "text" to listOf(
                    "com.microproject.reports.adapter", "com.microproject.reports.model",
                    "com.microproject.reports.render"
                )
            )
        ),
        "microproject_exchange" to ModuleLeafRule(
            "com.microproject.exchange",
            mapOf(
                "mpxj" to listOf(
                    "com.microproject.exchange.mpx.converter", "com.microproject.exchange.serialize",
                    "com.microproject.exchange.xlsx"
                ),
                "converter.type" to listOf(
                    "com.microproject.exchange.mpx.converter", "com.microproject.exchange.serialize",
                    "com.microproject.exchange.xlsx"
                )
            )
        )
    )

    // A leaf rule must scan at least one source file; a moved or misspelled package
    // directory must fail the gate instead of silently disabling the check.
    fun moduleLeafViolations(moduleDir: File, rule: ModuleLeafRule, allSources: Set<File>): List<String> =
        rule.leaves.entries.flatMap { (leaf, forbidden) ->
            val leafDir = File(moduleDir,
                "src/main/java/${rule.packageRoot.replace('.', '/')}/${leaf.replace('.', '/')}")
            val sources = allSources.filter { it.extension == "java" && it.toPath().startsWith(leafDir.toPath()) }
            if (sources.isEmpty())
                throw GradleException("Leaf package rule for ${rule.packageRoot}.$leaf scans no sources; " +
                    "update the rule when the package moves: $leafDir")
            sources.flatMap { sourceFile -> packageLayerViolations(sourceFile, forbidden) }
        }

    // Match internal names and resource keys, while leaving display text and historical
    // license/attribution lines untouched. Open-project commands are a separate concept.
    fun legacyNameReference(path: String, line: String, properties: Boolean): String? {
        var item = line.trim().replace(Regex("\\s+"), " ")
        if (properties) {
            if (item.isEmpty() || item.startsWith("#") || item.startsWith("!")) return null
            item = item.takeWhile { it != '=' && it != ':' && !it.isWhitespace() }
        } else if ((item.startsWith("*") || item.startsWith("//")) &&
            Regex("Copyright|@author|http://www\\.projectlibre\\.com", RegexOption.IGNORE_CASE).containsMatchIn(item)) {
            return null
        }
        val pattern = Regex("projectlibre|openproj(?!ect)", RegexOption.IGNORE_CASE)
        return if (pattern.containsMatchIn(item)) "$path\t$item" else null
    }

    fun validUiExchangeDependencies(scopes: Set<String>, onCompilePath: Boolean, onRuntimePath: Boolean): Boolean =
        scopes == setOf("runtimeOnly") && !onCompilePath && onRuntimePath

    val uiWorkflowRules = listOf(
        "exchange implementation" to Regex("""\bcom\s*\.\s*microproject\s*\.\s*exchange\s*\."""),
        "document options" to Regex("""\bnew\s+(?:com\s*\.\s*microproject\s*\.\s*session\s*\.\s*)?(?:Load|Save)Options\s*\("""),
        "report generation" to Regex("""\b(?:ReportCsvWriter\s*\.\s*write(?:Custom)?|ReportModelFactory\s*\.\s*create)\s*\("""),
        "static report import" to Regex("""\bimport\s+static\s+com\s*\.\s*microproject\s*\.\s*reports\s*\.\s*model\s*\.\s*(?:ReportCsvWriter|ReportModelFactory)\s*\.""")
    )

    fun uiWorkflowViolations(source: File): List<String> {
        val code = javaCodeOnly(source.readText())
        return uiWorkflowRules.mapNotNull { (rule, pattern) ->
            pattern.find(code)?.let { match ->
                val line = code.take(match.range.first).count { it == '\n' } + 1
                "$source:$line: $rule must go through the application workflow"
            }
        }
    }


    fun sourcesAt(files: Set<File>, sourceRoot: File): List<File> =
        files.filter { it.toPath().startsWith(sourceRoot.toPath()) }

    fun runtimeClasspathOf(report: File): List<Pair<String, String>> =
        report.readLines().filter { it.isNotEmpty() }.map { it.substringBefore('\t') to it.substringAfter('\t') }

    fun containsExchange(root: org.gradle.api.artifacts.result.ResolvedComponentResult): Boolean {
        val seen = mutableSetOf<org.gradle.api.artifacts.component.ComponentIdentifier>()
        val pending = java.util.ArrayDeque<org.gradle.api.artifacts.result.ResolvedComponentResult>()
        pending.add(root)
        while (pending.isNotEmpty()) {
            val node = pending.removeFirst()
            if (!seen.add(node.id)) continue
            if ((node.id as? org.gradle.api.artifacts.component.ProjectComponentIdentifier)?.projectPath == ":microproject_exchange")
                return true
            node.dependencies.filterIsInstance<org.gradle.api.artifacts.result.ResolvedDependencyResult>()
                .forEach { pending.add(it.selected) }
        }
        return false
    }
}

abstract class VerifyUiExchangeClasspathTask : DefaultTask() {
    @get:Input abstract val declarationScopes: SetProperty<String>
    @get:Input abstract val compileContainsExchange: Property<Boolean>
    @get:Input abstract val runtimeContainsExchange: Property<Boolean>

    @TaskAction fun verify() {
        val scopes = declarationScopes.get()
        val compile = compileContainsExchange.get()
        val runtime = runtimeContainsExchange.get()
        require(ArchitectureRules.validUiExchangeDependencies(scopes, compile, runtime)) {
            "UI requires exchange only at runtime. Configurations: $scopes, compileClasspath=$compile, runtimeClasspath=$runtime"
        }
    }
}

abstract class VerifyArchitectureBoundariesTask : DefaultTask() {
    @get:Internal abstract val rootDirectory: DirectoryProperty
    @get:Input abstract val modulePaths: MapProperty<String, String>
    @get:Input abstract val projectDependencies: MapProperty<String, List<String>>
    @get:Input abstract val apiDependencies: MapProperty<String, List<String>>
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sourceFiles: ConfigurableFileCollection
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val moduleProductionSources: ConfigurableFileCollection
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val policyFiles: ConfigurableFileCollection

    @TaskAction fun verify() = with(ArchitectureRules) {
        val root = rootDirectory.get().asFile
        val expectedProjectDependencies = mapOf<String, Set<String>>(
            "microproject_contrib" to emptySet(),
            "microproject_contracts" to emptySet(),
            "microproject_task_commands" to setOf("microproject_contracts"),
            "microproject_gantt_geometry" to emptySet(),
            "microproject_ccpm" to emptySet(),
            "microproject_core" to setOf("microproject_ccpm", "microproject_contrib", "microproject_contracts"),
            "microproject_application" to setOf("microproject_core"),
            "microproject_exchange" to setOf("microproject_contrib", "microproject_core"),
            "microproject_reports" to setOf("microproject_contrib", "microproject_core"),
            "microproject_ribbon" to emptySet(),
            "microproject_ui" to setOf(
                "microproject_task_commands",
                "microproject_gantt_geometry",
                "microproject_application", "microproject_contrib", "microproject_core",
                "microproject_exchange", "microproject_reports", "microproject_ribbon"
            )
        )
        val configuredModules = modulePaths.get().keys
        require(configuredModules == expectedProjectDependencies.keys) {
            "Architecture allowlist must cover exactly the configured microproject modules. " +
                "configured=${configuredModules.sorted()}, " +
                "allowlisted=${expectedProjectDependencies.keys.sorted()}"
        }
        expectedProjectDependencies.forEach { (module, expected) ->
            val actual = projectDependencies.get().getValue(module).toSet()
            val removable = requireArchitectureSubset("project dependency graph", module, expected, actual)
            if (removable.isNotEmpty()) {
                logger.lifecycle("Architecture allowlist for $module can shrink: no longer uses ${removable.sorted()}")
            }
        }

        val uiSources = root.resolve("modules/microproject_ui/src/main/java")
        val workflowViolations = sourcesAt(sourceFiles.files, uiSources).filter { it.extension == "java" }
            .flatMap { uiWorkflowViolations(it) }.toList()
        require(workflowViolations.isEmpty()) { workflowViolations.joinToString("\n") }
        val themeGetters = themeColorGetters(uiSources.resolve("com/microproject/ui/util/FlatUiSupport.java").readText())
        val keptColors = sourcesAt(sourceFiles.files, uiSources).filter { it.extension == "java" }
            .flatMap { keptThemeColorViolations(it, themeGetters) }.toList()
        require(keptColors.isEmpty()) { "Components must not keep theme colors by value:\n" + keptColors.joinToString("\n") }

        val moduleDocDrift = moduleDocumentationDrift(
            configuredModules,
            root.resolve("README.md").readText(),
            root.resolve("docs/architecture/ADR-0001-module-boundaries-and-java25.md").readText()
        )
        require(moduleDocDrift.isEmpty()) {
            "Module documentation does not match settings.gradle.kts:\n" + moduleDocDrift.joinToString("\n")
        }

        val allowedApiDependencies = mapOf<String, Set<String>>(
            // contrib exposes only com.microproject.contrib/org.jdesktop APIs;
            // third-party implementation details must not leak to consumers.
            "microproject_contrib" to emptySet(),
            "microproject_contracts" to emptySet(),
            "microproject_task_commands" to emptySet(),
            "microproject_gantt_geometry" to emptySet(),
            "microproject_ccpm" to emptySet(),
            "microproject_core" to setOf(":microproject_contracts"),
            "microproject_application" to emptySet(),
            "microproject_exchange" to emptySet(),
            "microproject_reports" to emptySet(),
            "microproject_ribbon" to emptySet(),
            "microproject_ui" to emptySet()
        )
        allowedApiDependencies.forEach { (module, allowed) ->
            val actual = apiDependencies.get().getValue(module).toSet()
            requireArchitectureSet("public API dependencies", module, allowed, actual)
        }

        val boundaryRules = mapOf(
            "microproject_core" to listOf("com.microproject.application", "com.microproject.reports", "com.microproject.ui"),
            "microproject_application" to listOf("com.microproject.exchange", "com.microproject.reports", "com.microproject.ui"),
            "microproject_reports" to listOf("com.microproject.application", "com.microproject.exchange", "com.microproject.ui"),
            "microproject_exchange" to listOf("com.microproject.application", "com.microproject.reports", "com.microproject.ui"),
            "microproject_ribbon" to listOf("com.microproject.application", "com.microproject.core", "com.microproject.exchange", "com.microproject.menu", "com.microproject.pm", "com.microproject.reports", "com.microproject.ui", "com.microproject.util")
        )

        boundaryRules.forEach { (module, forbiddenPackages) ->
            val sourceRoot = File(modulePaths.get().getValue(module), "src/main")
            sourcesAt(sourceFiles.files, sourceRoot).forEach { sourceFile ->
                architectureSourceBoundaryViolations(sourceFile, forbiddenPackages)
                    .forEach { violation ->
                        throw GradleException("Independent boundary violation in $violation")
                    }
            }
        }

        val coreSourceRoot = File(modulePaths.get().getValue("microproject_core"), "src/main/java")
        val leafViolations = coreLeafPackages.flatMap { leaf ->
            sourcesAt(sourceFiles.files, coreSourceRoot.resolve("com/microproject/$leaf")).filter { it.extension == "java" }
                .flatMap { sourceFile -> packageLayerViolations(sourceFile, coreLeafForbiddenPackages) }
        }
        require(leafViolations.isEmpty()) {
            "Core leaf packages ${coreLeafPackages} must not depend on higher-level packages " +
                "${coreLeafForbiddenPackages}; move the type down, move the code to the caller, or pass a value:\n" +
                leafViolations.joinToString("\n")
        }

        moduleLeafRules.forEach { (module, rule) ->
            val moduleDir = File(modulePaths.get().getValue(module))
            val violations = moduleLeafViolations(moduleDir, rule, sourceFiles.files)
            require(violations.isEmpty()) {
                "Leaf packages of $module must not depend on higher-level packages of the same module; " +
                    "move the type down, move the code to the caller, or pass a value:\n" +
                    violations.joinToString("\n")
            }
        }

        val presentationDebtFile = root.resolve("docs/architecture/core-presentation-debt.txt")
        val debt = corePresentationDebt(presentationDebtFile)
        require(debt.undocumented.isEmpty()) {
            "Every core presentation debt entry needs a preceding '# reason:' line with its purpose and compatibility constraint:\n" +
                debt.undocumented.sorted().joinToString("\n") { "  $it" }
        }
        val actualPresentationReferences = sourcesAt(sourceFiles.files, coreSourceRoot).filter { it.extension == "java" }
            .flatMap { sourceFile -> corePresentationReferences(sourceFile, coreSourceRoot) }
            .toSet()
        val presentationViolations = corePresentationBoundaryViolations(
            actualPresentationReferences,
            debt.references
        )
        require(presentationViolations.isEmpty()) {
            "Core presentation boundary debt changed; new imports need an explicit migration decision and removed references must update the allowlist:\n" +
                presentationViolations.joinToString("\n")
        }

        // exchange and reports are adapters: Swing/AWT stays frozen at the references
        // recorded in their ledgers (#1875).
        listOf(
            Triple("exchange", "modules/microproject_exchange/src/main/java", "docs/architecture/exchange-presentation-debt.txt"),
            Triple("reports", "modules/microproject_reports/src/main/java", "docs/architecture/reports-presentation-debt.txt"),
        ).forEach { (scope, sourcePath, ledgerPath) ->
            val sourceRoot = root.resolve(sourcePath)
            val ledger = corePresentationDebt(root.resolve(ledgerPath))
            require(ledger.undocumented.isEmpty()) {
                "Every $scope presentation debt entry needs a preceding '# reason:' line:\n" +
                    ledger.undocumented.sorted().joinToString("\n") { "  $it" }
            }
            val actual = sourcesAt(sourceFiles.files, sourceRoot).filter { it.extension == "java" }
                .flatMap { sourceFile -> adapterPresentationReferences(sourceFile, sourceRoot) }
                .toSet()
            val violations = corePresentationBoundaryViolations(actual, ledger.references, scope, ledgerPath)
            require(violations.isEmpty()) {
                "The $scope module must not gain Swing/AWT references; move the code to the UI or record a reviewed reason in $ledgerPath:\n" +
                    violations.joinToString("\n")
            }
        }

        // A legacy class-name key is persisted in old POD options.  Keep this
        // compatibility adapter narrow and explicit; all other legacy FQNs are
        // still rejected, including new reflection/package leaks.
        val legacyNamespaceAllowlist = mapOf(
            "modules/microproject_core/src/main/java/com/microproject/persistence/PodFormatIdentifiers.java" to setOf(
                "com.projectlibre1", "com.projectlibre1.exchange.LocalFileImporter", "com.projectlibre.exchange.LocalFileImporter"
            ),
        )
        val legacyFqnPattern = Regex("(?<![A-Za-z0-9_$])com\\.projectlibre(?:1)?(?:\\.[A-Za-z0-9_$]+)*(?![A-Za-z0-9_$])")
        val legacyNamespaceReferences = moduleProductionSources.files.flatMap { sourceFile ->
            val relative = sourceFile.relativeTo(root).invariantSeparatorsPath
            val allowed = legacyNamespaceAllowlist[relative].orEmpty()
            sourceFile.readLines().flatMapIndexed { index, line ->
                legacyFqnPattern.findAll(line.substringBefore("//")).mapNotNull { match ->
                    val token = match.value
                    if (allowed.any { token == it || (it == "com.projectlibre1" && token.startsWith("$it.")) }) {
                        null
                    } else {
                        "${sourceFile}:${index + 1}: $line"
                    }
                }.toList()
            }
        }
        require(legacyNamespaceReferences.isEmpty()) {
            "Legacy com.projectlibre namespace leaked outside the explicit compatibility allowlist:\n" + legacyNamespaceReferences.joinToString("\n")
        }

    }
}

abstract class VerifyArchitectureBoundaryFixturesTask : DefaultTask() {
    @TaskAction fun verify() = with(ArchitectureRules) {
        val fixtureRoot = temporaryDir.resolve("architecture-boundary-fixtures")
        fixtureRoot.deleteRecursively()
        fixtureRoot.mkdirs()
        val fixture = fixtureRoot.resolve("ForbiddenImport.java")
        try {
            fixture.writeText(
                "package com.microproject.core;\n" +
                    "import com.microproject.exchange.MpoFileImporter;\n" +
                    "class ForbiddenImport { Object load() { return Class.forName(\"com.microproject.exchange.MpoFileImporter\"); } }\n"
            )
            val detected = architectureSourceBoundaryViolations(fixture, listOf("com.microproject.exchange"))
            require(detected.size == 2) {
                "Architecture boundary fixture must reject both direct and reflective FQNs; detected=$detected"
            }

            val runtimeOnly = setOf("runtimeOnly")
            require(validUiExchangeDependencies(runtimeOnly, false, true))
            require(!validUiExchangeDependencies(runtimeOnly, true, true))
            require(!validUiExchangeDependencies(runtimeOnly, false, false))
            require(!validUiExchangeDependencies(emptySet(), false, true))
            for (scope in listOf("api", "implementation", "compileOnly")) {
                require(!validUiExchangeDependencies(runtimeOnly + scope, false, true))
            }
            val workflowFixture = fixtureRoot.resolve("UiWorkflow.java")
            for (line in listOf(
                "import com.microproject.exchange.MpoFileImporter;",
                "com.microproject.exchange.MidnightCrossingCalendars.isPresentIn(file);",
                "new /* keep out */ LoadOptions\n();", "new com.microproject.session.SaveOptions();",
                "ReportCsvWriter\n.write(model, out);", "ReportModelFactory . create(def, fields, data, name);",
                "import static com.microproject.reports.model.ReportCsvWriter.write;",
                "import static com.microproject.reports.model.ReportModelFactory.*;"
            )) {
                workflowFixture.writeText(line)
                require(uiWorkflowViolations(workflowFixture).isNotEmpty()) { "UI boundary accepted $line" }
            }
            workflowFixture.writeText(
                "// new LoadOptions();\n/* ReportCsvWriter.write(model, out); */\n" +
                    "String label = \"com.microproject.exchange.MpoFileImporter\";\n" +
                    "new com.microproject.reports.render.ReportPrintable(model);"
            )
            require(uiWorkflowViolations(workflowFixture).isEmpty()) { "UI rendering must remain allowed" }

            val colorFixture = fixtureRoot.resolve("KeptThemeColor.java")
            colorFixture.writeText(
                "class KeptThemeColor {\n" +
                    "  void style(JComponent c) {\n" +
                    "    c.setBackground(FlatUiSupport.panelBackground());\n" +
                    "    c.setBorder(BorderFactory.createLineBorder(\n      MicroProjectTheme.tokens().borderColor()));\n" +
                    "    Color copy = UIManager.getColor(\"Label.foreground\");\n" +
                    "    c.setForeground(copy);\n" +
                    "    c.setBackground(ThemeColor.of(FlatUiSupport::panelBackground));\n" +
                    "    c.setForeground(ThemeColor.of(() -> mix(FlatUiSupport.panelBackground(), Color.RED)));\n" +
                    "    // c.setBackground(FlatUiSupport.panelBackground());\n" +
                    "    g.setColor(FlatUiSupport.panelBackground());\n" +
                    "    c.setBackground(Color.RED);\n" +
                    "    c.setBackground(tokens.appBackground());\n" +
                    "  }\n" +
                    "}\n"
            )
            val keptDetected = keptThemeColorViolations(colorFixture, setOf("panelBackground"))
            require(keptDetected.size == 4 && listOf(3, 4, 7, 13).withIndex().all { (index, line) ->
                keptDetected[index].contains("KeptThemeColor.java:$line:") }) {
                "Kept theme color fixture must reject a direct copy, a border, a copied variable and a token, " +
                    "and accept roles, comments, painting and fixed colors; detected=$keptDetected"
            }

            val leafFixture = fixtureRoot.resolve("LeafReachesUp.java")
            leafFixture.writeText(
                "package com.microproject.util;\n" +
                    "import com.microproject.model.task.Task;\n" +
                    "// com.microproject.node.Node in a comment is ignored\n" +
                    "class LeafReachesUp {\n" +
                    "  String bundle = \"com.microproject.configuration.meta\";\n" +
                    "  String text = \"\"\"\n" +
                    "    com.microproject.schedule.Schedule in a text block\n" +
                    "    \"\"\";\n" +
                    "  /* com.microproject.field.Field\n" +
                    "     spans lines */\n" +
                    "  Object v = com.microproject.field.Field.MULTIPLE_VALUES;\n" +
                    "}\n"
            )
            val leafDetected = packageLayerViolations(leafFixture, coreLeafForbiddenPackages)
            require(leafDetected.size == 2 &&
                leafDetected[0].contains("LeafReachesUp.java:2:") &&
                leafDetected[1].contains("LeafReachesUp.java:11:")) {
                "Leaf package fixture must reject an upward import and a fully qualified reference, " +
                    "and ignore comments and literals; detected=$leafDetected"
            }
            leafFixture.writeText("package com.microproject.util;\nimport com.microproject.modelling.X;\nimport com.microproject.util.Y;\nclass Ok {}\n")
            require(packageLayerViolations(leafFixture, listOf("com.microproject.model")).size == 1) {
                "Leaf package fixture treats com.microproject.model as a prefix, matching model* packages."
            }

            val reportsLeafFixture = fixtureRoot.resolve("ReportsLeafReachesUp.java")
            reportsLeafFixture.writeText(
                "package com.microproject.reports.text;\n" +
                    "import com.microproject.reports.render.ReportFontProvider;\n" +
                    "// com.microproject.reports.model.ReportModel in a comment is ignored\n" +
                    "class ReportsLeafReachesUp {\n" +
                    "  Class<?> data = com.microproject.reports.adapter.DataSource.class;\n" +
                    "  String key = \"com.microproject.reports.render.ReportPrintable\";\n" +
                    "}\n"
            )
            val reportsLeafDetected = packageLayerViolations(reportsLeafFixture,
                moduleLeafRules.getValue("microproject_reports").leaves.getValue("text"))
            require(reportsLeafDetected.size == 2 &&
                reportsLeafDetected[0].contains("ReportsLeafReachesUp.java:2:") &&
                reportsLeafDetected[1].contains("ReportsLeafReachesUp.java:5:")) {
                "Reports leaf fixture must reject an upward import and a fully qualified reference, " +
                    "and ignore comments and literals; detected=$reportsLeafDetected"
            }

            val uiLeaves = moduleLeafRules.getValue("microproject_ui").leaves
            val themeFixture = fixtureRoot.resolve("ThemeBoundary.java")
            themeFixture.writeText(
                "package com.microproject.ui.theme;\n" +
                    "import java.awt.Container;\n" +
                    "class Bad { Object owner = com.microproject.ui.frame.GraphicManager.getInstance();\n" +
                    "  Object icons = com.microproject.ui.view.IconManager.getIcon(\"a\"); }\n"
            )
            val themeDetected = packageLayerViolations(themeFixture, uiLeaves.getValue("theme"))
            require(themeDetected.size == 2 && themeDetected[0].contains("ThemeBoundary.java:3:") &&
                themeDetected[1].contains("ThemeBoundary.java:4:")) {
                "Theme code may use AWT containers but must not reach into the frame or view layer; detected=$themeDetected"
            }
            val uiFixture = fixtureRoot.resolve("UiBoundary.java")
            uiFixture.writeText(
                "package com.microproject.ui.util;\n" +
                    "import com.microproject.ui.i18n.UsabilityText;\n" +
                    "import com.microproject.ui.dialog.UsabilityStrings;\n"
            )
            require(packageLayerViolations(uiFixture, uiLeaves.getValue("util")).single()
                .contains("UiBoundary.java:3:")) {
                "Popup utilities may use shared UI text, but must not import a dialog."
            }
            uiFixture.writeText(
                "package com.microproject.ui.util;\n" +
                    "import com.microproject.ui.theme.ThemeColor;\n" +
                    "class Bad { Object owner = com.microproject.ui.frame.GraphicManager.getInstance(); }\n"
            )
            require(packageLayerViolations(uiFixture, uiLeaves.getValue("util")).single()
                .contains("UiBoundary.java:3:")) {
                "Shared UI utilities must not reach into the frame layer."
            }
            uiFixture.writeText(
                "package com.microproject.ui.i18n;\n" +
                    "class UiBoundary {\n" +
                    "  String bundle = \"com.microproject.ui.dialog.usability\";\n" +
                    "  Class<?> dialog = com.microproject.ui.dialog.InformationDialog.class;\n" +
                    "  Class<?> util = com.microproject.ui.util.PopupDialogSupport.class;\n" +
                    "}\n"
            )
            val uiTextDetected = packageLayerViolations(uiFixture, uiLeaves.getValue("i18n"))
            require(uiTextDetected.size == 2 && uiTextDetected[0].contains("UiBoundary.java:4:") &&
                uiTextDetected[1].contains("UiBoundary.java:5:")) {
                "UI text may use a bundle name, but must not depend on a dialog or popup utility."
            }

            val presentationFixture = fixtureRoot.resolve("NewPresentationDependency.java")
            presentationFixture.writeText(
                "package com.microproject.core;\n" +
                    "import javax.swing.JButton;\n" +
                    "class NewPresentationDependency { JButton button; }\n"
            )
            val presentationReferences = corePresentationReferences(presentationFixture, fixtureRoot)
            val presentationViolations = corePresentationBoundaryViolations(presentationReferences, emptySet())
            require(presentationViolations.any { it.contains("javax.swing.JButton") }) {
                "Architecture fixture must reject a new Swing dependency in core."
            }

            listOf("exchange", "reports").forEach { scope ->
                val adapterFixture = fixtureRoot.resolve("NewAdapterSwingDependency.java")
                adapterFixture.writeText(
                    "package com.microproject.$scope;\n" +
                        "class NewAdapterSwingDependency { Runnable r = () -> javax.swing.SwingUtilities.invokeLater(() -> {}); java.awt.Color c; }\n"
                )
                val adapterViolations = corePresentationBoundaryViolations(
                    adapterPresentationReferences(adapterFixture, fixtureRoot), emptySet(), scope,
                    "docs/architecture/$scope-presentation-debt.txt")
                require(adapterViolations.firstOrNull() == "New $scope presentation references:" &&
                    adapterViolations.any { it.contains("javax.swing.SwingUtilities.invokeLater") } &&
                    adapterViolations.any { it.contains("java.awt.Color") }) {
                    "Architecture fixture must reject a new Swing/AWT dependency in $scope."
                }
                val uiFixture = fixtureRoot.resolve("UiPackageOnly.java")
                uiFixture.writeText("package com.microproject.$scope;\nclass UiPackageOnly { String printName = \"com.microproject.print\"; }\n")
                require(adapterPresentationReferences(uiFixture, fixtureRoot).isEmpty()) {
                    "The adapter Swing/AWT gate must only match javax.swing and java.awt."
                }
            }

            val debtFixture = fixtureRoot.resolve("core-presentation-debt.txt")
            val debtEntry = "com/microproject/Fixture.java\tjavax.swing.JButton"
            debtFixture.writeText("$debtEntry\n")
            require(corePresentationDebt(debtFixture).undocumented == listOf(debtEntry)) {
                "Debt fixture must reject an entry without a reason line."
            }
            debtFixture.writeText(
                "# reason: Fixture reason with a documented purpose and compatibility constraint.\n$debtEntry\n"
            )
            val documentedDebt = corePresentationDebt(debtFixture)
            require(documentedDebt.undocumented.isEmpty() && documentedDebt.references == setOf(debtEntry)) {
                "Debt fixture must accept an entry after a reason line."
            }

            val retiredPackageFixture = fixtureRoot.resolve("RetiredPackage.java")
            listOf("com.microproject.pm", "com.microproject.grouping.core.model",
                "com.microproject.server.data", "com.microproject.offline_graphics").forEach { name ->
                retiredPackageFixture.writeText("package $name;\nclass RetiredPackage {}\n")
                require(retiredMainPackage(retiredPackageFixture) == name) {
                    "Naming fixture must reject retired package $name"
                }
            }
            retiredPackageFixture.writeText("package com.microproject.model.task;\nclass CurrentPackage {}\n")
            require(retiredMainPackage(retiredPackageFixture) == null) {
                "Naming fixture must allow the current model package"
            }
            retiredPackageFixture.writeText("package com.microproject.pmhelper;\nclass SimilarPackage {}\n")
            require(retiredMainPackage(retiredPackageFixture) == null) {
                "Naming fixture must respect package boundaries"
            }

            var projectDependencyRejected = false
            try {
                requireArchitectureSubset("project dependency graph", "fixture", setOf("microproject_core"), setOf("microproject_core", "microproject_exchange"))
            } catch (_: IllegalArgumentException) {
                projectDependencyRejected = true
            }
            require(projectDependencyRejected) { "Architecture fixture must reject an undeclared project dependency." }
            val removable = requireArchitectureSubset("project dependency graph", "fixture",
                setOf("microproject_core", "microproject_exchange"), setOf("microproject_core"))
            require(removable == setOf("microproject_exchange")) {
                "Architecture fixture must accept a removed dependency and report it as removable; removable=$removable"
            }

            val fixtureModules = setOf("microproject_core", "microproject_ui")
            val goodReadme = "The Gradle build has two production modules, listed"
            val goodAdr = "source of truth for the two production modules:\n\n1. `microproject_core`\n2. `microproject_ui`\n"
            require(moduleDocumentationDrift(fixtureModules, goodReadme, goodAdr).isEmpty()) {
                "Module documentation fixture must accept matching README and ADR text."
            }
            val staleAdr = goodAdr.replace("2. `microproject_ui`", "2. `microproject_ui`\n3. `microproject_bootstrap`")
            require(moduleDocumentationDrift(fixtureModules, goodReadme.replace("two", "three"), staleAdr).size == 2) {
                "Module documentation fixture must reject a stale README count and a stale ADR module list."
            }

            var apiDependencyRejected = false
            try {
                requireArchitectureSet("public API dependencies", "fixture", emptySet(), setOf("org.bad:leak"))
            } catch (_: IllegalArgumentException) {
                apiDependencyRejected = true
            }
            require(apiDependencyRejected) { "Architecture fixture must reject an API dependency leak." }
        } finally {
            fixtureRoot.deleteRecursively()
        }

    }
}

abstract class VerifyNamingConventionsTask : DefaultTask() {
    @get:Internal abstract val rootDirectory: DirectoryProperty
    @get:Input abstract val rootProjectName: Property<String>
    @get:Input abstract val modulePaths: MapProperty<String, String>
    @get:Input abstract val artifactNames: MapProperty<String, String>
    @get:Input abstract val moduleDirectories: SetProperty<String>
    @get:Input abstract val minimumRelease: Property<Int>
    @get:Input abstract val toolchainVersion: Property<Int>
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val productionSources: ConfigurableFileCollection
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val legacyNameSources: ConfigurableFileCollection
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val typoScanFiles: ConfigurableFileCollection
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val apiSourceFiles: ConfigurableFileCollection
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val declarationSources: ConfigurableFileCollection
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val policyFiles: ConfigurableFileCollection

    @TaskAction fun verify() = with(ArchitectureRules) {
        val root = rootDirectory.get().asFile
        val retiredDeclarations = productionSources.files.mapNotNull { source ->
            retiredMainPackage(source)?.let { name ->
                "${source.relativeTo(root).invariantSeparatorsPath}: $name"
            }
        }.sorted()
        require(retiredDeclarations.isEmpty()) {
            "Retired production packages must not be reintroduced:\n" + retiredDeclarations.joinToString("\n")
        }

        val allowlistFile = root.resolve("docs/architecture/legacy-name-allowlist.tsv")
        val allowedLegacyNames = allowlistFile.readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map { entry ->
            val columns = entry.split("\t", limit = 3)
            require(columns.size == 3 && columns[2].isNotBlank()) { "Legacy-name exception requires a reason: $entry" }
            "${columns[0]}\t${columns[1]}"
        }.groupingBy { it }.eachCount()
        val actualLegacyNames = legacyNameSources.files.flatMap { source ->
            val relative = source.relativeTo(root).invariantSeparatorsPath
            source.readLines().mapNotNull { legacyNameReference(relative, it, source.name.contains(".properties")) }
        }.groupingBy { it }.eachCount()
        val unexpectedNames = actualLegacyNames.filter { (name, count) -> count > (allowedLegacyNames[name] ?: 0) }
        val obsoleteExceptions = allowedLegacyNames.filter { (name, count) -> count > (actualLegacyNames[name] ?: 0) }
        require(unexpectedNames.isEmpty() && obsoleteExceptions.isEmpty()) {
            "Legacy-name inventory changed; resolve new names or update justified exceptions:\n" +
                unexpectedNames.keys.sorted().joinToString("\n") { "+ $it" } + "\n" +
                obsoleteExceptions.keys.sorted().joinToString("\n") { "- $it" }
        }
        check(legacyNameReference("fixture.java", "String projectlibreVariable;", false) != null)
        check(legacyNameReference("fixture.properties", "Title.ProjectLibreError=value", true) != null)
        check(legacyNameReference("fixture.properties", "Title.ProjectLibreError: value", true) != null)
        check(legacyNameReference("fixture.properties", "Title.ProjectLibreError value", true) != null)
        check(legacyNameReference("fixture.properties", "Title.Error=ProjectLibre display text", true) == null)
        check(legacyNameReference("fixture.java", "void openProject() {}", false) == null)

        // Gradle identifiers are lower-case for path portability; the
        // user-visible product name intentionally retains its capital P.
        val expectedModules = setOf(
            "microproject_contrib",
            "microproject_core",
            "microproject_contracts",
            "microproject_task_commands",
            "microproject_gantt_geometry",
            "microproject_ccpm",
            "microproject_application",
            "microproject_ui",
            "microproject_exchange",
            "microproject_reports",
            "microproject_ribbon"
        )
        val configuredModules = modulePaths.get().keys
        require(configuredModules == expectedModules) {
            "Naming policy requires exactly the configured microproject_* modules. " +
                "configured=${configuredModules.sorted()}, expected=${expectedModules.sorted()}"
        }
        require(rootProjectName.get() == "microproject") {
            "The Gradle root identity must remain 'microproject'; use 'microProject' only for product branding."
        }
        // Issue #529: the logical project name and the on-disk project directory
        // are both part of the build contract. This catches a partially renamed
        // module while allowing unreferenced legacy folders to remain for audit.
        val modulesRoot = root.resolve("modules").canonicalFile
        val expectedProjectDirs = expectedModules.associateWith { module ->
            modulesRoot.resolve(module).canonicalFile
        }
        val actualProjectDirs = expectedModules.associateWith { module ->
            File(modulePaths.get().getValue(module)).canonicalFile
        }
        require(actualProjectDirs == expectedProjectDirs) {
            "Each active module must live at modules/<microproject_* name>; " +
                "actual=${actualProjectDirs.mapValues { it.value.path }}, " +
                "expected=${expectedProjectDirs.mapValues { it.value.path }}"
        }
        expectedProjectDirs.forEach { (module, directory) ->
            require(directory.isDirectory) {
                "Active module directory is missing for $module: $directory"
            }
        }
        val legacyProjectDirs = moduleDirectories.get().map(::File)
            .filter { it.name.startsWith("projectlibre_") }.map { it.canonicalFile }.toSet()
        require(legacyProjectDirs.intersect(actualProjectDirs.values.toSet()).isEmpty()) {
            "Legacy projectlibre_* directories must never be active Gradle projects: " +
                legacyProjectDirs.intersect(actualProjectDirs.values.toSet())
        }
        val retiredTypoProjectDirs = moduleDirectories.get().map(::File)
            .filter { it.name.startsWith("micrproject_") }
            .map { it.canonicalFile }
            .toSet()
        require(retiredTypoProjectDirs.isEmpty()) {
            "Retired micrproject_* module directories must not remain after the spelling migration: " +
                retiredTypoProjectDirs
        }
        expectedModules.forEach { module ->
            val artifactName = artifactNames.get().getValue(module)
            require(artifactName == module) {
                "The $module JAR must retain its stable microproject_* artifact name; actual=$artifactName"
            }
        }

        val settingsText = root.resolve("settings.gradle.kts").readText()
        require(!Regex("include\\(\\\"projectlibre_").containsMatchIn(settingsText)) {
            "Legacy projectlibre_* modules must not be reintroduced into settings.gradle.kts."
        }
        require(!settingsText.contains("micrproject")) {
            "The retired micrproject spelling must not be reintroduced into settings.gradle.kts."
        }

        // Check the executable build surface as well as the Gradle model. The
        // root build file is excluded because this gate intentionally names the
        // retired spelling in its diagnostic checks; historical documentation is
        // likewise not an executable build input.
        val retiredTypoReferences = typoScanFiles.files
            .filter { it.isFile }
            .flatMap { sourceFile ->
                sourceFile.readLines().mapIndexedNotNull { index, line ->
                    if (line.contains("micrproject")) "${sourceFile}:${index + 1}: $line" else null
                }
            }
        require(retiredTypoReferences.isEmpty()) {
            "The retired micrproject spelling leaked into an executable build input:\n" +
                retiredTypoReferences.joinToString("\n")
        }

        val retiredProductApis = listOf("ProjectLibreShell", "ProjectLibrePrintServiceImpl", "isProjectLibreFile", "PROJECTLIBRE_FILE_TYPE", "LoginDialog", "OpenProjectDialog")
        val retiredApiReferences = apiSourceFiles.files.filter { source ->
            val text = source.readText()
            retiredProductApis.any { text.contains(it) }
        }
        require(retiredApiReferences.isEmpty()) {
            "Retired product APIs must not return; use MicroProjectShell, isPodFile and POD_FILE_TYPE:\n" +
                retiredApiReferences.joinToString("\n")
        }

        // Package declarations are the source-namespace boundary. Legacy
        // ProjectLibre, the retired micrproject typo, and casing-variant
        // microProject declarations
        // are rejected. References to old names in compatibility strings, file
        // formats, or SafeObjectInput are intentionally not treated as a violation.
        val forbiddenDeclarations = mutableListOf<String>()
        declarationSources.files.forEach { sourceFile ->
            sourceFile.readLines().forEachIndexed { index, line ->
                val declaration = line.trim()
                if (declaration.startsWith("package com.projectlibre") ||
                    declaration.startsWith("package org.projectlibre") ||
                    declaration.startsWith("package com.microProject") ||
                    declaration.startsWith("package com.micrproject")) {
                    forbiddenDeclarations += "${sourceFile}:${index + 1}: $declaration"
                }
            }
        }
        require(forbiddenDeclarations.isEmpty()) {
            "Legacy ProjectLibre package declarations are not allowed in active sources:\n" +
                forbiddenDeclarations.joinToString("\n")
        }

        require(minimumRelease.get() >= 25 && toolchainVersion.get() >= 25) {
            "Active Java/toolchain baseline must remain Java 25 or newer."
        }
        val packagingBuild = root.resolve("build.gradle.kts").readText()
        require(packagingBuild.contains("--name\", \"microProject\"")) {
            "Windows packaging must use the user-visible microProject application name."
        }
        require(root.resolve("packaging/windows/launchers/microProject.cmd").isFile) {
            "The canonical microProject Windows launcher is missing."
        }
        require(root.resolve("packaging/windows/icons/microproject.ico").isFile) {
            "The canonical microproject Windows icon is missing."
        }

    }
}

abstract class VerifyTestTasksEnabledTask : DefaultTask() {
    @get:Input abstract val modulePaths: MapProperty<String, String>
    @get:Input abstract val testTaskStates: MapProperty<String, String>
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val testSources: ConfigurableFileCollection

    @TaskAction fun verify() {
        val disabled = modulePaths.get().flatMap { (module, path) ->
            listOf("test", "guiTest").mapNotNull { sourceSetName ->
                val sourceDirectory = File(path, "src/$sourceSetName/java")
                val hasSources = ArchitectureRules.sourcesAt(testSources.files, sourceDirectory).isNotEmpty()
                val state = testTaskStates.get().getValue("$module:$sourceSetName")
                when {
                    !hasSources -> null
                    state == "missing" -> ":$module: has src/$sourceSetName/java but no '$sourceSetName' task"
                    state == "disabled" -> ":$module: '$sourceSetName' task is disabled although src/$sourceSetName/java has sources"
                    else -> null
                }
            }
        }
        if (disabled.isNotEmpty()) throw GradleException("Test sources would not run:\n" + disabled.joinToString("\n") { "  $it" })
    }
}

abstract class VerifyDependencyAllowlistTask : DefaultTask() {
    @get:Input abstract val implementationDependencies: MapProperty<String, List<String>>
    @get:Input abstract val reportPaths: MapProperty<String, String>
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val runtimeReports: ConfigurableFileCollection

    @TaskAction fun verify() = with(ArchitectureRules) {
        // This is intentionally a group-level allowlist: versions are managed
        // centrally in libs.versions.toml, while this gate prevents a module
        // from quietly introducing an unrelated public/runtime dependency.
        val allowedGroups = setOf(
                    "com.fasterxml.jackson.core", "com.fasterxml.jackson.dataformat",
                    "com.formdev",
                    "commons-codec",
                    "commons-io", "commons-logging", "org.apache.commons",
                    "io.reactivex.rxjava3", "jakarta.xml.bind", "jakarta.activation",
                    "com.sun.istack",
                    "net.sf.mpxj",
                    "org.apache.logging.log4j", "org.apache.poi",
                    "org.apache.groovy", "org.glassfish.jaxb", "org.jfree", "org.slf4j",
                    "com.github.librepdf",
                    "org.netbeans.api", "org.junit", "com.github", "com.github.lgooddatepicker",
                    "tools.jackson.core"
                )
        implementationDependencies.get().forEach { (module, dependencies) ->
            dependencies.forEach { dependency ->
                require(dependency.substringBefore(':') in allowedGroups) {
                    "Dependency $dependency in $module is not in the external allowlist"
                }
            }
        }

        // slf4j-jdk14 is the only SLF4J backend; a second one would split the log (#1970).
        val forbiddenBackends = setOf(
            "ch.qos.logback:logback-classic", "org.apache.logging.log4j:log4j-core", "org.slf4j:slf4j-simple"
        )
        reportPaths.get().forEach { (module, report) ->
            val resolved = runtimeClasspathOf(File(report)).map { (id, _) -> id }.filter { it.isNotEmpty() }.toSet()
            require(resolved.intersect(forbiddenBackends).isEmpty()) {
                "Forbidden logging backend resolved for $module: ${resolved.intersect(forbiddenBackends)}"
            }
            // Issue #753 removed JasperReports; keep it out of every runtime graph.
            val forbiddenReportEngines = resolved.filter {
                it.startsWith("net.sf.jasperreports:") || it.contains("projectlibre-reports")
            }
            require(forbiddenReportEngines.isEmpty()) {
                "Removed Jasper report engine resolved for $module: $forbiddenReportEngines"
            }
            val jdkBackends = resolved.filter { it == "org.slf4j:slf4j-jdk14" }
            require(jdkBackends.size <= 1) { "Duplicate slf4j-jdk14 backend in $module" }
        }

    }
}

abstract class VerifyThirdPartyNoticesTask : DefaultTask() {
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val runtimeReports: ConfigurableFileCollection
    @get:InputFile @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val noticesFile: RegularFileProperty

    @TaskAction fun verify() = with(ArchitectureRules) {
        val shipped = runtimeReports.files.flatMap { runtimeClasspathOf(it) }.filter { (id, _) -> id.isNotEmpty() }
            .map { (id, file) ->
                val name = id.substringAfter(':')
                "$name ${File(file).name.removeSuffix(".jar").removePrefix("$name-")}"
            }.toSortedSet()
        val notices = noticesFile.get().asFile.readText()
        val listed = Regex("<td class=\"modules\"[^>]*>(.*?)</td>").findAll(notices)
            .flatMap { it.groupValues[1].split(", ") }.map { it.replace("&nbsp;", " ") }.toSortedSet()
        require(shipped == listed) {
            "packaging/licenses/third-party/index.html does not match the runtime classpath. " +
                "Missing: ${shipped - listed}. Not shipped: ${listed - shipped}"
        }

    }
}

plugins {
    base
    id("com.github.spotbugs") version "6.5.15" apply false
}

group = "com.microproject"
version = providers.gradleProperty("releaseVersion").getOrElse("0.1.0")
val minimumJavaRelease = 25
// javac -Xlint categories that still report warnings; tracked in #1087.
val lintDebtCategories = listOf(
    "dangling-doc-comments", "deprecation", "rawtypes", "unchecked",
    "this-escape", "classfile", "auxiliaryclass", "restricted"
).joinToString(",") { "-$it" }
val activeToolchainVersion =maxOf(minimumJavaRelease, JavaVersion.current().majorVersion.toInt())

subprojects {
	apply(plugin = "java-library")

	configurations.configureEach {
		// Exclude log4j2 core and logback: commons-logging 1.3.x auto-discovers them and
		// recurses via StackWalker on modern JDKs (StackOverflowError in
		// Configuration.getInstance / Digester config parse), which breaks .pod loading.
		// log4j-api is kept (POI needs it); jcl-over-slf4j replaces commons-logging and
		// routes to slf4j-jdk14 (issue #154).
		exclude(group = "org.apache.logging.log4j", module = "log4j-core")
		exclude(group = "ch.qos.logback", module = "logback-classic")
		exclude(group = "commons-logging", module = "commons-logging")
		// Also drop commons-logging by module name alone so transitive suppliers
		// cannot reintroduce it; jcl-over-slf4j provides the
		// org.apache.commons.logging API instead (issue #154).
		exclude(module = "commons-logging")
	}

	repositories {
        mavenCentral()
    }

    extensions.configure<JavaPluginExtension> {
        toolchain {
            languageVersion.set(JavaLanguageVersion.of(activeToolchainVersion))
        }
        withSourcesJar()
    }

    tasks.withType<JavaCompile>().configureEach {
        options.encoding = "UTF-8"
        options.release.set(minimumJavaRelease)
        // Issue #1050: -Xlint is always on. Categories that still have warnings
        // are excluded from the default build, which runs with -Werror so the
        // clean categories cannot regress. Run with -PlintReport to see every
        // category (no -Werror, and without javac's default 100-warning cap).
        if (providers.gradleProperty("lintReport").isPresent) {
            options.compilerArgs.addAll(listOf("-Xlint:all,-serial,-processing", "-Xmaxwarns", "100000"))
        } else {
            options.compilerArgs.add("-Xlint:all,-serial,-processing,$lintDebtCategories")
            // Test sources are not gated yet: microproject_ui tests use sun.misc.Unsafe,
            // whose "internal proprietary API" warning has no lint category to exclude.
            if (name == "compileJava") {
                options.compilerArgs.add("-Werror")
            }
        }
    }

    tasks.withType<ProcessResources>().configureEach {
        duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    }

    tasks.withType<Jar>().configureEach {
        duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    }

    // Root tasks that inspect every module's runtime classpath read these files: with parallel
    // execution a task may resolve only the configurations of its own project.
    // Each line is "<group>:<module><tab><file>"; the first column is empty for a project's own output.
    tasks.register("reportRuntimeClasspath") {
        val runtimeClasspath = configurations.named("runtimeClasspath")
        inputs.files(runtimeClasspath)
        val lines = runtimeClasspath.flatMap { it.incoming.artifacts.resolvedArtifacts }.map { artifacts ->
            artifacts.map { artifact ->
                val id = artifact.id.componentIdentifier
                val module = if (id is org.gradle.api.artifacts.component.ModuleComponentIdentifier) "${id.group}:${id.module}" else ""
                "$module\t${artifact.file.absolutePath}"
            }
        }
        val report = layout.buildDirectory.file("reports/runtime-classpath.tsv")
        outputs.file(report)
        doLast { report.get().asFile.writeText(lines.get().joinToString("\n")) }
    }

    tasks.withType<Test>().configureEach {
        enabled = false
        // Some tests read repository files that are not declared as inputs, so a cached
        // result could report a pass for a run that never happened.
        outputs.cacheIf("test results always come from a real run") { false }
    }

    // Unit tests assert English display text; pin the JVM locale so a Japanese
    // desktop does not localize it (issue #893). guiTest chooses its own locale.
    tasks.withType<Test>().matching { it.name == "test" }.configureEach {
        systemProperty("user.language", "en")
        systemProperty("user.country", "US")
        // CI runs each OS in a different zone so offset-dependent date paths are exercised
        // (issue #2094); -PtestTimeZone=Asia/Tokyo reproduces one locally.
        providers.gradleProperty("testTimeZone").orNull?.let { zone ->
            systemProperty("user.timezone", zone)
            systemProperty("microproject.testTimeZone", zone)
            inputs.property("testTimeZone", zone)
        }
    }

    // SpotBugs configuration for microproject_core, microproject_exchange, microproject_application
    // Other modules (microproject_ui, microproject_contrib, microproject_reports, microproject_ribbon) are disabled
    val spotbugsModules = setOf("microproject_core", "microproject_exchange", "microproject_application")
    // Apply the plugin to every module so the excluded modules report SKIPPED instead of having no task.
    apply(plugin = "com.github.spotbugs")
    if (name in spotbugsModules) {
        extensions.configure<com.github.spotbugs.snom.SpotBugsExtension> {
            effort = com.github.spotbugs.snom.Effort.MAX
            reportLevel = com.github.spotbugs.snom.Confidence.HIGH
            excludeFilter = file("${rootDir}/config/spotbugs/exclude.xml")
            baselineFile = file("${rootDir}/config/spotbugs/main-baseline.xml")
        }
        tasks.withType<com.github.spotbugs.snom.SpotBugsTask>().configureEach {
            reports {
                create("html") {
                    required.set(true)
                }
                create("xml") {
                    required.set(true)
                }
            }
        }
        // Disable spotbugsTest (test sources are out of scope)
        tasks.matching { it.name == "spotbugsTest" }.configureEach {
            enabled = false
        }
        // Add spotbugsMain to check task
        tasks.named("check") {
            dependsOn("spotbugsMain")
        }
    } else {
        // Disable spotbugs for other modules
        tasks.matching { it.name.startsWith("spotbugs") }.configureEach {
            enabled = false
        }
    }

}

/** The `group:module` (empty for a project) and file of each runtime artifact, from `reportRuntimeClasspath`. */
fun runtimeClasspathOf(module: Project): List<Pair<String, String>> =
    module.layout.buildDirectory.file("reports/runtime-classpath.tsv").get().asFile.readLines()
        .filter { it.isNotEmpty() }
        .map { it.substringBefore('\t') to it.substringAfter('\t') }

tasks.register("writeSerialPinClasspath") {
    group = "verification"
    description = "Writes the union of module runtime classpaths for scripts/PinSerialVersionUid.java."
    dependsOn(subprojects.map { "${it.path}:reportRuntimeClasspath" })
    doLast {
        val entries = linkedSetOf<String>()
        subprojects.forEach { module ->
            runtimeClasspathOf(module).forEach { (_, file) -> entries.add(file) }
        }
        val out = layout.buildDirectory.file("serial-pin-classpath.txt").get().asFile
        out.parentFile.mkdirs()
        out.writeText(entries.joinToString("\n"))
    }
}

tasks.register("stageAppDist") {
    group = "distribution"
    description = "Builds the installable application layout for microProject."
    dependsOn(":microproject_ui:installDist")
}

// Resolve each dependency graph in its owning project through Gradle's lazy root-component provider.
project(":microproject_ui") {
    val ui = this
    val boundaryTask = tasks.register<VerifyUiExchangeClasspathTask>("verifyUiExchangeClasspath") {
        group = "verification"
        compileContainsExchange.set(ui.configurations.getByName("compileClasspath").incoming.resolutionResult.rootComponent
            .map { ArchitectureRules.containsExchange(it) })
        runtimeContainsExchange.set(ui.configurations.getByName("runtimeClasspath").incoming.resolutionResult.rootComponent
            .map { ArchitectureRules.containsExchange(it) })
    }
    // The subprojects declare dependencies in their own scripts, after the root script.
    gradle.projectsEvaluated {
        boundaryTask.configure {
            declarationScopes.set(ui.configurations.filter { it.name in setOf("api", "implementation", "compileOnly", "runtimeOnly") }
                .filter { configuration ->
                    configuration.dependencies.withType<org.gradle.api.artifacts.ProjectDependency>()
                        .any { it.path == ":microproject_exchange" }
                }.map { it.name }.toSet())
        }
    }
}

val architectureBoundaryTask = tasks.register<VerifyArchitectureBoundariesTask>("verifyArchitectureBoundaries") {
    dependsOn(":microproject_ccpm:compileJava", ":microproject_task_commands:compileJava", ":microproject_gantt_geometry:compileJava", ":microproject_ui:verifyUiExchangeClasspath",
        ":microproject_contracts:compileJava")
    group = "verification"
    description = "Verifies module dependencies, API exposure, and namespace boundaries."
    rootDirectory.set(layout.projectDirectory)
    moduleProductionSources.from(fileTree("modules") {
        include("**/src/main/**/*.java", "**/src/main/**/*.kt")
        exclude("**/build/**")
    })
    sourceFiles.from(moduleProductionSources)
    policyFiles.from(files("README.md", "docs/architecture/ADR-0001-module-boundaries-and-java25.md",
        "docs/architecture/core-presentation-debt.txt", "docs/architecture/exchange-presentation-debt.txt",
        "docs/architecture/reports-presentation-debt.txt"))
}
gradle.projectsEvaluated {
    architectureBoundaryTask.configure {
        modulePaths.set(subprojects.associate { it.name to it.projectDir.absolutePath })
        sourceFiles.from(subprojects.map { module -> module.fileTree("src/main") { include("**/*.java", "**/*.kt") } })
        projectDependencies.set(subprojects.associate { module ->
            module.name to module.configurations
                .filter { it.name in setOf("api", "implementation", "compileOnly", "runtimeOnly") }
                .flatMap { it.dependencies.withType<org.gradle.api.artifacts.ProjectDependency>() }
                .map { it.path.removePrefix(":") }.distinct().sorted()
        })
        apiDependencies.set(subprojects.associate { module ->
            module.name to (module.configurations.findByName("api")?.dependencies?.map { dependency ->
                if (dependency is org.gradle.api.artifacts.ProjectDependency) dependency.path
                else "${dependency.group}:${dependency.name}"
            }?.distinct()?.sorted() ?: emptyList())
        })
    }
}

// CI runs this first so that a temporary repository failure is retried on its own (#3004). It only downloads:
// resolving the external modules of each classpath compiles nothing.
allprojects {
    tasks.register("resolveDependencies") {
        group = "build setup"
        description = "Downloads the external dependencies of every classpath without building anything."
        notCompatibleWithConfigurationCache("Resolves the project's configurations while the task runs.")
        doLast {
            configurations.filter { it.isCanBeResolved }.forEach { configuration ->
                configuration.incoming.artifactView {
                    componentFilter { it is org.gradle.api.artifacts.component.ModuleComponentIdentifier }
                }.files.files
            }
        }
    }
}

val dependencyAllowlistTask = tasks.register<VerifyDependencyAllowlistTask>("verifyDependencyAllowlist") {
    group = "verification"
    description = "Checks the approved external dependency and single logging-backend policy."
    dependsOn(subprojects.map { "${it.path}:reportRuntimeClasspath" })
    runtimeReports.from(subprojects.map { it.layout.buildDirectory.file("reports/runtime-classpath.tsv") })
}
gradle.projectsEvaluated {
    dependencyAllowlistTask.configure {
        implementationDependencies.set(subprojects.associate { module ->
            module.name to (module.configurations.findByName("implementation")?.dependencies
                ?.withType<org.gradle.api.artifacts.ExternalModuleDependency>()
                ?.map { "${it.group}:${it.name}" }?.distinct()?.sorted() ?: emptyList())
        })
        reportPaths.set(subprojects.associate { module ->
            module.name to module.layout.buildDirectory.file("reports/runtime-classpath.tsv").get().asFile.absolutePath
        })
    }
}

tasks.register<VerifyThirdPartyNoticesTask>("verifyThirdPartyNotices") {
    group = "verification"
    description = "Checks that the third-party notices list exactly the modules and versions that ship."
    dependsOn(subprojects.map { "${it.path}:reportRuntimeClasspath" })
    runtimeReports.from(subprojects.map { it.layout.buildDirectory.file("reports/runtime-classpath.tsv") })
    noticesFile.set(layout.projectDirectory.file("packaging/licenses/third-party/index.html"))
}

tasks.register<VerifyArchitectureBoundaryFixturesTask>("verifyArchitectureBoundaryFixtures") {
    group = "verification"
    description = "Self-tests the source-level architecture boundary detector with violating fixtures."
}

tasks.register("verifyIndependentBoundaries") {
    group = "verification"
    description = "Compatibility alias for verifyArchitectureBoundaries."
    dependsOn("verifyArchitectureBoundaries")
}

val namingConventionsTask = tasks.register<VerifyNamingConventionsTask>("verifyNamingConventions") {
    group = "verification"
    description = "Verifies the microproject build identity, microProject product branding, and source namespace policy."
    rootDirectory.set(layout.projectDirectory)
    rootProjectName.set(rootProject.name)
    minimumRelease.set(minimumJavaRelease)
    toolchainVersion.set(activeToolchainVersion)
    productionSources.from(fileTree("modules") {
        include("**/src/main/**/*.java", "**/src/main/**/*.kt")
        exclude("**/build/**")
    })
    legacyNameSources.from(fileTree("modules") {
        include("**/src/main/**/*.java", "**/src/main/**/*.kt", "**/src/main/**/*.properties", "**/src/main/**/*.properties.*")
        exclude("**/build/**")
    })
    policyFiles.from(files("docs/architecture/legacy-name-allowlist.tsv", "settings.gradle.kts", "build.gradle.kts",
        "packaging/windows/launchers/microProject.cmd", "packaging/windows/icons/microproject.ico"))
    typoScanFiles.from(file("settings.gradle.kts"), fileTree("scripts") {
        include("**/*.bat", "**/*.ps1", "**/*.sh", "**/*.py")
        exclude("**/_*", "**/__pycache__/**")
    }, fileTree(".github") { include("**/*.yml", "**/*.yaml") })
}
gradle.projectsEvaluated {
    namingConventionsTask.configure {
        modulePaths.set(subprojects.associate { it.name to it.projectDir.absolutePath })
        artifactNames.set(subprojects.associate { it.name to it.tasks.named<Jar>("jar").get().archiveBaseName.get() })
        moduleDirectories.set(file("modules").listFiles()?.filter { it.isDirectory }
            ?.map { it.absolutePath }?.toSet() ?: emptySet())
        subprojects.forEach { module ->
            val moduleDir = file("modules/${module.name}")
            typoScanFiles.from(moduleDir.resolve("build.gradle.kts"))
            listOf("src/main", "src/test", "src/guiTest").forEach { path ->
                typoScanFiles.from(fileTree(moduleDir.resolve(path)) { include("**/*.java", "**/*.kt") })
            }
            apiSourceFiles.from(fileTree(moduleDir.resolve("src")) { include("**/*.java", "**/*.kt") })
            listOf("src/main/java", "src/test/java").forEach { path ->
                declarationSources.from(fileTree(moduleDir.resolve(path)) { include("**/*.java", "**/*.kt") })
            }
        }
    }
}

// Every Test task is disabled project-wide and re-enabled per module (see the subprojects block),
// so a module that forgets to re-enable it would silently skip its tests (issue #1052).
val testTasksEnabled = tasks.register<VerifyTestTasksEnabledTask>("verifyTestTasksEnabled") {
    group = "verification"
    description = "Fails when a module has test sources but its matching Test task is disabled."
}
gradle.projectsEvaluated {
    testTasksEnabled.configure {
        modulePaths.set(subprojects.associate { it.name to it.projectDir.absolutePath })
        testTaskStates.set(subprojects.flatMap { module ->
            listOf("test", "guiTest").map { sourceSetName ->
                val testTask = module.tasks.findByName(sourceSetName)
                "${module.name}:$sourceSetName" to when {
                    testTask == null -> "missing"
                    !testTask.enabled -> "disabled"
                    else -> "enabled"
                }
            }
        }.toMap())
        testSources.from(subprojects.flatMap { module ->
            listOf("test", "guiTest").map { sourceSetName ->
                module.fileTree("src/$sourceSetName/java") { include("**/*.java") }
            }
        })
    }
}

tasks.named("check") {
    dependsOn("verifyArchitectureBoundaries", "verifyArchitectureBoundaryFixtures", "verifyNamingConventions", "verifyTestTasksEnabled", "verifyThirdPartyNotices")
}

tasks.register<Delete>("cleanLegacyPackagingArtifacts") {
    group = "build"
    description = "Removes generated legacy packaging artifacts that are not part of the Gradle source of truth."
    delete(layout.projectDirectory.dir("isolated-build"))
}

val releaseVersion = project.version.toString()
val releaseLabel = "v$releaseVersion"
val releaseChannel = providers.gradleProperty("releaseChannel").orElse("stable").get()
require(releaseChannel == "stable" || releaseChannel == "beta") {
    "releaseChannel must be 'stable' or 'beta', got '$releaseChannel'"
}
// Updates are delivered as new packages; no release publishes an update feed.
val nativeAccessJavaOption = "--enable-native-access=ALL-UNNAMED"
val applicationVendor = "microProject contributors"
val applicationDescription = "microProject desktop project management software"
val applicationCopyright = "Copyright © 2026 microProject contributors"
val windowsReleaseRoot = layout.buildDirectory.dir("releases/$releaseLabel")
val windowsJpackageInput = windowsReleaseRoot.map { it.dir("jpackage-input") }
val windowsAppImageDir = windowsReleaseRoot.map { it.dir("app-image") }
val windowsMsiDir = windowsReleaseRoot.map { it.dir("msi") }
val windowsExeDir = windowsReleaseRoot.map { it.dir("exe") }
val docsDownloadsDir = layout.projectDirectory.dir("docs/downloads")
val windowsPortableLauncher = layout.projectDirectory.file("packaging/windows/launchers/microProject.cmd")
val windowsFileAssociationsDir = layout.projectDirectory.dir("packaging/windows/file-associations")
val windowsInstallerResourcesDir = layout.projectDirectory.dir("packaging/windows/installer-resources")
val jpackageJavaHomeProvider = providers.environmentVariable("JAVA_HOME")
    .orElse(providers.systemProperty("java.home"))
    .orElse("C:\\Program Files\\Java\\latest")
val windowsRuntimeModules = listOf(
    "java.compiler",
    "java.datatransfer",
    "java.desktop",
    "java.logging",
    "java.management",
    "java.naming",
    "java.net.http",
    "java.prefs",
    "java.scripting",
    "java.sql",
    "java.xml",
    "java.xml.crypto",
    "jdk.charsets",
    "jdk.localedata",
    "jdk.unsupported"
)

tasks.register<Sync>("prepareWindowsReleaseInput") {
    group = "distribution"
    description = "Prepares jpackage input files from the Gradle installDist output."
    dependsOn(":microproject_ui:installDist")

    val installLibDir = project(":microproject_ui").layout.buildDirectory.dir("install/microproject_ui/lib")
    val iconFile = layout.projectDirectory.file("packaging/windows/icons/microproject.ico")
    val licenseFile = layout.projectDirectory.file("packaging/licenses/license.txt")

    from(installLibDir)
    from(iconFile) {
        rename { "microproject.ico" }
    }
    from(licenseFile) {
        rename { "license.txt" }
    }
    from(windowsFileAssociationsDir)
    into(windowsJpackageInput)

    doLast {
        val inputDir = windowsJpackageInput.get().asFile
        val iconPath = File(inputDir, "microproject.ico").absolutePath.replace('\\', '/')
        listOf("mpp.properties", "mpo.properties", "pod.properties", "xml.properties").forEach { name ->
            val associationFile = File(inputDir, name)
            val content = associationFile.readText(Charsets.UTF_8).replace("@ICON_PATH@", iconPath)
            associationFile.writeText(content, Charsets.UTF_8)
        }
    }
}

tasks.register<Exec>("packageWindowsAppImage") {
    group = "distribution"
    description = "Builds the Windows app-image for the current Gradle version."
    dependsOn("prepareWindowsReleaseInput")
    onlyIf { System.getProperty("os.name").startsWith("Windows", ignoreCase = true) }

    doFirst {
        delete(windowsAppImageDir)
        windowsAppImageDir.get().asFile.mkdirs()
        val inputDir = windowsJpackageInput.get().asFile
        val javaHome = jpackageJavaHomeProvider.get()
        commandLine(
            File(javaHome, "bin/jpackage.exe").absolutePath,
            "--type", "app-image",
            "--name", "microProject",
            "--app-version", releaseVersion,
            "--vendor", applicationVendor,
            "--description", applicationDescription,
            "--copyright", applicationCopyright,
            "--input", inputDir.absolutePath,
            "--main-jar", "microproject_ui.jar",
            "--main-class", "com.microproject.ui.app.Main",
            "--java-options", nativeAccessJavaOption,
            "--icon", File(inputDir, "microproject.ico").absolutePath,
            "--add-modules", windowsRuntimeModules.joinToString(","),
            "--dest", windowsAppImageDir.get().asFile.absolutePath,
            "--verbose"
        )
    }

    doLast {
        val runtimeRelease = windowsAppImageDir.get().file("microProject/runtime/release").asFile
        val packagedModules = runtimeRelease.readLines().single { it.startsWith("MODULES=") }
            .substringAfter('=').trim('"').split(' ')
        check("jdk.localedata" in packagedModules) { "Packaged runtime lacks localized date names: $runtimeRelease" }
        val launcherConfig = windowsAppImageDir.get()
            .file("microProject/app/microProject.cfg").asFile
        check(launcherConfig.isFile) {
            "jpackage did not generate the expected launcher config: $launcherConfig"
        }
        val classpathEntries = launcherConfig.readLines(Charsets.UTF_8)
            .filter { it.startsWith("app.classpath=") }
        check(classpathEntries.any { it.endsWith("\\microproject_ui.jar") }) {
            "Packaged classpath must contain microproject_ui.jar; inspect $launcherConfig"
        }
    }
}

fun windowsFileAssociationOptions(inputDir: File): List<String> =
    listOf("mpp", "mpo", "pod", "xml").flatMap { extension ->
        listOf("--file-associations", File(inputDir, "$extension.properties").absolutePath)
    }

tasks.register<Exec>("packageWindowsMsi") {
    group = "distribution"
    description = "Builds the Windows MSI for the current Gradle version."
    dependsOn("prepareWindowsReleaseInput")
    onlyIf { System.getProperty("os.name").startsWith("Windows", ignoreCase = true) }

    doFirst {
        delete(windowsMsiDir)
        windowsMsiDir.get().asFile.mkdirs()
        val inputDir = windowsJpackageInput.get().asFile
        val javaHome = jpackageJavaHomeProvider.get()
        commandLine(
            File(javaHome, "bin/jpackage.exe").absolutePath,
            "--type", "msi",
            "--name", "microProject",
            "--app-version", releaseVersion,
            "--vendor", applicationVendor,
            "--description", applicationDescription,
            "--copyright", applicationCopyright,
            "--input", inputDir.absolutePath,
            "--main-jar", "microproject_ui.jar",
            "--main-class", "com.microproject.ui.app.Main",
            "--java-options", nativeAccessJavaOption,
            "--icon", File(inputDir, "microproject.ico").absolutePath,
            "--license-file", File(inputDir, "license.txt").absolutePath,
            "--resource-dir", windowsInstallerResourcesDir.asFile.absolutePath,
            "--add-modules", windowsRuntimeModules.joinToString(","),
            "--jlink-options", "--strip-native-commands --strip-debug --no-man-pages --no-header-files --compress zip-9",
            "--dest", windowsMsiDir.get().asFile.absolutePath,
            *windowsFileAssociationOptions(inputDir).toTypedArray(),
            "--win-menu",
            "--win-shortcut",
            "--win-dir-chooser",
            "--verbose"
        )
    }
}

tasks.register<Exec>("packageWindowsExe") {
    group = "distribution"
    description = "Builds the Windows self-contained EXE for the current Gradle version."
    dependsOn("prepareWindowsReleaseInput")
    onlyIf { System.getProperty("os.name").startsWith("Windows", ignoreCase = true) }

    doFirst {
        delete(windowsExeDir)
        windowsExeDir.get().asFile.mkdirs()
        val inputDir = windowsJpackageInput.get().asFile
        val javaHome = jpackageJavaHomeProvider.get()
        commandLine(
            File(javaHome, "bin/jpackage.exe").absolutePath,
            "--type", "exe",
            "--name", "microProject",
            "--app-version", releaseVersion,
            "--vendor", applicationVendor,
            "--description", applicationDescription,
            "--copyright", applicationCopyright,
            "--input", inputDir.absolutePath,
            "--main-jar", "microproject_ui.jar",
            "--main-class", "com.microproject.ui.app.Main",
            "--java-options", nativeAccessJavaOption,
            "--icon", File(inputDir, "microproject.ico").absolutePath,
            "--license-file", File(inputDir, "license.txt").absolutePath,
            "--resource-dir", windowsInstallerResourcesDir.asFile.absolutePath,
            "--add-modules", windowsRuntimeModules.joinToString(","),
            "--jlink-options", "--strip-native-commands --strip-debug --no-man-pages --no-header-files --compress zip-9",
            *windowsFileAssociationOptions(inputDir).toTypedArray(),
            "--win-menu",
            "--win-shortcut",
            "--win-dir-chooser",
            "--verbose",
            "--dest", windowsExeDir.get().asFile.absolutePath
        )
    }
}

// Registered in the UI module, whose test classpath it resolves: with parallel execution a task may
// resolve only the configurations of its own project. `gradlew verifyPackagedFileImports` still finds it.
project(":microproject_ui") {
    val uiTest = extensions.getByType<SourceSetContainer>().named("test")
    tasks.register<JavaExec>("verifyPackagedFileImports") {
        group = "verification"
        description = "Loads sample MPP and POD files with the same limited modules as the packaged app."
        dependsOn("installDist", "compileTestJava")

        // Use the installed jars. testRuntimeClasspath could hide a missing runtime provider.
        classpath = files(uiTest.map { it.output.classesDirs }, fileTree("build/install/microproject_ui/lib") {
            include("*.jar")
        })
        mainClass.set("com.microproject.ui.app.PackagedImportSmokeMain")
        workingDir = rootProject.projectDir
        args(
            "--windows-script",
            file("build/install/microproject_ui/bin/microproject_ui.bat").absolutePath,
            rootProject.file("samples/Commercial construction project plan.mpp").absolutePath,
            rootProject.file("samples/Commercial construction project plan.pod").absolutePath
        )
        jvmArgs("--limit-modules", windowsRuntimeModules.joinToString(","))
    }
}

tasks.register<Zip>("packageWindowsZip") {
    group = "distribution"
    description = "Archives the Windows app-image as a downloadable ZIP."
    dependsOn("packageWindowsAppImage")

    from(windowsAppImageDir.map { it.dir("microProject") })
    from(windowsPortableLauncher)
    archiveFileName.set("microProject-$releaseVersion-app-image.zip")
    destinationDirectory.set(docsDownloadsDir)

    doFirst {
        delete(docsDownloadsDir.file("microProject-$releaseVersion-app-image.zip"))
    }

    doLast {
        val archive = archiveFile.get().asFile
        ZipFile(archive).use { zip ->
            require(zip.getEntry("microProject.exe") != null) {
                "Portable ZIP is missing microProject.exe: $archive"
            }
            require(zip.getEntry("microProject.cmd") != null) {
                "Portable ZIP is missing microProject.cmd: $archive"
            }
        }
    }
}

tasks.register<Copy>("publishWindowsMsiToDocs") {
    group = "distribution"
    description = "Copies the Windows MSI into docs/downloads for GitHub Pages."
    dependsOn("packageWindowsMsi")

    from(windowsMsiDir.map { it.file("microProject-$releaseVersion.msi") })
    into(docsDownloadsDir)
}

tasks.register("publishSplitExeToDocs") {
    group = "distribution"
    description = "Splits the self-contained Windows EXE into GitHub-safe download parts and publishes them into docs/downloads."
    dependsOn("packageWindowsExe")

    doLast {
        val exeFile = windowsExeDir.get().file("microProject-$releaseVersion.exe").asFile
        val downloadsDir = docsDownloadsDir.asFile
        val partSize = 95L * 1024L * 1024L
        val baseName = "microProject-$releaseVersion.exe"
        val partPrefix = File(downloadsDir, baseName)

        downloadsDir.mkdirs()
        downloadsDir.listFiles()
            ?.filter { it.name.startsWith("$baseName.part") || it.name == "rebuild-$baseName.bat" }
            ?.forEach { it.delete() }

        exeFile.inputStream().buffered().use { input ->
            var partIndex = 1
            while (true) {
                val partFile = File(downloadsDir, "$baseName.part$partIndex")
                partFile.outputStream().buffered().use { output ->
                    var written = 0L
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (written < partSize) {
                        val maxRead = minOf(buffer.size.toLong(), partSize - written).toInt()
                        val read = input.read(buffer, 0, maxRead)
                        if (read <= 0) {
                            break
                        }
                        output.write(buffer, 0, read)
                        written += read
                    }
                    if (written == 0L) {
                        partFile.delete()
                        return@use
                    }
                }
                if (!partFile.exists()) {
                    break
                }
                partIndex++
            }
        }

        val rebuildScript = File(downloadsDir, "rebuild-$baseName.bat")
        rebuildScript.writeText(
            """
            @echo off
            setlocal
            set "TARGET=%~dp0$baseName"
            if not exist "%~dp0$baseName.part1" (
                echo Missing $baseName.part1
                exit /b 1
            )
            if not exist "%~dp0$baseName.part2" (
                echo Missing $baseName.part2
                exit /b 1
            )
            copy /b "%~dp0$baseName.part1"+"%~dp0$baseName.part2" "%TARGET%" >nul
            if errorlevel 1 exit /b 1
            echo Created %TARGET%
            endlocal
            """.trimIndent().replace("\n", System.lineSeparator()),
            Charsets.UTF_8
        )
    }
}

tasks.register("publishReleaseToDocs") {
    group = "distribution"
    description = "Builds the Windows self-contained EXE and publishes split download parts into docs/downloads."
    dependsOn("publishSplitExeToDocs")
}

// These tasks read the project model or script functions while they run. An invocation that includes
// one of them is configured afresh; compile and unit-test invocations use the configuration cache.
listOf(
    "writeSerialPinClasspath",
    "prepareWindowsReleaseInput", "packageWindowsAppImage", "packageWindowsMsi", "packageWindowsExe",
    "packageWindowsZip", "publishWindowsMsiToDocs", "publishSplitExeToDocs"
).forEach { name ->
    tasks.named(name) { notCompatibleWithConfigurationCache("reads the project model at execution time") }
}
