# Docums: editor y unificador de Word, PDF, PowerPoint y Excel para Android

**Descargar el APK:** en la pestaña [Releases](../../releases/latest) del repositorio, descarga `Docums.apk` desde el móvil e instálalo (Android 8.0 o superior; permite "instalar apps desconocidas"). Cada versión nueva se instala encima de la anterior.

App nativa en **Kotlin + Jetpack Compose**. La pantalla principal funciona como la lista de chats de WhatsApp, pero cada "conversación" es un documento. Arriba tiene un saludo, **accesos directos** (Escanear, Abrir, Nuevo, Plantillas, Leer texto y Comprimir) y la tarjeta **Continuar** con el último documento; debajo, los documentos agrupados por día en tarjetas. Cada documento lleva el color de Office según el tipo (Word azul, PDF rojo, PowerPoint naranja, Excel verde). La pestaña **Herramientas** reúne todo por secciones: *Leer y convertir*, *Crear* y *Editar PDF*.

## Qué hace

| Área | Funciones |
|---|---|
| **Escanear** | Fotografía hojas con el escáner de Google (detecta los bordes, endereza y mejora la imagen). Si el teléfono no lo tiene, usa la cámara normal y se recorta cada página arrastrando sus cuatro esquinas. Filtros *Original*, *Mejorada*, *Gris* y *Blanco y negro*, girar, añadir y quitar páginas. Crea un PDF y, si se quiere, **reconoce el texto** para que se pueda buscar y copiar. |
| **Leer texto (OCR)** | Saca el texto de fotos, capturas o PDF escaneados, sin internet (letras latinas). Marca en la página las líneas encontradas; el texto se puede corregir, copiar, compartir, guardar como **documento de Escribe** o convertir el PDF en **PDF buscable** (texto invisible encima, sin cambiar su aspecto). |
| **Comprimir PDF** | Tres niveles (Ligera, Recomendada, Máxima) y opción de fotos en blanco y negro. Reduce las fotos del PDF (el texto, los enlaces y los dibujos no cambian) y muestra el antes y el después. Nunca devuelve un archivo más grande. |
| **Convertir** | PDF a Word, PDF a imágenes JPG (normal o alta calidad; se guardan en la Galería o se comparten), Word/Excel/PowerPoint a PDF, imágenes a PDF y foto a texto. |
| **Plantillas** | Currículum, carta formal, acta de reunión, informe escolar, factura (con IVA y totales que se calculan solos), presupuesto mensual, presentación y proyecto escolar. Se crean como documentos normales con textos de ejemplo entre corchetes. |
| **Unir PDF** | Une PDF (y fotos) en uno solo. Las páginas se copian tal cual, así que fuentes incrustadas, imágenes, enlaces y anotaciones se ven idénticas. Crea un marcador por documento y acepta PDF con contraseña. |
| **Unir Word con PDF** | Mezcla en una sola lista PDF, documentos de Word e imágenes. Los Word se convierten a PDF y todo se une en orden en un único PDF, con un marcador por documento. |
| **Unir Word (.docx)** | Une varios .docx **conservando la tipografía y el estilo de cada uno**: fuentes del tema, estilos (los que chocan se renombran, por ejemplo "Título 1 (2)"), listas con su numeración, tablas, imágenes, gráficos, encabezados y pies, notas al pie y finales, márgenes y orientación de página. Opción para usar los estilos del primer documento. |
| **Editor de Word** | Texto enriquecido directamente sobre el .docx: negrita, cursiva, subrayado, tachado, tamaño, color, resaltado y superíndice. También estilos (Normal, Título 1-3 y los del documento), alineación, viñetas y numeración, sangrías, tablas (añadir filas), imágenes, salto de página, buscar y reemplazar, deshacer y rehacer, y contar palabras. Lo que no se edita (encabezados, campos, gráficos…) se guarda intacto. |
| **PowerPoint (.pptx)** | Se abre dentro de la app con el diseño de cada diapositiva (posiciones, tamaños, colores del tema, imágenes y tablas). Puedes **editar los textos** tocando el cuadro, **duplicar, mover y eliminar** diapositivas, ver las notas y presentar a pantalla completa. **Formas e imágenes:** insertar formas, tablas, gráficos e imágenes; mantener pulsada una forma la selecciona, se **arrastra con el dedo para moverla y por las esquinas para cambiar su tamaño** (con guías para centrarla); también relleno, contorno, girar, traer al frente, duplicar y eliminar. |
| **PowerPoint, avanzado** | Deshacer y rehacer. **Diagramas** (proceso, ciclo, organigrama, pirámide, línea de tiempo, lista, matriz) hechos con formas sueltas; **dibujar con el dedo**; **recortar** imágenes o darles forma; sombra, transparencia, degradado, tipo de línea y flechas; girar a cualquier ángulo y voltear; **selección múltiple** para alinear, distribuir e igualar tamaños; copiar formato; copiar objetos entre diapositivas y presentaciones; desagrupar; filas, columnas y colores de las tablas; imagen de fondo; ordenar en miniaturas; crear diapositivas desde texto; esquema; buscar y reemplazar en todo. |
| **Excel, avanzado** | Deshacer y rehacer. **Tabla dinámica** (se crea con fórmulas en una hoja nueva: se actualiza al cambiar los datos, pero no es el objeto de tabla dinámica de Excel), **subtotales**, estadística, **buscar objetivo**, **minigráficos**, dar formato como tabla, ordenar por varias columnas, validar datos, notas, nombres, pegado especial, limpiar texto, comprobar errores, formatos propios, CSV y barra con suma y promedio de lo seleccionado. Los números siguen la región del teléfono (1,234.50 en México; 1.234,50 en España). |
| **Excel (.xlsx)** | **Toca una celda para editarla** con texto, números o fórmulas. **Formato de celdas** (pestaña *Inicio*): negrita, cursiva, subrayado, tachado, tamaño y color de letra, relleno, bordes, alineación, ajustar texto, combinar, formato de número, decimales, ancho de columna y **Copiar formato** (la brocha: copia el formato de unas celdas y lo aplica donde toques). |
| **Precarga** | La lista principal prepara en segundo plano lo principal de cada documento: miniatura (como la foto de un chat), extracto del texto, número de páginas, primeras páginas de los PDF y los Word más recientes ya analizados. Así se abren casi al instante. |
| **Editar texto del PDF** | Herramienta *Escribir*: tocas un párrafo y cambias el texto que ya está, en su sitio, como en Escribe. No se tapa con blanco: el texto original se quita del propio PDF, así que los fondos de color y los recuadros se conservan, y al terminar la página se ve ya con la letra y el color originales del PDF. El texto puede crecer hasta el margen (o hasta el texto vecino en tablas). |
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
- PowerPoint: el marco para mover y cambiar el tamaño no tiene en cuenta el giro de la forma (una forma girada se mueve igual, pero el marco se dibuja sin girar).
- PDF: mientras se escribe, el texto se ve con una letra del teléfono ajustada al mismo ancho (la mayoría de los PDF no traen su letra en un formato que el teléfono pueda usar); al terminar se ve con la del PDF. Si se escriben letras que la letra del PDF no trae, esa línea usa la letra estándar más parecida.
- Al unir Word con PDF, el Word se convierte a PDF con el mismo motor que "Convertir a PDF": su aspecto puede variar ligeramente respecto a Word en la PC.
- Los formatos antiguos **.doc / .ppt / .xls** se abren convirtiéndolos al formato nuevo.
- En pantalla, las fuentes de Word se aproximan con las de Android (serif, sans o mono). **El archivo guardado conserva la fuente exacta.**
- Al unir Word se quitan los comentarios. Si dos documentos tienen valores por defecto distintos, el texto dentro de tablas con estilos de tabla muy personalizados puede variar ligeramente.
- Al unir PDF, los formularios rellenables se conservan visualmente, pero dejan de ser editables.
