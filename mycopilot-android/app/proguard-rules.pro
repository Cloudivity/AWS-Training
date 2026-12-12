# Room, Media3, WebKit et Compose fournissent leurs propres règles consommateur.
-keepattributes *Annotation*

# Traces de plantage lisibles (numéros de ligne) sans exposer les noms de fichiers source.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Les énumérations sont enregistrées par leur nom (base Room, réglages JSON, sauvegardes) : noms stables.
-keepclassmembers enum fr.mycopilot.app.** {
    <fields>;
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
