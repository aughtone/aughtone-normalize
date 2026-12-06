import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinJvm)
}

// Tests for invariants that hold across the whole suite rather than inside one module - id collisions,
// comparable-form collisions, and resolution through the combined resolver a real caller builds.
//
// It exists because NO published module can see the others: each depends on `:common` and on whatever it
// genuinely needs, which is the point of the module layout (ADR-0003) and also means there is no vantage
// point from which to ask a question about the suite. This module is that vantage point, and nothing else.
//
// Deliberately NOT published: it applies no publishing plugin, so it never reaches a consumer. It carries
// no production code, and nothing may ever depend on it.
//
// JVM-only on purpose. Every invariant here is about ids and form names, which are constants compiled into
// every target identically - so a multiplatform build would run the same assertions several times over the
// same strings and buy nothing. Anything platform-dependent belongs in the module that owns it.

kotlin {
    jvmToolchain(17)
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    testImplementation(libs.kotlin.test)
    testImplementation(libs.junit)

    // Every published module. Adding a module to the suite means adding it here, or its ids are never
    // checked against anyone else's.
    testImplementation(project(":common"))
    testImplementation(project(":quodlibet"))
    testImplementation(project(":ubilibet"))
    testImplementation(project(":unicode"))
    testImplementation(project(":confusables"))
    testImplementation(project(":phone"))
}

// `FrozenCorpusEscapeTest` reads the other modules' test sources instead of calling into them, because the
// convention it enforces is about how an expectation is SPELLED - something no compiled constant records.
// Gradle cannot infer an input it never sees, so without this the test task goes UP-TO-DATE whenever only a
// corpus changed, which is precisely the moment the check has to run. It was skipped exactly that way
// before this was declared.
val frozenCorpusSources = fileTree(rootProject.layout.projectDirectory) {
    include("**/src/commonTest/kotlin/**/*.kt")
    exclude("**/build/**")
}

// `DependencySkillTest` reads the shipped skills and the build files that publish them, for the same reason
// and with the same hazard: a skill's `name` and `metadata.version` have to agree with the build, and
// nothing about that agreement survives into a compiled constant. Both are declared so that editing a skill
// or a module's coordinates re-runs the check instead of leaving the task UP-TO-DATE.
val shippedSkillSources = fileTree(rootProject.layout.projectDirectory) {
    include("**/src/commonMain/skills/**")
    exclude("**/build/**")
}

val publicationBuildFiles = fileTree(rootProject.layout.projectDirectory) {
    include("*/build.gradle.kts")
    exclude("**/build/**")
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()

    inputs.files(frozenCorpusSources)
        .withPropertyName("frozenCorpusSources")
        .withPathSensitivity(PathSensitivity.RELATIVE)

    inputs.files(shippedSkillSources)
        .withPropertyName("shippedSkillSources")
        .withPathSensitivity(PathSensitivity.RELATIVE)

    inputs.files(publicationBuildFiles)
        .withPropertyName("publicationBuildFiles")
        .withPathSensitivity(PathSensitivity.RELATIVE)

    // The root and the version being built are facts only the build has. Handing them over beats having the
    // test discover them: a check that keeps its own copy of the expected version is checking itself.
    systemProperty("normalize.rootDir", rootProject.layout.projectDirectory.asFile.absolutePath)
    systemProperty("normalize.version", libs.versions.versionName.get())
}
