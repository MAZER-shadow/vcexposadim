#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Собирает записи содержания отчёта: заголовки из docx и номера их страниц из PDF.

Использование: python3 -I toc_pages.py <отчёт.docx> <отчёт.pdf> > entries.json
"""
import json
import re
import subprocess
import sys
import xml.etree.ElementTree as ET
import zipfile

W = "{http://schemas.openxmlformats.org/wordprocessingml/2006/main}"


def headings(docx_path):
    with zipfile.ZipFile(docx_path) as archive:
        root = ET.fromstring(archive.read("word/document.xml"))
    out = []
    for paragraph in root.iter(W + "p"):
        style = paragraph.find(W + "pPr/" + W + "pStyle")
        if style is None:
            continue
        name = style.get(W + "val")
        if name in ("Heading1", "Heading2"):
            text = "".join(t.text or "" for t in paragraph.iter(W + "t")).strip()
            out.append({"level": int(name[-1]), "text": text})
    return out


def pages_text(pdf_path):
    count = int(re.search(r"Pages:\s+(\d+)", subprocess.run(["pdfinfo", pdf_path], capture_output=True, text=True).stdout).group(1))
    pages = []
    for number in range(1, count + 1):
        text = subprocess.run(["pdftotext", "-f", str(number), "-l", str(number), "-layout", pdf_path, "-"], capture_output=True, text=True).stdout
        pages.append(re.sub(r"\s+", " ", text))
    return pages


def main():
    entries = headings(sys.argv[1])
    pages = pages_text(sys.argv[2])
    # Страницы содержания тоже содержат текст заголовков — поиск ведём с первого раздела
    body_start = next(i for i, text in enumerate(pages) if "Третий этап курсовой работы выполняется" in text)
    used = body_start
    for entry in entries:
        needle = entry["text"][:45]
        found = next((i for i, text in enumerate(pages) if i >= used and needle in text), None)
        if found is None:
            found = next((i for i, text in enumerate(pages) if needle in text), None)
        if found is None:
            raise SystemExit("Не найдена страница для заголовка: " + entry["text"])
        used = found
        entry["page"] = str(found + 1)
    json.dump(entries, sys.stdout, ensure_ascii=False)
    print(file=sys.stderr)
    print("заголовков: %d, страниц: %d" % (len(entries), len(pages)), file=sys.stderr)


if __name__ == "__main__":
    main()
