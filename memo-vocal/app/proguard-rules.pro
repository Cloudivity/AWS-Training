# Règles R8 de Mémo vocal.
# Le SDK Anthropic, kotlinx.serialization et AndroidX fournissent leurs propres règles.

# On réduit le code sans renommer : messages d'erreur et traces restent lisibles,
# et les bibliothèques à réflexion (Jackson, JNA) fonctionnent comme en débogage.
-dontobfuscate

# Vosk passe par JNA, qui accède par réflexion aux classes et à leurs champs.
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-keep class org.vosk.** { *; }

# Classes optionnelles référencées par des dépendances mais absentes sur Android.
-dontwarn java.awt.**
-dontwarn javax.annotation.**
-dontwarn org.slf4j.**
-dontwarn com.google.auto.value.**

# Télémétrie interne du SDK Anthropic : R8 casse sinon une référence de méthode
# d'OpenTelemetry (constaté lors de la vérification du code réduit).
-keep class io.opentelemetry.** { *; }
