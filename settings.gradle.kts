pluginManagement {
    repositories {
        google()
        // DavyFlix: Google's mirror first. Maven Central answers shared CI runners with 429, and Gradle stops there.
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        // The Silo Direct bundle resolves only from this repository, and this
        // repository serves nothing else: the files of silo-direct's GitHub
        // release, read as an Ivy layout, with the dependencies from the Gradle
        // module file.
        exclusiveContent {
            forRepository {
                ivy {
                    name = "SiloDirect"
                    url = uri("https://github.com/Silo-Server/silo-direct/releases/download")
                    patternLayout { artifact("v[revision]/[artifact]-[revision](-[classifier]).[ext]") }
                    metadataSources { gradleMetadata() }
                }
            }
            filter { includeModule("org.siloserver", "direct-android") }
        }
        google()
        // DavyFlix: see pluginManagement. The checksums in gradle/verification-metadata.xml still apply.
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
    }
}

rootProject.name = "SiloAndroid"
include(":shared")
include(":libass-bridge")
include(":android-shared")
include(":androidApp")
include(":androidTvApp")
include(":baselineprofile")
include(":baselineprofile-tv")
