# DocuFusion: editor y unificador de Word, PDF, PowerPoint y Excel para Android

**Descargar el APK:** en la pestaña [Releases](../../releases/latest) del repositorio, descarga `DocuFusion.apk` desde el móvil e instálalo (Android 8.0 o superior; permite "instalar apps desconocidas"). Cada versión nueva se instala encima de la anterior.

App nativa en **Kotlin + Jetpack Compose**. La pantalla principal funciona como la lista de chats de WhatsApp, pero cada "conversación" es un documento. Cada fila lleva el color de Office según el tipo (Word azul, PDF rojo, PowerPoint naranja, Excel verde) y su icono a la derecha.

## Qué hace

| Área | Funciones |
|---|---|
| **Unir PDF** | Une PDF (y fotos) en uno solo. Las páginas se copian tal cual, así que fuentes incrustadas, imágenes, enlaces y anotaciones se ven idénticas. Crea un marcador por documento y acepta PDF con contraseña. |
| **Unir Word (.docx)** | Une varios .docx **conservando la tipografía y el estilo de cada uno**: fuentes del tema, estilos (los que chocan se renombran, por ejemplo "Título 1 (2)"), listas con su numeración, tablas, imágenes, gráficos, encabezados y pies, notas al pie y finales, márgenes y orientación de página. Opción para usar los estilos del primer documento. |
| **Editor de Word** | Texto enriquecido directamente sobre el .docx: negrita, cursiva, subrayado, tachado, tamaño, color, resaltado y superíndice. También estilos (Normal, Título 1-3 y los del documento), alineación, viñetas y numeración, sangrías, tablas (añadir filas), imágenes, salto de página, buscar y reemplazar, deshacer y rehacer, y contar palabras. Lo que no se edita (encabezados, campos, gráficos…) se guarda intacto. |
| **PowerPoint (.pptx)** | Se abre dentro de la app con el diseño de cada diapositiva (posiciones, tamaños, colores del tema, imágenes y tablas). Puedes **editar los textos** tocando el cuadro, **duplicar, mover y eliminar** diapositivas, ver las notas y presentar a pantalla completa. |
| **Excel (.xlsx)** | Hojas con formato básico (negrita, rellenos, fechas, %). **Toca una celda para editarla** con texto, números o fórmulas (Excel las recalcula al abrir). Se conservan los estilos de la celda. |
| **Precarga** | La lista principal prepara en segundo plano lo principal de cada documento: miniatura (como la foto de un chat), extracto del texto, número de páginas, primeras páginas de los PDF y los Word más recientes ya analizados. Así se abren casi al instante. |
| **Organizar PDF** | Miniaturas; girar, reordenar, duplicar, eliminar y extraer páginas. |
| **Herramientas PDF** | Números de página, marca de agua, firma o sello con imagen, extraer páginas, dividir, proteger con contraseña (AES), quitar contraseña e imágenes a PDF. |
| **Integración** | "Abrir con…" desde el gestor de archivos y "Compartir" varios archivos a la app para unirlos. Guardar donde quieras (incluida la nube), compartir y abrir con otra app. |

## Cómo evita cerrarse con documentos grandes
- Cada archivo se copia a la caché y se procesa desde disco, no en memoria.
- PdfBox trabaja con **archivos temporales** (`MemoryUsageSetting.setupTempFileOnly`) y al unir abre **un PDF cada vez**.
- Al copiar una página no arrastra el árbol completo del PDF original, que es la causa típica de PDF hinchados y de falta de memoria.
- Las imágenes de los .docx se copian del ZIP original al guardar, sin cargarse en RAM.
- Todo el trabajo pesado va en `Dispatchers.IO`, con barra de progreso. Los errores de memoria se capturan y se muestra un aviso. El manifiesto activa `largeHeap`.
- Las miniaturas tienen una caché limitada (LRU) y se generan de una en una.

Prueba de carga del motor de Word: **40 documentos unidos en ~3 s usando menos de 256 MB**.

## Compilación automática
Cada cambio en `main` compila el APK con GitHub Actions, ejecuta las pruebas del motor y prueba la app en un emulador Android. Abre un documento de cada tipo y guarda capturas en la rama `capturas`. La versión se publica en *Releases*.

## Compilar en tu ordenador
1. Abre la carpeta en **Android Studio** (Ladybug o posterior). Descargará Gradle 8.11.1 y las dependencias solo.
2. Ejecuta en un móvil o emulador (Android 8.0 o superior).
3. Pruebas del motor (JVM, sin emulador): `./gradlew :app:testDebugUnitTest`, o clic derecho en `DocxEngineTest` → Run.

Si Android Studio propone actualizar AGP, Kotlin o las versiones de Compose, puedes aceptar.

## Estructura
```
app/src/main/java/com/docufusion/
├── core/docx/        Motor de Word en Kotlin puro (sin Apache POI, ligero y apto para Android)
│   ├── DocxMerger    Unión conservando estilos, temas, listas, relaciones, notas y secciones
│   ├── DocxDocument  Modelo editable (bloques, formato, listas, tablas, imágenes, deshacer)
│   ├── ParagraphText Edición de texto que solo toca los fragmentos modificados
│   ├── StyleResolver Herencia de estilos para pintar el documento en pantalla
│   └── OoxmlPackage, Xml, Theme, BlankDocx
├── core/pdf/PdfTools Unir, organizar, marcas, firmas, contraseñas e imágenes (PdfBox-Android)
└── app/              Interfaz Compose: principal estilo WhatsApp, Unir, Editor, Organizador y Herramientas
```

## Limitaciones conocidas
- PowerPoint: se editan los textos y las diapositivas, no las formas, animaciones ni gráficos. Excel: se editan valores y fórmulas, no el formato ni los gráficos. No se pueden mezclar Word y PDF en una misma unión.
- Los formatos antiguos **.doc / .ppt / .xls** no se admiten: hay que guardarlos antes como .docx.
- En pantalla, las fuentes de Word se aproximan con las de Android (serif, sans o mono). **El archivo guardado conserva la fuente exacta.**
- Al unir Word se quitan los comentarios. Si dos documentos tienen valores por defecto distintos, el texto dentro de tablas con estilos de tabla muy personalizados puede variar ligeramente.
- Al unir PDF, los formularios rellenables se conservan visualmente, pero dejan de ser editables.
