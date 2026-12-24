pluginManagement {
    repositories {
        mavenLocal()
        maven("https://maven.aliyun.com/repository/public")
        maven("https://maven.aliyun.com/repository/gradle-plugin")
        mavenCentral()
        gradlePluginPortal()
        maven("https://maven.fabricmc.net/")
        maven("https://maven.kikugie.dev/snapshots") { name = "KikuGie Snapshots" }
        maven("https://maven.terraformersmc.com/")
    }
}

plugins {
    id("dev.kikugie.stonecutter") version "0.7.10"
}

stonecutter {
    create(rootProject) {
        // 首批构建常用的「钉子户」版本：1.20.1 / 1.21.1；其余版本配置保留在 versions/ 与 settings.full.gradle.kts.bak
        versions("1.20.1", "1.21.1", "1.21.10").buildscript("build.gradle.kts")
        vcsVersion = "1.21.1"
    }
}

rootProject.name = "CarpetGUI-Plus"