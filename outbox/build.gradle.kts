// The transactional outbox, shared by every service that must publish events reliably.
// Each service still owns its own "outbox" table (see its Flyway migrations).
plugins { `java-library` }

dependencies {
    api("org.springframework:spring-jdbc")
    api("org.springframework:spring-tx")
    api("org.springframework.kafka:spring-kafka")
    implementation("org.springframework:spring-context")
    implementation("io.micrometer:micrometer-core")
    implementation("com.fasterxml.jackson.core:jackson-databind")
    implementation("org.slf4j:slf4j-api")
}
