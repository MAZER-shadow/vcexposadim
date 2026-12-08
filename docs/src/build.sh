#!/usr/bin/env bash
# Сборка отчёта: DOCX и PDF. Содержание заполняется в два прохода — номера страниц
# заголовков берутся из первого рендера PDF и подставляются во второй.
#
# Использование: bash build.sh
# Нужны: node с пакетами из package.json, python3 с defusedxml (для скриптов навыка docx),
# LibreOffice (soffice), poppler (pdftotext, pdfinfo).
set -euo pipefail
SRC="$(cd "$(dirname "$0")" && pwd)"
DOCS="$(cd "$SRC/.." && pwd)"
WORK="$(mktemp -d)"
DOCX="$DOCS/Отчет_этап_3_Presumption.docx"
PDF="$DOCS/Отчет_этап_3_Presumption.pdf"
# Скрипты навыка docx: заполнение содержания и поля номеров страниц
SCRIPTS="${DOCX_SCRIPTS:-$(ls -d "$HOME"/.zcode/cli/plugins/cache/zcode-plugins-official/documents/*/skills/docx/scripts | tail -1)}"
PY="${PYTHON:-python3}"

cd "$SRC"
# Проход 1: документ без номеров страниц в содержании
node generate.js --out "$WORK/pass1.docx"
"$PY" "$SCRIPTS/add_toc_placeholders.py" "$WORK/pass1.docx" --entries "$(PYTHONIOENCODING=utf-8 "$PY" -I "$SRC/toc_entries.py" "$WORK/pass1.docx")"
"$PY" "$SRC/fix_toc.py" "$WORK/pass1.docx"
soffice --headless --convert-to pdf --outdir "$WORK" "$WORK/pass1.docx" >/dev/null 2>&1
ENTRIES="$(PYTHONIOENCODING=utf-8 "$PY" -I "$SRC/toc_pages.py" "$WORK/pass1.docx" "$WORK/pass1.pdf")"
# Проход 2: те же записи, но с настоящими номерами страниц
node generate.js --out "$DOCX"
"$PY" "$SCRIPTS/add_toc_placeholders.py" "$DOCX" --entries "$ENTRIES"
"$PY" "$SRC/fix_toc.py" "$DOCX"
"$PY" "$SCRIPTS/fix_footer_fields.py" "$DOCX" >/dev/null
soffice --headless --convert-to pdf --outdir "$DOCS" "$DOCX" >/dev/null 2>&1
rm -rf "$WORK"
echo "Готово: $DOCX и $PDF"
pdfinfo "$PDF" | grep -E "^Pages"
