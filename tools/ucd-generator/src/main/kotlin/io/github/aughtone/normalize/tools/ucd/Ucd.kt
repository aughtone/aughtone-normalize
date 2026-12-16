package io.github.aughtone.normalize.tools.ucd

import java.io.File
import java.security.MessageDigest

/**
 * Reading the pinned Unicode Character Database.
 *
 * The files are checked in rather than downloaded, and verified against their recorded checksums
 * before a single line is parsed. A build that reaches the network for the data it freezes is not
 * reproducible, and a table generated from silently different input is the exact failure this suite
 * exists to prevent - it would change canonical bytes with nothing to show for it in the diff.
 */
class UcdSource(private val directory: File) {

    /** The Unicode release this directory holds, taken from the directory name. */
    val version: String = directory.name

    /**
     * Verify every file against `SHA256SUMS`, failing on a mismatch, a missing file, or an
     * unrecorded one. An extra file is a failure too: it means the pinned set changed without the
     * checksums being regenerated, and nobody can say which state produced the tables.
     */
    fun verifyChecksums() {
        val sums = File(directory, "SHA256SUMS")
        require(sums.isFile) { "missing ${sums.path}: the pinned data must carry its checksums" }

        val recorded = sums.readLines()
            .filter { it.isNotBlank() }
            .associate { line ->
                val parts = line.trim().split(Regex("\\s+"), limit = 2)
                require(parts.size == 2) { "malformed checksum line: $line" }
                parts[1].removePrefix("*") to parts[0]
            }

        val present = directory.listFiles { file -> file.isFile && file.name.endsWith(".txt") }
            ?.map { it.name }?.sorted().orEmpty()

        val unrecorded = present - recorded.keys
        require(unrecorded.isEmpty()) { "not covered by SHA256SUMS: ${unrecorded.joinToString()}" }

        for ((name, expected) in recorded) {
            val file = File(directory, name)
            require(file.isFile) { "SHA256SUMS names a missing file: $name" }
            val actual = sha256(file)
            require(actual == expected) {
                "$name does not match its recorded checksum.\n  expected $expected\n  actual   $actual\n" +
                    "The pinned data changed. Regenerate the checksums deliberately, never to make this pass."
            }
        }
    }

    /**
     * Parse `UnicodeData.txt` into the fields the suite uses: canonical and compatibility
     * decompositions, canonical combining classes, the mark and control sets, the simple case
     * mappings, and General_Category for every assigned code point.
     *
     * ## Why the `First>`/`Last>` range pairs are read for the category and nothing else
     *
     * A range pair stands for every code point between its two lines, and it carries only the
     * properties those code points share. For everything this file fed originally that is nothing at
     * all: no character inside a range has a decomposition or a non-zero combining class, and all 20
     * pairs are `Lo`, `Cs` or `Co`, so none is a mark or a control either. Skipping them cost nothing
     * and expanding them would have added tens of thousands of entries that all said nothing.
     *
     * That reasoning does not extend to General_Category, which is the one property a range entry does
     * carry. The 14 `Lo` pairs - CJK Ideographs with Extensions A to J, Hangul Syllables, and Tangut
     * with its Supplement - are 119,331 code points, most of them above U+FFFF, and a letter table
     * built by skipping them would report every supplementary-plane ideograph as a non-letter.
     *
     * So the category is read from the pairs as a range, and the fields a range entry does not carry
     * are not invented for its members. See aughtone/aughtone-normalize#44.
     */
    fun readUnicodeData(): UnicodeData {
        val canonical = LinkedHashMap<Int, List<Int>>()
        val compatibility = LinkedHashMap<Int, List<Int>>()
        val combiningClasses = LinkedHashMap<Int, Int>()
        val marks = sortedSetOf<Int>()
        val controls = sortedSetOf<Int>()
        val simpleUppercase = LinkedHashMap<Int, Int>()
        val simpleLowercase = LinkedHashMap<Int, Int>()
        val decimalDigits = java.util.TreeMap<Int, Int>()
        val categories = mutableListOf<RangeEntry>()
        var rangeStart: Pair<Int, String>? = null

        File(directory, "UnicodeData.txt").forEachLine { line ->
            if (line.isBlank()) return@forEachLine
            val fields = line.split(';')
            require(fields.size >= 6) { "malformed UnicodeData line: $line" }
            val name = fields[1]

            val codePoint = fields[0].toInt(16)

            // A range pair carries one property for every code point between its two lines: the
            // category. Nothing else on the line is true of the members, so nothing else is read here.
            if (name.endsWith(", First>")) {
                require(rangeStart == null) { "a First> line follows another without its Last>: $line" }
                rangeStart = codePoint to fields[2]
                return@forEachLine
            }
            if (name.endsWith(", Last>")) {
                val start = rangeStart
                require(start != null) { "a Last> line with no First> before it: $line" }
                require(start.second == fields[2]) { "a range pair disagrees about its category: $line" }
                categories += RangeEntry(start.first, codePoint, fields[2])
                rangeStart = null
                return@forEachLine
            }
            categories += RangeEntry(codePoint, codePoint, fields[2])

            // General_Category=M: a label may not begin with one, and combining class alone does not
            // identify them - a spacing mark has class zero and is still a mark.
            if (fields[2].startsWith("M")) marks += codePoint

            // General_Category=Cc: what a text policy's control-stripping rule removes. No control
            // character lives inside a First/Last range, so skipping those loses nothing.
            if (fields[2] == "Cc") controls += codePoint

            // Simple (one-to-one) case mappings. The full mappings in SpecialCasing.txt are
            // context- and language-sensitive, which a frozen, context-free rule cannot honour.
            fields.getOrNull(12)?.takeIf { it.isNotEmpty() }?.let { simpleUppercase[codePoint] = it.toInt(16) }
            fields.getOrNull(13)?.takeIf { it.isNotEmpty() }?.let { simpleLowercase[codePoint] = it.toInt(16) }

            // Numeric_Type=Decimal, which is exactly General_Category Nd, with its value. No decimal digit
            // lives inside a First/Last range, so skipping those loses nothing here either.
            fields.getOrNull(6)?.takeIf { it.isNotEmpty() }?.let { decimalDigits[codePoint] = it.toInt() }

            val ccc = fields[3].toInt()
            if (ccc != 0) combiningClasses[codePoint] = ccc

            val decomposition = fields[5]
            if (decomposition.isNotEmpty()) {
                if (decomposition.startsWith('<')) {
                    val mapping = decomposition.substringAfter('>').trim()
                    compatibility[codePoint] = mapping.split(' ').map { it.toInt(16) }
                } else {
                    canonical[codePoint] = decomposition.split(' ').map { it.toInt(16) }
                }
            }
        }
        require(rangeStart == null) { "a First> line with no Last> after it" }
        return UnicodeData(
            canonical,
            compatibility,
            combiningClasses,
            marks,
            controls,
            simpleUppercase,
            simpleLowercase,
            coalesce(categories.sortedBy { it.first }),
            decimalDigits,
        )
    }

    /**
     * Merge adjacent entries that share a value into one range.
     *
     * General_Category runs in long stretches, so this is the difference between 3,409 entries and the
     * 155,000 assigned code points they cover. Nothing is reordered and no gap is bridged: two entries
     * merge only when the second begins exactly where the first ends, which leaves every unassigned
     * code point outside every range and therefore recognisable as unassigned.
     */
    private fun coalesce(entries: List<RangeEntry>): List<RangeEntry> {
        val merged = mutableListOf<RangeEntry>()
        for (entry in entries) {
            val last = merged.lastOrNull()
            if (last != null && last.value == entry.value && last.last + 1 == entry.first) {
                merged[merged.lastIndex] = RangeEntry(last.first, entry.last, last.value)
            } else {
                merged += entry
            }
        }
        return merged
    }

    /**
     * Read `Full_Composition_Exclusion` from `DerivedNormalizationProps.txt`.
     *
     * The derived property is the right source rather than `CompositionExclusions.txt` alone: it
     * already folds in singleton decompositions and non-starter decompositions, which are excluded
     * from composition by rule instead of by being listed.
     */
    fun readCompositionExclusions(): Set<Int> {
        val exclusions = sortedSetOf<Int>()
        File(directory, "DerivedNormalizationProps.txt").forEachLine { raw ->
            val line = raw.substringBefore('#').trim()
            if (line.isEmpty()) return@forEachLine
            val fields = line.split(';').map { it.trim() }
            if (fields.size < 2 || fields[1] != "Full_Composition_Exclusion") return@forEachLine
            for (codePoint in parseCodePointRange(fields[0])) exclusions += codePoint
        }
        require(exclusions.isNotEmpty()) { "no Full_Composition_Exclusion entries found: wrong file?" }
        return exclusions
    }

    /**
     * The Script property's aliases from `PropertyValueAliases.txt`: each four-letter ISO 15924 short name
     * mapped to the long name `Scripts.txt` uses. `ScriptExtensions.txt` spells scripts by their short names,
     * so this is what lets both properties answer in one spelling.
     */
    fun readScriptAliases(): Map<String, String> {
        val aliases = java.util.TreeMap<String, String>()
        File(directory, "PropertyValueAliases.txt").forEachLine { raw ->
            val fields = raw.substringBefore('#').split(';').map { it.trim() }
            if (fields.size < 3 || fields[0] != "sc") return@forEachLine
            aliases[fields[1]] = fields[2]
        }
        require(aliases.isNotEmpty()) { "no Script aliases found: wrong file?" }
        return aliases
    }

    /**
     * Read the collation elements of every single code point from `allkeys.txt`, the Default Unicode
     * Collation Element Table (DUCET) of UTS #10. Multi-code-point lines are contractions and are skipped:
     * a fold here maps one code point, never a sequence. Each element is its primary, secondary and
     * tertiary weight, and whether it is variable (`*`), which is how punctuation is marked.
     */
    fun readCollationElements(): Map<Int, List<CollationElement>> {
        val elements = HashMap<Int, List<CollationElement>>()
        val pattern = Regex("""\[([.*])([0-9A-F]+)\.([0-9A-F]+)\.([0-9A-F]+)]""")
        File(directory, "allkeys.txt").forEachLine { raw ->
            val line = raw.substringBefore('#').trim()
            if (line.isEmpty() || line.startsWith("@")) return@forEachLine
            val key = line.substringBefore(';').trim().split(' ').filter { it.isNotEmpty() }
            if (key.size != 1) return@forEachLine
            elements[key.single().toInt(16)] = pattern.findAll(line.substringAfter(';')).map { match ->
                CollationElement(
                    variable = match.groupValues[1] == "*",
                    primary = match.groupValues[2].toInt(16),
                    secondary = match.groupValues[3].toInt(16),
                    tertiary = match.groupValues[4].toInt(16),
                )
            }.toList()
        }
        require(elements.size > 30_000) { "only ${elements.size} collation entries: wrong file?" }
        return elements
    }

    /** Read the Script property from `Scripts.txt`, as ranges carrying each script's long name. */
    fun readScripts(): List<RangeEntry> = readRanges("Scripts.txt") { fields -> fields[1] }
        .also { require(it.isNotEmpty()) { "no Script entries found: wrong file?" } }

    /**
     * Read Script_Extensions from `ScriptExtensions.txt`, as ranges carrying the long names of the scripts,
     * space-separated in the file's order. A code point the file does not list has the extensions set
     * holding only its own Script, which is the file's `@missing` rule and is applied where it is read.
     */
    fun readScriptExtensions(aliases: Map<String, String>): List<RangeEntry> =
        readRanges("ScriptExtensions.txt") { fields ->
            fields[1].split(' ').filter { it.isNotEmpty() }.joinToString(" ") { short ->
                aliases[short] ?: error("ScriptExtensions.txt names `$short`, which PropertyValueAliases.txt does not")
            }
        }.also { require(it.isNotEmpty()) { "no Script_Extensions entries found: wrong file?" } }

    /**
     * Read the NFKC_Casefold (NFKC_CF) mapping from `DerivedNormalizationProps.txt`, one range per line
     * as the file publishes it, each carrying its mapping as space-separated lowercase hexadecimal.
     *
     * Read as the UCD derives it rather than rebuilt from case folding, NFKC and Default_Ignorable_Code_Point
     * here: the property is defined as the closure of those three, repeated until stable, and a second
     * derivation that disagreed with the published one would be wrong by definition. An empty mapping
     * is a code point the property removes - every default-ignorable one. A code point the file does not
     * list maps to itself.
     */
    fun readNfkcCasefold(): List<RangeEntry> {
        val entries = mutableListOf<RangeEntry>()
        File(directory, "DerivedNormalizationProps.txt").forEachLine { raw ->
            val line = raw.substringBefore('#').trim()
            if (line.isEmpty() || line.startsWith("@")) return@forEachLine
            val fields = line.split(';').map { it.trim() }
            if (fields.size < 2 || fields[1] != "NFKC_CF") return@forEachLine
            val mapping = fields.getOrElse(2) { "" }.split(' ').filter { it.isNotEmpty() }
                .joinToString(" ") { hex(it.toInt(16)) }
            val range = parseCodePointRange(fields[0])
            entries += RangeEntry(range.first, range.last, mapping)
        }
        require(entries.isNotEmpty()) { "no NFKC_CF entries found: wrong file?" }
        return entries.sortedBy { it.first }
    }

    /**
     * Read `NormalizationTest.txt` into its five columns, dropping comments and the part markers.
     * Every line is a conformance case: `NFC(c1) == NFC(c2) == NFC(c3) == c2`, and so on.
     */
    fun readConformanceCases(): List<ConformanceCase> {
        val cases = mutableListOf<ConformanceCase>()
        File(directory, "NormalizationTest.txt").forEachLine { raw ->
            val line = raw.substringBefore('#').trim()
            if (line.isEmpty() || line.startsWith("@")) return@forEachLine
            val columns = line.split(';').dropLast(1)
            require(columns.size == 5) { "malformed NormalizationTest line: $raw" }
            cases += ConformanceCase(columns.map { column -> column.trim().split(' ').map { it.toInt(16) } })
        }
        require(cases.isNotEmpty()) { "no conformance cases found: wrong file?" }
        return cases
    }

    /**
     * Read the UTS-46 mapping table: every code point's status, and the mapping for those that have
     * one. This is the table that decides what a domain label may contain and what it becomes.
     */
    fun readIdnaMappings(): List<RangeEntry> = readRanges("IdnaMappingTable.txt") { fields ->
        val status = when (val raw = fields[1]) {
            "valid" -> "v"
            "ignored" -> "i"
            "mapped" -> "m"
            "deviation" -> "d"
            "disallowed" -> "x"
            "disallowed_STD3_valid" -> "s3v"
            "disallowed_STD3_mapped" -> "s3m"
            else -> error("unknown IDNA status: $raw")
        }
        val mapping = fields.getOrNull(2)?.trim().orEmpty()
        if (mapping.isEmpty()) status else status + ">" + mapping.split(' ').joinToString(" ") { it.lowercase() }
    }

    /** Read joining types, which the UTS-46 ContextJ rules need to validate zero-width joiners. */
    fun readJoiningTypes(): List<RangeEntry> = readRanges("DerivedJoiningType.txt") { fields -> fields[1] }

    /**
     * Read bidi classes, which the RFC 5893 bidi rule needs. This table lands in `:unicode` rather than
     * in the module that uses it: more than one module needs the property, and a property carried twice
     * is a property that can disagree with itself.
     */
    fun readBidiClasses(): List<RangeEntry> = readRanges("DerivedBidiClass.txt") { fields -> fields[1] }

    /** Read `IdnaTestV2.txt` into its columns, dropping comments and section markers. */
    fun readIdnaConformanceRows(): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        File(directory, "IdnaTestV2.txt").forEachLine { raw ->
            val line = raw.substringBefore('#').trim()
            if (line.isEmpty()) return@forEachLine
            rows += line.split(';').map { it.trim() }
        }
        require(rows.isNotEmpty()) { "no IDNA conformance rows found: wrong file?" }
        return rows
    }

    /**
     * Read the UTS-39 confusable mappings: a source character to the prototype it is confusable with.
     * The file carries only `MA` (mixed-script any-case) entries in recent releases, and a prototype may
     * be several code points - `oe` for the `oe` ligature.
     */
    fun readConfusables(): Map<Int, List<Int>> {
        val mappings = LinkedHashMap<Int, List<Int>>()
        File(directory, "confusables.txt").forEachLine { raw ->
            val line = raw.substringBefore('#').trim()
            if (line.isEmpty()) return@forEachLine
            val fields = line.split(';').map { it.trim() }
            require(fields.size >= 3) { "malformed confusables line: $raw" }
            mappings[fields[0].toInt(16)] = fields[1].split(' ').filter { it.isNotEmpty() }.map { it.toInt(16) }
        }
        require(mappings.isNotEmpty()) { "no confusable mappings found: wrong file?" }
        return mappings
    }

    /** Read one boolean property out of `DerivedCoreProperties.txt`, such as Default_Ignorable_Code_Point. */
    fun readCoreProperty(name: String): List<RangeEntry> {
        val entries = mutableListOf<RangeEntry>()
        File(directory, "DerivedCoreProperties.txt").forEachLine { raw ->
            val line = raw.substringBefore('#').trim()
            if (line.isEmpty() || line.startsWith("@")) return@forEachLine
            val fields = line.split(';').map { it.trim() }
            if (fields.size < 2 || fields[1] != name) return@forEachLine
            val range = parseCodePointRange(fields[0])
            entries += RangeEntry(range.first, range.last, "y")
        }
        require(entries.isNotEmpty()) { "no $name entries found: wrong file?" }
        return entries.sortedBy { it.first }
    }

    /** Read one boolean property out of `PropList.txt`, such as White_Space. */
    fun readListedProperty(name: String): List<RangeEntry> =
        readRanges("PropList.txt") { fields -> fields[1] }
            .filter { it.value == name }
            .map { RangeEntry(it.first, it.last, "y") }
            .also { require(it.isNotEmpty()) { "no $name entries found: wrong file?" } }

    /**
     * Read full case folding from `CaseFolding.txt`: the common (`C`) and full (`F`) entries, which
     * together are the folding Unicode defines for caseless matching.
     *
     * The simple (`S`) entries are the one-to-one alternative to `F`, and the Turkic (`T`) entries are
     * locale-specific; neither belongs in a context-free frozen rule.
     */
    fun readCaseFolding(): Map<Int, List<Int>> {
        val folds = java.util.TreeMap<Int, List<Int>>()
        File(directory, "CaseFolding.txt").forEachLine { raw ->
            val line = raw.substringBefore('#').trim()
            if (line.isEmpty()) return@forEachLine
            val fields = line.split(';').map { it.trim() }
            require(fields.size >= 3) { "malformed CaseFolding line: $raw" }
            if (fields[1] != "C" && fields[1] != "F") return@forEachLine
            folds[fields[0].toInt(16)] = fields[2].split(' ').filter { it.isNotEmpty() }.map { it.toInt(16) }
        }
        require(folds.isNotEmpty()) { "no case foldings found: wrong file?" }
        return folds
    }

    /** Read `BidiBrackets.txt`: each bracket, its pair, and whether it opens or closes. */
    fun readBidiBrackets(): List<RangeEntry> {
        val entries = mutableListOf<RangeEntry>()
        File(directory, "BidiBrackets.txt").forEachLine { raw ->
            val line = raw.substringBefore('#').trim()
            if (line.isEmpty()) return@forEachLine
            val fields = line.split(';').map { it.trim() }
            require(fields.size >= 3) { "malformed BidiBrackets line: $raw" }
            val codePoint = fields[0].toInt(16)
            entries += RangeEntry(codePoint, codePoint, fields[2] + " " + fields[1].lowercase())
        }
        require(entries.isNotEmpty()) { "no bracket pairs found: wrong file?" }
        return entries.sortedBy { it.first }
    }

    /** Read `BidiMirroring.txt`: the glyph each mirrored character becomes when displayed right-to-left. */
    fun readBidiMirroring(): List<RangeEntry> {
        val entries = mutableListOf<RangeEntry>()
        File(directory, "BidiMirroring.txt").forEachLine { raw ->
            val line = raw.substringBefore('#').trim()
            if (line.isEmpty()) return@forEachLine
            val fields = line.split(';').map { it.trim() }
            require(fields.size >= 2) { "malformed BidiMirroring line: $raw" }
            val codePoint = fields[0].toInt(16)
            entries += RangeEntry(codePoint, codePoint, fields[1].lowercase())
        }
        require(entries.isNotEmpty()) { "no mirroring pairs found: wrong file?" }
        return entries.sortedBy { it.first }
    }

    /**
     * Read `BidiCharacterTest.txt`: input code points, the paragraph direction to use, the resolved
     * paragraph level, each character's resolved level, and the visual order.
     *
     * [everyNth] samples the file deterministically. The whole file is 94,000 cases and several megabytes
     * once compiled into a test binary, which is too much to ship to every target; the JVM suite reads
     * the file itself and runs all of it.
     */
    fun readBidiConformanceRows(everyNth: Int): List<String> {
        val rows = mutableListOf<String>()
        var index = 0
        File(directory, "BidiCharacterTest.txt").forEachLine { raw ->
            val line = raw.substringBefore('#').trim()
            if (line.isEmpty()) return@forEachLine
            if (index++ % everyNth != 0) return@forEachLine
            rows += line
        }
        require(rows.isNotEmpty()) { "no bidi conformance rows found: wrong file?" }
        return rows
    }

    /**
     * Read a `start..end ; value ; ...` property file into ranges, skipping comments and `@missing`
     * defaults. Those defaults cover unassigned code points, which UTS-46 disallows outright, so a
     * table built from the explicit ranges alone cannot be silently short.
     */
    private fun readRanges(fileName: String, value: (List<String>) -> String): List<RangeEntry> {
        val entries = mutableListOf<RangeEntry>()
        File(directory, fileName).forEachLine { raw ->
            val line = raw.substringBefore('#').trim()
            if (line.isEmpty() || line.startsWith("@")) return@forEachLine
            val fields = line.split(';').map { it.trim() }
            require(fields.size >= 2) { "malformed line in $fileName: $raw" }
            val range = parseCodePointRange(fields[0])
            entries += RangeEntry(range.first, range.last, value(fields))
        }
        require(entries.isNotEmpty()) { "no ranges found in $fileName: wrong file?" }
        return entries.sortedBy { it.first }
    }

    private fun parseCodePointRange(field: String): IntRange {
        val parts = field.split("..")
        val first = parts[0].trim().toInt(16)
        val last = if (parts.size == 2) parts[1].trim().toInt(16) else first
        return first..last
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { stream ->
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val read = stream.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { byte -> "%02x".format(byte) }
    }
}

/** The fields of `UnicodeData.txt` the suite uses, keyed by code point. */
class UnicodeData(
    val canonicalDecompositions: Map<Int, List<Int>>,
    val compatibilityDecompositions: Map<Int, List<Int>>,
    val combiningClasses: Map<Int, Int>,
    val marks: Set<Int>,
    val controls: Set<Int>,
    val simpleUppercase: Map<Int, Int>,
    val simpleLowercase: Map<Int, Int>,
    /**
     * General_Category for every assigned code point, as coalesced ranges. A code point no range covers
     * is unassigned, which is a meaningful answer rather than a gap in the table.
     */
    val categories: List<RangeEntry>,
    /** Every decimal digit - Numeric_Type=Decimal, General_Category Nd - and its value. */
    val decimalDigits: Map<Int, Int>,
)

/** One collation element from the DUCET: its three weights, and whether it is variable. */
data class CollationElement(val variable: Boolean, val primary: Int, val secondary: Int, val tertiary: Int)

/** A code point range carrying one property value, as the derived property files publish them. */
class RangeEntry(val first: Int, val last: Int, val value: String)

/** One row of `NormalizationTest.txt`: five spellings of the same text. */
class ConformanceCase(val columns: List<List<Int>>)
