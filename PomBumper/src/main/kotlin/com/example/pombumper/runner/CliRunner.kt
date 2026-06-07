package com.example.pombumper.runner

import com.example.pombumper.model.Exclusion
import com.example.pombumper.model.UpdateRule
import com.example.pombumper.service.BumperService
import org.slf4j.LoggerFactory
import org.springframework.boot.CommandLineRunner
import org.springframework.stereotype.Component
import java.io.File
import kotlin.system.exitProcess

@Component
class CliRunner(
    private val bumperService: BumperService
) : CommandLineRunner {

    private val logger = LoggerFactory.getLogger(CliRunner::class.java)

    override fun run(vararg args: String) {
        if (args.contains("--help") || args.contains("-h")) {
            printHelp()
            exitProcess(0)
        }

        val appArgs = org.springframework.boot.DefaultApplicationArguments(*args)

        // If no options are provided, show help
        if (appArgs.optionNames.isEmpty()) {
            printHelp()
            exitProcess(0)
        }

        try {
            val dirStr = appArgs.getOptionValues("dir")?.firstOrNull() ?: "."
            val rootDir = File(dirStr).absoluteFile

            val crawlMethod = appArgs.getOptionValues("crawl")?.firstOrNull() ?: "modules"
            val bumpStrategy = appArgs.getOptionValues("bump")?.firstOrNull()
            val bumpTo = appArgs.getOptionValues("bump-to")?.firstOrNull()

            val ruleStrs = appArgs.getOptionValues("rule") ?: emptyList()
            val rules = ruleStrs.map { UpdateRule.parse(it) }

            val excludeStrs = (appArgs.getOptionValues("exclude") ?: emptyList()) + 
                              (appArgs.getOptionValues("x") ?: emptyList())
            val exclusions = excludeStrs.map { Exclusion.parse(it) }

            val enforceNoSnapshots = appArgs.containsOption("enforce-no-snapshots")
            val gitCommit = appArgs.containsOption("git-commit")
            val gitTag = appArgs.containsOption("git-tag")

            val reportFileStr = appArgs.getOptionValues("report-file")?.firstOrNull()
            val reportFile = reportFileStr?.let { File(it).absoluteFile }

            if (bumpStrategy == null && bumpTo == null && rules.isEmpty()) {
                logger.error("No actions specified. Must provide --bump, --bump-to, or --rule.")
                printHelp()
                exitProcess(1)
            }

            logger.info("Starting POM Version Bumper...")
            logger.info("Target directory: ${rootDir.absolutePath}")
            logger.info("Crawl method: $crawlMethod")

            val details = bumperService.bump(
                rootDir = rootDir,
                crawlMethod = crawlMethod,
                bumpStrategy = bumpStrategy,
                bumpTo = bumpTo,
                rules = rules,
                exclusions = exclusions,
                enforceNoSnapshots = enforceNoSnapshots,
                shouldCommit = gitCommit,
                shouldTag = gitTag,
                reportFile = reportFile
            )

            logger.info("Successfully updated ${details.map { it.file }.distinct().size} POM file(s).")
            exitProcess(0)
        } catch (e: Exception) {
            logger.error("Execution failed: ${e.message}")
            logger.debug("Stacktrace:", e)
            exitProcess(1)
        }
    }

    private fun printHelp() {
        println("""
POM Version Bumper CLI Utility
==============================
Usage:
  java -jar pom-bumper-exec.jar [options]

Options:
  --dir=<path>                 Path to the Maven project root directory (default: current directory)
  --crawl=<modules|filesystem> Traversal method for finding pom.xml files (default: modules)
  --bump=<major|minor|patch|release|snapshot> Bump strategy for project versions
  --bump-to=<version>          Directly set the project version coordinates to this value
  --rule=<rule>                Targeted update rule in format 'type:details:old->new' (can be specified multiple times)
                               Example: --rule "property:mapstruct.version:1.5.5.Final->1.6.0.Beta1"
                               Example: --rule "dependency:org.mapstruct:*:1.5.5.Final->1.6.0.Beta1"
  --exclude, -x <exclusion>     Exclude properties, modules, or dependencies from being updated (can be specified multiple times)
                               Example: --exclude "module:mock-api"
                               Example: -x "property:spring-boot.version"
  --enforce-no-snapshots       Verify that no SNAPSHOT references remain (valid for release bumps)
  --git-commit                 Stage and commit modified POM files to Git
  --git-tag                    Create a Git tag for the bumped version (requires --git-commit)
  --report-file=<path>         Generate a report summary of changes (supports .md, .json, .txt)
  --help, -h                   Print this help menu
        """.trimIndent())
    }
}
