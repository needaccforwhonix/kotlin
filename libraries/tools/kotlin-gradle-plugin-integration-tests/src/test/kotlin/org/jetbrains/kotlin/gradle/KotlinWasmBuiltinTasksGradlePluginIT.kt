/*
 * Copyright 2010-2020 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.gradle

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.gradle.kotlin.dsl.kotlin
import org.gradle.util.GradleVersion
import org.jetbrains.kotlin.gradle.dsl.KotlinBrowserBundler
import org.jetbrains.kotlin.gradle.targets.js.npm.tasks.KotlinImportMapGenerateTask
import org.jetbrains.kotlin.gradle.testbase.*
import org.jetbrains.kotlin.gradle.uklibs.applyMultiplatform
import org.jetbrains.kotlin.testFederation.MustRunOnChangesInGradle
import org.jetbrains.kotlin.testFederation.MustRunOnChangesInWasm
import org.junit.jupiter.api.DisplayName
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.assertEquals

@WasmJsGradlePluginTests
@MustRunOnChangesInGradle
@MustRunOnChangesInWasm
class KotlinWasmBuiltinTasksGradlePluginIT : KGPBaseTest() {
    override val defaultBuildOptions: BuildOptions
        // KT-75899 Support Gradle Project Isolation in KGP JS & Wasm
        get() = super.defaultBuildOptions.disableIsolatedProjectsBecauseOfJsAndWasmKT75899()

    @OptIn(ExperimentalWasmDsl::class)
    @DisplayName("Build succeeds without sources — distribution task is skipped")
    @GradleTest
    fun buildSucceedsWithoutSources(gradleVersion: GradleVersion) {
        project("empty", gradleVersion) {
            settingsBuildScriptInjection {
                settings.rootProject.name = "wasm-browser-simple-project"
            }

            plugins {
                kotlin("multiplatform")
            }

            buildScriptInjection {
                project.applyMultiplatform {
                    @OptIn(ExperimentalWasmDsl::class)
                    wasmJs {
                        binaries.executable()
                        browser(bundler = KotlinBrowserBundler.NONE)
                    }
                    // No sources added — wasmJsMain source set is empty
                }
            }

            build("build") {
                // DistributionWithImportMapTask has @SkipWhenEmpty on mainDirectory,
                // so it should have NO_SOURCE outcome when there are no compiled outputs
                assertTasksNoSource(":wasmJsBrowserDistribution")
            }
        }
    }

    @OptIn(ExperimentalWasmDsl::class)
    @DisplayName("Check js target dist")
    @GradleTest
    fun jsTargetDist(gradleVersion: GradleVersion) {
        project("empty", gradleVersion) {
            settingsBuildScriptInjection {
                settings.rootProject.name = "wasm-browser-simple-project"
            }

            plugins {
                kotlin("multiplatform")
            }

            buildScriptInjection {
                project.applyMultiplatform {
                    @OptIn(ExperimentalWasmDsl::class)
                    wasmJs {
                        binaries.executable()
                        browser(bundler = KotlinBrowserBundler.NONE)
                    }

                    sourceSets.wasmJsMain.get().compileSource(
                        """     
                        fun main() {
                            println("Hello, world")
                        }
                        """.trimIndent()
                    )

                    sourceSets.wasmJsMain.dependencies {
                        implementation(npm("decamelize", "6.0.1"))
                    }
                }
            }

            build("build") {
                assertTasksExecuted(":wasmJsBrowserDistribution")

                val pathToDist = "build/dist/wasmJs/productionExecutable"
                assertDirectoryInProjectExists(pathToDist)
                assertFileInProjectExists("$pathToDist/wasm-browser-simple-project.mjs")
                assertFileInProjectExists("$pathToDist/wasm-browser-simple-project.wasm")

                assertFileInProjectExists("$pathToDist/importmap-loader.js")
            }
        }
    }

    @OptIn(ExperimentalWasmDsl::class)
    @DisplayName("Check js target dist with npm dependency")
    @GradleTest
    fun jsTargetDistWithNpmDependencies(gradleVersion: GradleVersion) {
        project("empty", gradleVersion) {
            settingsBuildScriptInjection {
                settings.rootProject.name = "wasm-browser-simple-project"
            }

            plugins {
                kotlin("multiplatform")
            }

            buildScriptInjection {
                project.applyMultiplatform {
                    @OptIn(ExperimentalWasmDsl::class)
                    wasmJs {
                        binaries.executable()
                        browser(bundler = KotlinBrowserBundler.NONE)
                    }

                    sourceSets.wasmJsMain.get().compileSource(
                        """     
                        fun main() {
                            println("Hello, world")
                        }
                        """.trimIndent()
                    )

                    sourceSets.wasmJsMain.dependencies {
                        implementation(npm("decamelize", "6.0.1"))
                    }
                }
            }

            build("build") {
                assertTasksExecuted(":wasmJsBrowserDistribution")

                val pathToDist = "build/dist/wasmJs/productionExecutable"
                assertDirectoryInProjectExists(pathToDist)
                assertFileInProjectExists("$pathToDist/wasm-browser-simple-project.mjs")
                assertFileInProjectExists("$pathToDist/wasm-browser-simple-project.wasm")

                assertFileInProjectExists("$pathToDist/importmap-loader.js")

                assertFileInProjectContains(
                    "$pathToDist/importmap-loader.js",
                    """"decamelize": "./vendors/decamelize/index.js""""
                )
            }
        }
    }

    @OptIn(ExperimentalWasmDsl::class)
    @DisplayName("Check js target dist with npm dependency that has .bin")
    @GradleTest
    fun jsTargetDistWithNpmDependencyWithBin(gradleVersion: GradleVersion) {
        project("empty", gradleVersion) {
            settingsBuildScriptInjection {
                settings.rootProject.name = "wasm-browser-simple-project"
            }

            plugins {
                kotlin("multiplatform")
            }

            buildScriptInjection {
                project.applyMultiplatform {
                    @OptIn(ExperimentalWasmDsl::class)
                    wasmJs {
                        binaries.executable()
                        browser(bundler = KotlinBrowserBundler.NONE)
                    }

                    sourceSets.wasmJsMain.get().compileSource(
                        """
                        fun main() {
                            println("Hello, world")
                        }
                        """.trimIndent()
                    )

                    sourceSets.wasmJsMain.dependencies {
                        npm("uuid", "11.1.0")
                    }
                }
            }

            build("build") {
                assertTasksExecuted(":wasmJsBrowserDistribution")

                assertDirectoryExists(projectPath.resolve("build/wasm/node_modules/.bin"))

                val imports = Json.decodeFromString<KotlinWebImportMap>(
                    projectPath.resolve("build/kotlin/wasmJsGenerateImportMapDist/importmap.json").readText()
                ).imports
                assertEquals(mapOf("uuid" to "./vendors/uuid/dist/esm/index.js"), imports)

                assertFileInProjectExists("build/dist/wasmJs/productionExecutable/vendors/uuid/dist/esm/index.js")
            }
        }
    }

    @OptIn(ExperimentalWasmDsl::class)
    @DisplayName("Check js target dist with nested npm dependencies")
    @GradleTest
    fun jsTargetDistWithNestedNpmDependencies(gradleVersion: GradleVersion) {
        project("empty", gradleVersion) {
            settingsBuildScriptInjection {
                settings.rootProject.name = "wasm-browser-simple-project"
            }

            plugins {
                kotlin("multiplatform")
            }

            buildScriptInjection {
                project.applyMultiplatform {
                    @OptIn(ExperimentalWasmDsl::class)
                    wasmJs {
                        binaries.executable()
                        browser(bundler = KotlinBrowserBundler.NONE)
                    }

                    sourceSets.wasmJsMain.get().compileSource(
                        """     
                        fun main() {
                            println("Hello, world")
                        }
                        """.trimIndent()
                    )

                    sourceSets.wasmJsMain.dependencies {
                        // strip-ansi@6.0.1 is declared directly, so it is hoisted to the top level of
                        // node_modules. wrap-ansi@8.1.0 depends on strip-ansi@^7.0.1, which is incompatible
                        // with the hoisted 6.0.1, so npm cannot hoist it and nests it instead at
                        // node_modules/wrap-ansi/node_modules/strip-ansi (resolved to 7.2.0).
                        npm("strip-ansi", "6.0.1")
                        npm("wrap-ansi", "8.1.0")
                    }
                }
            }

            build("build") {
                assertTasksExecuted(":wasmJsBrowserDistribution")

                // sanity: npm really produced the nested copy, so the assertions below are not vacuous
                assertDirectoryInProjectExists("build/wasm/node_modules/wrap-ansi/node_modules/strip-ansi")

                val pathToDist = "build/dist/wasmJs/productionExecutable"
                assertFileInProjectExists("$pathToDist/vendors/strip-ansi/package.json")
                assertFileInProjectContains(
                    "$pathToDist/vendors/strip-ansi/package.json",
                    "\"version\": \"6.0.1\""
                )

                // nested dependency trees must not be copied into the distribution
                assertDirectoryInProjectExists("$pathToDist/vendors/wrap-ansi")
                assertDirectoryInProjectDoesNotExist("$pathToDist/vendors/wrap-ansi/node_modules")

                val imports = Json.decodeFromString<KotlinWebImportMap>(
                    projectPath.resolve("build/kotlin/wasmJsGenerateImportMapDist/importmap.json").readText()
                ).imports
                assertEquals("./vendors/strip-ansi/index.js", imports["strip-ansi"])
            }
        }
    }

    // KT-92336
    @OptIn(ExperimentalWasmDsl::class)
    @DisplayName("Check js target dist with npm dependency that has no js entry point")
    @GradleTest
    fun jsTargetDistWithTypesOnlyNpmDependency(gradleVersion: GradleVersion) {
        project("empty", gradleVersion) {
            settingsBuildScriptInjection {
                settings.rootProject.name = "wasm-browser-simple-project"
            }

            plugins {
                kotlin("multiplatform")
            }

            buildScriptInjection {
                project.applyMultiplatform {
                    @OptIn(ExperimentalWasmDsl::class)
                    wasmJs {
                        binaries.executable()
                        browser(bundler = KotlinBrowserBundler.NONE)
                    }

                    sourceSets.wasmJsMain.get().compileSource(
                        """
                        fun main() {
                            println("Hello, world")
                        }
                        """.trimIndent()
                    )

                    sourceSets.wasmJsMain.dependencies {
                        // undici-types contains only type declarations: no `main`, no `module`, no index.js
                        npm("undici-types", "6.21.0")
                        npm("decamelize", "6.0.1")
                    }
                }
            }

            build("build") {
                assertTasksExecuted(":wasmJsBrowserDistribution")

                // sanity: the types-only package is really installed, so the assertions below are not vacuous
                assertFileInProjectExists("build/wasm/node_modules/undici-types/package.json")
                assertFileInProjectNotExists("build/wasm/node_modules/undici-types/index.js")

                val imports = Json.decodeFromString<KotlinWebImportMap>(
                    projectPath.resolve("build/kotlin/wasmJsGenerateImportMapDist/importmap.json").readText()
                ).imports
                assertEquals(mapOf("decamelize" to "./vendors/decamelize/index.js"), imports)
            }
        }
    }

    @OptIn(ExperimentalWasmDsl::class)
    @DisplayName("Check node_modules directory of import map tasks can be overridden by user")
    @GradleTest
    fun importMapNodeModulesDirectoryCanBeOverridden(gradleVersion: GradleVersion) {
        project("empty", gradleVersion) {
            settingsBuildScriptInjection {
                settings.rootProject.name = "wasm-browser-simple-project"
            }

            plugins {
                kotlin("multiplatform")
            }

            buildScriptInjection {
                // Registered before KGP registers import map tasks (e.g. as in a convention plugin),
                // so KGP's own configuration of these tasks runs after this action and must not override the value
                project.tasks.withType(KotlinImportMapGenerateTask::class.java).configureEach {
                    it.nodeModulesDirectory.set(project.layout.projectDirectory.dir("custom_node_modules"))
                }

                project.applyMultiplatform {
                    @OptIn(ExperimentalWasmDsl::class)
                    wasmJs {
                        binaries.executable()
                        browser(bundler = KotlinBrowserBundler.NONE)
                    }

                    sourceSets.wasmJsMain.get().compileSource(
                        """
                        fun main() {
                            println("Hello, world")
                        }
                        """.trimIndent()
                    )

                    sourceSets.wasmJsMain.dependencies {
                        npm("decamelize", "6.0.1")
                        npm("uuid", "11.1.0")
                    }
                }
            }

            // Module names are collected from the overridden directory, files are still resolved from the real node_modules
            projectPath.resolve("custom_node_modules/decamelize").createDirectories()
                .resolve("package.json").writeText("{}")

            build("wasmJsBrowserDistribution") {
                assertTasksExecuted(
                    ":wasmJsGenerateImportMapServer",
                    ":wasmJsGenerateImportMapDist",
                )

                // sanity: uuid is installed, so it would be in the import map if the override were ignored
                assertFileInProjectExists("build/wasm/node_modules/uuid/package.json")

                val serverImports = Json.decodeFromString<KotlinWebImportMap>(
                    projectPath.resolve("build/kotlin/wasmJsGenerateImportMapServer/importmap.json").readText()
                ).imports
                assertEquals(setOf("decamelize"), serverImports.keys)

                val distImports = Json.decodeFromString<KotlinWebImportMap>(
                    projectPath.resolve("build/kotlin/wasmJsGenerateImportMapDist/importmap.json").readText()
                ).imports
                assertEquals(mapOf("decamelize" to "./vendors/decamelize/index.js"), distImports)
            }
        }
    }

    @OptIn(ExperimentalWasmDsl::class)
    @DisplayName("Check import maps are regenerated when node_modules directory of import map tasks changes")
    @GradleTest
    fun importMapIsRegeneratedWhenNodeModulesDirectoryChanges(gradleVersion: GradleVersion) {
        project("empty", gradleVersion) {
            settingsBuildScriptInjection {
                settings.rootProject.name = "wasm-browser-simple-project"
            }

            plugins {
                kotlin("multiplatform")
            }

            buildScriptInjection {
                project.tasks.withType(KotlinImportMapGenerateTask::class.java).configureEach {
                    it.nodeModulesDirectory.set(
                        project.layout.projectDirectory.dir(project.providers.gradleProperty("importMapScanDir"))
                    )
                }

                project.applyMultiplatform {
                    @OptIn(ExperimentalWasmDsl::class)
                    wasmJs {
                        binaries.executable()
                        browser(bundler = KotlinBrowserBundler.NONE)
                    }

                    sourceSets.wasmJsMain.get().compileSource(
                        """
                        fun main() {
                            println("Hello, world")
                        }
                        """.trimIndent()
                    )

                    sourceSets.wasmJsMain.dependencies {
                        npm("decamelize", "6.0.1")
                        npm("uuid", "11.1.0")
                    }
                }
            }

            // Module names are collected from the selected directory, files are still resolved from the real node_modules
            projectPath.resolve("scan_decamelize/decamelize").createDirectories()
                .resolve("package.json").writeText("{}")
            projectPath.resolve("scan_uuid/uuid").createDirectories()
                .resolve("package.json").writeText("{}")

            build("wasmJsBrowserDistribution", "-PimportMapScanDir=scan_decamelize") {
                assertEquals(
                    setOf("decamelize"),
                    readImports(projectPath, "wasmJsGenerateImportMapServer").keys
                )
                assertEquals(
                    setOf("decamelize"),
                    readImports(projectPath, "wasmJsGenerateImportMapDist").keys
                )
            }

            build("wasmJsBrowserDistribution", "-PimportMapScanDir=scan_uuid") {
                assertTasksExecuted(
                    ":wasmJsGenerateImportMapServer",
                    ":wasmJsGenerateImportMapDist",
                )

                assertEquals(
                    setOf("uuid"),
                    readImports(projectPath, "wasmJsGenerateImportMapServer").keys
                )
                assertEquals(
                    mapOf("uuid" to "./vendors/uuid/dist/esm/index.js"),
                    readImports(projectPath, "wasmJsGenerateImportMapDist")
                )
                assertFileInProjectExists("build/dist/wasmJs/productionExecutable/vendors/uuid/dist/esm/index.js")
            }

            // nothing changed, so import maps are up-to-date
            build("wasmJsBrowserDistribution", "-PimportMapScanDir=scan_uuid") {
                assertTasksUpToDate(
                    ":wasmJsGenerateImportMapServer",
                    ":wasmJsGenerateImportMapDist",
                )
            }
        }
    }

    @OptIn(ExperimentalWasmDsl::class)
    @DisplayName("Check npm entry files of import maps are resolved from the configured input directory")
    @GradleTest
    fun importMapResolvesEntriesFromConfiguredInputDirectory(gradleVersion: GradleVersion) {
        project("empty", gradleVersion) {
            settingsBuildScriptInjection {
                settings.rootProject.name = "wasm-browser-simple-project"
            }

            plugins {
                kotlin("multiplatform")
            }

            buildScriptInjection {
                project.tasks.withType(KotlinImportMapGenerateTask::class.java).configureEach {
                    it.inputDirectory.set(
                        project.layout.projectDirectory.dir(project.providers.gradleProperty("importMapInputDir"))
                    )
                }

                project.applyMultiplatform {
                    @OptIn(ExperimentalWasmDsl::class)
                    wasmJs {
                        binaries.executable()
                        browser(bundler = KotlinBrowserBundler.NONE)
                    }

                    sourceSets.wasmJsMain.get().compileSource(
                        """
                        fun main() {
                            println("Hello, world")
                        }
                        """.trimIndent()
                    )

                    sourceSets.wasmJsMain.dependencies {
                        npm("decamelize", "6.0.1")
                    }
                }
            }

            // The same package with different entry files than in the installed node_modules
            fun createCustomNpmProject(dirName: String, entryFileName: String) {
                val packageDir = projectPath.resolve("$dirName/node_modules/decamelize").createDirectories()
                packageDir.resolve("package.json").writeText("""{ "name": "decamelize", "main": "$entryFileName" }""")
                packageDir.resolve(entryFileName).writeText("export default function decamelize() {}")
            }
            createCustomNpmProject("custom_npm_a", "a.js")
            createCustomNpmProject("custom_npm_b", "b.js")

            val pathToDist = "build/dist/wasmJs/productionExecutable"

            build("wasmJsBrowserDistribution", "-PimportMapInputDir=custom_npm_a") {
                assertFileInProjectExists("build/wasm/node_modules/decamelize/index.js")

                assertEquals(
                    "/custom_npm_a/node_modules/decamelize/a.js",
                    readImports(projectPath, "wasmJsGenerateImportMapServer")["decamelize"]
                )
                assertEquals(
                    "./vendors/decamelize/a.js",
                    readImports(projectPath, "wasmJsGenerateImportMapDist")["decamelize"]
                )
                assertFileInProjectExists("$pathToDist/vendors/decamelize/a.js")
            }

            build("wasmJsBrowserDistribution", "-PimportMapInputDir=custom_npm_b") {
                assertTasksExecuted(
                    ":wasmJsGenerateImportMapServer",
                    ":wasmJsGenerateImportMapDist",
                )

                assertEquals(
                    "/custom_npm_b/node_modules/decamelize/b.js",
                    readImports(projectPath, "wasmJsGenerateImportMapServer")["decamelize"]
                )
                assertEquals(
                    "./vendors/decamelize/b.js",
                    readImports(projectPath, "wasmJsGenerateImportMapDist")["decamelize"]
                )
                assertFileInProjectExists("$pathToDist/vendors/decamelize/b.js")
            }
        }
    }

    private fun readImports(projectPath: Path, taskName: String): Map<String, String> =
        Json.decodeFromString<KotlinWebImportMap>(
            projectPath.resolve("build/kotlin/$taskName/importmap.json").readText()
        ).imports

    @Serializable
    private data class KotlinWebImportMap(
        val imports: Map<String, String>,
    )

}
