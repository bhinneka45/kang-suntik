# SSHJ / BouncyCastle reflectively load some classes; keep them to avoid
# runtime ClassNotFoundException in release (minified) builds.
-keep class net.schmizz.sshj.** { *; }
-keep class org.bouncycastle.** { *; }
-dontwarn net.schmizz.sshj.**
-dontwarn org.bouncycastle.**
-dontwarn net.i2p.crypto.eddsa.**
