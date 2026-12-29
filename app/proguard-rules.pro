# ProGuard / R8 rules for DuoShell

# JSch dynamically instantiates cipher, KEX, MAC, and signature implementations via Class.forName
-keep class com.jcraft.jsch.** { *; }

# BouncyCastle JCA provider SPI classes registered/loaded reflectively (allows R8 to strip unused CMS/PQC packages)
-keep class org.bouncycastle.jce.provider.** { *; }
-keep class org.bouncycastle.jcajce.provider.** { *; }
-dontwarn org.bouncycastle.**

# Optional desktop/agent/logging dependencies referenced by mwiede:jsch (unused on Android)
-dontwarn com.sun.jna.**
-dontwarn org.newsclub.net.unix.**
-dontwarn org.apache.logging.log4j.**
-dontwarn org.slf4j.**
-dontwarn javax.naming.**
-dontwarn org.ietf.jgss.**
