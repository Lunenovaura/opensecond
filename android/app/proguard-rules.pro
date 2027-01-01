# OpenSecond : règles de réduction du code (R8).
# Notre propre code est petit : on le garde entier pour éviter toute surprise
# (widgets, activités déclarées, lecture des réglages…). R8 allège surtout les bibliothèques.
-keep class app.opensecond.** { *; }

# OkHttp : dépendances facultatives absentes sur Android
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**

# Garde les numéros de ligne dans les rapports d'erreur
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
