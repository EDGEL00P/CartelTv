import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileTree
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.kotlin.dsl.register

/** One project rule a pattern can decide without judgement; [appliesTo] takes the path below `src/main`. */
private class SourceRule(
    val message: String,
    pattern: String,
    val appliesTo: (String) -> Boolean,
) {
    val regex = Regex(pattern)
}

private fun isCode(path: String) = path.endsWith(".kt") || path.endsWith(".java")

private fun isStrings(path: String) = path.startsWith("res/values")

private fun isOutsideTheme(path: String) = path.endsWith(".kt") && "/ui/theme/" !in path

private val sourceRules = listOf(
    SourceRule(
        "colour literal: take surfaces and inks from ui/theme (team colours live in TeamColors.kt)",
        """\bColor\(0x|\bColor\.(Red|Green|Blue|Yellow|Cyan|Magenta|Gray|DarkGray|LightGray)\b""",
    ) { isOutsideTheme(it) && !it.endsWith("/ui/sports/TeamColors.kt") },
    SourceRule(
        "Material default colour: use BroadcastThemes or ThemeSemantics",
        """\bMaterialTheme\.colorScheme\b""",
        ::isCode,
    ),
    SourceRule(
        "font family outside the theme: use ThemeTypography",
        """\bFontFamily\.(Default|SansSerif|Serif|Monospace|Cursive)\b|\bFontFamily\(|\bFont\(\s*R\.font""",
        ::isOutsideTheme,
    ),
    SourceRule(
        "type size literal: use ThemeSpec.Type",
        """\bfontSize\s*=\s*[0-9.]+\.sp""",
        ::isOutsideTheme,
    ),
    SourceRule(
        "corner radius literal: use ThemeSpec.Card",
        """\bRoundedCornerShape\(\s*(\w+\s*=\s*)?[0-9]""",
        ::isOutsideTheme,
    ),
    SourceRule(
        "toast or Material dialog: use TransientStatus or TvDialogs",
        """\bToast\.makeText\b|\bAlertDialog\s*\(""",
        ::isCode,
    ),
    SourceRule(
        "emoji or symbol as an icon: use PhosphorIcon or words",
        """[\x{1F000}-\x{1FAFF}\x{2600}-\x{27BF}\x{2B00}-\x{2BFF}]""",
    ) { "/data/" !in it },
    SourceRule(
        "button label must name its action",
        """<string name="[^"]*">(OK|Ok|Submit|Confirm|Yes)</string>""",
        ::isStrings,
    ),
    SourceRule(
        "stock marketing word: say what the thing does",
        """(?i)\b(delve|unleash|elevate|seamless(ly)?|supercharge|empower|effortless(ly)?|next-gen)\b""",
        ::isStrings,
    ),
    SourceRule("sample person on screen", """\b(John|Jane) Doe\b""") { isCode(it) || isStrings(it) },
    SourceRule(
        "development host in shipped code",
        """https?://(localhost|10\.0\.2\.2|192\.168\.)""",
        ::isCode,
    ),
    SourceRule(
        "credential literal: anything in the APK is public",
        """(?i)(api_?key|client_?secret|secret|token|password)\w*\s*=\s*"[A-Za-z0-9_\-]{20,}"|AIza[0-9A-Za-z_\-]{35}""",
    ) { isCode(it) || isStrings(it) },
)

/** Fails the build on the project rules that need no judgement to detect. */
abstract class VerifySourceRulesTask : DefaultTask() {
    @get:Internal
    abstract val sourceRoot: DirectoryProperty

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    val sources: FileTree
        get() = sourceRoot.asFileTree.matching { include("**/*.kt", "**/*.java", "res/values*/*.xml") }

    @TaskAction
    fun verify() {
        val root = sourceRoot.get().asFile
        val violations = sources.files.sorted().flatMap { file ->
            val path = file.relativeTo(root).invariantSeparatorsPath
            val text = file.readText()
            sourceRules.filter { it.appliesTo(path) }.flatMap { rule ->
                // The matched text is not printed: it can be a credential.
                rule.regex.findAll(text).map { match ->
                    val line = text.substring(0, match.range.first).count { it == '\n' } + 1
                    "$file:$line: ${rule.message}"
                }.toList()
            }
        }
        if (violations.isNotEmpty()) {
            throw GradleException("Source rules broken:\n" + violations.joinToString("\n"))
        }
    }
}

/** Apply after the Android plugin, which owns `preBuild`. */
class SourceRulesPlugin : Plugin<Project> {
    override fun apply(target: Project): Unit = with(target) {
        val verify = tasks.register<VerifySourceRulesTask>("verifySourceRules") {
            sourceRoot.set(layout.projectDirectory.dir("src/main"))
        }
        tasks.named("preBuild") { dependsOn(verify) }
    }
}
