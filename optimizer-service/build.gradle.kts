plugins { id("org.springframework.boot") }

dependencies {
    implementation(project(":routing-core"))
    implementation("org.springframework.boot:spring-boot-starter-web")      // only for actuator endpoints
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.springframework.kafka:spring-kafka")
    implementation("com.fasterxml.jackson.datatype:jackson-datatype-jsr310")
    runtimeOnly("io.micrometer:micrometer-registry-prometheus")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
}
