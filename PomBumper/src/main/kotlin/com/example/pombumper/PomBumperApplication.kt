package com.example.pombumper

import org.springframework.boot.Banner
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.builder.SpringApplicationBuilder

@SpringBootApplication
open class PomBumperApplication {
    companion object {
        @JvmStatic
        fun main(args: Array<String>) {
            // Silencing Spring Boot startup messages: configure root logging to WARN
            System.setProperty("logging.level.root", "WARN")

            SpringApplicationBuilder(PomBumperApplication::class.java)
                .bannerMode(Banner.Mode.OFF)
                .logStartupInfo(false)
                .run(*args)
        }
    }
}
