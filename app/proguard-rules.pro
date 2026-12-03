# Preserve source file and line numbers for stack traces
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Application and MainActivity
-keep class com.example.ToonPilotApp { *; }
-keep class com.example.MainActivity { *; }
-keep class com.example.StartupTracker { *; }

# Room Database entities and DAOs
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
-keep class com.example.data.local.** { *; }

# Retrofit & Moshi models
-keepclassmembers class * {
    @com.squareup.moshi.Json <fields>;
}
-keep class com.example.data.network.** { *; }
-keepattributes Signature
-keepattributes *Annotation*

# WorkManager Workers
-keep class * extends androidx.work.Worker
-keep class * extends androidx.work.CoroutineWorker
-keep class com.example.data.worker.** { *; }
