# Gson reflects over these classes (settings JSON + font cache JSON).
-keep class com.fontlens.data.** { *; }
-keepclassmembers class com.fontlens.data.** { <init>(...); }
-keepattributes Signature
-keepattributes *Annotation*
# Gson TypeToken generic signatures
-keep class com.google.gson.reflect.TypeToken { *; }
-keep class * extends com.google.gson.reflect.TypeToken
