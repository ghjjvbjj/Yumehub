plugins { id("github.android.feature") }

configure<com.android.build.api.dsl.LibraryExtension> {
    sourceSets.getByName("test") { kotlin.directories += "test" }
    namespace = "moe.yumeyuka.yumehub.feature.editor"
}

dependencies { testImplementation("junit:junit:4.13.2") }
