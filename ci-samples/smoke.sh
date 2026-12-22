#!/bin/bash
# Instala el APK, abre la app y un documento de cada tipo en modo claro y oscuro; falla si la app se cierra.
set -x
# $1 = "completo" (Android moderno: claro, oscuro, horizontal y tablet) o "rapido" (Android antiguo)
MODO=${1:-completo}
PKG=com.docufusion
DIR=/data/data/$PKG/files/muestras
mkdir -p shots
# 1) El APK que se publica debe instalarse y abrir sin cerrarse
adb install -r Docums.apk || { echo "El APK publicado no se instala"; exit 1; }
adb shell am start -W -n $PKG/.app.MainActivity
sleep 6
adb shell "pidof $PKG || ps -A | grep $PKG || ps | grep $PKG" || { echo "El APK publicado se cierra al abrirlo"; adb logcat -d | grep -A20 "FATAL EXCEPTION"; exit 1; }
adb shell am force-stop $PKG
# 2) Para las pruebas se usa la versión de depuración (permite copiar muestras con run-as)
adb install -r -d Docums-debug.apk
adb shell run-as $PKG mkdir -p files/muestras
for f in ci-samples/*.docx ci-samples/*.pptx ci-samples/*.xlsx ci-samples/*.pdf ci-samples/*.od? ci-samples/*.csv ci-samples/*.txt ci-samples/*.rtf ci-samples/*.doc ci-samples/*.xls ci-samples/*.ppt; do
  [ -f "$f" ] || continue
  b=$(basename "$f")
  adb push "$f" /data/local/tmp/"$b"
  adb shell chmod 644 /data/local/tmp/"$b"
  adb shell run-as $PKG cp /data/local/tmp/"$b" files/muestras/"$b"
done
# Documentos "del teléfono" en Descargas, y acceso a todos los archivos concedido
for f in ci-samples/A.docx ci-samples/Informe.pdf ci-samples/P.pptx ci-samples/F.xlsx; do adb push "$f" /sdcard/Download/; done
adb shell appops set --uid $PKG MANAGE_EXTERNAL_STORAGE allow || adb shell appops set $PKG MANAGE_EXTERNAL_STORAGE allow || true
adb shell pm grant $PKG android.permission.READ_EXTERNAL_STORAGE || true
adb shell pm grant $PKG android.permission.WRITE_EXTERNAL_STORAGE || true
SIZE=$(adb shell wm size | grep -o '[0-9]*x[0-9]*' | tail -1); W=${SIZE%x*}; H=${SIZE#*x}
DENS=$(adb shell wm density | grep -o '[0-9]*' | tail -1)
dp() { echo $(( $1 * DENS / 160 )); }
TAB_Y=$(( H - $(dp 64) ))
shot() { adb exec-out screencap -p > "shots/$1.png"; }
# Toca el elemento que muestra ese texto (busca su posición en el árbol de accesibilidad)
tap_text() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  B=$(adb shell cat /sdcard/ui.xml | grep -o "text=\"$1\"[^>]*bounds=\"\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]\"" | head -1 | grep -o '\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]')
  [ -z "$B" ] && { echo "no encontrado: $1"; return 0; }
  set -- $(echo $B | tr '[],' '   ')
  adb shell input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 ))
}
# Mantiene pulsado el elemento que muestra ese texto
# Como tap_text, pero el último elemento con ese texto (p. ej. el de un menú abierto encima)
tap_last() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  B=$(adb shell cat /sdcard/ui.xml | grep -o "text=\"$1\"[^>]*bounds=\"\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]\"" | tail -1 | grep -o '\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]')
  [ -z "$B" ] && { echo "no encontrado: $1"; return 0; }
  set -- $(echo $B | tr '[],' '   ')
  adb shell input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 ))
}
long_text() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  B=$(adb shell cat /sdcard/ui.xml | grep -o "text=\"$1\"[^>]*bounds=\"\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]\"" | head -1 | grep -o '\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]')
  [ -z "$B" ] && { echo "no encontrado: $1"; return 1; }
  set -- $(echo $B | tr '[],' '   ')
  X=$(( ($1 + $3) / 2 )); Y=$(( ($2 + $4) / 2 ))
  adb shell input swipe $X $Y $X $Y 900
}
# Límites (x1 y1 x2 y2) del elemento con esa descripción
bounds_desc() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  adb shell cat /sdcard/ui.xml | grep -o "content-desc=\"$1\"[^>]*bounds=\"\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]\"" | head -1 | grep -o '\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]' | tr '[],' '   '
}
tap_desc() {
  local A1 B1 A2 B2
  read -r A1 B1 A2 B2 <<< "$(bounds_desc "$1")"
  [ -z "$A1" ] && { echo "no encontrado: $1"; return 0; }
  adb shell input tap $(( (A1 + A2) / 2 )) $(( (B1 + B2) / 2 ))
}
# Toca un botón de la cinta; si está fuera de la pantalla, desplaza la cinta hacia la izquierda y lo vuelve a buscar
ribbon_tap() {
  local A1 B1 A2 B2 k
  for k in $(seq 1 24); do
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
    read -r A1 B1 A2 B2 <<< "$(adb shell cat /sdcard/ui.xml | grep -o "text=\"$1\"[^>]*bounds=\"\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]\"" | head -1 | grep -o '\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]' | tr '[],' '   ')"
    if [ -n "$A1" ] && [ "$A2" -le "$W" ] && [ "$A2" -gt "$A1" ]; then adb shell input tap $(( (A1 + A2) / 2 )) $(( (B1 + B2) / 2 )); return 0; fi
    # La cinta está encima de la barra de navegación: se desliza a la altura del botón (o del texto "Negrita")
    local Y=$B1
    if [ -z "$Y" ]; then
      # Fila de botones: justo debajo de las pestañas (fila de "Herramientas")
      local T; T=$(adb shell cat /sdcard/ui.xml | grep -o "text=\"Herramientas\"[^>]*bounds=\"\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]\"" | head -1 | grep -o '\]\[[0-9]*,[0-9]*\]' | grep -o ',[0-9]*' | tr -d ,)
      Y=$(( ${T:-$(( H - $(dp 90) ))} + $(dp 30) ))
    fi
    # Si la app ya no está abierta no hay nada que buscar
    adb shell cat /sdcard/ui.xml | grep -q "package=\"$PKG" || { echo "la app no está a la vista: $1"; return 0; }
    # Primero hacia el final de la cinta; si no aparece, de vuelta hacia el principio
    if [ $k -le 12 ]; then adb shell input swipe $(( W * 85 / 100 )) $Y $(( W * 15 / 100 )) $Y 300
    else adb shell input swipe $(( W * 15 / 100 )) $Y $(( W * 85 / 100 )) $Y 300; fi
    sleep 1
  done
  echo "no encontrado en la cinta: $1"
}
open_doc() {
  adb shell am start -W -a android.intent.action.VIEW -n $PKG/.app.MainActivity -d "file://$DIR/$2" -t "$3"
  sleep 9; shot "$1"; adb shell input keyevent 4; sleep 2
}
run_pass() {  # $1 = prefijo
  adb shell am force-stop $PKG
  adb shell am start -W -n $PKG/.app.MainActivity; sleep 7
  shot "${1}0_inicio"
  open_doc "${1}1_word" A.docx application/vnd.openxmlformats-officedocument.wordprocessingml.document
  open_doc "${1}2_word_b" Anexo.docx application/vnd.openxmlformats-officedocument.wordprocessingml.document
  # PDF: se abre en el editor; tocar el título abre el cuadro para cambiar su texto
  adb shell am start -W -a android.intent.action.VIEW -n $PKG/.app.MainActivity -d "file://$DIR/Informe.pdf" -t application/pdf
  sleep 9; shot "${1}3_pdf"
  # Escritura directa: tocar el texto y escribir encima, sin cuadros
  adb shell input tap $(( W * 30 / 100 )) $(( H * 39 / 100 )); sleep 3; shot "${1}3b_pdf_editar_linea"
  adb shell input keyevent 123; adb shell input text "%sEDITADO%sDIRECTO"; sleep 2; shot "${1}3c_pdf_escribiendo"
  adb shell input tap $(( W * 60 / 100 )) $(( H * 62 / 100 )); sleep 3; shot "${1}3d_pdf_escrito"
  adb shell input keyevent 4; sleep 1; adb shell input keyevent 4; sleep 2; tap_text "Salir sin guardar"; sleep 2
  # Menú ⋮ del PDF
  adb shell am start -W -a android.intent.action.VIEW -n $PKG/.app.MainActivity -d "file://$DIR/Informe.pdf" -t application/pdf
  sleep 9
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  B=$(adb shell cat /sdcard/ui.xml | grep -o 'content-desc="Más"[^>]*bounds="\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]"' | grep -o '\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]' | head -1)
  if [ -n "$B" ]; then read -r X1 Y1 X2 Y2 <<< "$(echo $B | tr '[],' '   ')"; adb shell input tap $(( (X1 + X2) / 2 )) $(( (Y1 + Y2) / 2 )); fi
  sleep 2; shot "${1}3e_pdf_menu"
  tap_text "Buscar texto"; sleep 2; adb shell input text "Documento"; sleep 1; tap_text "Buscar"; sleep 4; shot "${1}3f_pdf_buscar"
  tap_text "Cerrar"; sleep 2; shot "${1}3g_pdf_marcado"
  adb shell input keyevent 4; sleep 2
  open_doc "${1}4_pptx" P.pptx application/vnd.openxmlformats-officedocument.presentationml.presentation
  open_doc "${1}5_xlsx" F.xlsx application/vnd.openxmlformats-officedocument.spreadsheetml.sheet
  # Botón Herramientas: PowerPoint (animaciones) y Excel (gráfico)
  adb shell am start -W -a android.intent.action.VIEW -n $PKG/.app.MainActivity -d "file://$DIR/P.pptx" -t application/vnd.openxmlformats-officedocument.presentationml.presentation
  sleep 8; tap_text "Herramientas"; sleep 3; shot "${1}4b_pptx_herramientas"
  tap_text "Añadir animación"; sleep 3; shot "${1}4c_pptx_animacion"
  adb shell am force-stop $PKG
  adb shell am start -W -a android.intent.action.VIEW -n $PKG/.app.MainActivity -d "file://$DIR/F.xlsx" -t application/vnd.openxmlformats-officedocument.spreadsheetml.sheet
  sleep 8; tap_text "Herramientas"; sleep 3; shot "${1}5b_xlsx_herramientas"
  adb shell input keyevent 4; sleep 2; tap_text "Insertar"; sleep 1; ribbon_tap "Gráfico"; sleep 3; shot "${1}5c_xlsx_grafico"
  tap_last "Insertar"; sleep 4; shot "${1}5d_xlsx_con_grafico"
  adb shell am force-stop $PKG
  adb shell am start -W -n $PKG/.app.MainActivity; sleep 5; shot "${1}6_lista"
  adb shell input tap $(( W * 7 / 8 )) $TAB_Y; sleep 3; shot "${1}7_herramientas"
  adb shell input tap $(( W * 5 / 8 )) $TAB_Y; sleep 3; shot "${1}8_unir"
  adb shell input tap $(( W * 3 / 8 )) $TAB_Y; sleep 6; shot "${1}9_telefono"
  # Abre el primer documento de la lista del teléfono
  adb shell input tap $(( W / 2 )) $(dp 250); sleep 9; shot "${1}9b_desde_telefono"
  adb shell input keyevent 4; sleep 2
  adb shell input tap $(( W / 8 )) $TAB_Y; sleep 2
}
# Escribe: páginas, pestañas arriba, encabezado y pie; y un PDF abierto como Escribe
new_features() {
  adb shell am force-stop $PKG
  adb shell am start -W -a android.intent.action.VIEW -n $PKG/.app.MainActivity -d "file://$DIR/A.docx" -t application/vnd.openxmlformats-officedocument.wordprocessingml.document
  sleep 9
  tap_text "Diseño"; sleep 2; shot "${1}n1_escribe_diseno"
  tap_text "Encabezado y pie"; sleep 3; shot "${1}n2_encabezado_dialogo"
  tap_text "Página 1 de 3"; sleep 1; tap_text "Aplicar"; sleep 5; shot "${1}n3_escribe_paginas"
  for k in 1 2 3; do adb shell input swipe $(( W / 2 )) $(( H * 70 / 100 )) $(( W / 2 )) $(( H * 25 / 100 )) 250; sleep 1; done
  sleep 2; shot "${1}n4_escribe_salto_de_pagina"
  # Tabla con columnas de distinto ancho y celdas combinadas, como en la hoja impresa
  adb shell am force-stop $PKG
  adb shell am start -W -a android.intent.action.VIEW -n $PKG/.app.MainActivity -d "file://$DIR/Tabla.docx" -t application/vnd.openxmlformats-officedocument.wordprocessingml.document
  sleep 10; shot "${1}n4t_tabla"
  # Documento largo: hojas separadas con sus saltos de página
  adb shell am force-stop $PKG
  adb shell am start -W -a android.intent.action.VIEW -n $PKG/.app.MainActivity -d "file://$DIR/Largo.docx" -t application/vnd.openxmlformats-officedocument.wordprocessingml.document
  sleep 10; shot "${1}n4e_largo_pagina1"
  for k in 1 2 3 4; do adb shell input swipe $(( W / 2 )) $(( H * 75 / 100 )) $(( W / 2 )) $(( H * 20 / 100 )) 250; sleep 1; done
  sleep 2; shot "${1}n4f_largo_salto"
  adb shell am force-stop $PKG
  adb shell am start -W -a android.intent.action.VIEW -n $PKG/.app.MainActivity -d "file://$DIR/A.docx" -t application/vnd.openxmlformats-officedocument.wordprocessingml.document
  sleep 9; tap_text "Diseño"; sleep 2
  # Seleccionar varios párrafos (con la imagen) y copiarlos
  tap_text "Inicio"; sleep 1
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  B=$(adb shell cat /sdcard/ui.xml | grep -o 'content-desc="Seleccionar varios párrafos (con imágenes)"[^>]*bounds="\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]"' | grep -o '\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]' | head -1)
  if [ -n "$B" ]; then read -r X1 Y1 X2 Y2 <<< "$(echo $B | tr '[],' '   ')"; adb shell input tap $(( (X1 + X2) / 2 )) $(( (Y1 + Y2) / 2 )); fi
  sleep 2; adb shell input tap $(( W / 2 )) $(( H * 38 / 100 )); sleep 2; shot "${1}n4g_seleccion"
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  B=$(adb shell cat /sdcard/ui.xml | grep -o 'content-desc="Copiar"[^>]*bounds="\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]"' | grep -o '\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]' | head -1)
  if [ -n "$B" ]; then read -r X1 Y1 X2 Y2 <<< "$(echo $B | tr '[],' '   ')"; adb shell input tap $(( (X1 + X2) / 2 )) $(( (Y1 + Y2) / 2 )); fi
  sleep 2; shot "${1}n4h_copiado"
  tap_text "Diseño"; sleep 2
  # La hoja cambia con el formato y la orientación
  tap_text "Vertical"; sleep 2; tap_text "Horizontal"; sleep 4; shot "${1}n4b_escribe_horizontal"
  tap_text "Carta"; sleep 2; tap_text "Oficio (21,6 × 35,6 cm)"; sleep 4; shot "${1}n4c_escribe_oficio_horizontal"
  tap_text "Horizontal"; sleep 2; tap_text "Vertical"; sleep 4; shot "${1}n4d_escribe_oficio_vertical"
  adb shell input keyevent 4; sleep 2; tap_text "Descartar"; sleep 2
  adb shell am force-stop $PKG
  adb shell am start -W -a android.intent.action.VIEW -n $PKG/.app.MainActivity -d "file://$DIR/Informe.pdf" -t application/pdf
  sleep 9; tap_text "Como Escribe"; sleep 12; shot "${1}n5_pdf_como_escribe"
  tap_text "Aceptar"; sleep 2; shot "${1}n6_pdf_como_escribe_b"
  adb shell input swipe $(( W / 2 )) $(( H * 70 / 100 )) $(( W / 2 )) $(( H * 25 / 100 )) 250; sleep 2; shot "${1}n7_pdf_como_escribe_c"
  adb shell input keyevent 4; sleep 2; tap_text "Descartar"; sleep 2
  # PDF: tocar una imagen la selecciona con controladores (mover, escalar, girar) en lugar de abrir un texto
  adb shell am force-stop $PKG
  adb shell am start -W -a android.intent.action.VIEW -n $PKG/.app.MainActivity -d "file://$DIR/Imagen.pdf" -t application/pdf
  sleep 10
  read -r X1 Y1 X2 Y2 <<< "$(bounds_desc "Página 1")"
  if [ -n "$X1" ]; then
    PW=$(( X2 - X1 )); PH=$(( PW * 842 / 595 ))   # la página puede salir recortada por abajo
    px() { echo $(( X1 + PW * $1 / 1000 )); }; py() { echo $(( Y1 + PH * $1 / 1000 )); }
    adb shell input tap $(px 500) $(py 380); sleep 3; shot "${1}i1_pdf_imagen_seleccionada"
    adb shell input swipe $(px 899) $(py 570) $(px 760) $(py 480) 700; sleep 2; shot "${1}i2_pdf_imagen_escalada"
    adb shell input swipe $(px 430) $(py 330) $(px 480) $(py 520) 700; sleep 2; shot "${1}i3_pdf_imagen_movida"
    tap_desc "Girar 90°"; sleep 2; shot "${1}i4_pdf_imagen_girada"
    tap_desc "Listo"; sleep 2; shot "${1}i5_pdf_imagen_lista"
    adb shell input tap $(px 300) $(py 95); sleep 3; shot "${1}i6_pdf_texto_sobre_imagen"
    tap_desc "Guardar"; sleep 8; shot "${1}i7_pdf_imagen_guardada"
  fi
  # Presenta: diapositivas con tema, degradados, formas, viñetas y tabla (como en PowerPoint)
  adb shell am force-stop $PKG
  adb shell am start -W -a android.intent.action.VIEW -n $PKG/.app.MainActivity -d "file://$DIR/Tema.pptx" -t application/vnd.openxmlformats-officedocument.presentationml.presentation
  sleep 10; shot "${1}p1_tema"
  for k in 2 3 4 5; do adb shell input swipe $(( W / 2 )) $(( H * 75 / 100 )) $(( W / 2 )) $(( H * 45 / 100 )) 400; sleep 3; shot "${1}p${k}_tema"; done
  # Calcula: seleccionar un rango y darle formato; pestañas Datos y Vista
  adb shell am force-stop $PKG
  adb shell am start -W -a android.intent.action.VIEW -n $PKG/.app.MainActivity -d "file://$DIR/X.xlsx" -t application/vnd.openxmlformats-officedocument.spreadsheetml.sheet
  sleep 9; tap_text "Precio"; sleep 1; long_text "Margen"; sleep 2; shot "${1}x1_calcula_rango"
  tap_text "Negrita"; sleep 2; tap_text "Cursiva"; sleep 2
  ribbon_tap "Bordes"; sleep 1; tap_text "Todos los bordes"; sleep 2
  ribbon_tap "Relleno"; sleep 1; tap_desc "Azul pálido"; sleep 3; shot "${1}x2_calcula_formato"
  # Copiar formato (brocha): de "Precio" a "Café"
  # (copia el formato de B1:D1, que sigue seleccionado, y lo aplica a partir de "Té")
  ribbon_tap "Copiar formato"; sleep 2; shot "${1}x2b_calcula_brocha"
  tap_text "Té"; sleep 3; shot "${1}x2c_calcula_formato_copiado"
  tap_text "Datos"; sleep 2; shot "${1}x3_calcula_datos"
  tap_text "Vista"; sleep 2; shot "${1}x4_calcula_vista"
  tap_text "Fórmulas"; sleep 1; tap_text "Insertar función"; sleep 2; adb shell input text "BUSCARX"; sleep 2; shot "${1}x5_calcula_funciones"
  adb shell input keyevent 4; sleep 1; adb shell input keyevent 4; sleep 1
  # Presenta: insertar una forma, darle formato, cambiar el tema y la vista del moderador
  adb shell am force-stop $PKG
  adb shell am start -W -a android.intent.action.VIEW -n $PKG/.app.MainActivity -d "file://$DIR/Tema.pptx" -t application/vnd.openxmlformats-officedocument.presentationml.presentation
  sleep 10; tap_text "Insertar"; sleep 2; tap_text "Formas"; sleep 2; shot "${1}y0_presenta_galeria_formas"; tap_desc "Estrella"; sleep 4; shot "${1}y1_presenta_forma"
  ribbon_tap "Relleno de forma"; sleep 1; tap_desc "Verde"; sleep 3; ribbon_tap "Girar 90°"; sleep 3; shot "${1}y2_presenta_formato"
  # Mover la forma con el dedo y cambiar su tamaño por la esquina
  read -r A1 B1 A2 B2 <<< "$(bounds_desc "Forma seleccionada. Arrástrala para moverla")"
  if [ -n "$A1" ]; then
    CX=$(( (A1 + A2) / 2 )); CY=$(( (B1 + B2) / 2 ))
    adb shell input swipe $CX $CY $(( CX - (A2 - A1) )) $(( CY + (B2 - B1) / 3 )) 900; sleep 4; shot "${1}y2b_presenta_forma_movida"
  else echo "no encontrado: marco de la forma"; fi
  read -r A1 B1 A2 B2 <<< "$(bounds_desc "Cambiar tamaño desde la esquina inferior derecha")"
  if [ -n "$A1" ]; then
    CX=$(( (A1 + A2) / 2 )); CY=$(( (B1 + B2) / 2 ))
    adb shell input swipe $CX $CY $(( CX + $(dp 70) )) $(( CY + $(dp 40) )) 900; sleep 4; shot "${1}y2c_presenta_forma_agrandada"
  else echo "no encontrado: esquina de la forma"; fi
  ribbon_tap "Quitar selección"; sleep 2; tap_text "Diseño"; sleep 2; tap_text "Temas"; sleep 2; tap_desc "Tema Verde"; sleep 4; shot "${1}y3_presenta_tema"
  tap_desc "Presentar desde aquí"; sleep 6; shot "${1}y3b_presentando"
  tap_desc "Vista del moderador"; sleep 4; shot "${1}y4_presenta_moderador"
  tap_desc "Puntero láser"; sleep 1; adb shell input swipe $(( W / 2 )) $(( H / 4 )) $(( W * 2 / 3 )) $(( H / 3 )) 1500 & sleep 1; shot "${1}y5_presenta_laser"; wait
  adb shell input keyevent 4; sleep 2
  # Presenta: escribir directamente sobre la diapositiva, como en Escribe (sin cuadros de diálogo)
  adb shell am force-stop $PKG
  adb shell am start -W -a android.intent.action.VIEW -n $PKG/.app.MainActivity -d "file://$DIR/Prueba_completa.pptx" -t application/vnd.openxmlformats-officedocument.presentationml.presentation
  sleep 10; shot "${1}q0_prueba_completa"
  tap_desc "Texto con varios formatos en una línea"; sleep 2; shot "${1}q1_escribir_en_su_sitio"
  adb shell input keyevent 123; adb shell input text "%sy%smas"; sleep 2; shot "${1}q2_escribiendo"
  adb shell input keyevent 4; sleep 1; adb shell input keyevent 4; sleep 3; shot "${1}q3_escrito"
  # Viñetas: Intro al final crea otro punto con el mismo formato; negrita solo a lo seleccionado
  for k in 1 2 3 4 5; do [ -n "$(bounds_desc "Primer punto con negrita")" ] && break; adb shell input swipe $(( W / 2 )) $(( H * 70 / 100 )) $(( W / 2 )) $(( H * 40 / 100 )) 400; sleep 2; done
  tap_desc "Primer punto con negrita"; sleep 2
  adb shell input keyevent 123; adb shell input keyevent 66; adb shell input text "Quinto%spunto%snuevo"; sleep 1
  for k in 1 2 3 4 5; do adb shell input keycombination 59 21 2>/dev/null || true; done; sleep 1; shot "${1}q4_seleccion"
  ribbon_tap "Negrita"; sleep 3; shot "${1}q5_negrita_a_la_seleccion"
  adb shell input keyevent 4; sleep 1; adb shell input keyevent 4; sleep 3; shot "${1}q6_vinetas"
  # Notas del orador escritas debajo de la diapositiva
  tap_text "Las viñetas aparecen una a una."; sleep 2; adb shell input keyevent 123; adb shell input text "%sRevisado."; sleep 1
  adb shell input keyevent 4; sleep 1; adb shell input keyevent 4; sleep 3; shot "${1}q7_notas"
  # Tabla: se toca una celda y se escribe en ella
  for k in 1 2 3 4 5; do [ -n "$(bounds_desc "Tabla de la diapositiva")" ] && break; adb shell input swipe $(( W / 2 )) $(( H * 70 / 100 )) $(( W / 2 )) $(( H * 40 / 100 )) 400; sleep 2; done
  tap_desc "Tabla de la diapositiva"; sleep 2; adb shell input keyevent 123; adb shell input text "%sOK"; sleep 2; shot "${1}q8_celda"
  adb shell input keyevent 4; sleep 1; adb shell input keyevent 4; sleep 3; shot "${1}q9_tabla"
  # Insertar ArteLetra: se elige el estilo y se escribe encima
  tap_text "Insertar"; sleep 2; ribbon_tap "ArteLetra"; sleep 2; shot "${1}qa_galeria_arteletra"
  tap_desc "Degradado azul"; sleep 3
  adb shell input text "Hola%sDocums"; sleep 2; shot "${1}qb_arteletra_escribiendo"
  adb shell input keyevent 4; sleep 1; adb shell input keyevent 4; sleep 3; shot "${1}qc_arteletra"
  tap_desc "Guardar"; sleep 8; shot "${1}qd_guardado"
  adb shell run-as $PKG cat files/muestras/Prueba_completa.pptx > "shots/${1}editado_en_la_app.pptx" || true
  # Convertir a PDF desde la lista: presentación, hoja de cálculo y documento
  for d in P.pptx F.xlsx A.docx; do
    adb shell am force-stop $PKG
    adb shell am start -W -n $PKG/.app.MainActivity; sleep 6
    for k in 1 2 3 4; do long_text "$d" && break; adb shell input swipe $(( W / 2 )) $(( H * 70 / 100 )) $(( W / 2 )) $(( H * 35 / 100 )) 300; sleep 2; done
    sleep 2; tap_text "Convertir a PDF"; sleep 14
    tap_text "Aceptar"; sleep 2; shot "${1}n8_pdf_de_${d%.*}"
  done
}
# PDF con fondo de color: se cambia el texto que ya está, en su sitio y con su letra (sin barras blancas).
# Se graba en video (shots/demo_pdf_texto.mp4).
pdf_fondo() {
  adb shell am force-stop $PKG
  # Pantalla como la de un teléfono actual para que el video se vea nítido
  adb shell wm size 1080x2160; adb shell wm density 420; sleep 3
  local OW=$W OH=$H; W=1080; H=2160
  adb shell rm -f /sdcard/demo.mp4
  adb shell screenrecord --bit-rate 6000000 --time-limit 120 /sdcard/demo.mp4 &
  REC=$!
  sleep 2
  adb shell am start -W -a android.intent.action.VIEW -n $PKG/.app.MainActivity -d "file://$DIR/Fondo.pdf" -t application/pdf
  sleep 10; shot "${1}f0_pdf_fondo"
  # Posición en la página (en milésimas); se vuelve a medir cada vez porque la página se desplaza con el teclado
  pg() {
    local X1 Y1 X2 Y2
    read -r X1 Y1 X2 Y2 <<< "$(bounds_desc "Página 1")"
    [ -z "$X1" ] && return 1
    local PW=$(( X2 - X1 )); local PH=$(( PW * 842 / 595 ))
    # El borde de arriba de la página está justo debajo del rótulo "Página 1" (la imagen puede salir recortada)
    local L
    L=$(adb shell cat /sdcard/ui.xml | grep -o 'text="Página 1"[^>]*bounds="\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]"' | head -1 | grep -o '\]\[[0-9]*,[0-9]*\]' | grep -o ',[0-9]*' | tr -d ,)
    [ -n "$L" ] && Y1=$(( L + 4 * 420 / 160 ))
    echo "$(( X1 + PW * $1 / 1000 )) $(( Y1 + PH * $2 / 1000 ))"
  }
  ptap() { local P; P=$(pg $1 $2) && adb shell input tap $P; }
  plong() { local P; P=$(pg $1 $2) && adb shell input swipe $P $P 900; }
  if pg 500 500 >/dev/null; then
    # Párrafo "Cupo limitado a veinte personas…": se toca, se selecciona "veinte" y se escribe "treinta"
    ptap 290 247; sleep 4; shot "${1}f1_pdf_fondo_tocado"
    plong 290 247; sleep 3; shot "${1}f1b_pdf_fondo_palabra"
    adb shell input text "treinta"; sleep 3; shot "${1}f2_pdf_fondo_escribiendo"
    # Tocar fuera para terminar; luego el recuadro amarillo: "25" -> "52"
    # (se baja el teclado para que el toque no caiga en él)
    adb shell input keyevent 4; sleep 2; ptap 500 600; sleep 5; shot "${1}f2b_pdf_fondo_listo"
    ptap 300 207; sleep 4
    adb shell input keyevent 123; adb shell input keyevent 67; adb shell input keyevent 67; adb shell input keyevent 67; sleep 1
    adb shell input text "52."; sleep 3; shot "${1}f3_pdf_fondo_recuadro"
    # Tocar fuera: la página se ve ya cambiada de verdad
    adb shell input keyevent 4; sleep 2; ptap 500 600; sleep 5; shot "${1}f4_pdf_fondo_cambiado"
    tap_desc "Guardar"; sleep 8; shot "${1}f5_pdf_fondo_guardado"
  else echo "no encontrada: Página 1 de Fondo.pdf"; fi
  sleep 2
  adb shell pkill -INT screenrecord; sleep 3; kill $REC 2>/dev/null
  adb pull /sdcard/demo.mp4 shots/demo_pdf_texto.mp4 || true
  adb shell input keyevent 4; sleep 1; adb shell input keyevent 4; sleep 2; tap_text "Salir sin guardar"; sleep 2
  adb shell wm size reset; adb shell wm density reset; W=$OW; H=$OH; sleep 3
}
# Recorrido por el diseño nuevo y las herramientas (escanear, leer texto, comprimir, convertir, plantillas),
# como lo haría alguien que abre la app por primera vez. En alta resolución y grabado en video.
tools_tour() {
  adb shell am force-stop $PKG
  adb shell wm size 1080x2160; adb shell wm density 420; sleep 3
  local OW=$W OH=$H OD=$DENS OT=$TAB_Y; W=1080; H=2160; DENS=420; TAB_Y=$(( H - $(dp 64) ))
  up() { adb shell input swipe $(( W / 2 )) $(( H * 72 / 100 )) $(( W / 2 )) $(( H * 30 / 100 )) 450; sleep 2; }
  front() { adb shell am start -W -n $PKG/.app.MainActivity >/dev/null; sleep 2; }
  down() { adb shell input swipe $(( W / 2 )) $(( H * 30 / 100 )) $(( W / 2 )) $(( H * 80 / 100 )) 300; sleep 1; }
  adb push ci-samples/hoja.jpg /sdcard/Download/hoja.jpg
  adb shell content call --method scan_volume --uri content://media --arg external_primary >/dev/null 2>&1 || true
  # Fotos.pdf a la lista (y Fondo.pdf el último, para que sea el de "Continuar")
  for f in Fotos.pdf Fondo.pdf; do
    adb shell am start -W -a android.intent.action.VIEW -n $PKG/.app.MainActivity -d "file://$DIR/$f" -t application/pdf; sleep 8
    adb shell input keyevent 4; sleep 2
  done
  adb shell rm -f /sdcard/demo1.mp4 /sdcard/demo2.mp4
  adb shell screenrecord --bit-rate 6000000 --time-limit 175 /sdcard/demo1.mp4 &
  local REC=$!
  sleep 2
  adb shell am start -W -n $PKG/.app.MainActivity; sleep 5; shot "${1}t0_inicio"
  up; shot "${1}t0b_inicio_lista"; down; down
  # Herramientas
  sleep 2; tap_text "Herramientas"; sleep 3; shot "${1}t1_herramientas"
  up; shot "${1}t1b_herramientas"; up; shot "${1}t1c_herramientas"; down; down; down
  # Plantillas
  tap_text "Plantillas"; sleep 3; shot "${1}t2_plantillas"
  up; shot "${1}t2a_plantillas"; down
  tap_desc "Plantilla Currículum"; sleep 2; shot "${1}t2b_plantilla_cv"
  tap_text "Usar plantilla"; sleep 9; shot "${1}t2c_plantilla_abierta"
  adb shell input keyevent 4; sleep 2; tap_text "Descartar"; sleep 2
  front; tap_text "Herramientas"; sleep 2; tap_text "Plantillas"; sleep 3; up
  tap_desc "Plantilla Factura"; sleep 2; tap_text "Usar plantilla"; sleep 9; shot "${1}t2d_plantilla_factura"
  adb shell input keyevent 4; sleep 2; tap_text "Descartar"; sleep 2
  adb shell input keyevent 4; sleep 2
  # Convertir (cada sección vuelve primero a la app y a su pestaña)
  front; tap_text "Herramientas"; sleep 2; tap_text "Convertir"; sleep 3; shot "${1}t3_convertir"
  adb shell input keyevent 4; sleep 2
  # Comprimir Fotos.pdf desde la lista (mantener pulsado)
  front; tap_text "Recientes"; sleep 2
  # Solo los PDF, para que se vean en la pantalla; el menú se abre manteniendo pulsado
  tap_last "PDF 4"; tap_last "PDF 3"; sleep 2
  long_text "Fotos.pdf"; sleep 2; tap_last "Comprimir"; sleep 4; shot "${1}t4_comprimir"
  tap_text "Comprimir"; sleep 15; up; shot "${1}t4b_comprimido"
  adb shell input keyevent 4; sleep 2
  adb shell pkill -INT screenrecord; sleep 3; kill $REC 2>/dev/null
  adb shell screenrecord --bit-rate 6000000 --time-limit 175 /sdcard/demo2.mp4 &
  REC=$!
  sleep 2
  # Leer el texto de Informe.pdf
  front; tap_text "Recientes"; sleep 2; tap_last "PDF 4"; tap_last "PDF 3"; sleep 2
  long_text "Informe.pdf"; sleep 2; tap_last "Leer el texto"; sleep 14; shot "${1}t5_leer_texto"
  up; shot "${1}t5b_texto"
  tap_text " PDF buscable"; sleep 8; up; shot "${1}t5c_pdf_buscable"
  adb shell input keyevent 4; sleep 2
  # Escanear una foto de la galería
  front; tap_text "Herramientas"; sleep 2
  tap_text "Escanear documento"; sleep 3; shot "${1}t6_escanear"
  tap_text "Elegir fotos de la galería"; sleep 5; shot "${1}t6a_selector"
  # Selector de fotos de Android 14 (sin nombres): la primera foto y "Añadir"
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  if adb shell cat /sdcard/ui.xml | grep -q 'text="hoja.jpg"'; then tap_text "hoja.jpg"
  else
    adb shell input tap $(( W * 16 / 100 )) $(( H * 39 / 100 )); sleep 2
    tap_last "Add (1)"; tap_last "Add"; tap_last "Done"
  fi
  sleep 6; shot "${1}t6b_pagina"
  tap_desc "Página 1"; sleep 4; shot "${1}t6c_recortar"
  tap_text "Blanco y negro"; sleep 2; shot "${1}t6d_filtro"
  tap_text "Listo"; sleep 5
  tap_text "Crear PDF"; sleep 20; up; shot "${1}t6e_pdf_creado"
  tap_text "Abrir"; sleep 8; shot "${1}t6f_pdf_abierto"
  adb shell input keyevent 4; sleep 2; adb shell input keyevent 4; sleep 2
  adb shell pkill -INT screenrecord; sleep 3; kill $REC 2>/dev/null
  adb pull /sdcard/demo1.mp4 shots/demo_herramientas_1.mp4 || true
  adb pull /sdcard/demo2.mp4 shots/demo_herramientas_2.mp4 || true
  adb shell wm size reset; adb shell wm density reset; W=$OW; H=$OH; DENS=$OD; TAB_Y=$OT; sleep 3
}
# Unir Word con PDF: se eligen A.docx e Informe.pdf de Descargas con el selector de Android
merge_mixed() {
  adb shell content call --method scan_volume --uri content://media --arg external_primary >/dev/null 2>&1 || true
  adb shell am force-stop $PKG
  adb shell am start -W -n $PKG/.app.MainActivity; sleep 6
  adb shell input tap $(( W * 5 / 8 )) $TAB_Y; sleep 3
  tap_text " Añadir archivos"; sleep 5; shot "${1}m0_selector"
  [ -z "$(bounds_desc "Informe.pdf")$(adb shell cat /sdcard/ui.xml | grep -o 'text="Informe.pdf"')" ] && { tap_desc "Show roots"; sleep 2; tap_text "Downloads"; sleep 4; }
  long_text "A.docx"; sleep 2; tap_text "Informe.pdf"; sleep 2; shot "${1}m1_seleccion"
  tap_text "Select"; sleep 8; shot "${1}m2_lista_word_y_pdf"
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  if adb shell cat /sdcard/ui.xml | grep -q 'text="Unir 2"'; then tap_text "Unir 2"
  else adb shell input tap $(( W * 78 / 100 )) $(( H * 80 / 100 )); fi
  sleep 25
  adb shell input swipe $(( W / 2 )) $(( H * 70 / 100 )) $(( W / 2 )) $(( H * 25 / 100 )) 300; sleep 2; shot "${1}m3_unido_en_pdf"
  tap_text "Organizar páginas"; sleep 8; shot "${1}m4_paginas_del_unido"
  adb shell input keyevent 4; sleep 2
}
# Novedades: PDF en columnas y herramientas profesionales de Calcula y Presenta, como un usuario nuevo
pro_tools() {
  local OW=$W OH=$H OD=$DENS OT=$TAB_Y
  adb shell am force-stop $PKG; adb shell wm size 1080x2160; adb shell wm density 420; sleep 3
  W=1080; H=2160; DENS=420; TAB_Y=$(( H - $(dp 64) ))
  adb shell rm -f /sdcard/pro1.mp4 /sdcard/pro2.mp4 /sdcard/pro3.mp4
  abrir() { adb shell am start -W -a android.intent.action.VIEW -n $PKG/.app.MainActivity -d "file://$DIR/$1" -t "$2" >/dev/null; sleep 8; }
  grabar() { adb shell screenrecord --bit-rate 5000000 --time-limit 178 /sdcard/$1.mp4 & REC=$!; sleep 1; }
  parar() { adb shell pkill -INT screenrecord; sleep 3; kill $REC 2>/dev/null; adb pull /sdcard/$1.mp4 shots/${1}.mp4 || true; }
  # PDF de tres columnas: cambiar un párrafo sin que invada la columna de al lado
  grabar pro1
  abrir Triptico.pdf application/pdf; shot "${1}t1_triptico"
  read -r A1 B1 A2 B2 <<< "$(bounds_desc "Página 1")"
  [ -z "$A1" ] && { A1=$(dp 12); A2=$(( W - $(dp 12) )); B1=$(( H * 20 / 100 )); B2=$(( B1 + (A2 - A1) * 612 / 792 )); }
  tx() { echo $(( A1 + (A2 - A1) * $1 / 1000 )); }; ty() { echo $(( B1 + (B2 - B1) * $1 / 1000 )); }
  adb shell input tap $(tx ${TRI_X:-157}) $(ty ${TRI_Y:-300}); sleep 3; shot "${1}t2_triptico_tocado"
  adb shell input keyevent 123; adb shell input text "%sy%stambien%scon%smucho%scarino"; sleep 3; shot "${1}t3_triptico_escrito"
  adb shell input keyevent 4; sleep 2; adb shell input tap $(( W / 2 )) $(( H * 88 / 100 )); sleep 3; shot "${1}t4_triptico_listo"
  parar pro1
  adb shell am force-stop $PKG
  # Calcula
  grabar pro2
  abrir Ventas.xlsx application/vnd.openxmlformats-officedocument.spreadsheetml.sheet
  tap_text "Zona"; sleep 1; tap_text "Insertar"; sleep 1; tap_text "Tabla dinámica"; sleep 3; shot "${1}u1_dinamica_cuadro"
  tap_text "Crear"; sleep 5; shot "${1}u2_dinamica"
  tap_text "Ventas"; sleep 3; tap_text "Zona"; sleep 1
  ribbon_tap "Minigráficos"; sleep 3; tap_last "Insertar"; sleep 4
  tap_text "Inicio"; sleep 1; ribbon_tap "Dar formato como tabla"; sleep 3; tap_text "Añadir fila de totales"; sleep 1; shot "${1}u3_tabla_cuadro"; tap_text "Aplicar"; sleep 4; shot "${1}u4_tabla_y_minigraficos"
  tap_text "Enero"; sleep 1; long_text "Total"; sleep 3; shot "${1}u5_barra_de_estado"
  tap_desc "Deshacer"; sleep 3; shot "${1}u6_deshacer"
  tap_text "Datos"; sleep 1; ribbon_tap "Subtotales"; sleep 3; shot "${1}u7_subtotales_cuadro"; tap_text "Añadir"; sleep 4; shot "${1}u8_subtotales"
  tap_text "Café"; sleep 1; ribbon_tap "Buscar objetivo"; sleep 2; shot "${1}u9_buscar_objetivo"; tap_text "Cancelar"; sleep 1
  tap_text "Revisar"; sleep 1; ribbon_tap "Nota"; sleep 2; tap_text "Escribe la nota"; adb shell input text "Revisar%sprecio"; sleep 1; tap_text "Guardar"; sleep 3; shot "${1}ua_nota"
  parar pro2
  adb shell am force-stop $PKG
  # Presenta
  grabar pro3
  abrir P.pptx application/vnd.openxmlformats-officedocument.presentationml.presentation
  tap_text "Nueva diapositiva"; sleep 1; tap_text "Solo el título"; sleep 4
  tap_text "Insertar"; sleep 1; ribbon_tap "Diagrama"; sleep 3; tap_text "Ciclo"; sleep 1; shot "${1}v1_diagrama_cuadro"; tap_last "Insertar"; sleep 5; shot "${1}v2_diagrama"
  ribbon_tap "Dibujar"; sleep 3
  adb shell input swipe 300 900 800 1150 700; sleep 1; adb shell input swipe 800 900 300 1150 700; sleep 2; shot "${1}v3_dibujar"; tap_text "Guardar"; sleep 4; shot "${1}v4_dibujado"
  tap_desc "Deshacer"; sleep 3
  tap_text "Inicio"; sleep 1; ribbon_tap "Seleccionar varios"; sleep 2; tap_desc "Planear"; sleep 1; tap_desc "Hacer"; sleep 1; tap_desc "Revisar"; sleep 2; shot "${1}v5_varios"; ribbon_tap "Listo"; sleep 2
  ribbon_tap "Ordenar diapositivas"; sleep 5; shot "${1}v6_ordenar"; tap_desc "Miniatura 1"; sleep 1; tap_desc "Miniatura 2"; sleep 4; shot "${1}v7_ordenada"; tap_desc "Cancelar"; sleep 2
  tap_text "Insertar"; sleep 1; ribbon_tap "Formas"; sleep 2; tap_desc "Elipse"; sleep 4
  ribbon_tap "Efectos y línea"; sleep 3; tap_desc "Degradado Atardecer"; sleep 2; tap_text "Marcada"; sleep 3; shot "${1}v8_efectos"; adb shell input keyevent 4; sleep 2; shot "${1}v9_forma_con_efectos"
  parar pro3
  adb shell am force-stop $PKG; adb shell wm size reset; adb shell wm density reset; sleep 3
  W=$OW; H=$OH; DENS=$OD; TAB_Y=$OT
}
# Formatos que se convierten al abrirlos (OpenDocument, CSV, TXT, RTF y los antiguos .doc/.xls/.ppt)
open_converted() {
  for f in $(adb shell run-as $PKG ls files/muestras | tr -d '\r' | grep -E '\.(odt|ods|odp|csv|txt|rtf|doc|xls|ppt)$'); do
    case "$f" in
      *.odt) t=application/vnd.oasis.opendocument.text;; *.ods) t=application/vnd.oasis.opendocument.spreadsheet;;
      *.odp) t=application/vnd.oasis.opendocument.presentation;; *.csv) t=text/csv;; *.txt) t=text/plain;; *.rtf) t=application/rtf;;
      *.doc) t=application/msword;; *.xls) t=application/vnd.ms-excel;; *.ppt) t=application/vnd.ms-powerpoint;;
    esac
    open_doc "${1}c_${f}" "$f" "$t"
  done
}
adb logcat -c
if [ "$MODO" = "rapido" ]; then
  run_pass "a"
  pro_tools "a"
  new_features "a"
  open_converted "a"
else
  adb shell cmd uimode night no
  pro_tools "1"
  run_pass "1"
  tools_tour "1"
  pdf_fondo "1"
  new_features "1"
  merge_mixed "1"
  open_converted "1"
  adb shell cmd uimode night yes
  sleep 3
  run_pass "2"
  adb shell cmd uimode night no
  # En horizontal
  adb shell settings put system accelerometer_rotation 0
  adb shell settings put system user_rotation 1
  sleep 3
  adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.app.MainActivity; sleep 6; shot "3h_inicio"
  open_doc "3h_escribe" A.docx application/vnd.openxmlformats-officedocument.wordprocessingml.document
  open_doc "3h_presenta" P.pptx application/vnd.openxmlformats-officedocument.presentationml.presentation
  open_doc "3h_tema" Tema.pptx application/vnd.openxmlformats-officedocument.presentationml.presentation
  open_doc "3h_calcula" F.xlsx application/vnd.openxmlformats-officedocument.spreadsheetml.sheet
  adb shell settings put system user_rotation 0
  sleep 2
  # Como una tablet
  adb shell wm size 1600x2560; adb shell wm density 320; sleep 4
  adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.app.MainActivity; sleep 6; shot "4t_inicio"
  open_doc "4t_escribe" A.docx application/vnd.openxmlformats-officedocument.wordprocessingml.document
  open_doc "4t_pdf" Informe.pdf application/pdf
  adb shell wm size reset; adb shell wm density reset
fi
adb logcat -d > shots/logcat.txt
if grep -q "FATAL EXCEPTION" shots/logcat.txt; then
  grep -A 40 "FATAL EXCEPTION" shots/logcat.txt > shots/cierres.txt
  grep -A 30 "FATAL EXCEPTION" shots/logcat.txt
  exit 1
fi
echo "Sin cierres inesperados"
