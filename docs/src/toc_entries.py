#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Выдаёт записи содержания с номерами-заглушками: только заголовки из docx.

Нужно для первого прохода сборки, когда страниц ещё нет: содержание занимает столько же
места, сколько и во втором проходе, поэтому номера страниц не сдвигаются.

Использование: python3 -I toc_entries.py <отчёт.docx>
"""
import json
import sys
import xml.etree.ElementTree as ET
import zipfile

W = "{http://schemas.openxmlformats.org/wordprocessingml/2006/main}"

with zipfile.ZipFile(sys.argv[1]) as archive:
    root = ET.fromstring(archive.read("word/document.xml"))
entries = []
for paragraph in root.iter(W + "p"):
    style = paragraph.find(W + "pPr/" + W + "pStyle")
    if style is not None and style.get(W + "val") in ("Heading1", "Heading2"):
        entries.append({
            "level": int(style.get(W + "val")[-1]),
            "text": "".join(t.text or "" for t in paragraph.iter(W + "t")).strip(),
            "page": "00",
        })
json.dump(entries, sys.stdout, ensure_ascii=False)
print(file=sys.stderr)
print("заголовков: %d" % len(entries), file=sys.stderr)
