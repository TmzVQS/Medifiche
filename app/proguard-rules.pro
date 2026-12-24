# Médifiche : aucune réflexion dans le code de l'appli ; les bibliothèques fournissent leurs règles.
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Tesseract : méthodes appelées par le code natif
-keep class com.googlecode.tesseract.android.** { *; }
-keep class com.googlecode.leptonica.android.** { *; }
# PDFBox : décodeurs d'images facultatifs (JPEG 2000…) absents
-dontwarn com.gemalto.jp2.**
-dontwarn com.tom_roush.**
