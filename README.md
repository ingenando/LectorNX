# LectorNX

Lector PDF para Android 8.0 o posterior. El proyecto usa Kotlin, Jetpack Compose y el SDK de Android 37.2.

## Compilar

Abre esta carpeta en Android Studio y sincroniza Gradle con el SDK de Android 37.2 y un JDK 21. El Gradle Wrapper está incluido.

```sh
./gradlew :app:assembleQa :app:lintQa
```

La variante QA genera el APK sin firmar en `app/build/outputs/apk/qa/`. Su identificador `com.cloudnx.lectorpdf.pruebas` permite instalarla junto a Lector NX. [Descargar el APK firmado](https://github.com/ingenando/LectorNX/raw/e25fd081860e7ec03802bebbc614cf926f6db0c7/Lector-NX-1.2-pruebas.apk). El enlace requiere acceso a este repositorio privado.

La variante `assembleRelease` mantiene el identificador de la app principal. Para actualizar una instalación existente de la app principal, Android requiere la firma original. Las claves se conservan fuera del repositorio.

El estado por bloque y la validación de esta versión están en [HANDOFF.md](HANDOFF.md).
