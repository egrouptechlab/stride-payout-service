plugins {
    java
    id("org.springframework.boot") version "3.5.6"
    id("io.spring.dependency-management") version "1.1.7"
    id("com.diffplug.spotless") version "8.12.0"
}

val mockitoAgent by configurations.creating

group = "com.stride"
version = "0.0.1-SNAPSHOT"

extra["lombok.version"] = "1.18.40"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

repositories {
    mavenCentral()
}

dependencyManagement {
    imports {
        mavenBom("org.springframework.cloud:spring-cloud-dependencies:2025.0.0")
    }
}

dependencies {
    // Persistence
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    runtimeOnly("com.microsoft.sqlserver:mssql-jdbc")

    // Web & Configuration
    implementation("org.springframework.boot:spring-boot-starter-web")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.cloud:spring-cloud-starter-config")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("io.micrometer:micrometer-registry-prometheus")

    // RabbitMQ — Payout Service messaging
    implementation("org.springframework.boot:spring-boot-starter-amqp")

    // Security
    implementation("org.springframework.boot:spring-boot-starter-security")
    // SignedGrantsVerifier uses NimbusJwtDecoder directly, not a resource-server filter chain.
    implementation("org.springframework.boot:spring-boot-starter-oauth2-resource-server")

    // JSON Handling
    implementation("com.fasterxml.jackson.core:jackson-databind")
    implementation("com.fasterxml.jackson.datatype:jackson-datatype-jsr310")

    // Tooling & Productivity
    compileOnly("org.projectlombok:lombok")
    annotationProcessor("org.projectlombok:lombok")
    developmentOnly("org.springframework.boot:spring-boot-devtools")

    // Testing
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    mockitoAgent("org.mockito:mockito-core") {
        isTransitive = false
    }
}

tasks.withType<Test> {
    useJUnitPlatform()
    // Start Mockito as a JVM agent so tests do not rely on runtime self-attach.
    jvmArgs("-javaagent:${mockitoAgent.singleFile.absolutePath}")
}

// Java formatting: spotlessApply rewrites the files, spotlessCheck only reports. Line length and indent
// are set in config/eclipse-formatter.properties.
spotless {
    java {
        target("src/*/java/**/*.java")
        eclipse().configFile("config/eclipse-formatter.properties")
        removeUnusedImports()
        trimTrailingWhitespace()
        endWithNewline()
    }
}

tasks.bootJar {
    exclude("org/projectlombok/**")
}

// A local credentials file must never be packaged, even if one is dropped into src/main/resources again.
tasks.processResources {
    exclude("creds", "creds.*")
}
