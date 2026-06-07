package com.example.pombumper.service

import com.example.pombumper.model.*
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class BumperServiceTest {

    private val crawlerService = CrawlerService()
    private val gitService = GitService()
    private val reportService = AutoDetectReportService()
    private val bumperService = BumperService(crawlerService, gitService, reportService)

    @Test
    fun testBumpingAndPropagation(@TempDir tempDir: File) {
        val rootPom = File(tempDir, "pom.xml")
        rootPom.writeText("""
            <project>
                <modelVersion>4.0.0</modelVersion>
                <groupId>com.example</groupId>
                <artifactId>parent-project</artifactId>
                <version>1.0.0-SNAPSHOT</version>
                <packaging>pom</packaging>
                <modules>
                    <module>child-module</module>
                </modules>
            </project>
        """.trimIndent())

        val childDir = File(tempDir, "child-module")
        childDir.mkdirs()
        val childPom = File(childDir, "pom.xml")
        childPom.writeText("""
            <project>
                <modelVersion>4.0.0</modelVersion>
                <parent>
                    <groupId>com.example</groupId>
                    <artifactId>parent-project</artifactId>
                    <version>1.0.0-SNAPSHOT</version>
                </parent>
                <artifactId>child-module</artifactId>
            </project>
        """.trimIndent())

        // Run minor version bump
        val details = bumperService.bump(
            rootDir = tempDir,
            crawlMethod = "modules",
            bumpStrategy = "minor",
            bumpTo = null,
            rules = emptyList(),
            exclusions = emptyList(),
            enforceNoSnapshots = false,
            shouldCommit = false,
            shouldTag = false,
            reportFile = null
        )

        assertEquals(2, details.size)

        val parentContent = rootPom.readText()
        assertTrue(parentContent.contains("<version>1.1.0-SNAPSHOT</version>"))

        val childContent = childPom.readText()
        assertTrue(childContent.contains("<version>1.1.0-SNAPSHOT</version>"))
    }

    @Test
    fun testSnapshotViolation(@TempDir tempDir: File) {
        val rootPom = File(tempDir, "pom.xml")
        rootPom.writeText("""
            <project>
                <modelVersion>4.0.0</modelVersion>
                <groupId>com.example</groupId>
                <artifactId>project</artifactId>
                <version>1.0.0-SNAPSHOT</version>
                <dependencies>
                    <dependency>
                        <groupId>org.external</groupId>
                        <artifactId>ext-lib</artifactId>
                        <version>2.0.0-SNAPSHOT</version>
                    </dependency>
                </dependencies>
            </project>
        """.trimIndent())

        // Attempting to bump to release "1.0.0" when ext-lib is 2.0.0-SNAPSHOT
        assertThrows(PolicyViolationException::class.java) {
            bumperService.bump(
                rootDir = tempDir,
                crawlMethod = "filesystem",
                bumpStrategy = "release",
                bumpTo = null,
                rules = emptyList(),
                exclusions = emptyList(),
                enforceNoSnapshots = true,
                shouldCommit = false,
                shouldTag = false,
                reportFile = null
            )
        }
    }
}
