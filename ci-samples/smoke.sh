#!/bin/bash
# Instala el APK, abre la app y un documento de cada tipo en modo claro y oscuro; falla si la app se cierra.
set -x
PKG=com.docufusion
DIR=/data/data/$PKG/files/muestras
mkdir -p shots
adb install -r Docums.apk
adb shell run-as $PKG mkdir -p files/muestras
for f in ci-samples/*.docx ci-samples/*.pptx ci-samples/*.xlsx ci-samples/*.pdf; do
  b=$(basename "$f")
  adb push "$f" /data/local/tmp/"$b"
  adb shell chmod 644 /data/local/tmp/"$b"
  adb shell run-as $PKG cp /data/local/tmp/"$b" files/muestras/"$b"
done
# Documentos "del teléfono" en Descargas, y acceso a todos los archivos concedido
for f in ci-samples/A.docx ci-samples/Informe.pdf ci-samples/P.pptx ci-samples/F.xlsx; do adb push "$f" /sdcard/Download/; done
adb shell appops set --uid $PKG MANAGE_EXTERNAL_STORAGE allow || adb shell appops set $PKG MANAGE_EXTERNAL_STORAGE allow
SIZE=$(adb shell wm size | grep -o '[0-9]*x[0-9]*' | tail -1); W=${SIZE%x*}; H=${SIZE#*x}
DENS=$(adb shell wm density | grep -o '[0-9]*' | tail -1)
dp() { echo $(( $1 * DENS / 160 )); }
TAB_Y=$(( H - $(dp 64) ))
shot() { adb exec-out screencap -p > "shots/$1.png"; }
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
  adb shell input tap $(( W * 30 / 100 )) $(( H * 39 / 100 )); sleep 3; shot "${1}3b_pdf_editar_linea"
  adb shell input keyevent 4; sleep 1; adb shell input keyevent 4; sleep 2
  open_doc "${1}4_pptx" P.pptx application/vnd.openxmlformats-officedocument.presentationml.presentation
  open_doc "${1}5_xlsx" F.xlsx application/vnd.openxmlformats-officedocument.spreadsheetml.sheet
  adb shell am start -W -n $PKG/.app.MainActivity; sleep 5; shot "${1}6_lista"
  adb shell input tap $(( W * 7 / 8 )) $TAB_Y; sleep 3; shot "${1}7_herramientas"
  adb shell input tap $(( W * 5 / 8 )) $TAB_Y; sleep 3; shot "${1}8_unir"
  adb shell input tap $(( W * 3 / 8 )) $TAB_Y; sleep 6; shot "${1}9_telefono"
  # Abre el primer documento de la lista del teléfono
  adb shell input tap $(( W / 2 )) $(dp 250); sleep 9; shot "${1}9b_desde_telefono"
  adb shell input keyevent 4; sleep 2
  adb shell input tap $(( W / 8 )) $TAB_Y; sleep 2
}
adb logcat -c
adb shell cmd uimode night no
run_pass "1"
adb shell cmd uimode night yes
sleep 3
run_pass "2"
adb shell cmd uimode night no
adb logcat -d > shots/logcat.txt
if grep -q "FATAL EXCEPTION" shots/logcat.txt; then
  grep -A 30 "FATAL EXCEPTION" shots/logcat.txt
  exit 1
fi
echo "Sin cierres inesperados"
