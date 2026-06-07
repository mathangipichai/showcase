package com.example.pombumper

import com.example.pombumper.model.Exclusion
import com.example.pombumper.model.UpdateRule
import com.example.pombumper.service.AutoDetectReportService
import com.example.pombumper.service.BumperService
import com.example.pombumper.service.CrawlerService
import com.example.pombumper.service.GitService
import org.apache.maven.plugin.AbstractMojo
import org.apache.maven.plugin.MojoExecutionException
import org.apache.maven.plugins.annotations.LifecyclePhase
import org.apache.maven.plugins.annotations.Mojo
import org.apache.maven.plugins.annotations.Parameter
import org.apache.maven.project.MavenProject
import java.io.File

@Mojo(name = "bump", defaultPhase = LifecyclePhase.INITIALIZE, threadSafe = true)
class PomBumperMojo : AbstractMojo() {

    @Parameter(defaultValue = "\${project}", readonly = true, required = true)
    var mavenProject: MavenProject? = null

    @Parameter(property = "bump")
    var bump: String? = null

    @Parameter(property = "bumpTo")
    var bumpTo: String? = null

    @Parameter(property = "rules")
    var rules: List<String> = emptyList()

    @Parameter(property = "exclude")
    var exclude: List<String> = emptyList()

    @Parameter(property = "enforceNoSnapshots", defaultValue = "false")
    var enforceNoSnapshots: Boolean = false

    @Parameter(property = "gitCommit", defaultValue = "false")
    var gitCommit: Boolean = false

    @Parameter(property = "gitTag", defaultValue = "false")
    var gitTag: Boolean = false

    @Parameter(property = "reportFile")
    var reportFile: String? = null

    @Parameter(property = "crawlMethod", defaultValue = "modules")
    var crawlMethod: String = "modules"

    override fun execute() {
        val project = mavenProject ?: throw MojoExecutionException("Maven project not injected")

        if (!project.isExecutionRoot) {
            log.info("Skipping pom-bumper execution on non-execution root project: ${project.artifactId}")
            return
        }

        val rootDir = project.basedir ?: throw MojoExecutionException("Maven project base directory not resolved")

        log.info("Executing PomBumperMojo on project base directory: ${rootDir.absolutePath}")

        if (bump == null && bumpTo == null && rules.isEmpty()) {
            log.warn("No update action specified (bump, bumpTo, or rules). Skipping bump.")
            return
        }

        try {
            val parsedRules = rules.map { UpdateRule.parse(it) }
            val parsedExclusions = exclude.map { Exclusion.parse(it) }
            val reportFileObj = reportFile?.let { File(it).absoluteFile }

            val crawlerService = CrawlerService()
            val gitService = GitService()
            val reportService = AutoDetectReportService()
            val bumperService = BumperService(crawlerService, gitService, reportService)

            val details = bumperService.bump(
                rootDir = rootDir,
                crawlMethod = crawlMethod,
                bumpStrategy = bump,
                bumpTo = bumpTo,
                rules = parsedRules,
                exclusions = parsedExclusions,
                enforceNoSnapshots = enforceNoSnapshots,
                shouldCommit = gitCommit,
                shouldTag = gitTag,
                reportFile = reportFileObj
            )

            log.info("Successfully bumped ${details.size} version coordinate(s) in POM files.")
        } catch (e: Exception) {
            log.error("POM Version Bumper mojo execution failed: ${e.message}")
            throw MojoExecutionException("Error during execution of PomBumperMojo: ${e.message}", e)
        }
    }
}
