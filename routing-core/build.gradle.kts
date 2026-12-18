// The optimization "brain" as a plain Java library. Both the optimizer service and the
// benchmark harness use it, so benchmark numbers come from the exact production code.
plugins { `java-library` }

dependencies {
    api(project(":common"))
    // Google OR-Tools: routing solver + MIP (integer programming) solvers, with a Java API.
    // The jar bundles native libraries for Linux, macOS and Windows.
    api("com.google.ortools:ortools-java:9.15.6755")
    implementation("com.fasterxml.jackson.core:jackson-databind") // parsing OSRM JSON
    implementation("org.slf4j:slf4j-api")
}
