plugins {
    id("carteltv.android.library")
}

// Leaf module: common primitives with no dependency on any other CartelTV module.
android {
    namespace = "com.carteltv.tv.core"
}

dependencies {
    api(libs.kotlinx.coroutines.android)
    implementation(libs.zxing.core)
}
