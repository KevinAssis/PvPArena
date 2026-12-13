import groovy.json.JsonSlurper

plugins {
    java
}

group = "dev.pvparena"
val pluginManifest = JsonSlurper().parse(file("src/main/resources/manifest.json")) as Map<*, *>
version = pluginManifest.entries.single { it.key == "Version" }.value.toString()

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(25))
    }
}

repositories {
    mavenCentral()
}

val hytaleServerJar = providers.gradleProperty("hytaleServerJar")
    .orElse(providers.environmentVariable("HYTALE_SERVER_JAR"))
    .map { file(it) }

dependencies {
    compileOnly(files(hytaleServerJar))
    testImplementation(files(hytaleServerJar))
    testImplementation("org.junit.jupiter:junit-jupiter:5.12.2")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.12.2")
    compileOnly("org.projectlombok:lombok:1.18.38")
    annotationProcessor("org.projectlombok:lombok:1.18.38")
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
}

tasks.named<JavaCompile>("compileJava") {
    doFirst {
        check(hytaleServerJar.orNull?.isFile == true) {
            "Set HYTALE_SERVER_JAR or -PhytaleServerJar to the HytaleServer.jar from your local Hytale installation."
        }
    }
}

tasks.jar {
    from("LICENSE")
}

tasks.test {
    useJUnitPlatform()
}
