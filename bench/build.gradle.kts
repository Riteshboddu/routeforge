// Reproducible benchmarks. Every resume number should come from one of these runs.
//   ./gradlew :bench:optimizer   -> bench/results/optimizer-*.csv + summary
//   ./gradlew :bench:kalman      -> bench/results/kalman-*.csv + summary
plugins { java }

dependencies {
    implementation(project(":routing-core"))
    runtimeOnly("org.slf4j:slf4j-simple")
}

fun registerBench(name: String, main: String, desc: String) = tasks.register<JavaExec>(name) {
    group = "benchmark"
    description = desc
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set(main)
    workingDir = rootProject.projectDir
    // Pass options through, e.g. ./gradlew :bench:optimizer -Pargs="--scenarios 50 --stops 100"
    args = (project.findProperty("args") as String?)?.split(" ")?.filter { it.isNotBlank() } ?: emptyList()
    jvmArgs("-Xmx2g")
}

registerBench("optimizer", "dev.routeforge.bench.OptimizerBenchmark", "Greedy vs OR-Tools on seeded scenarios")
registerBench("kalman", "dev.routeforge.bench.KalmanBenchmark", "GPS error before and after the Kalman filter")
