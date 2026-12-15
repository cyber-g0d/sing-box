# SingBox TV ProGuard Rules

# Keep sing-box binary name
-keep class com.singboxtv.app.model.AppConfig { *; }

# Keep DataStore preferences keys
-keep class androidx.datastore.preferences.core.** { *; }

# Keep WorkManager
-keep class androidx.work.** { *; }

# Keep OkHttp
-keep class okhttp3.** { *; }
-keep interface okhttp3.** { *; }
-dontwarn okhttp3.**

# Keep Kotlinx Serialization
-keep class kotlinx.serialization.** { *; }

# Keep Compose
-keep class androidx.compose.** { *; }
-keep class androidx.compose.runtime.** { *; }

# Keep TV Material
-keep class androidx.tv.** { *; }

# Keep Navigation
-keep class androidx.navigation.** { *; }

# Keep Coroutines
-keep class kotlinx.coroutines.** { *; }

# Keep our service classes
-keep class com.singboxtv.app.service.** { *; }
-keep class com.singboxtv.app.network.** { *; }
-keep class com.singboxtv.app.model.** { *; }
-keep class com.singboxtv.app.ui.** { *; }

# Keep sing-box binary extraction
-keep class com.singboxtv.app.service.SingBoxRunner { *; }

# Prevent optimization of native library loading
-keep class java.lang.System { *; }
-keep class java.lang.Runtime { *; }

# Keep reflection for ParcelFileDescriptor
-keep class android.os.ParcelFileDescriptor { *; }
-keep class android.net.VpnService { *; }