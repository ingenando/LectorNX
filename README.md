# LectorNX

Lector PDF para Android 8.0 o posterior. El proyecto usa Kotlin, Jetpack Compose y el SDK de Android 37.2.

## Compilar

Abre esta carpeta en Android Studio y sincroniza Gradle con el SDK de Android 37.2 y un JDK 21. El Gradle Wrapper está incluido.

```sh
./gradlew :app:assembleRelease
```

El APK sin firmar se genera en `app/build/outputs/apk/release/`. Para actualizar una instalación de Lector NX 1.0, firma la variante Release con el keystore original. El archivo de firma se conserva aparte del proyecto.
