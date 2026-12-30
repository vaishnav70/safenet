# SafeNet R8 rules (2.6.0 size optimization).
# No reflection/serialization of app classes (org.json manual parsing),
# so aggressive shrinking is safe. Manifest entry points (activities,
# services, tile, widget, accessibility) are kept by R8 automatically.
# MapLibre JNI: native methods + classes called from C++ must keep names.
-keep class org.maplibre.** { *; }
-keepclasseswithmembernames class * { native <methods>; }
-dontwarn org.maplibre.**
# OkHttp/Okio platform detection.
-dontwarn okhttp3.**
-dontwarn okio.**
-keepattributes Signature, InnerClasses, EnclosingMethod
