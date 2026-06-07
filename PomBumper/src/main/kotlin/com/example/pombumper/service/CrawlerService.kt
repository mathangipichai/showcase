package com.example.pombumper.service

import com.example.pombumper.parser.XmlParser
import org.springframework.stereotype.Service
import java.io.File
import java.util.ArrayDeque

@Service
class CrawlerService {

    private val prunedDirs = setOf("target", ".git", ".gradle", ".idea", "node_modules", "build")

    /**
     * Crawls for pom.xml files using filesystem traversal.
     * Prunes target, .git, .gradle, .idea, node_modules, and build directories.
     */
    fun crawlByFileSystem(rootDir: File): List<File> {
        val pomFiles = mutableListOf<File>()
        fun walk(dir: File) {
            if (dir.name in prunedDirs) return
            val children = dir.listFiles() ?: return
            for (child in children) {
                if (child.isDirectory) {
                    walk(child)
                } else if (child.name == "pom.xml") {
                    pomFiles.add(child.canonicalFile)
                }
            }
        }
        walk(rootDir.canonicalFile)
        return pomFiles
    }

    /**
     * Crawls for pom.xml files following Maven module declarations recursively.
     */
    fun crawlByModules(rootPom: File): List<File> {
        val pomFiles = mutableSetOf<File>()
        val queue = ArrayDeque<File>()

        val canonicalRoot = rootPom.canonicalFile
        queue.add(canonicalRoot)
        pomFiles.add(canonicalRoot)

        while (queue.isNotEmpty()) {
            val pom = queue.removeFirst()
            val dir = pom.parentFile ?: continue

            // Parse POM to find submodules using the XML Parser
            val pomInfo = XmlParser.parse(pom)
            for (modulePath in pomInfo.modules) {
                var moduleFile = File(dir, modulePath)
                if (moduleFile.isDirectory) {
                    moduleFile = File(moduleFile, "pom.xml")
                }
                if (moduleFile.exists() && moduleFile.name == "pom.xml") {
                    val canonicalModule = moduleFile.canonicalFile
                    if (pomFiles.add(canonicalModule)) {
                        queue.add(canonicalModule)
                    }
                }
            }
        }
        return pomFiles.toList()
    }
}
