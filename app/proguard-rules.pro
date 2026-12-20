# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Uncomment this to preserve the line number information for
# debugging stack traces.
#-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile

-keep class org.webrtc.** { *; }
-dontwarn org.webrtc.**
-keep class com.google.crypto.tink.** { *; }
-dontwarn com.google.crypto.tink.**

# Firestore reflection-based serialization (toObject / SetOptions)
-keep class com.example.nexa.domain.model.** { *; }
-keepattributes Signature,RuntimeVisibleAnnotations,*Annotation*

# Firebase App Check / reCAPTCHA Enterprise
-keep class com.google.firebase.appcheck.** { *; }
-dontwarn com.google.android.recaptcha.**

