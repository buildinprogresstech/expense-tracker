# R8 rules for the release build. Room, kotlinx.serialization, OkHttp, WorkManager, CameraX and Play services ship
# their own consumer rules; only what this app does by name or by reflection goes here.

# Backups and Gemini answers are read by kotlinx.serialization: keep the generated serializers of our own classes.
-keepclassmembers class io.github.buildinprogresstech.expenses.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class io.github.buildinprogresstech.expenses.**$$serializer { *; }

# WorkManager makes BackupWorker by class name.
-keep class io.github.buildinprogresstech.expenses.BackupWorker { *; }

# Readable crash traces.
-keepattributes SourceFile,LineNumberTable
