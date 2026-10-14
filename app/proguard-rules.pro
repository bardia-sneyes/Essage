# Keep rules go here once dependencies need them.

# The widget's buttons are created by class name (Glance's own rule keeps the class, but R8 full
# mode can still drop the constructor).
-keep class * implements androidx.glance.appwidget.action.ActionCallback { <init>(); }

# SSH to the user's computer (sshj + Bouncy Castle). Bouncy Castle's provider registers its
# algorithms by class name, and sshj creates some of its pieces by name too, so both are kept whole.
-keep class org.bouncycastle.jcajce.provider.** { *; }
-keep class !org.bouncycastle.jce.provider.X509LDAPCertStoreSpi,org.bouncycastle.jce.provider.** { *; }
-keep class net.schmizz.** { *; }
-keep class com.hierynomus.** { *; }
-dontwarn org.ietf.jgss.**
-dontwarn javax.naming.**
-dontwarn javax.security.auth.login.**
-dontwarn org.slf4j.**
-dontwarn org.bouncycastle.jce.provider.X509LDAPCertStoreSpi
