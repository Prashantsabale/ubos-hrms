plugins {
    // AGP 9 compiles Kotlin itself; this only pins the Kotlin version for tooling consistency.
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.android) apply false
}
