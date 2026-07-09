# Glissanki ProGuard rules
#
# R8/minification is currently OFF (see app/build.gradle.kts, `optimization { enable = false }`) —
# this is a local-first, single-APK, personal-use app with no distribution-size pressure, so the
# report's flagged risk (untested keep rules) is accepted as low-priority (M31, report §5). These
# rules are staged ahead of time — tested-shape, not yet exercised by an actual R8 pass — so that
# whenever minification is turned on, Room and kotlinx.serialization don't silently break.

# Preserve line numbers for debugging crashes.
-keepattributes SourceFile,LineNumberTable

# ── Room (data/db/*: 5 @Entity classes, 4 @Dao interfaces) ──────────────────────────────────────
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class * { *; }
-keep interface * extends androidx.room.Dao

# ── kotlinx.serialization (domain/backup/BackupData.kt: the sole @Serializable surface) ─────────
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.glissanki.domain.backup.**$$serializer { *; }
-keepclassmembers class com.glissanki.domain.backup.** {
    *** Companion;
}
-keepclasseswithmembers class com.glissanki.domain.backup.** {
    kotlinx.serialization.KSerializer serializer(...);
}
