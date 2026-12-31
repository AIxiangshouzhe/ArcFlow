# ProGuard / R8 rules for ArcFlow (声弧)

# Keep kotlinx.serialization generated serializers and @Serializable models
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class com.shishifanyi.classroom.** {
    *** Companion;
}
-keepclasseswithmembers class com.shishifanyi.classroom.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,allowobfuscation,allowshrinking class com.shishifanyi.classroom.translation.MatchedTermRef { *; }
-keep,allowobfuscation,allowshrinking class com.shishifanyi.classroom.translation.ExtractedTermCandidate { *; }

# Keep Room database schema, entities, and DAOs
-keep class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Entity class com.shishifanyi.classroom.data.db.** { *; }
-keep @androidx.room.Dao interface com.shishifanyi.classroom.data.db.** { *; }

# Optional OkHttp / Okio TLS providers
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
