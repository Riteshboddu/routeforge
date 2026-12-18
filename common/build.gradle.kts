// Plain Java library shared by every service. No Spring here on purpose:
// these classes are pure logic that can be unit-tested in milliseconds.
plugins { `java-library` }

dependencies {
    // Jackson annotations only, so the event records serialize cleanly as JSON.
    api("com.fasterxml.jackson.core:jackson-annotations")
}
