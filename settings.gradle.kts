pluginManagement {
    repositories {
        maven("https://maven.aliyun.com/repository/gradle-plugin") {
            name = "AliyunGradlePlugin"
        }
        maven("https://maven.aliyun.com/repository/google") {
            name = "AliyunGoogle"
        }
        maven("https://maven.aliyun.com/repository/public") {
            name = "AliyunPublic"
        }
        gradlePluginPortal()
        google()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        maven("https://maven.aliyun.com/repository/google") {
            name = "AliyunGoogle"
        }
        maven("https://maven.aliyun.com/repository/public") {
            name = "AliyunPublic"
        }
        google()
        mavenCentral()
    }
}

rootProject.name = "CarrierImsXposed"

include(":app")
