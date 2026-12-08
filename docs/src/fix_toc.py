#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Приводит содержание отчёта к виду отчётов предыдущих этапов.

После add_toc_placeholders.py записи содержания стоят редко и оформлены как ссылки
(синие с подчёркиванием). Сценарий уплотняет записи, чтобы содержание уместилось на
одной странице, и делает ссылки чёрными без подчёркивания.

Использование: python3 -I fix_toc.py <отчёт.docx>
"""
import re
import shutil
import sys
import tempfile
import zipfile
from pathlib import Path

W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"


def fix_document(xml):
    # docx-библиотека кладёт в абзац с началом поля содержания образец записи — ссылку на
    # первый заголовок без номера страницы. После заполнения содержания он даёт дубль первой строки.
    def strip_sample(match):
        block = match.group(0)
        block = re.sub(r"<w:hyperlink.*?</w:hyperlink>", "", block, flags=re.S)
        block = re.sub(r"<w:pPr>.*?</w:pPr>|<w:pPr/>", '<w:pPr><w:spacing w:before="0" w:after="0" w:line="240" w:lineRule="auto"/><w:rPr><w:sz w:val="2"/><w:szCs w:val="2"/></w:rPr></w:pPr>', block, count=1, flags=re.S)
        return block
    xml = re.sub(r"<w:p>(?:(?!</w:p>).)*?<w:instrText[^>]*>\s*TOC [^<]*</w:instrText>.*?</w:p>", strip_sample, xml, count=1, flags=re.S)

    def tighten(match):
        block = match.group(0)
        block = re.sub(r'<w:spacing[^/]*/>', '<w:spacing w:before="0" w:after="30" w:line="240" w:lineRule="auto"/>', block)
        return block
    return re.sub(r'<w:p>(?:(?!</w:p>).)*?<w:pStyle w:val="TOC[12]"/>.*?</w:p>', tighten, xml, flags=re.S)


def fix_styles(xml):
    def plain(match):
        block = match.group(0)
        block = re.sub(r"<w:u [^/]*/>", "", block)
        if "<w:color" in block:
            block = re.sub(r'<w:color [^/]*/>', '<w:color w:val="000000"/>', block)
        else:
            block = block.replace("</w:rPr>", '<w:color w:val="000000"/></w:rPr>')
        return block
    return re.sub(r'<w:style [^>]*>(?:(?!</w:style>).)*?<w:name w:val="Hyperlink"/>.*?</w:style>', plain, xml, flags=re.S)


def main():
    path = Path(sys.argv[1])
    with tempfile.TemporaryDirectory() as work:
        work = Path(work)
        with zipfile.ZipFile(path) as archive:
            archive.extractall(work)
        document = work / "word" / "document.xml"
        styles = work / "word" / "styles.xml"
        document.write_text(fix_document(document.read_text(encoding="utf-8")), encoding="utf-8")
        styles.write_text(fix_styles(styles.read_text(encoding="utf-8")), encoding="utf-8")
        packed = work / "packed.docx"
        with zipfile.ZipFile(packed, "w", zipfile.ZIP_DEFLATED) as archive:
            for item in sorted(work.rglob("*")):
                if item.is_file() and item != packed:
                    archive.write(item, item.relative_to(work).as_posix())
        shutil.move(str(packed), str(path))
    print("Содержание уплотнено, ссылки в нём сделаны чёрными")


if __name__ == "__main__":
    main()
