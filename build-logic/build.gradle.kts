plugins {
    `kotlin-dsl`
}

dependencies {
    compileOnly(libs.android.gradle.api)
    compileOnly(libs.kotlin.gradle.plugin)
}

gradlePlugin {
    plugins {
        register("androidLibrary") {
            id = "carteltv.android.library"
            implementationClass = "AndroidLibraryConventionPlugin"
        }
        register("sourceRules") {
            id = "carteltv.source-rules"
            implementationClass = "SourceRulesPlugin"
        }
    }
}
