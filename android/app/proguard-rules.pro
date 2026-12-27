# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** { kotlinx.serialization.KSerializer serializer(...); }
-keep,includedescriptorclasses class dev.sharptalons.obsdirector.**$$serializer { *; }
-keepclassmembers class dev.sharptalons.obsdirector.** { *** Companion; }
-keepclasseswithmembers class dev.sharptalons.obsdirector.** { kotlinx.serialization.KSerializer serializer(...); }

# MediaPipe (subject tracking): its native code and protobuf find classes and fields by name
-keep class com.google.mediapipe.** { *; }
-keepclassmembers class * extends com.google.protobuf.GeneratedMessageLite { <fields>; }
-keep class com.google.common.flogger.** { *; }
-dontwarn com.google.mediapipe.**
-dontwarn com.google.auto.value.**
-dontwarn javax.annotation.**
-dontwarn javax.lang.model.**
