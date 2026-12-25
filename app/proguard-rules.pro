# VLC'nin yerel kodu sınıfları adlarıyla arar.
-keep class org.videolan.libvlc.** { *; }
-dontwarn org.videolan.**
# SMB kitaplığı bazı sınıfları adlarıyla yükler.
-keep class jcifs.** { *; }
-keep class org.bouncycastle.jcajce.provider.** { *; }
-keep class org.bouncycastle.jce.provider.** { *; }
-dontwarn org.slf4j.**
-dontwarn javax.naming.**
-dontwarn javax.security.auth.**
-dontwarn org.ietf.jgss.**
-dontwarn sun.security.**
-dontwarn javax.servlet.**
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**

# CloudStream eklentileri uygulamanın sınıflarını adlarıyla kullanır: adlar değişmez, eklentilerin beklediği kitaplıklar eksiksiz kalır.
-dontobfuscate
-keep class com.lagradost.** { *; }
-keep class com.fasterxml.jackson.** { *; }
-keep class org.jsoup.** { *; }
-keep class org.mozilla.javascript.** { *; }
-keep class me.xdrop.** { *; }
-keep class com.uwetrottmann.** { *; }
-keep class retrofit2.** { *; }
-keep class com.google.gson.** { *; }
-keep class okhttp3.** { *; }
-keep class okio.** { *; }
-keep class kotlin.** { *; }
-keep class kotlinx.coroutines.** { *; }
-keep class androidx.appcompat.app.** { *; }
-keep class androidx.fragment.app.** { *; }
-keep class androidx.core.content.** { *; }
-keepattributes Signature,InnerClasses,EnclosingMethod,Exceptions,*Annotation*,KotlinMetadata
-dontwarn java.beans.**
-dontwarn org.w3c.dom.bootstrap.**
-dontwarn com.google.re2j.**
-dontwarn javax.lang.model.**
-dontwarn javax.annotation.**
-dontwarn org.codehaus.mojo.**
-dontwarn jdk.dynalink.**
-dontwarn javax.script.**
-dontwarn org.jspecify.**
-dontwarn com.google.errorprone.**
# QuickJS'in yerel kodu sınıfları adlarıyla arar.
-keep class com.dokar.quickjs.** { *; }
