package com.example.pombumper.service

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.io.File

@Service
class GitService {

    private val logger = LoggerFactory.getLogger(GitService::class.java)

    /**
     * Checks if git is available and if the directory is inside a git work tree.
     */
    fun isGitAvailable(workingDir: File): Boolean {
        return try {
            val process = ProcessBuilder("git", "rev-parse", "--is-inside-work-tree")
                .directory(workingDir)
                .redirectErrorStream(true)
                .start()
            val exitCode = process.waitFor()
            exitCode == 0
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Commits the updated files and optionally tags the commit with the new version.
     */
    fun commitAndTag(workingDir: File, files: List<File>, version: String, shouldCommit: Boolean, shouldTag: Boolean) {
        if (!shouldCommit && !shouldTag) return

        if (!isGitAvailable(workingDir)) {
            logger.warn("Git is not available, or the current directory is not a git repository. Skipping git operations.")
            return
        }

        try {
            if (shouldCommit) {
                // Stage files
                for (file in files) {
                    logger.debug("Staging file for commit: ${file.absolutePath}")
                    val addProcess = ProcessBuilder("git", "add", file.absolutePath)
                        .directory(workingDir)
                        .start()
                    addProcess.waitFor()
                }

                // Commit
                val commitMsg = "chore(release): bump version to $version"
                val commitProcess = ProcessBuilder("git", "commit", "-m", commitMsg)
                    .directory(workingDir)
                    .redirectError(ProcessBuilder.Redirect.INHERIT)
                    .start()
                val exitCode = commitProcess.waitFor()
                if (exitCode != 0) {
                    logger.warn("Git commit failed with exit code $exitCode")
                } else {
                    logger.info("Successfully committed POM changes: '$commitMsg'")
                }
            }

            if (shouldTag) {
                val tagName = "v$version"
                logger.info("Creating git tag: $tagName")
                val tagProcess = ProcessBuilder("git", "tag", "-a", tagName, "-m", "Release $tagName")
                    .directory(workingDir)
                    .redirectError(ProcessBuilder.Redirect.INHERIT)
                    .start()
                val exitCode = tagProcess.waitFor()
                if (exitCode != 0) {
                    logger.warn("Git tag $tagName failed with exit code $exitCode. The tag might already exist.")
                } else {
                    logger.info("Successfully created Git tag: $tagName")
                }
            }
        } catch (e: Exception) {
            logger.error("Failed to execute Git lifecycle commands: ${e.message}", e)
        }
    }
}
