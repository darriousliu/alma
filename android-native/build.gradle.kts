plugins {
    id("com.android.application") version "9.5.3" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.5.0" apply false
    // FCM: reads app/google-services.json (Firebase project alma-1ea26).
    id("com.google.gms.google-services") version "4.6.0" apply false
}
