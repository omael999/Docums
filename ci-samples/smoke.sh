#!/bin/bash
# Instala el APK, abre la app y un documento de cada tipo; falla si la app se cierra.
set -x
PKG=com.docufusion
DIR=/data/data/$PKG/files/muestras
mkdir -p shots
adb install -r DocuFusion.apk
# Copia los documentos a la carpeta privada de la app (APK de depuración => run-as)
adb shell run-as $PKG mkdir -p files/muestras
for f in ci-samples/*.docx ci-samples/*.pptx ci-samples/*.xlsx ci-samples/*.pdf; do
  b=$(basename "$f")
  adb push "$f" /data/local/tmp/"$b"
  adb shell chmod 644 /data/local/tmp/"$b"
  adb shell run-as $PKG cp /data/local/tmp/"$b" files/muestras/"$b"
done
adb shell run-as $PKG ls -la files/muestras
adb logcat -c
adb shell am start -W -n $PKG/.app.MainActivity
sleep 8
adb exec-out screencap -p > shots/01_inicio.png
n=2
open_doc() {
  adb shell am start -W -a android.intent.action.VIEW -n $PKG/.app.MainActivity -d "file://$DIR/$1" -t "$2"
  sleep 10
  adb exec-out screencap -p > "shots/0${n}_$1.png"
  n=$((n+1))
  adb shell input keyevent 4
  sleep 2
}
open_doc A.docx application/vnd.openxmlformats-officedocument.wordprocessingml.document
open_doc Anexo.docx application/vnd.openxmlformats-officedocument.wordprocessingml.document
open_doc Informe.pdf application/pdf
open_doc P.pptx application/vnd.openxmlformats-officedocument.presentationml.presentation
open_doc X.xlsx application/vnd.openxmlformats-officedocument.spreadsheetml.sheet
adb shell am start -W -n $PKG/.app.MainActivity
sleep 8
adb exec-out screencap -p > shots/09_lista.png
adb logcat -d > shots/logcat.txt
if grep -q "FATAL EXCEPTION" shots/logcat.txt; then
  grep -A 30 "FATAL EXCEPTION" shots/logcat.txt
  exit 1
fi
echo "Sin cierres inesperados"
