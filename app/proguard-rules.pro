# Règles ProGuard/R8 du projet FloraPin (NODE-119).
# Minification + shrinking activés en release : on conserve ce que les
# bibliothèques à réflexion (Retrofit, Moshi, Room, MapLibre)
# et nos DTO sérialisés exigent.

# --- Attributs génériques nécessaires à la réflexion / aux génériques ---
-keepattributes Signature, InnerClasses, EnclosingMethod, Exceptions
-keepattributes RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations
-keepattributes AnnotationDefault

# --- Retrofit ---
# Les interfaces d'API sont appelées par réflexion via leurs annotations HTTP.
-keep,allowobfuscation,allowshrinking interface retrofit2.Call
-keep,allowobfuscation,allowshrinking class retrofit2.Response
-keep,allowobfuscation,allowshrinking class kotlin.coroutines.Continuation
-keepclasseswithmembers,allowshrinking interface * {
    @retrofit2.http.* <methods>;
}
# Conserve toutes nos interfaces d'API Retrofit (évite que R8 ne supprime les
# méthodes inutilisées dans une variante comme `preview`, où
# CHECK_FOR_APP_UPDATES=false, puis ne remplace le check-cast par une
# ClassCastException inconditionnelle).
-keep interface com.florapin.app.network.api.** { *; }
-dontwarn retrofit2.**

# --- OkHttp / Okio (rules consumer fournies, on neutralise juste les warnings) ---
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Annotations d'analyse statique référencées par Tink, sans usage à l'exécution.
-dontwarn com.google.errorprone.annotations.CanIgnoreReturnValue
-dontwarn com.google.errorprone.annotations.CheckReturnValue
-dontwarn com.google.errorprone.annotations.Immutable
-dontwarn com.google.errorprone.annotations.RestrictedApi

# --- Moshi (codegen) ---
# Les adaptateurs générés (<Dto>JsonAdapter) sont résolus par nom ; on garde
# donc les classes annotées @JsonClass et leurs adaptateurs (package dto).
-keep @com.squareup.moshi.JsonClass class * { *; }
-keepnames @com.squareup.moshi.JsonClass class *
-keep class com.florapin.app.network.dto.** { *; }
-keepclassmembers class * {
    @com.squareup.moshi.FromJson <methods>;
    @com.squareup.moshi.ToJson <methods>;
}
-dontwarn com.squareup.moshi.**

# --- Room ---
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-keep @androidx.room.Entity class * { *; }
-dontwarn androidx.room.paging.**

# --- MapLibre GL ---
-keep class org.maplibre.android.** { *; }
-keep interface org.maplibre.android.** { *; }
-dontwarn org.maplibre.android.**

# --- Désobfuscation des crashs (Play Console & diagnostic opt-in) ---
# Conserver fichier source + numéros de ligne pour désobfusquer les crashs.
# Le mapping R8 est publié dans Play Console ; ces attributs gardent les
# stacktraces lisibles (également dans les rapports envoyés volontairement).
-keepattributes SourceFile, LineNumberTable
# Ne pas renommer les exceptions custom (lisibilité des rapports).
-keep public class * extends java.lang.Exception

# --- Modèles applicatifs sérialisés / persistés (réflexion Moshi + Room) ---
-keep class com.florapin.app.data.** { *; }

# JNI de ONNX Runtime
-keep class ai.onnxruntime.** { *; }
