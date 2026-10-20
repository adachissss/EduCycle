// 校循环 AI 后端 · 版本纪律：全部版本在此锁定，不跟随每日更新（见 doc/backend/00-overview.md §2）
plugins {
    java
    id("org.springframework.boot") version "4.1.1"
}

group = "com.educycle"
version = "0.1.0"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

repositories {
    mavenCentral()
}

// Spring Boot BOM：为各 configuration 锁定依赖版本
val bootBom = "org.springframework.boot:spring-boot-dependencies:4.1.1"

dependencies {
    implementation(platform(bootBom))
    annotationProcessor(platform(bootBom))
    testImplementation(platform(bootBom))
    testAnnotationProcessor(platform(bootBom))

    implementation("org.springframework.boot:spring-boot-starter-web")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.boot:spring-boot-starter-actuator")

    // PostgreSQL 18 + 结构迁移（DDL 随 Git 管理）
    implementation("org.postgresql:postgresql:42.7.14")
    implementation("org.flywaydb:flyway-core:11.8.2")
    implementation("org.flywaydb:flyway-database-postgresql:11.8.2")

    // Argon2 密码哈希（Spring Security 7 依赖 BouncyCastle）
    implementation("org.bouncycastle:bcprov-jdk18on:1.86")

    // JWT（access + refresh）
    implementation("io.jsonwebtoken:jjwt-api:0.13.0")
    runtimeOnly("io.jsonwebtoken:jjwt-impl:0.13.0")
    runtimeOnly("io.jsonwebtoken:jjwt-jackson:0.13.0")

    compileOnly("org.projectlombok:lombok")
    annotationProcessor("org.projectlombok:lombok")

    // Spring Framework 7 multipart API 运行期引用 org.reactivestreams.Publisher，BOM 未托管需显式声明
    implementation("org.reactivestreams:reactive-streams:1.0.4")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.security:spring-security-test")
    // JDK HttpURLConnection 不支持 PATCH；测试客户端用 Apache HttpClient 5
    testImplementation("org.apache.httpcomponents.client5:httpclient5")
    // Testcontainers 2.x：由 Spring Boot BOM 锁定版本（testcontainers-bom）
    testImplementation("org.testcontainers:testcontainers-postgresql")
    testImplementation("org.testcontainers:testcontainers-junit-jupiter")
    testCompileOnly("org.projectlombok:lombok")
    testAnnotationProcessor("org.projectlombok:lombok")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<Test> {
    useJUnitPlatform()
}
