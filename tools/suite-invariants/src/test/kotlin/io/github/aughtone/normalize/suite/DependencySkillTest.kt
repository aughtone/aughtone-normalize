package io.github.aughtone.normalize.suite

import java.io.File
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.fail

/**
 * Every published module ships an Agent Skill to the agents of the projects that depend on it, packaged
 * into each sources jar by the root build. Two of its frontmatter fields have to agree with the build that
 * ships it, and both are maintained by hand. This test is what makes them agree.
 *
 * ## Why a hand-maintained field is a defect waiting to happen
 *
 * A consumer's tooling reads the skill for exactly the version it resolved, and treats it as the library
 * author's own account of that version. So a `metadata.version` left at the previous release does not read
 * as stale - it reads as authoritative, and it is the one failure a shipped skill exists to prevent. The
 * `name` is worse: a consumer takes a skill only from the artifact whose coordinate the name encodes, so a
 * wrong name is not a typo, it is a skill that is silently refused as republished and never reaches anyone.
 *
 * Neither shows up in a test, a review diff or a build log. Nothing in the packaging notices either, because
 * the packaging copies a directory and does not read what is in it.
 *
 * ## Stricter than the specification, deliberately
 *
 * The dependency-skills specification says an implementation should *warn* when `metadata.version` is not
 * the version being built, because across all projects it cannot tell a mistake from a choice. This
 * repository can: the version is always the catalog's `versionName`, and a mismatch is always a mistake. A
 * warning emitted during a publish job is a warning nobody reads, so here it fails.
 *
 * ## Why it reads the build rather than a constant
 *
 * The coordinate comes from each module's own `coordinates(...)` call and the version from the build, not
 * from anything restated here. A check that carries its own copy of the expected answer stops being a check
 * the moment the build changes under it.
 */
class DependencySkillTest {

    @Test
    fun eachSkillIsNamedForItsModulesPublishedCoordinate() {
        val failures = publishedModules().mapNotNull { module ->
            val skill = module.skill ?: return@mapNotNull null
            val expected = skillNameFor(module.group, module.artifact)
            when {
                skill.directoryName != expected ->
                    "${module.name}: the skill directory is `${skill.directoryName}` but " +
                        "${module.group}:${module.artifact} encodes to `$expected`"

                skill.name != expected ->
                    "${module.name}: ${skill.file.name} declares `name: ${skill.name}` but " +
                        "${module.group}:${module.artifact} encodes to `$expected`"

                else -> null
            }
        }
        if (failures.isNotEmpty()) {
            fail(
                "A shipped skill is not named for its module's published coordinate. A consumer takes a " +
                    "skill only from the artifact whose coordinate its name encodes, so a mismatch is " +
                    "refused as republished and the skill reaches nobody.\n\n" +
                    failures.joinToString("\n") { "  $it" },
            )
        }
    }

    @Test
    fun eachSkillDeclaresTheVersionBeingBuilt() {
        val failures = publishedModules().mapNotNull { module ->
            val skill = module.skill ?: return@mapNotNull null
            when (skill.version) {
                null -> "${module.name}: ${skill.file.name} declares no `metadata.version`"
                versionBeingBuilt -> null
                else ->
                    "${module.name}: ${skill.file.name} declares `metadata.version: " +
                        "\"${skill.version}\"` but the build is producing $versionBeingBuilt"
            }
        }
        if (failures.isNotEmpty()) {
            fail(
                "A shipped skill does not describe the version being built. A consumer reads it as this " +
                    "release's own account of itself, so a stale version is read as authoritative rather " +
                    "than as out of date.\n\n" +
                    failures.joinToString("\n") { "  $it" },
            )
        }
    }

    /**
     * The specification permits six top-level frontmatter fields and nothing else; anything further belongs
     * under `metadata`. `allowed-tools` is among the six but a dependency skill may never carry it, nor a
     * `scripts/` directory: it arrives with a library into a project whose developer never read it, so it
     * describes how to call the library and never hands the agent something to run.
     */
    @Test
    fun noSkillCarriesSomethingAConsumerWouldRefuse() {
        val failures = publishedModules().flatMap { module ->
            val skill = module.skill ?: return@flatMap emptyList()
            buildList {
                val unknown = skill.topLevelKeys - PERMITTED_FRONTMATTER
                if (unknown.isNotEmpty()) {
                    add(
                        "${module.name}: frontmatter carries ${unknown.sorted().joinToString()}, which is " +
                            "outside the six fields the Agent Skills specification defines - move it under " +
                            "`metadata`",
                    )
                }
                if ("allowed-tools" in skill.topLevelKeys) {
                    add("${module.name}: frontmatter carries `allowed-tools`, which a dependency skill never has")
                }
                if (File(skill.file.parentFile, "scripts").exists()) {
                    add("${module.name}: the skill has a `scripts/` directory, which must never ship")
                }
                if (skill.description.isNullOrBlank()) {
                    add("${module.name}: frontmatter declares no `description`, which is required")
                }
            }
        }
        if (failures.isNotEmpty()) {
            fail(
                "A shipped skill carries something a consumer's tooling refuses or must never be given.\n\n" +
                    failures.joinToString("\n") { "  $it" },
            )
        }
    }

    /**
     * The check is worthless if it quietly finds nothing, which is the same failure mode it exists to catch.
     * Every module that publishes ships a skill, so a published module without one is either a module that
     * forgot it or a walk that no longer reaches it - and both mean its skill is not being checked.
     * Derived from the build rather than a list, so a new module is covered the day it declares a publication.
     */
    @Test
    fun everyPublishedModuleShipsASkillThisCheckCanSee() {
        val modules = publishedModules()
        if (modules.isEmpty()) {
            fail(
                "Found no module declaring a publication under $rootDir. The walk is broken, not the " +
                    "modules - this check would otherwise pass by finding nothing.",
            )
        }
        val withoutSkill = modules.filter { it.skill == null }.map { it.name }.sorted()
        if (withoutSkill.isNotEmpty()) {
            fail(
                "These modules publish but ship no skill this check can see: ${withoutSkill.joinToString()}. " +
                    "Either the module has no skill, or it is not at " +
                    "`<module>/$SKILL_TREE/<name>/SKILL.md` where the root build packages it from - in " +
                    "which case it is not reaching any consumer either.",
            )
        }
    }

    /**
     * Steps 2 and 3 of the encoding are unreachable for every coordinate this suite publishes - the longest
     * is 40 characters against a limit of 64. Untested code that fires for the first time on a module nobody
     * is watching is how a guard becomes a liability, so they are pinned here against the specification's
     * own worked examples.
     */
    @Test
    fun theEncodingFollowsTheSpecificationPastStepOne() {
        // Step 1: the ordinary case, and the one every module here takes.
        assertEncodes("com.example.acme", "acme-text", "com-example-acme-acme-text")

        // Step 2: over 64, so each group segment shrinks to its first and last letter and the artifact
        // stays whole. The specification's worked example.
        assertEncodes(
            "com.google.android.apps.common.testing.accessibility.framework",
            "accessibility-test-framework",
            "cm-ge-ad-as-cn-tg-ay-fk-accessibility-test-framework",
        )

        // A one-letter group segment stays as it is rather than doubling.
        val oneLetter = skillNameFor("a.bbbbbbbbbbbbbbbbbbbb.cccccccccccccccccccc", "dddddddddddddddddddddddddd")
        if (!oneLetter.startsWith("a-bb-cc-")) {
            fail("A one-letter group segment should stay as it is, got `$oneLetter`")
        }

        // Step 3: still over 64 after step 2, so it is cut to 55 characters and ends in eight hex digits
        // of the SHA-256 of the ORIGINAL coordinate - not of the shrunken one.
        val group = "com.example"
        val artifact = "a".repeat(80)
        val step3 = skillNameFor(group, artifact)
        val expectedDigest = sha256Hex("$group:$artifact").take(8)
        if (step3.length != 64) {
            fail("Step 3 should produce exactly 64 characters, got ${step3.length} in `$step3`")
        }
        if (!step3.endsWith("-$expectedDigest")) {
            fail("Step 3 should end in the first eight hex digits of SHA-256 of `$group:$artifact`, got `$step3`")
        }

        // Every result is a legal skill name whichever step produced it.
        listOf(
            skillNameFor("com.example.acme", "acme-text"),
            skillNameFor("com.google.android.apps.common.testing.accessibility.framework", "accessibility-test-framework"),
            step3,
        ).forEach { name ->
            if (!LEGAL_SKILL_NAME.matches(name)) {
                fail("`$name` is not a legal skill name: 1-64 chars of a-z, 0-9 and single hyphens")
            }
        }
    }

    private fun assertEncodes(group: String, artifact: String, expected: String) {
        val actual = skillNameFor(group, artifact)
        if (actual != expected) fail("$group:$artifact should encode to `$expected`, got `$actual`")
    }

    // ---- The build, as this check reads it -------------------------------------------------------------

    /** One module that declares a Maven publication, and the skill it ships if it has one. */
    private class PublishedModule(
        val name: String,
        val group: String,
        val artifact: String,
        val skill: ShippedSkill?,
    )

    private class ShippedSkill(
        val file: File,
        val directoryName: String,
        val name: String?,
        val description: String?,
        val version: String?,
        val topLevelKeys: Set<String>,
    )

    private fun publishedModules(): List<PublishedModule> =
        rootDir.listFiles().orEmpty()
            .filter { it.isDirectory }
            .sortedBy { it.name }
            .mapNotNull { dir ->
                val coordinate = publishedCoordinateOf(dir) ?: return@mapNotNull null
                PublishedModule(
                    name = dir.name,
                    group = coordinate.first,
                    artifact = coordinate.second,
                    skill = shippedSkillOf(dir),
                )
            }

    /**
     * The published coordinate, read from the module's own `coordinates(...)` call. Deliberately not the
     * directory name: the two coincide here, and a check that assumed so would stop being a check on the
     * day a module's artifactId diverges from its Gradle project name - which is exactly when the skill
     * would start shipping under a name no consumer resolves.
     */
    private fun publishedCoordinateOf(moduleDir: File): Pair<String, String>? {
        val buildFile = File(moduleDir, "build.gradle.kts").takeIf { it.isFile } ?: return null
        val matches = COORDINATES.findAll(buildFile.readText()).toList()
        return when (matches.size) {
            0 -> null
            1 -> matches.single().groupValues[1] to matches.single().groupValues[2]
            else -> fail(
                "${moduleDir.name}/build.gradle.kts has ${matches.size} coordinates(...) calls. This check " +
                    "cannot tell which one publishes the skill - it reads the call to avoid assuming the " +
                    "artifactId is the directory name.",
            )
        }
    }

    private fun shippedSkillOf(moduleDir: File): ShippedSkill? {
        val skillsTree = File(moduleDir, SKILL_TREE).takeIf { it.isDirectory } ?: return null
        val directories = skillsTree.listFiles().orEmpty().filter { it.isDirectory }.sortedBy { it.name }
        val found = directories.mapNotNull { dir ->
            File(dir, "SKILL.md").takeIf { it.isFile }?.let { dir to it }
        }
        return when (found.size) {
            0 -> null
            1 -> readSkill(found.single().first.name, found.single().second)
            else -> fail(
                "${moduleDir.name} ships ${found.size} skills: " +
                    "${found.joinToString { it.first.name }}. A module publishes one coordinate, so one of " +
                    "these is filed under a name no consumer resolves.",
            )
        }
    }

    /**
     * Enough of the frontmatter to check it, and no more. Not a YAML parser: a top-level key is a line with
     * no indentation, and `metadata`'s children are the indented lines after it up to the next top-level
     * key. That reads a block scalar's indented lines as belonging to their own key, which is why
     * `description` cannot be mistaken for `metadata` however it is written.
     */
    private fun readSkill(directoryName: String, file: File): ShippedSkill {
        val lines = file.readLines()
        val opening = lines.indexOfFirst { it.trim() == "---" }
        if (opening != 0) {
            fail("${file.path} does not open with a `---` frontmatter delimiter")
        }
        val closing = lines.drop(1).indexOfFirst { it.trim() == "---" }
            .takeIf { it >= 0 }
            ?.plus(1)
            ?: fail("${file.path} has no closing `---` frontmatter delimiter")

        val frontmatter = lines.subList(1, closing)
        val topLevel = mutableSetOf<String>()
        val metadata = mutableMapOf<String, String>()
        var inMetadata = false

        frontmatter.forEach { line ->
            val top = TOP_LEVEL_KEY.matchEntire(line.substringBefore(':') + ":")
                ?.takeIf { line.isNotEmpty() && !line.first().isWhitespace() && ':' in line }
            if (top != null) {
                val key = top.groupValues[1]
                topLevel += key
                inMetadata = key == "metadata"
            } else if (inMetadata) {
                INDENTED_PAIR.matchEntire(line)?.let { metadata[it.groupValues[1]] = it.groupValues[2] }
            }
        }

        return ShippedSkill(
            file = file,
            directoryName = directoryName,
            name = frontmatter.firstNotNullOfOrNull { TOP_LEVEL_PAIR.matchEntire(it)?.takeIf { m -> m.groupValues[1] == "name" } }
                ?.groupValues?.get(2)?.unquoted(),
            description = frontmatter.firstNotNullOfOrNull { TOP_LEVEL_PAIR.matchEntire(it)?.takeIf { m -> m.groupValues[1] == "description" } }
                ?.groupValues?.get(2)
                ?: frontmatter.dropWhile { !it.startsWith("description:") }.drop(1)
                    .takeWhile { it.isEmpty() || it.first().isWhitespace() }
                    .joinToString(" ") { it.trim() }
                    .ifBlank { null },
            version = metadata["version"]?.unquoted(),
            topLevelKeys = topLevel,
        )
    }

    private companion object {
        /** Where a Kotlin Multiplatform library's skill is authored, and so where the root build packages it from. */
        const val SKILL_TREE = "src/commonMain/skills"

        /** The six fields the Agent Skills specification defines. Anything else belongs under `metadata`. */
        val PERMITTED_FRONTMATTER = setOf(
            "name", "description", "license", "compatibility", "metadata", "allowed-tools",
        )

        val COORDINATES = Regex("""coordinates\(\s*"([^"]+)"\s*,\s*"([^"]+)"""")
        val TOP_LEVEL_KEY = Regex("""^([A-Za-z][A-Za-z0-9_-]*):$""")
        val TOP_LEVEL_PAIR = Regex("""^([A-Za-z][A-Za-z0-9_-]*):\s*(.*)$""")
        val INDENTED_PAIR = Regex("""^\s+([A-Za-z][A-Za-z0-9_-]*):\s*(.+)$""")
        val LEGAL_SKILL_NAME = Regex("""^[a-z0-9]+(-[a-z0-9]+)*$""")

        /**
         * The repository root and the version are handed over by the build rather than discovered here.
         * "The version being built" is a fact only the build has; guessing it from a file would check the
         * skills against a second copy of the answer.
         */
        val rootDir: File = System.getProperty("normalize.rootDir")
            ?.let(::File)
            ?: fail(
                "The `normalize.rootDir` system property is not set. This check reads the build's own " +
                    "files, so the test task has to hand it the root - see tools/suite-invariants/build.gradle.kts.",
            )

        val versionBeingBuilt: String = System.getProperty("normalize.version")
            ?: fail(
                "The `normalize.version` system property is not set. This check compares each skill " +
                    "against the version being built, which only the build knows - see " +
                    "tools/suite-invariants/build.gradle.kts.",
            )

        fun String.unquoted(): String = trim().removeSurrounding("\"").removeSurrounding("'")

        fun sha256Hex(value: String): String =
            MessageDigest.getInstance("SHA-256")
                .digest(value.encodeToByteArray())
                .joinToString("") { "%02x".format(it) }

        /**
         * The library's coordinate made a legal skill name, per the dependency-skills specification: at most
         * 64 characters of lowercase letters, digits and single hyphens. The encoding is one-way and nothing
         * decodes it - a consumer encodes the coordinate it resolved and compares.
         */
        fun skillNameFor(group: String, artifact: String): String {
            val coordinate = "$group:$artifact"

            val stepOne = encodeSegment(coordinate)
            if (stepOne.length <= 64) return stepOne

            // Step 2: the artifact is the part a reader recognises, so it is the part kept whole.
            val shrunkGroup = group.split('.')
                .joinToString(".") { segment ->
                    if (segment.length <= 1) segment else "${segment.first()}${segment.last()}"
                }
            val stepTwo = encodeSegment("$shrunkGroup:$artifact")
            if (stepTwo.length <= 64) return stepTwo

            // Step 3: the digest is of the ORIGINAL coordinate, so two coordinates that collide after
            // step 2 still differ here.
            return stepTwo.take(55).trimEnd('-') + "-" + sha256Hex(coordinate).take(8)
        }

        private fun encodeSegment(value: String): String =
            value.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
    }
}
