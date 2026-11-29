# Proguard / R8 configuration for Koala PDF Utility

# Keep data models if serialized
-keepclassmembers class * {
    @androidx.compose.runtime.Composable *;
}

# Keep Android PDF renderer types
-keep class android.graphics.pdf.** { *; }

# Optimization rules
-repackageclasses
-allowaccessmodification
