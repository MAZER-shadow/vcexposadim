plugins {
    kotlin("jvm") version "2.3.21"
    kotlin("plugin.spring") version "2.3.21"
    kotlin("plugin.jpa") version "2.3.21"
    id("org.springframework.boot") version "4.1.3"
    id("io.spring.dependency-management") version "1.1.7"
}

group = "ru.se.ifmo"
version = "0.0.1-SNAPSHOT"
description = "Presumption — информационная система сопровождения уголовных дел и судебных процедур"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

repositories {
    mavenCentral()
}

dependencies {
    // HTTP и доступ: Spring MVC, статический фронтенд из src/main/resources/static
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    // Доступ к данным: Spring Data JPA + Hibernate
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    // Проверка обязательных полей и ограничений
    implementation("org.springframework.boot:spring-boot-starter-validation")
    // /actuator/health и другие служебные эндпоинты
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    // Схему БД создаёт только Liquibase (в Boot 4 это отдельный модуль)
    implementation("org.springframework.boot:spring-boot-liquibase")
    // Вход по логину и паролю, сессия, разграничение по ролям
    implementation("org.springframework.boot:spring-boot-starter-security")
    // Аспекты: перевод ошибок СУБД в доменные исключения для всех сервисов.
    // Сам spring-aop приходит со Spring; нужен только ткач AspectJ
    implementation("org.aspectj:aspectjweaver")
    // Swagger UI и описание REST API (ветка 3.x — для Spring Boot 4)
    implementation("org.springdoc:springdoc-openapi-starter-webmvc-ui:3.2.1")
    // Spring Boot 4 работает на Jackson 3: его Kotlin-модуль нужно подключить явно,
    // иначе JSON не превращается в data class без конструктора без аргументов
    implementation("tools.jackson.module:jackson-module-kotlin")
    implementation("org.jetbrains.kotlin:kotlin-reflect")

    // Драйвер нужен и при компиляции: слушатель уведомлений работает с PGConnection (LISTEN / NOTIFY)
    implementation("org.postgresql:postgresql")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    // MockMvc и срезы тестов веб-слоя
    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    // @WithMockUser и своя аннотация @WithEmployee
    testImplementation("org.springframework.boot:spring-boot-starter-security-test")
    // В Testcontainers 2.x имена артефактов с префиксом testcontainers- (версии — из BOM Spring Boot)
    testImplementation("org.springframework.boot:spring-boot-testcontainers")
    testImplementation("org.testcontainers:testcontainers-postgresql")
    testImplementation("org.testcontainers:testcontainers-junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

kotlin {
    compilerOptions {
        freeCompilerArgs.addAll("-Xjsr305=strict")
    }
}

// JPA-сущности должны быть open, иначе Hibernate не сможет строить для них прокси
allOpen {
    annotation("jakarta.persistence.Entity")
    annotation("jakarta.persistence.MappedSuperclass")
    annotation("jakarta.persistence.Embeddable")
}

tasks.withType<Test> {
    useJUnitPlatform()

    // Docker через colima не создаёт стандартный сокет /var/run/docker.sock, поэтому Testcontainers
    // его не находит, а служебный контейнер Ryuk не может смонтировать путь вида /Users/…/docker.sock.
    // Если сокет colima существует и DOCKER_HOST не задан — показываем его Testcontainers и указываем,
    // что внутри виртуальной машины сокет лежит на стандартном пути.
    val colimaSocket = File(System.getProperty("user.home"), ".colima/default/docker.sock")
    if (System.getenv("DOCKER_HOST").isNullOrBlank() && colimaSocket.exists()) {
        environment("DOCKER_HOST", "unix://${colimaSocket.absolutePath}")
        environment("TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE", "/var/run/docker.sock")
    }
}
