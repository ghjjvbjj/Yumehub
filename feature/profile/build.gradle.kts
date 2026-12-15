plugins { id("github.android.feature") }

configure<com.android.build.api.dsl.LibraryExtension> {
    namespace = "moe.yumeyuka.yumehub.feature.profile"
    sourceSets.getByName("test") { kotlin.directories += "test" }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation(libs.retrofit.converter.kotlinx.serialization)
    testImplementation(platform(libs.okhttp.bom))
    testImplementation(libs.okhttp)
}
