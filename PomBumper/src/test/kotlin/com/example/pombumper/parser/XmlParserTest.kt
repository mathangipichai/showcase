package com.example.pombumper.parser

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class XmlParserTest {

    @Test
    fun testTokenize() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <!-- Hello comment -->
            <project>
                <groupId>com.example</groupId>
                <artifactId>test-project</artifactId>
                <version>1.0.0-SNAPSHOT</version>
            </project>
        """.trimIndent()

        val tokens = XmlParser.tokenize(xml)

        val prologs = tokens.filterIsInstance<XmlToken.Prolog>()
        assertEquals(1, prologs.size)

        val comments = tokens.filterIsInstance<XmlToken.Comment>()
        assertEquals(1, comments.size)

        val startTags = tokens.filterIsInstance<XmlToken.StartTag>()
        assertEquals(4, startTags.size)
        assertTrue(startTags.any { it.name == "project" })
        assertTrue(startTags.any { it.name == "groupId" })
        assertTrue(startTags.any { it.name == "artifactId" })
        assertTrue(startTags.any { it.name == "version" })
    }

    @Test
    fun testBuildTreeAndQuery() {
        val xml = """
            <project>
                <properties>
                    <spring-boot.version>3.3.0</spring-boot.version>
                </properties>
                <dependencies>
                    <dependency>
                        <groupId>org.mapstruct</groupId>
                        <artifactId>mapstruct</artifactId>
                        <version>1.5.5.Final</version>
                    </dependency>
                </dependencies>
            </project>
        """.trimIndent()

        val tokens = XmlParser.tokenize(xml)
        val roots = XmlParser.buildTree(tokens, xml)

        assertEquals(1, roots.size)
        val project = roots.first()
        assertEquals("project", project.name)

        val propNodes = project.findNodesByPath("project/properties/spring-boot.version")
        assertEquals(1, propNodes.size)
        assertEquals("3.3.0", propNodes.first().text)

        val depVerNodes = project.findNodesByPath("project/dependencies/dependency/version")
        assertEquals(1, depVerNodes.size)
        assertEquals("1.5.5.Final", depVerNodes.first().text)
    }
}
