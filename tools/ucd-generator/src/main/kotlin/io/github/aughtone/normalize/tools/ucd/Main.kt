package io.github.aughtone.normalize.tools.ucd

import java.io.File
import kotlin.system.exitProcess

/**
 * Generate the suite's frozen Unicode tables from a pinned release of the Unicode Character Database.
 *
 * ```
 * ucd-generator <ucd-directory> <repository-root> [--verify]
 * ```
 *
 * Without `--verify` it writes the baselines beside the pinned data and the generated sources into the
 * modules that carry them. With `--verify` it writes nothing and fails if what is checked in differs
 * from what the pinned data produces, which is how an edited table or a stale regeneration is caught by
 * `./gradlew check` rather than by a consumer.
 *
 * Tables land in the module that needs them, and a table more than one module needs lands in `:unicode`
 * so it exists once - see ADR-0003. The generator knows about table *sets*: which files feed one, how it
 * is encoded, which conformance data belongs with it. It knows nothing about NFC, UTS-46 or UTS-39.
 */
/** One case in every this many is compiled into the cross-platform bidi suite. */
private const val BIDI_SAMPLE = 8

fun main(args: Array<String>) {
    if (args.size < 2) {
        System.err.println("usage: ucd-generator <ucd-directory> <repository-root> [--verify]")
        exitProcess(2)
    }
    val ucdDirectory = File(args[0])
    val root = File(args[1])
    val verifying = args.contains("--verify")

    val source = UcdSource(ucdDirectory)
    source.verifyChecksums()
    println("ucd-generator: Unicode ${source.version}, checksums verified")

    val unicodeData = source.readUnicodeData()
    val normalization = normalizationTables(unicodeData, source.readCompositionExclusions())
    val bidiClasses = rangeTable("bidi-classes", Family.Idna, source.readBidiClasses())
    val idnaMappings = rangeTable("idna-mappings", Family.Idna, source.readIdnaMappings())
    val joiningTypes = rangeTable("joining-types", Family.Idna, source.readJoiningTypes())
    val marks = Table("general-category-marks", Family.Idna, unicodeData.marks.sorted().associate { hex(it) to "" })
    val confusables = Table(
        "confusable-mappings",
        Family.Confusables,
        source.readConfusables().toSortedMap().entries.associate { (codePoint, prototype) ->
            hex(codePoint) to ">" + prototype.joinToString(" ") { hex(it) }
        },
    )
    val defaultIgnorable = rangeTable("default-ignorable", Family.Confusables, source.readCoreProperty("Default_Ignorable_Code_Point"))
    val brackets = rangeTable("bidi-brackets", Family.Idna, source.readBidiBrackets())
    val mirroring = rangeTable("bidi-mirroring", Family.Idna, source.readBidiMirroring())
    val whiteSpace = rangeTable("white-space", Family.Text, source.readListedProperty("White_Space"))
    val controls = Table("controls", Family.Text, unicodeData.controls.sorted().associate { hex(it) to "" })
    val caseFolding = mappingTable("case-folding", Family.Text, source.readCaseFolding())
    val simpleLowercase = mappingTable("simple-lowercase", Family.Text, unicodeData.simpleLowercase.mapValues { listOf(it.value) })
    val simpleUppercase = mappingTable("simple-uppercase", Family.Text, unicodeData.simpleUppercase.mapValues { listOf(it.value) })
    val generalCategories = rangeTable("general-categories", Family.Text, unicodeData.categories)
    val nfkcCasefold = rangeTable("nfkc-casefold", Family.Text, source.readNfkcCasefold())
    val scriptAliases = source.readScriptAliases()
    val scripts = rangeTable("scripts", Family.Property, coalesceRuns(source.readScripts()))
    val scriptExtensions = rangeTable("script-extensions", Family.Property, coalesceRuns(source.readScriptExtensions(scriptAliases)))
    val scriptNames = Table("script-aliases", Family.Property, scriptAliases.entries.associate { (short, long) -> short to ":$long" })
    val scriptTables = listOf(scripts, scriptExtensions, scriptNames)
    val search = Search(source, unicodeData)
    val searchTables = listOf(
        rangeTable("diacritics", Family.Text, search.diacritics()),
        Table("dashes", Family.Text, search.dashes().associate { hex(it) to "" }),
        Table("decimal-digits", Family.Text, search.decimalDigits().toSortedMap().entries.associate { (codePoint, value) -> hex(codePoint) to ":$value" }),
        mappingTable("letter-folds", Family.Text, search.letterFolds(source.readScripts())),
    )
    verifyCategoriesAgreeWithTheFrozenSets(unicodeData)
    val text = listOf(whiteSpace, controls, caseFolding, simpleLowercase, simpleUppercase, generalCategories, nfkcCasefold)
    val tables = normalization + listOf(bidiClasses, idnaMappings, joiningTypes, marks, confusables, defaultIgnorable, brackets, mirroring) + text + scriptTables + searchTables

    val baselineDirectory = File(ucdDirectory, "baseline")
    val diffs = tables.map { table ->
        val baselineFile = File(baselineDirectory, "${table.name}.txt")
        val baseline = if (baselineFile.isFile) Table.decode(table.name, table.family, baselineFile.readText().trim()) else null
        TableDiff.between(baseline, table)
    }

    println("ucd-generator: material-change report")
    for (diff in diffs) println("  ${diff.report()}")

    val violations = diffs.filter { it.isMaterialViolation }
    if (violations.isNotEmpty()) {
        System.err.println(
            "\nucd-generator: REFUSING to regenerate.\n" +
                violations.joinToString("\n") { "  ${it.report()}" } +
                "\n\nAn existing entry changed in a table whose upstream guarantee forbids it. The suite's\n" +
                "delta packaging and its byte-stability promise both assume additions only here, so this is\n" +
                "investigated rather than accepted: a real upstream change of this kind needs a new policy,\n" +
                "not a regenerated table.",
        )
        exitProcess(1)
    }

    val outputs = buildMap {
        for (table in tables) put(File(baselineDirectory, "${table.name}.txt"), table.encode() + "\n")

        put(
            generated(root, "unicode", "commonMain", "NormalizationTables.kt"),
            Emit.encodedObject(
                source.version, "io.github.aughtone.normalize.unicode.generated", "NormalizationTables",
                """
                |/**
                | * The frozen normalization data for Unicode ${source.version}.
                | *
                | * Each value is an encoded table: entries joined by `;`, each a lowercase hexadecimal code point
                | * followed by `>` and a space-separated mapping, `:` and a combining class, or nothing at all for
                | * a membership table.
                | */
                """.trimMargin(),
                normalization.map { it.name to it.encode() },
            ),
        )
        put(
            generated(root, "unicode", "commonMain", "CharacterProperties.kt"),
            Emit.encodedObject(
                source.version, "io.github.aughtone.normalize.unicode.generated", "CharacterProperties",
                """
                |/**
                | * Character properties more than one module needs, which is why they live here rather than in the
                | * module that happens to use them first - see ADR-0003. Ranges are `first-last:value`, joined by `;`.
                | */
                """.trimMargin(),
                listOf(
                    bidiClasses.name to bidiClasses.encode(),
                    brackets.name to brackets.encode(),
                    mirroring.name to mirroring.encode(),
                ),
            ),
        )
        put(
            generated(root, "unicode", "commonMain", "TextTables.kt"),
            Emit.encodedObject(
                source.version, "io.github.aughtone.normalize.unicode.generated", "TextTables",
                """
                |/**
                | * The frozen data behind the configurable text rules for Unicode ${source.version}: the White_Space
                | * and control (General_Category Cc) code points, full case folding (statuses C and F), and the
                | * simple one-to-one case mappings, General_Category for every assigned code point, and the
                | * NFKC_Casefold mapping.
                | *
                | * Membership tables are ranges `first-last:y` or bare code points, the category table is
                | * `first-last:Xx` carrying the two-letter category as the UCD spells it, and mappings are
                | * `codepoint>mapping`. Entries are joined by `;`. A code point no category range covers is
                | * unassigned, which the rules that read the table treat as an answer rather than a gap.
                | * NFKC_Casefold is ranges `first-last:mapping`, the mapping space-separated and empty for a
                | * code point the property removes; a code point no range covers maps to itself.
                | */
                """.trimMargin(),
                text.map { it.name to it.encode() },
            ),
        )
        put(
            generated(root, "unicode", "commonMain", "ScriptTables.kt"),
            Emit.encodedObject(
                source.version, "io.github.aughtone.normalize.unicode.generated", "ScriptTables",
                """
                |/**
                | * The Script and Script_Extensions properties for Unicode ${source.version}, behind the
                | * `UnicodeScript` query - see ADR-0004.
                | *
                | * `scripts` and `scriptExtensions` are ranges `first-last:value`, the value a script's long name
                | * as `Scripts.txt` spells it, or for extensions several of them space-separated. A code point no
                | * `scripts` range covers is `Unknown`; one no `scriptExtensions` range covers has its own Script as
                | * its only extension. `scriptAliases` maps each ISO 15924 short name to its long name, `short:long`.
                | * Entries are joined by `;`.
                | */
                """.trimMargin(),
                scriptTables.map { it.name to it.encode() },
            ),
        )
        put(
            generated(root, "unicode", "commonMain", "SearchTables.kt"),
            Emit.encodedObject(
                source.version, "io.github.aughtone.normalize.unicode.generated", "SearchTables",
                """
                |/**
                | * The data behind the search-folding text rules for Unicode ${source.version}, all derived from
                | * pinned Unicode data - see ADR-0006. `diacritics` is the `Diacritic` property as ranges
                | * `first-last:y`; `dashes` is `Dash` and `Pd` less U+2053 SWUNG DASH, bare code points;
                | * `decimalDigits` is every Numeric_Type=Decimal character, `codepoint:value`; `letterFolds` maps a
                | * letter with no decomposition to the letters the DUCET equates it with at primary strength,
                | * within its own script, `codepoint>mapping`. Entries are joined by `;`.
                | */
                """.trimMargin(),
                searchTables.map { it.name to it.encode() },
            ),
        )
        put(
            generated(root, "unicode", "commonTest", "NormalizationConformanceData.kt"),
            Emit.encodedObject(
                source.version, "io.github.aughtone.normalize.unicode.generated", "NormalizationConformanceData",
                """
                |/**
                | * `NormalizationTest.txt` for Unicode ${source.version}: five spellings of one text per case,
                | * separated by `|` and joined by `;`. Test-only, never part of a published artifact.
                | */
                """.trimMargin(),
                listOf("cases" to encodeNormalizationCases(source.readConformanceCases())),
            ),
        )

        put(
            generated(root, "ubilibet", "commonMain", "IdnaTables.kt"),
            Emit.encodedObject(
                source.version, "io.github.aughtone.normalize.ubilibet.generated", "IdnaTables",
                """
                |/**
                | * The frozen UTS-46 data for Unicode ${source.version}: every code point's IDNA status and mapping,
                | * the joining types the ContextJ rules need, and the code points whose general category is Mark,
                | * which a label may not begin with. Ranges are `first-last:value`, joined by `;`; a mapped entry
                | * carries `>` and its space-separated replacement.
                | */
                """.trimMargin(),
                listOf(
                    idnaMappings.name to idnaMappings.encode(),
                    joiningTypes.name to joiningTypes.encode(),
                    marks.name to marks.encode(),
                ),
            ),
        )
        put(
            generated(root, "confusables", "commonMain", "ConfusableTables.kt"),
            Emit.encodedObject(
                source.version, "io.github.aughtone.normalize.confusables.generated", "ConfusableTables",
                """
                |/**
                | * The frozen UTS-39 data for Unicode ${source.version}: each confusable character and the prototype
                | * it maps to, and the default-ignorable code points a skeleton removes. Mappings are
                | * `codepoint>prototype`, ranges are `first-last:value`, joined by `;`.
                | */
                """.trimMargin(),
                listOf(
                    confusables.name to confusables.encode(),
                    defaultIgnorable.name to defaultIgnorable.encode(),
                ),
            ),
        )
        put(
            generated(root, "confusables", "commonTest", "BidiConformanceData.kt"),
            Emit.encodedObject(
                source.version, "io.github.aughtone.normalize.confusables.generated", "BidiConformanceData",
                """
                |/**
                | * A deterministic sample of `BidiCharacterTest.txt` for Unicode ${source.version} - every
                | * ${BIDI_SAMPLE}th case, joined by `;`, each row verbatim from the file.
                | *
                | * The whole file is 94,000 cases and several megabytes once compiled, which is too much to ship
                | * to every target's test binary. The JVM suite reads the file itself and runs all of it; this
                | * sample is what proves the other targets agree. Test-only.
                | */
                """.trimMargin(),
                listOf("rows" to source.readBidiConformanceRows(BIDI_SAMPLE).joinToString(";")),
            ),
        )
        put(
            generated(root, "ubilibet", "commonTest", "IdnaConformanceData.kt"),
            Emit.encodedObject(
                source.version, "io.github.aughtone.normalize.ubilibet.generated", "IdnaConformanceData",
                """
                |/**
                | * `IdnaTestV2.txt` for Unicode ${source.version}, resolved: one row per case, joined by `;`, with
                | * five columns separated by `|` - the source, the expected nontransitional ToASCII result and its
                | * status codes, then the expected ToUnicode result and its status codes. Status codes are space
                | * separated and empty when the case must succeed.
                | *
                | * Inherited blank columns and the file's `\uXXXX` escapes are already resolved here, so a test
                | * compares values rather than notation. Text is space-separated hexadecimal code points. Test-only.
                | */
                """.trimMargin(),
                listOf("rows" to encodeIdnaRows(source.readIdnaConformanceRows())),
            ),
        )
    }

    if (verifying) {
        val stale = outputs.filter { (file, expected) -> !file.isFile || file.readText() != expected }.keys
        if (stale.isEmpty()) {
            println("ucd-generator: checked-in tables match the pinned data")
            return
        }
        System.err.println(
            "\nucd-generator: the checked-in tables are not what the pinned data produces:\n" +
                stale.joinToString("\n") { "  ${it.relativeTo(root)}" } +
                "\n\nEither a generated file was edited by hand, or the pinned data moved without a\n" +
                "regeneration. Run: ./gradlew :tools:ucd-generator:generateUnicodeTables",
        )
        exitProcess(1)
    }

    for ((file, content) in outputs) {
        file.parentFile.mkdirs()
        file.writeText(content)
        println("ucd-generator: wrote ${file.relativeTo(root)} (${content.length} chars)")
    }
}

/** Merge adjacent ranges that carry the same value, so a run of one script is one range. */
private fun coalesceRuns(entries: List<RangeEntry>): List<RangeEntry> {
    val merged = mutableListOf<RangeEntry>()
    for (entry in entries.sortedBy { it.first }) {
        val last = merged.lastOrNull()
        if (last != null && last.value == entry.value && last.last + 1 == entry.first) {
            merged[merged.lastIndex] = RangeEntry(last.first, entry.last, last.value)
        } else {
            merged += entry
        }
    }
    return merged
}

/** Where a generated file lives: always a `generated` package inside the module that carries it. */
private fun generated(root: File, module: String, sourceSet: String, fileName: String): File =
    File(root, "$module/src/$sourceSet/kotlin/io/github/aughtone/normalize/$module/generated/$fileName")

private fun encodeNormalizationCases(cases: List<ConformanceCase>): String =
    cases.joinToString(";") { case ->
        case.columns.joinToString("|") { column -> column.joinToString(" ") { hex(it) } }
    }

/**
 * Encode IDNA conformance rows as `source|toAsciiN|toAsciiNStatus|toUnicode|toUnicodeStatus`, joined by `;`.
 *
 * The ToASCII columns come first so a reader that only wants them keeps its column positions.
 *
 * Three things the file's own format requires, done here so the test compares values rather than
 * notation: characters escaped as `\uXXXX` or `\x{XXXX}` are unescaped, blank columns are resolved to
 * what they inherit (toUnicode from source, toAsciiN from toUnicode, its status from toUnicode's), and
 * the literal `""` is read as the empty string. Text is emitted as hexadecimal code points so no
 * escaping question survives into the generated source - these rows are deliberately awful input, which
 * is the point of them.
 */
private fun encodeIdnaRows(rows: List<List<String>>): String =
    rows.mapNotNull { row ->
        if (row.size < 5) return@mapNotNull null
        val source = unescape(row[0])
        val toUnicode = inherit(row[1], source)
        val toAscii = inherit(row[3], toUnicode)
        val status = if (row[4].isBlank()) statusOf(row[2]) else statusOf(row[4])
        listOf(
            source.codePoints().toArray().joinToString(" ") { hex(it) },
            toAscii.codePoints().toArray().joinToString(" ") { hex(it) },
            status,
            toUnicode.codePoints().toArray().joinToString(" ") { hex(it) },
            statusOf(row[2]),
        ).joinToString("|")
    }.joinToString(";")

/** A blank column inherits the previous value; an explicit `""` is the empty string. */
private fun inherit(column: String, inherited: String): String = when {
    column.isBlank() -> inherited
    column.trim() == "\"\"" -> ""
    else -> unescape(column)
}

/** Status codes without their brackets, comma-free, so the test can split on a single character. */
private fun statusOf(column: String): String =
    column.trim().removePrefix("[").removeSuffix("]").split(',')
        .map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ")

/** Resolve the `\uXXXX` and `\x{XXXX}` escapes the conformance file uses for confusing characters. */
private fun unescape(raw: String): String {
    val text = raw.trim()
    if (!text.contains('\\')) return text
    val out = StringBuilder(text.length)
    var index = 0
    while (index < text.length) {
        val character = text[index]
        if (character != '\\' || index + 1 >= text.length) {
            out.append(character)
            index++
            continue
        }
        when (text[index + 1]) {
            'u' -> {
                out.append(text.substring(index + 2, index + 6).toInt(16).toChar())
                index += 6
            }

            'x' -> {
                val close = text.indexOf('}', index)
                out.appendCodePoint(text.substring(index + 3, close).toInt(16))
                index = close + 1
            }

            else -> {
                out.append(character)
                index++
            }
        }
    }
    return out.toString()
}

/**
 * Prove the new General_Category table agrees with the two frozen sets built the old way.
 *
 * `marks` and `controls` are read by skipping the `First>`/`Last>` range pairs, and their canonical
 * bytes are frozen. That is correct only because no mark and no control lives inside a range - which is
 * true of Unicode 17 and is not a guarantee anybody made. The category table knows the ranges, so it
 * can say so rather than the comment having to be believed: if a later release puts a mark or a control
 * inside one, this stops the generator instead of leaving two checked-in tables disagreeing about the
 * same character.
 */
private fun verifyCategoriesAgreeWithTheFrozenSets(data: UnicodeData) {
    val marksFromCategories = sortedSetOf<Int>()
    val controlsFromCategories = sortedSetOf<Int>()
    for (entry in data.categories) {
        val isMark = entry.value.startsWith("M")
        if (!isMark && entry.value != "Cc") continue
        for (codePoint in entry.first..entry.last) {
            if (isMark) marksFromCategories += codePoint else controlsFromCategories += codePoint
        }
    }
    require(marksFromCategories == data.marks.toSortedSet()) {
        "the General_Category table and the frozen mark set disagree: " +
            "${(marksFromCategories - data.marks).map { hex(it) }} only in the ranges, " +
            "${(data.marks - marksFromCategories).map { hex(it) }} only in the set"
    }
    require(controlsFromCategories == data.controls.toSortedSet()) {
        "the General_Category table and the frozen control set disagree: " +
            "${(controlsFromCategories - data.controls).map { hex(it) }} only in the ranges, " +
            "${(data.controls - controlsFromCategories).map { hex(it) }} only in the set"
    }
}
