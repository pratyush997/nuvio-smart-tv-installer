# R8 rules for the release build.

# Keep stack traces readable in bug reports.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# BouncyCastleProvider registers its algorithms by class-name strings and loads them by reflection,
# so R8 can't see they're used. Keep the provider and every algorithm class it can register.
-keep class org.bouncycastle.jce.provider.** { *; }
-keep class org.bouncycastle.jcajce.provider.** { *; }

# Optional BouncyCastle integrations that don't exist on Android.
-dontwarn javax.naming.**
-dontwarn org.bouncycastle.jsse.**
-dontwarn org.bouncycastle.mail.**

# The app shows an exception's class name when it has no message; keep those names readable.
-keepnames class * extends java.lang.Throwable
