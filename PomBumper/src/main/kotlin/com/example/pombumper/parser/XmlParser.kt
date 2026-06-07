package com.example.pombumper.parser

import com.example.pombumper.model.PomInfo
import com.example.pombumper.model.PomParseException
import java.io.File
import java.util.Stack

/**
 * Tokens representing different elements of the raw XML content.
 */
sealed class XmlToken {
    data class StartTag(val name: String, val attributes: Map<String, String>, val offset: Int, val endOffset: Int) : XmlToken()
    data class EndTag(val name: String, val offset: Int, val endOffset: Int) : XmlToken()
    data class SelfClosingTag(val name: String, val attributes: Map<String, String>, val offset: Int, val endOffset: Int) : XmlToken()
    data class Text(val content: String, val offset: Int, val endOffset: Int) : XmlToken()
    data class Comment(val offset: Int, val endOffset: Int) : XmlToken()
    data class Prolog(val offset: Int, val endOffset: Int) : XmlToken()
}

/**
 * Tree node representation of parsed XML.
 * Preserves the exact character offsets in the original raw string.
 */
class XmlNode(
    val name: String,
    val path: String,
    val startTag: XmlToken.StartTag?,
    val endTag: XmlToken.EndTag?,
    val selfClosingTag: XmlToken.SelfClosingTag?,
    val children: List<XmlNode>,
    val textToken: XmlToken.Text?,
    val contentStartOffset: Int,
    val contentEndOffset: Int,
    val content: String
) {
    val text: String
        get() = textToken?.content?.trim() ?: content.trim()

    /**
     * Finds nodes that match the given path pattern exactly.
     */
    fun findNodesByPath(pathPattern: String): List<XmlNode> {
        return findNodes { it.path == pathPattern }
    }

    /**
     * Generic predicate-based node finder.
     */
    fun findNodes(predicate: (XmlNode) -> Boolean): List<XmlNode> {
        val result = mutableListOf<XmlNode>()
        fun search(node: XmlNode) {
            if (predicate(node)) {
                result.add(node)
            }
            for (child in node.children) {
                search(child)
            }
        }
        search(this)
        return result
    }
}

object XmlParser {

    /**
     * Parses the given pom.xml file into a PomInfo object.
     */
    fun parse(file: File): PomInfo {
        val content = try {
            file.readText()
        } catch (e: Exception) {
            throw PomParseException(file, "Failed to read file: ${e.message}", e)
        }

        try {
            val tokens = tokenize(content)
            val roots = buildTree(tokens, content)
            val projectNode = roots.firstOrNull { it.name == "project" }
                ?: throw PomParseException(file, "Root element '<project>' not found")

            val artifactIdNode = projectNode.findNodesByPath("project/artifactId").firstOrNull()
                ?: throw PomParseException(file, "Mandatory element 'project/artifactId' not found")

            val groupIdNode = projectNode.findNodesByPath("project/groupId").firstOrNull()
            val versionNode = projectNode.findNodesByPath("project/version").firstOrNull()

            val parentGroupIdNode = projectNode.findNodesByPath("project/parent/groupId").firstOrNull()
            val parentArtifactIdNode = projectNode.findNodesByPath("project/parent/artifactId").firstOrNull()
            val parentVersionNode = projectNode.findNodesByPath("project/parent/version").firstOrNull()

            val moduleNodes = projectNode.findNodesByPath("project/modules/module")

            return PomInfo(
                file = file,
                groupId = groupIdNode?.text,
                artifactId = artifactIdNode.text,
                localVersion = versionNode?.text,
                parentGroupId = parentGroupIdNode?.text,
                parentArtifactId = parentArtifactIdNode?.text,
                parentVersion = parentVersionNode?.text,
                modules = moduleNodes.map { it.text },
                content = content
            )
        } catch (e: PomParseException) {
            throw e
        } catch (e: Exception) {
            throw PomParseException(file, "XML structure is malformed or invalid: ${e.message}", e)
        }
    }

    /**
     * Helper to tokenize the raw XML content.
     */
    fun tokenize(content: String): List<XmlToken> {
        val tokens = mutableListOf<XmlToken>()
        var i = 0
        val len = content.length
        while (i < len) {
            val c = content[i]
            if (c == '<') {
                if (i + 4 <= len && content.substring(i, i + 4) == "<!--") {
                    val start = i
                    val end = content.indexOf("-->", i + 4)
                    if (end == -1) {
                        tokens.add(XmlToken.Comment(start, len))
                        i = len
                    } else {
                        tokens.add(XmlToken.Comment(start, end + 3))
                        i = end + 3
                    }
                } else if (i + 2 <= len && content[i + 1] == '?') {
                    val start = i
                    val end = content.indexOf("?>", i + 2)
                    if (end == -1) {
                        tokens.add(XmlToken.Prolog(start, len))
                        i = len
                    } else {
                        tokens.add(XmlToken.Prolog(start, end + 2))
                        i = end + 2
                    }
                } else if (i + 2 <= len && content[i + 1] == '/') {
                    val start = i
                    val end = content.indexOf('>', i + 2)
                    if (end == -1) {
                        tokens.add(XmlToken.EndTag("", start, len))
                        i = len
                    } else {
                        val tagName = content.substring(i + 2, end).trim()
                        tokens.add(XmlToken.EndTag(tagName, start, end + 1))
                        i = end + 1
                    }
                } else {
                    val start = i
                    val end = content.indexOf('>', i + 1)
                    if (end == -1) {
                        i = len
                    } else {
                        val tagText = content.substring(i + 1, end)
                        val isSelfClosing = tagText.endsWith('/')
                        val cleanTagText = if (isSelfClosing) tagText.dropLast(1) else tagText

                        val (tagName, attrs) = parseTagText(cleanTagText)

                        if (isSelfClosing) {
                            tokens.add(XmlToken.SelfClosingTag(tagName, attrs, start, end + 1))
                        } else {
                            tokens.add(XmlToken.StartTag(tagName, attrs, start, end + 1))
                        }
                        i = end + 1
                    }
                }
            } else {
                val start = i
                val end = content.indexOf('<', i)
                val textEnd = if (end == -1) len else end
                val textContent = content.substring(start, textEnd)
                if (textContent.isNotBlank()) {
                    tokens.add(XmlToken.Text(textContent, start, textEnd))
                }
                i = textEnd
            }
        }
        return tokens
    }

    private fun parseTagText(tagText: String): Pair<String, Map<String, String>> {
        val trimmed = tagText.trim()
        val spaceIdx = trimmed.indexOfFirst { it.isWhitespace() }
        if (spaceIdx == -1) {
            return Pair(trimmed, emptyMap())
        }
        val tagName = trimmed.substring(0, spaceIdx)
        val attrs = mutableMapOf<String, String>()
        val attrStr = trimmed.substring(spaceIdx).trim()
        val regex = """([a-zA-Z0-9_\-:]+)\s*=\s*(?:"([^"]*)"|'([^']*)')""".toRegex()
        regex.findAll(attrStr).forEach { match ->
            val name = match.groupValues[1]
            val value = if (match.groupValues[2].isNotEmpty()) match.groupValues[2] else match.groupValues[3]
            attrs[name] = value
        }
        return Pair(tagName, attrs)
    }

    /**
     * Builds a tree of XmlNode objects from a list of tokens.
     */
    fun buildTree(tokens: List<XmlToken>, content: String): List<XmlNode> {
        val stack = Stack<Pair<XmlToken.StartTag, MutableList<XmlNode>>>()
        val roots = mutableListOf<XmlNode>()
        var currentChildren = mutableListOf<XmlNode>()

        for (token in tokens) {
            when (token) {
                is XmlToken.StartTag -> {
                    stack.push(Pair(token, currentChildren))
                    currentChildren = mutableListOf()
                }
                is XmlToken.EndTag -> {
                    if (stack.isNotEmpty()) {
                        val (startTag, parentChildren) = stack.pop()
                        if (startTag.name == token.name) {
                            val nodeChildren = currentChildren
                            currentChildren = parentChildren

                            val contentStart = startTag.endOffset
                            val contentEnd = token.offset

                            val textToken = if (nodeChildren.isEmpty()) {
                                tokens.firstOrNull { it is XmlToken.Text && it.offset >= contentStart && it.endOffset <= contentEnd } as? XmlToken.Text
                            } else null

                            val path = (stack.map { it.first.name } + startTag.name).joinToString("/")

                            val node = XmlNode(
                                name = startTag.name,
                                path = path,
                                startTag = startTag,
                                endTag = token,
                                selfClosingTag = null,
                                children = nodeChildren,
                                textToken = textToken,
                                contentStartOffset = contentStart,
                                contentEndOffset = contentEnd,
                                content = content.substring(contentStart, contentEnd)
                            )
                            currentChildren.add(node)
                        } else {
                            // Mismatched tag: push back or skip
                            // To keep it simple, we just discard the mismatched end tag.
                        }
                    }
                }
                is XmlToken.SelfClosingTag -> {
                    val path = (stack.map { it.first.name } + token.name).joinToString("/")
                    val node = XmlNode(
                        name = token.name,
                        path = path,
                        startTag = null,
                        endTag = null,
                        selfClosingTag = token,
                        children = emptyList(),
                        textToken = null,
                        contentStartOffset = token.offset,
                        contentEndOffset = token.endOffset,
                        content = ""
                    )
                    currentChildren.add(node)
                }
                else -> {}
            }
        }
        // Take roots remaining or the main list if stack finished
        return if (stack.isEmpty()) currentChildren else {
            // Unfinished stack, extract bottom-most children
            stack.first().second
        }
    }
}
