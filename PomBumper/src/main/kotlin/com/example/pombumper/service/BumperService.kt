package com.example.pombumper.service

import com.example.pombumper.model.*
import com.example.pombumper.parser.XmlParser
import com.example.pombumper.parser.XmlNode
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.io.File

@Service
class BumperService(
    private val crawlerService: CrawlerService,
    private val gitService: GitService,
    private val reportService: AutoDetectReportService
) {

    private val logger = LoggerFactory.getLogger(BumperService::class.java)

    /**
     * Executes the bumper process recursively on a project directory.
     */
    fun bump(
        rootDir: File,
        crawlMethod: String,
        bumpStrategy: String?,
        bumpTo: String?,
        rules: List<UpdateRule>,
        exclusions: List<Exclusion>,
        enforceNoSnapshots: Boolean,
        shouldCommit: Boolean,
        shouldTag: Boolean,
        reportFile: File?
    ): List<BumpDetail> {
        // 1. Crawl for POM files
        val files = if (crawlMethod.lowercase() == "filesystem") {
            logger.info("Crawling project directory using filesystem search...")
            crawlerService.crawlByFileSystem(rootDir)
        } else {
            val rootPom = File(rootDir, "pom.xml")
            if (!rootPom.exists()) {
                throw IllegalArgumentException("Root pom.xml not found in '${rootDir.absolutePath}' for crawl method 'modules'")
            }
            logger.info("Crawling project directory using module-based traversal...")
            crawlerService.crawlByModules(rootPom)
        }

        if (files.isEmpty()) {
            logger.warn("No pom.xml files discovered in target directory.")
            return emptyList()
        }

        logger.info("Discovered ${files.size} POM file(s). Parsing details...")

        // 2. Parse all POMs
        val poms = files.map { XmlParser.parse(it) }

        // 3. Resolve local module coordinates
        val localModules = poms.associateBy { it.resolvedGroupId to it.artifactId }

        // 4. Determine target versions for local modules
        val moduleTargetVersions = poms.associate { pom ->
            val key = pom.resolvedGroupId to pom.artifactId
            val currentVer = pom.resolvedVersion
            val isExcluded = isModuleExcluded(pom.artifactId, exclusions)

            val targetVer = if (isExcluded) {
                currentVer
            } else {
                if (bumpTo != null) {
                    bumpTo
                } else if (bumpStrategy != null) {
                    bumpVersion(currentVer, bumpStrategy)
                } else {
                    currentVer
                }
            }
            key to targetVer
        }

        // 5. In-Memory Modification and Replacement loop
        val updatedContentsMap = mutableMapOf<File, String>()
        val allDetails = mutableListOf<BumpDetail>()

        for (pom in poms) {
            // If the module itself is excluded, skip editing it entirely
            if (isModuleExcluded(pom.artifactId, exclusions)) {
                logger.info("Skipping excluded module: ${pom.artifactId}")
                continue
            }

            val tokens = XmlParser.tokenize(pom.content)
            val roots = XmlParser.buildTree(tokens, pom.content)
            val projectNode = roots.firstOrNull { it.name == "project" } ?: continue

            val replacements = mutableListOf<ReplacementRange>()
            val fileDetails = mutableListOf<BumpDetail>()

            // 5a. Project Version Bump (if defined explicitly)
            if (pom.localVersion != null) {
                val newVer = moduleTargetVersions[pom.resolvedGroupId to pom.artifactId]
                if (newVer != null && newVer != pom.localVersion) {
                    val versionNode = projectNode.findNodesByPath("project/version").firstOrNull()
                    if (versionNode != null) {
                        replacements.add(ReplacementRange(versionNode.contentStartOffset, versionNode.contentEndOffset, newVer))
                        fileDetails.add(BumpDetail(pom.file, "project-version", "${pom.resolvedGroupId}:${pom.artifactId}", pom.localVersion, newVer, "", ""))
                    }
                }
            }

            // 5b. Parent version updates
            if (pom.parentGroupId != null && pom.parentArtifactId != null && pom.parentVersion != null) {
                val parentKey = pom.parentGroupId to pom.parentArtifactId
                val newParentVer = moduleTargetVersions[parentKey]
                if (newParentVer != null && newParentVer != pom.parentVersion) {
                    val parentVerNode = projectNode.findNodesByPath("project/parent/version").firstOrNull()
                    if (parentVerNode != null) {
                        replacements.add(ReplacementRange(parentVerNode.contentStartOffset, parentVerNode.contentEndOffset, newParentVer))
                        fileDetails.add(BumpDetail(pom.file, "parent-version", "${pom.parentGroupId}:${pom.parentArtifactId}", pom.parentVersion, newParentVer, "", ""))
                    }
                }
            }

            // 5c. Propagation to sibling dependencies
            val depNodes = projectNode.findNodes { 
                it.path == "project/dependencies/dependency" || it.path == "project/dependencyManagement/dependencies/dependency" 
            }
            for (depNode in depNodes) {
                val depGroupId = depNode.children.firstOrNull { it.name == "groupId" }?.text ?: ""
                val depArtifactId = depNode.children.firstOrNull { it.name == "artifactId" }?.text ?: ""
                val localDepVersion = moduleTargetVersions[depGroupId to depArtifactId]

                if (localDepVersion != null) {
                    val versionNode = depNode.children.firstOrNull { it.name == "version" }
                    if (versionNode != null) {
                        val verText = versionNode.text
                        if (verText.startsWith("\${") && verText.endsWith("}")) {
                            val propName = verText.removePrefix("\${").removeSuffix("}")
                            if (!isPropertyExcluded(propName, exclusions)) {
                                val propNode = projectNode.findNodesByPath("project/properties/$propName").firstOrNull()
                                if (propNode != null && propNode.text != localDepVersion) {
                                    replacements.add(ReplacementRange(propNode.contentStartOffset, propNode.contentEndOffset, localDepVersion))
                                    fileDetails.add(BumpDetail(pom.file, "property-propagation", propName, propNode.text, localDepVersion, "", ""))
                                }
                            }
                        } else {
                            if (!isDependencyExcluded(depGroupId, depArtifactId, exclusions) && verText != localDepVersion) {
                                replacements.add(ReplacementRange(versionNode.contentStartOffset, versionNode.contentEndOffset, localDepVersion))
                                fileDetails.add(BumpDetail(pom.file, "dependency-propagation", "$depGroupId:$depArtifactId", verText, localDepVersion, "", ""))
                            }
                        }
                    }
                }
            }

            // 5d. Targeted update rules application
            for (rule in rules) {
                when (rule) {
                    is UpdateRule.PropertyRule -> {
                        if (!isPropertyExcluded(rule.name, exclusions)) {
                            val propNode = projectNode.findNodesByPath("project/properties/${rule.name}").firstOrNull()
                            if (propNode != null && propNode.text == rule.oldVersion) {
                                replacements.add(ReplacementRange(propNode.contentStartOffset, propNode.contentEndOffset, rule.newVersion))
                                fileDetails.add(BumpDetail(pom.file, "property", rule.name, rule.oldVersion, rule.newVersion, "", ""))
                            }
                        }
                    }
                    is UpdateRule.DependencyRule -> {
                        for (depNode in depNodes) {
                            val depGroupId = depNode.children.firstOrNull { it.name == "groupId" }?.text ?: ""
                            val depArtifactId = depNode.children.firstOrNull { it.name == "artifactId" }?.text ?: ""
                            if (depGroupId == rule.groupId && (rule.artifactId == "*" || depArtifactId == rule.artifactId)) {
                                if (!isDependencyExcluded(depGroupId, depArtifactId, exclusions)) {
                                    val versionNode = depNode.children.firstOrNull { it.name == "version" }
                                    if (versionNode != null && versionNode.text == rule.oldVersion) {
                                        replacements.add(ReplacementRange(versionNode.contentStartOffset, versionNode.contentEndOffset, rule.newVersion))
                                        fileDetails.add(BumpDetail(pom.file, "dependency", "$depGroupId:$depArtifactId", rule.oldVersion, rule.newVersion, "", ""))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Apply character offset replacements back-to-front
            if (replacements.isNotEmpty()) {
                val uniqueReplacements = replacements.distinctBy { it.startOffset to it.endOffset }
                val sortedRanges = uniqueReplacements.sortedByDescending { it.startOffset }
                var currentContent = pom.content
                for (range in sortedRanges) {
                    currentContent = currentContent.substring(0, range.startOffset) + range.newText + currentContent.substring(range.endOffset)
                }

                updatedContentsMap[pom.file] = currentContent
                allDetails.addAll(fileDetails.map {
                    it.copy(originalContent = pom.content, updatedContent = currentContent)
                })
            }
        }

        // 6. Release SNAPSHOT Policy Enforcement
        val isReleaseBuild = moduleTargetVersions.values.any { !it.endsWith("-SNAPSHOT") }
        if (enforceNoSnapshots && isReleaseBuild) {
            logger.info("Enforcing release policy: Checking for remaining SNAPSHOT dependencies...")
            val violations = mutableListOf<String>()
            for (pom in poms) {
                // If the module itself is excluded, it wasn't modified, but we check whatever content we have for it
                val contentToCheck = updatedContentsMap[pom.file] ?: pom.content
                val fileViolations = checkForSnapshots(contentToCheck)
                if (fileViolations.isNotEmpty()) {
                    violations.add("File ${pom.file.absolutePath}:\n" + fileViolations.joinToString("\n"))
                }
            }
            if (violations.isNotEmpty()) {
                throw PolicyViolationException("SNAPSHOT references found in release build", violations)
            }
            logger.info("Policy check passed: No SNAPSHOT references remain.")
        }

        // 7. Write to Disk in a single pass (only if validation passes!)
        if (updatedContentsMap.isNotEmpty()) {
            logger.info("Writing changes back to disk in a single pass...")
            for ((file, content) in updatedContentsMap) {
                file.writeText(content)
            }
            logger.info("Disk write complete.")
        } else {
            logger.info("No modifications were required.")
        }

        // 8. Git operations
        if (shouldCommit || shouldTag) {
            val mainVersion = moduleTargetVersions.values.firstOrNull { !it.endsWith("-SNAPSHOT") }
                ?: moduleTargetVersions.values.firstOrNull()
                ?: "unknown"
            gitService.commitAndTag(rootDir, updatedContentsMap.keys.toList(), mainVersion, shouldCommit, shouldTag)
        }

        // 9. Generate Report
        if (reportFile != null) {
            logger.info("Generating report at ${reportFile.absolutePath}...")
            reportService.generateReport(allDetails, reportFile)
            logger.info("Report generation complete.")
        }

        return allDetails
    }

    private fun bumpVersion(version: String, strategy: String): String {
        val regex = """^(\d+)\.(\d+)\.(\d+)(.*)$""".toRegex()
        val match = regex.matchEntire(version) ?: return version
        val major = match.groupValues[1].toInt()
        val minor = match.groupValues[2].toInt()
        val patch = match.groupValues[3].toInt()
        val qualifier = match.groupValues[4]

        return when (strategy.lowercase()) {
            "major" -> "${major + 1}.0.0$qualifier"
            "minor" -> "${major}.${minor + 1}.0$qualifier"
            "patch" -> "${major}.${minor}.${patch + 1}$qualifier"
            "release" -> {
                if (qualifier.endsWith("-SNAPSHOT")) {
                    val newQual = qualifier.removeSuffix("-SNAPSHOT")
                    "${major}.${minor}.${patch}$newQual"
                } else {
                    version
                }
            }
            "snapshot" -> {
                if (!qualifier.endsWith("-SNAPSHOT")) {
                    "${major}.${minor}.${patch}${qualifier}-SNAPSHOT"
                } else {
                    version
                }
            }
            else -> version
        }
    }

    private fun isModuleExcluded(artifactId: String, exclusions: List<Exclusion>): Boolean {
        return exclusions.any { it is Exclusion.ModuleExclusion && it.name == artifactId }
    }

    private fun isPropertyExcluded(name: String, exclusions: List<Exclusion>): Boolean {
        return exclusions.any { it is Exclusion.PropertyExclusion && it.name == name }
    }

    private fun isDependencyExcluded(groupId: String, artifactId: String, exclusions: List<Exclusion>): Boolean {
        return exclusions.any {
            it is Exclusion.DependencyExclusion && it.groupId == groupId && (it.artifactId == "*" || it.artifactId == artifactId)
        }
    }

    private fun checkForSnapshots(content: String): List<String> {
        val tokens = XmlParser.tokenize(content)
        val roots = XmlParser.buildTree(tokens, content)
        val projectNode = roots.firstOrNull { it.name == "project" } ?: return emptyList()

        val violations = mutableListOf<String>()

        // Check all version tags
        val versionNodes = projectNode.findNodes { it.name == "version" }
        for (node in versionNodes) {
            val valStr = node.text
            if (valStr.contains("-SNAPSHOT")) {
                val lineNum = content.substring(0, node.contentStartOffset).count { it == '\n' } + 1
                violations.add("Line $lineNum: Path '${node.path}' has snapshot value '$valStr'")
            }
        }

        // Check all property tags
        val propertyNodes = projectNode.findNodes { it.path.startsWith("project/properties/") }
        for (node in propertyNodes) {
            val valStr = node.text
            if (valStr.contains("-SNAPSHOT")) {
                val lineNum = content.substring(0, node.contentStartOffset).count { it == '\n' } + 1
                violations.add("Line $lineNum: Property '${node.name}' has snapshot value '$valStr'")
            }
        }

        return violations
    }
}
