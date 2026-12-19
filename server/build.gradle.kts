plugins {
    java
    id("org.springframework.boot") version "3.3.4"
    id("io.spring.dependency-management") version "1.1.6"
    id("com.google.protobuf") version "0.10.1"
}

group = "com.syncmate"
version = "0.0.1-SNAPSHOT"

java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

repositories {
    mavenCentral()
}

dependencies {
    // Web: REST-контроллеры, JSON-сериализация
    implementation("org.springframework.boot:spring-boot-starter-web")

    // Raw WebSocket для live-телеметрии
    implementation("org.springframework.boot:spring-boot-starter-websocket")

    // Protobuf (бинарный протокол телеметрии)
    implementation("com.google.protobuf:protobuf-java:4.28.2")

    // Слой данных: Hibernate + JPA
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")

    // Валидация входных данных (@NotBlank, @NotNull)
    implementation("org.springframework.boot:spring-boot-starter-validation")

    // Spring Security
    implementation("org.springframework.boot:spring-boot-starter-security")

    // JWT библиотека (JJWT)
    implementation("io.jsonwebtoken:jjwt-api:0.12.6")
    runtimeOnly("io.jsonwebtoken:jjwt-impl:0.12.6")
    runtimeOnly("io.jsonwebtoken:jjwt-jackson:0.12.6")

    // Встроенная in-memory база данных (для профиля test и автотестов)
    runtimeOnly("com.h2database:h2")
    runtimeOnly("org.postgresql:postgresql")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.security:spring-security-test")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

protobuf {
    protoc {
        artifact = "com.google.protobuf:protoc:4.28.2"
    }
}

sourceSets {
    main {
        val protoDir = extensions.getByName("proto") as org.gradle.api.file.SourceDirectorySet
        protoDir.srcDir("../proto")
    }
}

tasks.withType<Test> {
    useJUnitPlatform()
}
