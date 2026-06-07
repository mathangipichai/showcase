package com.example.pombumper.model

import java.io.File

/**
 * Representation of a parsed POM file.
 * Captures the original file contents and key coordinates/elements.
 */
data class PomInfo(
    val file: File,
    val groupId: String?,
    val artifactId: String,
    val localVersion: String?,
    val parentGroupId: String?,
    val parentArtifactId: String?,
    val parentVersion: String?,
    val modules: List<String>,
    val content: String // Must contain the original raw file contents
) {
    /**
     * Resolves the group ID of the module, fallback to parent group ID if not explicitly specified.
     */
    val resolvedGroupId: String
        get() = groupId ?: parentGroupId ?: throw IllegalStateException("Could not resolve groupId for artifact $artifactId in file ${file.absolutePath}")

    /**
     * Resolves the version of the module, fallback to parent version if not explicitly specified.
     */
    val resolvedVersion: String
        get() = localVersion ?: parentVersion ?: throw IllegalStateException("Could not resolve version for artifact $artifactId in file ${file.absolutePath}")
}

/**
 * Represents a single text replacement operation within the raw file string.
 */
data class ReplacementRange(
    val startOffset: Int,
    val endOffset: Int,
    val newText: String
)

/**
 * Details of a version bump applied to a file for reporting.
 */
data class BumpDetail(
    val file: File,
    val type: String, // e.g., "project-version", "parent-version", "property", "dependency"
    val name: String, // e.g., "spring-boot.version", "org.mapstruct:mapstruct"
    val oldVersion: String,
    val newVersion: String,
    val originalContent: String,
    val updatedContent: String
)
