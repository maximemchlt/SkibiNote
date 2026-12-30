# PDFBox-Android : l'AAR fournit déjà les règles des SecurityHandler (réflexion).
# Décodeur JPEG 2000 optionnel, absent de l'appli : JPXFilter le teste par Class.forName.
-dontwarn com.gemalto.jp2.**

# BouncyCastle (PDF chiffrés) : le fournisseur enregistre ses algorithmes par noms de classes.
-keep class org.bouncycastle.jce.provider.BouncyCastleProvider { *; }
-keep class org.bouncycastle.jcajce.provider.** { *; }
-dontwarn org.bouncycastle.**

# Room, Compose et kotlinx.serialization fournissent les leurs.

# jlatexmath (l'AAR n'a pas de règles) : macros, formules prédéfinies, couleurs, constantes et alphabets grec et cyrillique
# sont retrouvés par leurs noms (Class.forName, getMethod, getDeclaredMethod, getDeclaredField), souvent lus dans ses XML.
# Ses polices et XML sont dans assets/, que shrinkResources ne touche pas.
-keep class org.scilab.forge.jlatexmath.** { *; }
-keep class ru.noties.jlatexmath.** { *; }
