package io.github.aughtone.normalize.suite

import java.io.File
import kotlin.test.Test
import kotlin.test.fail

/**
 * Every frozen corpus writes its expectations as `\uXXXX` escapes rather than as literal non-ASCII
 * characters. This test is what makes that true, rather than a comment hoping it stays true.
 *
 * ## Why a convention in a comment was not enough
 *
 * The corpora pin canonical forms, and canonical equivalence is their subject. That makes them blind to
 * exactly the substitution the convention guards against: replace `U+212B` ANGSTROM SIGN with the
 * visually identical `U+00C5` and the assertion becomes `NFC(U+00C5) == U+00C5`, which passes. The file
 * silently stops testing singleton decomposition and every test still goes green. The same holds for a
 * confusable dash swapped for another dash, and for two combining marks exchanged - an editor, a bundler,
 * a paste through a normalizing text field, or a well-meaning reformat can all do it, and none of them
 * leaves anything a reviewer can see in the diff.
 *
 * So the corpora cannot police this themselves. The check has to read the source rather than run it,
 * which is why it lives here: this module is the suite's only vantage point over the other modules
 * (see the build file), and it already runs under `./gradlew check`.
 *
 * ## What it does not cover
 *
 * Only string and char literals. Non-ASCII in a comment or in KDoc is prose naming a character, which is
 * documentation and stays readable. Nothing here says a code point is the RIGHT one - that is the
 * corpus's own business - only that it is spelled so a reviewer can tell which one it is.
 */
class FrozenCorpusEscapeTest {

    @Test
    fun frozenCorporaSpellNonAsciiAsEscapes() {
        val corpora = frozenCorpora()
        val offences = corpora.flatMap { file ->
            scanLiterals(file.readText()).map { it.describedIn(file) }
        }
        if (offences.isNotEmpty()) {
            fail(
                buildString {
                    append("A frozen corpus pins a literal non-ASCII character. ")
                    append("Write it as a \\uXXXX escape (a supplementary character as its surrogate pair) ")
                    append("so a reviewer can see which code point is pinned and no editor can substitute ")
                    append("another for it. Derive the escape from the character already in the file - do ")
                    append("not retype it from its name, because a canonically equivalent mistake would ")
                    append("leave every assertion passing.\n\n")
                    offences.forEach { append("  ").append(it).append('\n') }
                },
            )
        }
    }

    /**
     * The scan is worthless if it quietly finds nothing, which is the same failure mode it exists to
     * catch. Every module that has common tests at all has at least one frozen corpus, so a module
     * missing from the scan means the walk broke or the layout moved - not that the corpora are clean.
     * Derived from the directory tree, so a new module is covered the day it gets its first test.
     */
    @Test
    fun theScanActuallyReachesEveryModulesCorpora() {
        val root = repositoryRoot()
        val modulesWithCommonTests = root.listFiles()
            .orEmpty()
            .filter { File(it, "src/commonTest/kotlin").isDirectory }
            .map { it.name }
            .sorted()

        if (modulesWithCommonTests.isEmpty()) {
            fail("Found no module with a src/commonTest/kotlin tree under $root. The source walk is broken.")
        }

        val modulesScanned = frozenCorpora()
            .map { it.relativeTo(root).invariantPath().substringBefore('/') }
            .filter { it.isNotEmpty() }
            .toSet()

        val missing = modulesWithCommonTests.filterNot { it in modulesScanned }
        if (missing.isNotEmpty()) {
            fail(
                "These modules have common tests but contributed no frozen corpus to the scan: " +
                    "${missing.joinToString()}. Either the walk no longer reaches them, or a corpus lost " +
                    "its FROZEN marker - in both cases its expectations are no longer being checked.",
            )
        }
    }

    private fun frozenCorpora(): List<File> {
        val root = repositoryRoot()
        val found = root.walkTopDown()
            .onEnter { it.name != "build" && it.name != ".git" && it.name != ".gradle" }
            .filter { it.isFile && it.extension == "kt" }
            // Corpora are common tests, which also keeps this file out of its own scan: it carries the
            // marker it searches for, and it is not a corpus.
            .filter { it.invariantPath().contains(COMMON_TEST_TREE) }
            .filter { it.readText().contains(FROZEN_MARKER) }
            .toList()
        if (found.isEmpty()) {
            fail("Found no frozen corpus under $root. The source walk is broken, not the corpora.")
        }
        return found
    }

    private fun repositoryRoot(): File {
        var candidate: File? = File(System.getProperty("user.dir")).absoluteFile
        while (candidate != null) {
            if (File(candidate, "settings.gradle.kts").isFile) return candidate
            candidate = candidate.parentFile
        }
        fail(
            "Could not find the repository root above ${System.getProperty("user.dir")} - no " +
                "settings.gradle.kts on any parent. This test reads source files, so it cannot run " +
                "without it.",
        )
    }

    private companion object {
        /** The marker every frozen corpus carries in its class documentation. */
        const val FROZEN_MARKER = "FROZEN"

        /** Where multiplatform common tests live, and so where every corpus lives. */
        const val COMMON_TEST_TREE = "src/commonTest/kotlin"
    }
}

/** Paths with `/` separators whatever the host, so a path test reads the same on Windows. */
private fun File.invariantPath(): String = path.replace(File.separatorChar, '/')

/** One literal non-ASCII code point, located in the source that holds it. */
private class LiteralOffence(
    private val line: Int,
    private val column: Int,
    private val codePoint: Int,
    private val inRawString: Boolean,
) {
    fun describedIn(file: File): String {
        val spelling = if (codePoint > 0xFFFF) {
            val value = codePoint - 0x10000
            val high = 0xD800 + (value shr 10)
            val low = 0xDC00 + (value and 0x3FF)
            "\\u%04X\\u%04X".format(high, low)
        } else {
            "\\u%04X".format(codePoint)
        }
        val note = if (inRawString) {
            " - inside a raw string, which cannot hold an escape, so this value has to move out of it"
        } else {
            ""
        }
        return "${file.name}:$line:$column pins U+%04X, write it as \"$spelling\"$note".format(codePoint)
    }
}

private enum class Frame { Code, Text, RawText, Character }

/**
 * Report every non-ASCII code point that sits inside a string or char literal.
 *
 * A regular expression cannot answer this: the same bytes are prose in a comment and an expectation in a
 * literal, and only position decides which. So this walks the source tracking what it is inside -
 * line and block comments (which nest in Kotlin), strings, raw strings, char literals, and the code
 * inside a `${...}` template, which can itself contain any of them.
 */
private fun scanLiterals(source: String): List<LiteralOffence> {
    val offences = mutableListOf<LiteralOffence>()
    // frames[0] is the file's own code; a literal or a template's code pushes a frame.
    val frames = mutableListOf(Frame.Code)
    val braceDepths = mutableListOf(0)
    var index = 0
    var line = 1
    var lineStart = 0

    /**
     * Record a non-ASCII code point, and answer how many chars it occupied so a supplementary character
     * is reported once rather than once per surrogate.
     */
    fun record(at: Int): Int {
        val codePoint = source.codePointAt(at)
        if (codePoint > 127) {
            offences += LiteralOffence(line, at - lineStart + 1, codePoint, frames.last() == Frame.RawText)
        }
        return Character.charCount(codePoint)
    }

    fun advance(by: Int) {
        repeat(by) {
            if (index < source.length && source[index] == '\n') {
                line++
                lineStart = index + 1
            }
            index++
        }
    }

    fun push(frame: Frame) {
        frames += frame
        braceDepths += 0
    }

    fun pop() {
        frames.removeAt(frames.lastIndex)
        braceDepths.removeAt(braceDepths.lastIndex)
    }

    while (index < source.length) {
        val char = source[index]
        when (frames.last()) {
            Frame.Code -> when {
                source.startsWith("//", index) -> {
                    val end = source.indexOf('\n', index)
                    advance((if (end < 0) source.length else end) - index)
                }

                source.startsWith("/*", index) -> {
                    var nesting = 1
                    advance(2)
                    while (index < source.length && nesting > 0) {
                        when {
                            source.startsWith("/*", index) -> { nesting++; advance(2) }
                            source.startsWith("*/", index) -> { nesting--; advance(2) }
                            else -> advance(1)
                        }
                    }
                }

                source.startsWith("\"\"\"", index) -> { push(Frame.RawText); advance(3) }
                char == '"' -> { push(Frame.Text); advance(1) }
                char == '\'' -> { push(Frame.Character); advance(1) }

                // Braces only matter inside a template's code, where the closing one ends the template.
                char == '{' && frames.size > 1 -> { braceDepths[braceDepths.lastIndex]++; advance(1) }
                char == '}' && frames.size > 1 -> {
                    if (braceDepths.last() == 0) pop() else braceDepths[braceDepths.lastIndex]--
                    advance(1)
                }

                else -> advance(1)
            }

            Frame.Text, Frame.Character -> {
                val closing = if (frames.last() == Frame.Text) '"' else '\''
                when {
                    char == '\\' -> advance(2)
                    char == '$' && source.startsWith("\${", index) -> { push(Frame.Code); advance(2) }
                    char == closing -> { pop(); advance(1) }
                    else -> advance(record(index))
                }
            }

            Frame.RawText -> when {
                source.startsWith("\"\"\"", index) -> { pop(); advance(3) }
                char == '$' && source.startsWith("\${", index) -> { push(Frame.Code); advance(2) }
                else -> advance(record(index))
            }
        }
    }
    return offences
}
