# libVLC usa JNI: sus clases no se pueden renombrar ni eliminar.
-keep class org.videolan.libvlc.** { *; }
-keep class org.videolan.medialibrary.** { *; }
-dontwarn org.videolan.**

# Vosk usa JNA (llamadas nativas por reflexión).
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-keep class org.vosk.** { *; }
-dontwarn java.awt.**
-dontwarn com.sun.jna.**

# yt-dlp (youtubedl-android): al arrancar descomprime Python con commons-compress, que crea clases por reflexión.
# Sin estas reglas, en la versión final fallaba con un error raro ("gc.e") y YouTube no abría ni se actualizaba.
-keep class com.yausername.** { *; }
-keep class org.apache.commons.compress.** { *; }
-dontwarn org.apache.commons.compress.**
-keep class com.fasterxml.jackson.** { *; }
-dontwarn com.fasterxml.jackson.**
-keep class org.apache.commons.io.** { *; }
-dontwarn org.apache.commons.io.**
