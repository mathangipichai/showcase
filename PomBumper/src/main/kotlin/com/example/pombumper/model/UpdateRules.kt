package com.example.pombumper.model

/**
 * Represents a rule targeting a specific property or dependency for updates.
 */
sealed class UpdateRule {
    data class PropertyRule(val name: String, val oldVersion: String, val newVersion: String) : UpdateRule()
    data class DependencyRule(val groupId: String, val artifactId: String, val oldVersion: String, val newVersion: String) : UpdateRule()

    companion object {
        /**
         * Parses a rule string in the format of type:targetDetails:oldValue->newValue
         */
        fun parse(ruleStr: String): UpdateRule {
            val parts = ruleStr.split("->")
            if (parts.size != 2) {
                throw RuleParseException(ruleStr, "Must contain exactly one '->' separator")
            }
            val leftSide = parts[0]
            val newVersion = parts[1].trim()
            val leftParts = leftSide.split(":")
            if (leftParts.isEmpty()) {
                throw RuleParseException(ruleStr, "Rule target specification cannot be empty")
            }
            return when (val type = leftParts[0].trim().lowercase()) {
                "property" -> {
                    if (leftParts.size != 3) {
                        throw RuleParseException(ruleStr, "Property rule must follow format 'property:name:oldVersion->newVersion'")
                    }
                    val name = leftParts[1].trim()
                    val oldVersion = leftParts[2].trim()
                    PropertyRule(name, oldVersion, newVersion)
                }
                "dependency" -> {
                    if (leftParts.size != 4) {
                        throw RuleParseException(ruleStr, "Dependency rule must follow format 'dependency:groupId:artifactId:oldVersion->newVersion'")
                    }
                    val groupId = leftParts[1].trim()
                    val artifactId = leftParts[2].trim()
                    val oldVersion = leftParts[3].trim()
                    DependencyRule(groupId, artifactId, oldVersion, newVersion)
                }
                else -> throw RuleParseException(ruleStr, "Unknown rule type '$type'. Supported types are 'property' and 'dependency'")
            }
        }
    }
}

/**
 * Represents an item to be excluded from bumping.
 */
sealed class Exclusion {
    data class ModuleExclusion(val name: String) : Exclusion()
    data class PropertyExclusion(val name: String) : Exclusion()
    data class DependencyExclusion(val groupId: String, val artifactId: String) : Exclusion()

    companion object {
        /**
         * Parses an exclusion string in the format type:nameOrGroupId[:artifactId]
         */
        fun parse(excludeStr: String): Exclusion {
            val parts = excludeStr.split(":")
            if (parts.isEmpty()) {
                throw IllegalArgumentException("Exclusion cannot be empty")
            }
            return when (val type = parts[0].trim().lowercase()) {
                "module" -> {
                    if (parts.size != 2) {
                        throw IllegalArgumentException("Module exclusion must follow format 'module:name'")
                    }
                    ModuleExclusion(parts[1].trim())
                }
                "property" -> {
                    if (parts.size != 2) {
                        throw IllegalArgumentException("Property exclusion must follow format 'property:name'")
                    }
                    PropertyExclusion(parts[1].trim())
                }
                "dependency" -> {
                    if (parts.size != 3) {
                        throw IllegalArgumentException("Dependency exclusion must follow format 'dependency:groupId:artifactId'")
                    }
                    DependencyExclusion(parts[1].trim(), parts[2].trim())
                }
                else -> throw IllegalArgumentException("Unknown exclusion type '$type'. Supported types are 'module', 'property', and 'dependency'")
            }
        }
    }
}
