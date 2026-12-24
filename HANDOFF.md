# Continuidad de Lector NX

Base restaurada del ZIP verificado de Lector NX 1.1. El lector conserva Jetpack Compose, Material 3 Expressive, PdfRenderer y PDFBox. Los resultados de edición se guardan en copias.

## Auditoría inicial

| Bloque | En la 1.1 | Pendiente de revisión o implementación |
| --- | --- | --- |
| Básico | Selección con manijas, copia, enlaces, búsqueda con contador, apertura externa, avance y zoom persistidos, doble toque, barra rápida e ir a página | Menú de selección completo, regreso tras enlaces internos, compartir PDF para abrir en otro lector y contraseña |
| Comodidad | Miniaturas, marcadores, modo oscuro, pantalla completa, lectura continua o por página y recientes | Doble página en horizontal y favoritos |
| Anotar | Subrayar, tachar, notas, texto libre, AcroForm y copia anotada | Dibujo, borrador, deshacer, rehacer y firma manuscrita |
| Herramientas | Unir, extraer, rotar, PDF a imágenes e imágenes a PDF | Dividir, reordenar, borrar páginas, comprimir, imprimir y OCR |
| Diseño | Tema y componentes existentes de la app | Gestos, respuesta, animación y accesibilidad según la guía solicitada |

El APK de entrega se instala como una app aparte. La validación y el estado de cada bloque se registran a continuación.

## Bloque 1

- La selección conserva sus manijas y abre un menú con Copiar, Seleccionar todo, Subrayar, Buscar y Compartir texto. El menú queda accesible desde las opciones del lector después de mover una manija.
- Los vínculos internos conservan un historial de hasta 30 posiciones del PDF. El botón sobre la página y el botón Atrás restauran la página, el desplazamiento y el zoom anteriores.
- Abrir con ofrece el PDF al selector de lectores de Android mediante FileProvider. Lector NX también recibe PDFs desde Abrir con y Compartir de otras aplicaciones.
- El lector pide la contraseña de un PDF protegido, permite reintentar y usa la contraseña solo durante la apertura. PdfRenderer recibe una copia temporal en el espacio privado de la app. El lector respeta las restricciones de copia, anotaciones, formulario e impresión que informa el PDF.

## Bloque 2

- Ajustes → Lectura permite activar doble página en horizontal. Funciona en lectura continua y por página. Los saltos, el zoom y la posición se conservan al cambiar de orientación.
- La biblioteca permite marcar cada PDF como favorito y filtrar los favoritos. Room migra de la versión 1 a la 2 con una columna adicional para conservar documentos, progreso, formularios, marcadores y anotaciones.
- La variante QA 1.2 usa el identificador `com.cloudnx.lectorpdf.pruebas`. Los APK de comprobación intermedios se reservan para validación y la entrega incluye un solo APK final.

## Bloque 3

- Dibujo y Borrador están en la barra del lector. Los trazos se guardan con coordenadas relativas a la página y se adhieren al PDF al mover o ampliar la vista. El PDF exportado conserva el dibujo como una anotación Ink.
- Deshacer y Rehacer están en las opciones del lector. Agrupan los cambios de cada gesto del borrador y actualizan Room en una transacción cuando el guardado automático está activo.
- Firma manuscrita permite dibujar en un panel, limpiar los trazos y colocarlos en la página. La firma se exporta como anotación Ink. Los campos AcroForm editables y la exportación de copias anotadas siguen disponibles.

## Bloque 4

- Dividir PDF crea archivos con la cantidad de páginas indicada y los guarda en un ZIP. La salida se prepara en un archivo temporal antes de escribir el destino.
- Reordenar páginas muestra miniaturas y permite cambiar su posición con flechas. Conserva los objetos de página para que las referencias internas sigan apuntando a la página movida.
- Borrar páginas genera una copia nueva y requiere conservar al menos una página. La selección admite miniaturas y rangos.
- La configuración Gradle activa la generación de recursos requerida por el nombre separado de la variante QA.
- Comprimir PDF optimiza imágenes opacas grandes y conserva el texto, los recursos vectoriales y la transparencia. Si el resultado no reduce el tamaño, entrega una copia con los mismos bytes del original.
- Imprimir abre el servicio de Android desde Herramientas o el lector. Admite rangos y conserva los cambios del lector cuando el PDF autoriza exportarlos. Los archivos de impresión se preparan en caché.
- Reconocer texto (OCR) usa un modelo latino de ML Kit incluido en el APK. Añade una capa de texto invisible y seleccionable a las páginas elegidas sin texto previo. El escaneo se conserva. Deja intactas las páginas con una capa de texto y mantiene el PDF original.

## Bloque 5

- La guía apple-design se aplicó a la respuesta visual y táctil, los gestos, las transiciones y la accesibilidad. La barra usa una entrada y salida breve, que respeta la preferencia de animaciones de Android. Los vínculos tienen acciones para TalkBack y la búsqueda anuncia el contador. Las manijas conservan el punto de agarre y amplían su área táctil. El doble toque centra el zoom horizontal en el punto tocado y el texto libre sigue el desplazamiento del dedo.
- Referencia https://www.ui-skills.com/skills/emilkowalski/apple-design
- Se publicó el esquema de Room v2 junto al esquema v1 para comprobar la migración de favoritos y documentar el formato persistido.

## Pruebas sin emulador

- En JVM se ejecutó la lógica PDFBox del proyecto con archivos de prueba. En el PDF de 1 500 páginas se comprobó el índice, los vínculos internos y web, la búsqueda y la extracción de texto con coordenadas. También se abrieron un PDF de 43 MB y un escaneo sin capa de texto.
- El PDF con contraseña rechazó una clave incorrecta, aceptó la correcta y conservó sus restricciones de copia y anotación. Tras preparar la copia temporal de lectura, el original seguía cifrado.
- La división del PDF grande produjo cuatro partes de 400, 400, 400 y 300 páginas. La inversión de páginas conservó el vínculo interno comprobado. El borrado dio una copia de 1 497 páginas y dejó el original en 1 500.
- Se exportaron subrayado, tachado, nota, dibujo y firma manuscrita. PyMuPDF reconoció las cinco anotaciones y renderizó la página anotada. SQLite conservó una fila con datos de progreso al aplicar la migración de favoritos. En un AcroForm se exportaron un campo de texto y una casilla y se comprobó que el original conservaba sus valores.
- En el host, Tesseract reconoció las dos líneas de la imagen escaneada. Esa prueba valida el archivo de prueba. La inferencia con ML Kit, las vistas y gestos, PdfRenderer, la interacción con formularios, la compresión de imágenes y la impresión quedan pendientes de comprobar en Android. Se respetó la indicación de trabajar sin emulador.

- Se compiló la variante QA con Gradle. Se verificaron el identificador independiente `com.cloudnx.lectorpdf.pruebas`, versión 1.2-pruebas, código 3, Android mínimo 26, alineación de 16 KB y firma v2/v3. La clave de la edición de prueba se conserva fuera de Git.
- Gradle completó `:app:assembleQa :app:lintQa`. Android Lint informó cero errores y 16 advertencias.
- Se publicó un único APK firmado en la rama privada `entrega/v1.2-pruebas`. GitHub devolvió HTTP 401 al cargarlo en Releases. La entrega de APK ahora se gestiona mediante GitHub Actions y Releases.
- La descarga HTTPS desde GitHub devolvió 67 331 621 bytes y coincidió byte por byte con el APK firmado. SHA-256 del APK `5d28feecc2f7856b4502583eea1269f6cca64a782d0be40ab6e77b4b77d66abc`.

## Compilación y publicación automática

El workflow **Android** compila QA en pushes y pull requests hacia `main`. Ejecuta `:app:lintQa` y `:app:testQaUnitTest` y deja el APK QA sin firmar en **Artifacts**. La tarea `:app:test` ejecuta las pruebas unitarias expuestas por Gradle. Si faltan fuentes de prueba, la tarea correspondiente indica `NO-SOURCE`. El tamaño en bytes y MiB aparece en el resumen. QA hereda R8 y la reducción de recursos de Release. [Ejecuciones de Android](https://github.com/ingenando/LectorNX/actions/workflows/android.yml).

Un push de etiqueta `v*` compila la variante Release, ejecuta `:app:lintRelease` y `:app:test` y firma el APK en un job separado. Ese job verifica la firma, informa el peso firmado y adjunta `Lector-NX.apk` a la GitHub Release de la etiqueta. Al repetir la ejecución, se reemplaza el asset con ese nombre. [Releases](https://github.com/ingenando/LectorNX/releases).

### Secretos de firma

En el repositorio privado, abre **Settings → Secrets and variables → Actions → New repository secret**. Crea estos cuatro **Repository secrets**.

| Nombre exacto | Valor |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | Contenido completo del JKS o PKCS#12 codificado en Base64 |
| `ANDROID_KEYSTORE_PASSWORD` | Contraseña del contenedor de la keystore |
| `ANDROID_KEY_ALIAS` | Alias de la clave de firma dentro de la keystore |
| `ANDROID_KEY_PASSWORD` | Contraseña de la clave. Si coincide con la del contenedor, usa el mismo valor en ambos secretos |

Puedes cargarlos desde una terminal autenticada en GitHub CLI. Cambia la ruta por la de tu keystore local. Las tres últimas llamadas piden el valor de forma interactiva.

```bash
base64 < /ruta/privada/lector-nx.jks | tr -d '\r\n' | gh secret set ANDROID_KEYSTORE_BASE64 --repo ingenando/LectorNX
gh secret set ANDROID_KEYSTORE_PASSWORD --repo ingenando/LectorNX
gh secret set ANDROID_KEY_ALIAS --repo ingenando/LectorNX
gh secret set ANDROID_KEY_PASSWORD --repo ingenando/LectorNX
```

Base64 es una codificación. Mantén la keystore, su representación Base64 y las contraseñas en almacenamiento privado. El job de publicación reconstruye el archivo en el directorio temporal del runner y lo elimina al salir. Para actualizar una instalación existente de la app principal, usa la misma clave de esa instalación. Release usa `com.cloudnx.lectorpdf` y QA usa `com.cloudnx.lectorpdf.pruebas`.

### Publicar una versión

1. Integra en `main` los valores de `versionName` y `versionCode` para la versión.
2. Etiqueta el commit que quieras publicar y sube la etiqueta. Por ejemplo, para la versión 1.3.6:

   ```bash
   git tag v1.3.6
   git push origin refs/tags/v1.3.6
   ```

3. Revisa el job **Firmar y publicar** en Actions. Descarga `Lector-NX.apk` desde los assets de la publicación correspondiente.
