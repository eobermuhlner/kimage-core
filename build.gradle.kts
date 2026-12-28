plugins {
    kotlin("jvm") version "2.0.10"
    application
}

group = "ch.obermuhlner.kimage"
// the newest entry of the version history is the version of the program and its configuration
version = Regex("""(?m)^- version: "(.+)"""")
    .find(file("src/main/resources/version-history.yaml").readText())!!
    .groupValues[1]

repositories {
    mavenCentral()
}

dependencies {
    implementation("gov.nasa.gsfc.heasarc:nom-tam-fits:1.15.2")
    implementation("org.yaml:snakeyaml:2.3")


    testImplementation(kotlin("test"))
    testImplementation("org.junit.jupiter:junit-jupiter:5.10.1")
}

tasks.test {
    useJUnitPlatform()
    jvmArgs(
        "-Xmx4g",
        "-Djava.awt.headless=true",
        "-Dawt.useSystemAAFontSettings=false",
        "-Dsun.font.fontfactory=LucidaSansFontFactory"
    )
}

tasks.withType<JavaExec> {
    jvmArgs("-Xmx4g")
}
kotlin {
    jvmToolchain(17)
}

application {
    mainClass.set("ch.obermuhlner.kimage.astro.process.AstroProcessKt")
    applicationName = "kimage-astro-process"
}