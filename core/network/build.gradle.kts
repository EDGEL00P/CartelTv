plugins {
    id("carteltv.android.library")
}

// HTTP transport, URL rules and retry policy. Depends on no other CartelTV module.
android {
    namespace = "com.carteltv.tv.core.network"
}

dependencies {
    api(libs.kotlinx.coroutines.android)
    api(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
}
