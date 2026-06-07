package com.example.pombumper.service

import com.example.pombumper.model.BumpDetail
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.SerializationFeature
import org.springframework.stereotype.Service
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

interface ReportService {
    fun generateReport(details: List<BumpDetail>, destination: File)
}

class MarkdownReportService : ReportService {
    override fun generateReport(details: List<BumpDetail>, destination: File) {
        val sb = StringBuilder()
        sb.append("# POM Version Bumper Report\n\n")
        sb.append("Generated on: ${LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)}\n\n")
        sb.append("Total files modified: ${details.map { it.file }.distinct().size}\n")
        sb.append("Total updates applied: ${details.size}\n\n")

        sb.append("## Detailed Changes\n\n")

        val byFile = details.groupBy { it.file }
        for ((file, fileDetails) in byFile) {
            sb.append("### File: `${file.name}`\n")
            sb.append("Path: `file://${file.absolutePath}`\n\n")
            sb.append("| Type | Name | Old Version | New Version |\n")
            sb.append("| --- | --- | --- | --- |\n")
            for (det in fileDetails) {
                sb.append("| ${det.type} | `${det.name}` | `${det.oldVersion}` | `${det.newVersion}` |\n")
            }
            sb.append("\n")

            val first = fileDetails.first()
            val diff = generateLineDiff(first.originalContent, first.updatedContent)
            if (diff.isNotEmpty()) {
                sb.append("#### Diff\n")
                sb.append("```diff\n")
                sb.append(diff)
                sb.append("```\n\n")
            }
            sb.append("---\n\n")
        }

        destination.writeText(sb.toString())
    }

    private fun generateLineDiff(original: String, updated: String, contextLines: Int = 3): String {
        val origLines = original.lines()
        val updLines = updated.lines()
        val diffIndices = mutableListOf<Int>()
        for (i in 0 until minOf(origLines.size, updLines.size)) {
            if (origLines[i] != updLines[i]) {
                diffIndices.add(i)
            }
        }
        if (diffIndices.isEmpty()) return ""

        val hunks = mutableListOf<List<Int>>()
        var currentHunk = mutableListOf<Int>()
        for (idx in diffIndices) {
            if (currentHunk.isEmpty()) {
                currentHunk.add(idx)
            } else {
                val last = currentHunk.last()
                if (idx - last <= contextLines * 2 + 1) {
                    currentHunk.add(idx)
                } else {
                    hunks.add(currentHunk)
                    currentHunk = mutableListOf(idx)
                }
            }
        }
        if (currentHunk.isNotEmpty()) {
            hunks.add(currentHunk)
        }

        val sb = StringBuilder()
        for (hunk in hunks) {
            val startIdx = maxOf(0, hunk.first() - contextLines)
            val endIdx = minOf(origLines.size - 1, hunk.last() + contextLines)

            sb.append("@@ -${startIdx + 1},${endIdx - startIdx + 1} +${startIdx + 1},${endIdx - startIdx + 1} @@\n")
            var i = startIdx
            while (i <= endIdx) {
                if (i in hunk) {
                    sb.append("- ").append(origLines[i]).append("\n")
                    sb.append("+ ").append(updLines[i]).append("\n")
                } else {
                    sb.append("  ").append(origLines[i]).append("\n")
                }
                i++
            }
        }
        return sb.toString()
    }
}

class JsonReportService : ReportService {
    private val objectMapper = ObjectMapper()
        .enable(SerializationFeature.INDENT_OUTPUT)
        .registerModule(com.fasterxml.jackson.module.kotlin.KotlinModule.Builder().build())

    override fun generateReport(details: List<BumpDetail>, destination: File) {
        val summary = mapOf(
            "status" to "SUCCESS",
            "timestamp" to LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME),
            "filesCount" to details.map { it.file }.distinct().size,
            "updatesCount" to details.size,
            "changes" to details.map {
                mapOf(
                    "file" to it.file.absolutePath,
                    "type" to it.type,
                    "name" to it.name,
                    "oldVersion" to it.oldVersion,
                    "newVersion" to it.newVersion
                )
            }
        )
        objectMapper.writeValue(destination, summary)
    }
}

class TextReportService : ReportService {
    override fun generateReport(details: List<BumpDetail>, destination: File) {
        val sb = StringBuilder()
        sb.append("POM Version Bumper Audit Summary\n")
        sb.append("===============================\n")
        sb.append("Timestamp: ${LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)}\n")
        sb.append("Files Modified: ${details.map { it.file }.distinct().size}\n")
        sb.append("Total Changes: ${details.size}\n\n")

        val byFile = details.groupBy { it.file }
        for ((file, fileDetails) in byFile) {
            sb.append("File: ${file.absolutePath}\n")
            for (det in fileDetails) {
                sb.append("  - [${det.type.uppercase()}] ${det.name}: ${det.oldVersion} -> ${det.newVersion}\n")
            }
            sb.append("\n")
        }
        destination.writeText(sb.toString())
    }
}

@Service
class AutoDetectReportService : ReportService {
    override fun generateReport(details: List<BumpDetail>, destination: File) {
        val extension = destination.extension.lowercase()
        val reporter = when (extension) {
            "md", "markdown" -> MarkdownReportService()
            "json" -> JsonReportService()
            else -> TextReportService()
        }
        reporter.generateReport(details, destination)
    }
}
