# R8 rules for the release build. Room, kotlinx.serialization, OkHttp, WorkManager (it keeps every Worker),
# CameraX and Play services ship their own consumer rules; only what this app does by name goes here.

# Our own @Serializable classes (the app's and :core's): keep their generated serializers, as the library's rules do.
-if @kotlinx.serialization.Serializable class io.github.buildinprogresstech.expenses.**
-keep,includedescriptorclasses class <1>$$serializer { *; }

# Readable crash traces (with the mapping.txt kept by release.yml).
-keepattributes SourceFile,LineNumberTable
