# Revisor de fotos — proyecto Android nativo

App nativa (Kotlin + Jetpack Compose) que:
1. Pide **una sola vez** el permiso de lectura de fotos.
2. Muestra todas las fotos del dispositivo en grupos de 100, con gesto de deslizar
   (izquierda = marcar borrar, derecha = marcar conservar).
3. Al terminar de revisarlas todas, pulsa "Borrar las X fotos marcadas" y Android
   muestra **un único diálogo del sistema** pidiendo confirmación para borrarlas
   todas de golpe (usa `MediaStore.createDeleteRequest`, la única forma que
   permite Android de borrar fotos reales de la galería).

## Cómo generar el .apk

### Opción A — Android Studio (recomendada)
1. Instala [Android Studio](https://developer.android.com/studio) si no lo tienes.
2. Abre esta carpeta (`RevisorFotos/`) como proyecto: *File → Open*.
3. Deja que sincronice Gradle (la primera vez puede tardar unos minutos,
   descarga el SDK y las dependencias).
4. Conecta tu móvil Android por USB con la depuración USB activada, o usa un
   emulador, y pulsa el botón ▶ (Run).
5. Para obtener el `.apk` instalable sin conectar el móvil: menú
   *Build → Build Bundle(s) / APK(s) → Build APK(s)*. El archivo queda en
   `app/build/outputs/apk/debug/app-debug.apk`; pásalo a tu móvil e instálalo
   (puede que tengas que permitir "instalar apps de orígenes desconocidos").

### Opción B — línea de comandos
Con el SDK de Android instalado y la variable `ANDROID_HOME` configurada:
```
cd RevisorFotos
./gradlew assembleDebug
```
El APK se genera en `app/build/outputs/apk/debug/app-debug.apk`.

## Notas
- Funciona en Android 11 (API 30) en adelante. Si necesitas que funcione en
  versiones más antiguas, dímelo y adapto el borrado (en versiones viejas
  se borra foto a foto en vez de con un único diálogo).
- El icono y el nombre se pueden cambiar en `AndroidManifest.xml` y en
  `res/values/strings.xml`.
- Es debug/sin firmar: válido para instalar y probar en tu propio móvil, pero
  para publicarla en Google Play habría que firmarla con una clave de release
  (puedo guiarte en ese paso si llegas a necesitarlo).
