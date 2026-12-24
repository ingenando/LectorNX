# LectorNX

Lector PDF para Android 8.0 o posterior. El proyecto usa Kotlin, Jetpack Compose y el SDK de Android 37.2.

## Compilar

Abre esta carpeta en Android Studio y sincroniza Gradle con el SDK de Android 37.2 y un JDK 21. El Gradle Wrapper está incluido.

```sh
./gradlew :app:assembleQa :app:lintQa :app:testQaUnitTest
```

El APK QA sin firmar se genera en `app/build/outputs/apk/qa/`. Usa el identificador `com.cloudnx.lectorpdf.pruebas`.

## GitHub Actions

Los pushes a `main` y los pull requests hacia `main` compilan QA y ejecutan lint y las pruebas unitarias disponibles. El resumen de la ejecución muestra el tamaño del APK y la sección **Artifacts** permite descargarlo. [Ejecuciones de Android](https://github.com/ingenando/LectorNX/actions/workflows/android.yml).

Los pushes de etiquetas `v*` compilan Release con R8 y reducción de recursos y adjuntan el APK firmado a la publicación de la etiqueta. [Releases](https://github.com/ingenando/LectorNX/releases).

La configuración de secretos y los pasos para publicar están en [HANDOFF.md](HANDOFF.md).
