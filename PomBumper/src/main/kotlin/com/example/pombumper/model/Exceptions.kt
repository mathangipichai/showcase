package com.example.pombumper.model

import java.io.File

/**
 * Thrown when a pom.xml file is malformed or fails to parse.
 */
class PomParseException(
    val file: File,
    message: String,
    cause: Throwable? = null
) : RuntimeException("Error parsing POM file at ${file.absolutePath}: $message", cause)

/**
 * Thrown when a targeted update rule has an invalid format.
 */
class RuleParseException(
    val rule: String,
    message: String
) : RuntimeException("Invalid update rule '$rule': $message")

/**
 * Thrown when SNAPSHOT dependencies/parents/plugins/properties are found during release verification.
 */
class PolicyViolationException(
    message: String,
    val violations: List<String>
) : RuntimeException("$message:\n" + violations.joinToString("\n"))
