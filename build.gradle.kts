import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jreleaser.model.Active

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    `maven-publish`
    alias(libs.plugins.jreleaser)
}

description = "A module to play Android vibration XML files with linked media on Android"

val repositoryPath = "github.com/HapticlabsIO/android-xmlplayer"
val stagingRepository = layout.buildDirectory.dir("staging-deploy")

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_11
    }
}

android {
    namespace = "io.hapticlabs.xmlplayer"
    // Like haptics-engine's
    compileSdk = 37
    compileSdkMinor = 2

    defaultConfig {
        minSdk = 24
        aarMetadata {
            // haptics-engine's, so that apps don't have to compile against 37.2
            minCompileSdk = 36
        }

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    publishing {
        singleVariant("release") {
            withSourcesJar()
            withJavadocJar()
        }
    }
}

publishing {
    publications {
        register<MavenPublication>("release") {
            pom {
                name = "Hapticlabs XML Player"
                description = project.description
                url = "https://$repositoryPath"
                inceptionYear = "2026"
                licenses {
                    license {
                        name = "MIT License"
                        url = "https://$repositoryPath/blob/main/LICENSE.txt"
                    }
                }
                developers {
                    developer {
                        id = "robot-controller"
                        name = "Michi"
                    }
                }
                scm {
                    connection = "scm:git:git://$repositoryPath.git"
                    developerConnection = "scm:git:git://$repositoryPath.git"
                    url = "https://$repositoryPath"
                }
            }

            afterEvaluate {
                from(components["release"])
            }
        }
    }

    repositories {
        maven {
            url = stagingRepository.get().asFile.toURI()
        }
    }
}

jreleaser {
    project {
        copyright = "Copyright (c) 2026 Hapticlabs GmbH"
    }
    signing {
        active = Active.ALWAYS
        armored = true
    }
    deploy {
        maven {
            mavenCentral.create("sonatype") {
                active = Active.ALWAYS
                url = "https://central.sonatype.com/api/v1/publisher"
                stagingRepository(stagingRepository.get().toString())
                setAuthorization("Basic")
                namespace = "io.hapticlabs"
                applyMavenCentralRules = false
                sign = true
                checksums = true
                sourceJar = true
                javadocJar = true
                retryDelay = 60
            }
        }
    }
}

dependencies {
    // XmlPlayer is the engine's HapticPlayer for vibration XML files
    api(libs.haptics.engine)
    implementation(libs.androidx.annotation)
    testImplementation(libs.junit)
    androidTestImplementation(libs.junit)
    androidTestImplementation(libs.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
}
