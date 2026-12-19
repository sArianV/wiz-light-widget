# Luces WiZ para Android

App nativa (Kotlin + Jetpack Compose) para controlar focos WiZ por la red local. Es el equivalente
Android de la app de escritorio de la raíz del repo: mismo protocolo UDP, mismos colores y escenas.

## Compilar

Necesita el SDK de Android y JDK 17 o más (sirve el que trae Android Studio).

```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
cd android
.\gradlew.bat :app:assembleDebug
```

El APK queda en `app/build/outputs/apk/debug/app-debug.apk`.

## Publicar una versión

El workflow `.github/workflows/android-release.yml` compila, firma y publica el APK cuando se sube un
tag `android-vX.Y.Z`. Los tags `vX.Y.Z` son de la app de escritorio.

```powershell
git tag android-v1.0.0
git push origin android-v1.0.0
```

El release se crea con `--latest=false` para no pisar el "latest" que usa el actualizador de escritorio.
La app Android busca sus actualizaciones entre los releases con tag `android-v*` y un `.apk` adjunto.

### Clave de firma (una sola vez)

Android solo instala una actualización si el APK está firmado con la **misma clave** que el instalado.
Guardá el `.jks` y las contraseñas en un lugar seguro y con copia: si se pierden, no se pueden publicar
actualizaciones que se instalen sobre las anteriores. Nunca se sube al repo (`*.jks` está en `.gitignore`).

1. Crear la clave (pide contraseñas y datos del certificado):

```powershell
& "C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe" -genkeypair -v -keystore luces-wiz-release.jks -alias luceswiz -keyalg RSA -keysize 2048 -validity 10000
```

2. Cargar los cuatro secretos en el repo de GitHub:

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("luces-wiz-release.jks")) | gh secret set ANDROID_KEYSTORE_BASE64
gh secret set ANDROID_KEYSTORE_PASSWORD
gh secret set ANDROID_KEY_ALIAS
gh secret set ANDROID_KEY_PASSWORD
```

`ANDROID_KEY_ALIAS` es el alias del paso 1 (`luceswiz`). Los dos comandos que piden contraseña la
preguntan por consola, así no queda en el historial.

Si ya instalaste un APK de depuración en el teléfono, desinstalalo antes de instalar el primer release:
tienen firmas distintas y Android no deja pisar uno con el otro.
