// Оформление отчёта — по отчёту этапа 2: Letter, Times New Roman 13, поля 2/2/2,5/1,5 см,
// заголовки 14/13/12 полужирные, шапка курсивом справа, номер страницы по центру.
const fs = require("fs");
const path = require("path");
const {
    Paragraph, TextRun, Table, TableRow, TableCell, ImageRun, Header, Footer, PageNumber,
    AlignmentType, HeadingLevel, WidthType, BorderStyle, ShadingType, VerticalAlign, TabStopType,
} = require("docx");
const { imageSize } = require("image-size");

const FONT = "Times New Roman";
const SIZE = 26; // 13 pt в полупунктах
const PAGE = {
    portrait: { width: 12240, height: 15840 },
    landscape: { width: 15840, height: 12240 },
};
const MARGIN = {
    portrait: { top: 1134, bottom: 1134, left: 1417, right: 850, header: 567, footer: 567 },
    landscape: { top: 680, bottom: 680, left: 737, right: 737, header: 340, footer: 340 },
};
const HEADER_TEXT = "Курсовая работа · информационная система «Presumption»";

/** Разбирает строку с разметкой: **полужирный**, *курсив*, `код` — в набор TextRun. */
function runs(text, base = {}) {
    const out = [];
    const re = /(\*\*[^*]+\*\*|\*[^*]+\*|`[^`]+`)/g;
    let last = 0;
    let m;
    while ((m = re.exec(text)) !== null) {
        if (m.index > last) out.push(new TextRun({ text: text.slice(last, m.index), font: FONT, size: SIZE, ...base }));
        const token = m[0];
        if (token.startsWith("**")) {
            out.push(new TextRun({ text: token.slice(2, -2), bold: true, font: FONT, size: SIZE, ...base }));
        } else if (token.startsWith("`")) {
            out.push(new TextRun({ text: token.slice(1, -1), font: "Courier New", size: SIZE - 4, ...base }));
        } else {
            out.push(new TextRun({ text: token.slice(1, -1), italics: true, font: FONT, size: SIZE, ...base }));
        }
        last = m.index + token.length;
    }
    if (last < text.length) out.push(new TextRun({ text: text.slice(last), font: FONT, size: SIZE, ...base }));
    return out;
}

/** Абзац основного текста: по ширине, с отступом 1,25 см. */
function p(text, options = {}) {
    return new Paragraph({ children: runs(text), ...options });
}

function heading(text, level, options = {}) {
    const map = { 1: HeadingLevel.HEADING_1, 2: HeadingLevel.HEADING_2, 3: HeadingLevel.HEADING_3 };
    return new Paragraph({ heading: map[level], children: [new TextRun({ text, font: FONT })], ...options });
}
const h1 = (text, options) => heading(text, 1, options);
const h2 = (text, options) => heading(text, 2, options);
const h3 = (text, options) => heading(text, 3, options);

/** Подпись рисунка — по центру, под рисунком. */
function figureCaption(text) {
    return new Paragraph({
        alignment: AlignmentType.CENTER,
        indent: { firstLine: 0 },
        spacing: { before: 120, after: 240, line: 276 },
        children: [new TextRun({ text, font: FONT, size: SIZE })],
    });
}

/** Название таблицы — по центру, над таблицей, не отрывается от неё. */
function tableCaption(text) {
    return new Paragraph({
        alignment: AlignmentType.CENTER,
        indent: { firstLine: 0 },
        spacing: { before: 200, after: 80, line: 276 },
        keepNext: true,
        children: [new TextRun({ text, font: FONT, size: SIZE })],
    });
}

const NO_INDENT = { firstLine: 0 };
const CELL_LINE = { before: 0, after: 0, line: 264 };

/** Ячейка таблицы. */
function cell(text, { width, header = false, fill, align = AlignmentType.LEFT, size = 22 } = {}) {
    // После точки в имени теста (CaseIT.method) разрешён перенос — иначе длинное имя рвётся посреди слова.
    // В кодах и именах классов переносы разрешены после подчёркивания и на стыке слов в CamelCase.
    const lines = String(text)
        .replace(/\b([A-Z]\w*(?:IT|Test))\./g, "$1.\u200b")
        .replace(/_/g, "_\u200b")
        .replace(/([a-z])([A-Z])/g, "$1\u200b$2")
        .split("\n");
    const props = { font: FONT, size, bold: header };
    const children = lines.map((line, i) => new Paragraph({
        alignment: align,
        indent: NO_INDENT,
        spacing: CELL_LINE,
        children: runs(line, props),
    }));
    return new TableCell({
        children,
        width: width ? { size: width, type: WidthType.PERCENTAGE } : undefined,
        shading: fill ? { type: ShadingType.CLEAR, fill, color: "auto" } : undefined,
        margins: { top: 50, bottom: 50, left: 90, right: 90 },
        verticalAlign: VerticalAlign.CENTER,
    });
}

/**
 * Таблица в рамке, как в отчёте этапа 2: строка заголовка подложена, полосы через строку.
 * columns: [{ header, width, align }], rows: [[...], ...]
 */
function table(columns, rows, options = {}) {
    const size = options.size || 22;
    const border = { style: BorderStyle.SINGLE, size: 4, color: "000000" };
    const headerRow = new TableRow({
        tableHeader: true,
        cantSplit: true,
        children: columns.map((c) => cell(c.header, { width: c.width, header: true, fill: "DCE6F1", align: AlignmentType.CENTER, size })),
    });
    const body = rows.map((r, i) => new TableRow({
        cantSplit: true,
        children: r.map((value, j) => cell(value, {
            width: columns[j].width,
            fill: i % 2 === 1 ? "F6F8FA" : undefined,
            align: columns[j].align || AlignmentType.LEFT,
            size,
        })),
    }));
    return new Table({
        width: { size: 100, type: WidthType.PERCENTAGE },
        alignment: AlignmentType.CENTER,
        borders: {
            top: border, bottom: border, left: border, right: border,
            insideHorizontal: border, insideVertical: border,
        },
        rows: [headerRow, ...body],
    });
}

/** Отступ после таблицы. */
function gap(size = 120) {
    return new Paragraph({ indent: NO_INDENT, spacing: { before: 0, after: size, line: 240 }, children: [] });
}

/** Маркированный список. */
function bullets(items) {
    return items.map((text) => new Paragraph({
        bullet: { level: 0 },
        alignment: AlignmentType.LEFT,
        indent: { left: 709, hanging: 360, firstLine: 0 },
        spacing: { line: 300, after: 40 },
        children: runs(text),
    }));
}

/** Фрагмент кода моноширинным шрифтом на сером фоне. */
function code(lines) {
    const text = Array.isArray(lines) ? lines.join("\n") : lines;
    return text.split("\n").map((line, i, all) => new Paragraph({
        alignment: AlignmentType.LEFT,
        indent: NO_INDENT,
        shading: { type: ShadingType.CLEAR, fill: "F2F2F2", color: "auto" },
        spacing: { before: i === 0 ? 80 : 0, after: i === all.length - 1 ? 200 : 0, line: 240 },
        children: [new TextRun({ text: line.length ? line : " ", font: "Courier New", size: 18 })],
    }));
}

/** Рисунок по центру; ширина в сантиметрах, высота — по пропорциям файла. */
function figure(file, widthCm, breakBefore = false) {
    const data = fs.readFileSync(file);
    const dimensions = imageSize(data);
    const widthPx = Math.round((widthCm / 2.54) * 96);
    const heightPx = Math.round(widthPx * dimensions.height / dimensions.width);
    return new Paragraph({
        alignment: AlignmentType.CENTER,
        indent: NO_INDENT,
        spacing: { before: breakBefore ? 0 : 200, after: 0, line: 240 },
        keepNext: true,
        pageBreakBefore: breakBefore,
        children: [new ImageRun({ data, transformation: { width: widthPx, height: heightPx }, type: "png" })],
    });
}

function header() {
    return new Header({
        children: [new Paragraph({
            alignment: AlignmentType.RIGHT,
            indent: NO_INDENT,
            spacing: { before: 0, after: 0, line: 240 },
            children: [new TextRun({ text: HEADER_TEXT, font: FONT, italics: true, size: 18 })],
        })],
    });
}

function footer() {
    return new Footer({
        children: [new Paragraph({
            alignment: AlignmentType.CENTER,
            indent: NO_INDENT,
            spacing: { before: 0, after: 0, line: 240 },
            children: [new TextRun({ children: [PageNumber.CURRENT], font: FONT, size: SIZE })],
        })],
    });
}

/** Стили документа: Normal и заголовки — как в отчёте этапа 2; стили оглавления — для сценария add_toc_placeholders. */
function styles() {
    return {
        default: {
            document: {
                run: { font: FONT, size: SIZE, color: "000000" },
                paragraph: { alignment: AlignmentType.JUSTIFIED, spacing: { line: 324, after: 80 }, indent: { firstLine: 709 } },
            },
        },
        paragraphStyles: [
            {
                id: "Heading1", name: "Heading 1", basedOn: "Normal", next: "Normal", quickFormat: true,
                run: { font: FONT, size: 28, bold: true, color: "000000" },
                paragraph: { alignment: AlignmentType.LEFT, spacing: { before: 240, after: 120, line: 324 }, indent: NO_INDENT, keepNext: true, keepLines: true, outlineLevel: 0 },
            },
            {
                id: "Heading2", name: "Heading 2", basedOn: "Normal", next: "Normal", quickFormat: true,
                run: { font: FONT, size: 26, bold: true, color: "000000" },
                paragraph: { alignment: AlignmentType.LEFT, spacing: { before: 240, after: 120, line: 324 }, indent: NO_INDENT, keepNext: true, keepLines: true, outlineLevel: 1 },
            },
            {
                id: "Heading3", name: "Heading 3", basedOn: "Normal", next: "Normal", quickFormat: true,
                run: { font: FONT, size: 24, bold: true, color: "000000" },
                paragraph: { alignment: AlignmentType.LEFT, spacing: { before: 200, after: 100, line: 324 }, indent: NO_INDENT, keepNext: true, keepLines: true, outlineLevel: 2 },
            },
            {
                id: "TOC1", name: "toc 1", basedOn: "Normal", next: "Normal",
                run: { font: FONT, size: 24, color: "000000" },
                paragraph: {
                    alignment: AlignmentType.LEFT, spacing: { before: 20, after: 20, line: 240 }, indent: { left: 227, firstLine: 0 },
                    tabStops: [{ type: TabStopType.RIGHT, position: 8784, leader: "dot" }],
                },
            },
            {
                id: "TOC2", name: "toc 2", basedOn: "Normal", next: "Normal",
                run: { font: FONT, size: 24, color: "000000" },
                paragraph: {
                    alignment: AlignmentType.LEFT, spacing: { before: 0, after: 20, line: 240 }, indent: { left: 567, firstLine: 0 },
                    tabStops: [{ type: TabStopType.RIGHT, position: 8784, leader: "dot" }],
                },
            },
        ],
    };
}

/** Титульная страница — как в отчётах этапов 1 и 2. */
function cover({ stage, title, authors, group, teacher, city, year }) {
    const line = (text, { align = AlignmentType.CENTER, bold = false, size = SIZE, indent, before = 0, after = 0 } = {}) =>
        new Paragraph({
            alignment: align,
            indent: indent === undefined ? NO_INDENT : { left: indent, firstLine: 0 },
            spacing: { before, after, line: 324 },
            children: [new TextRun({ text, font: FONT, size, bold })],
        });
    // Блок исполнителей стоит правее центра, как на титуле отчёта этапа 1
    const block = { align: AlignmentType.LEFT, indent: 5670 };
    // Отступы между блоками заданы интервалом перед строкой, а не пустыми абзацами
    return [
        line("УНИВЕРСИТЕТ ИТМО", { bold: true, size: 28 }),
        line("Факультет программной инженерии и компьютерной техники"),
        line("ОТЧЕТ ПО " + stage + " ЭТАПУ", { bold: true, size: 32, before: 1200 }),
        line("КУРСОВОЙ РАБОТЫ", { bold: true, size: 32 }),
        line(title, { bold: true, size: 30, before: 400 }),
        ...authors.flatMap((author, i) => (i ? [] : [line("Выполнили:", { ...block, before: 400 })]).concat([line(author, block)])),
        line(group, block),
        line("Преподаватель:", block),
        line(teacher, block),
        line(city, { before: 2200 }),
        line(year),
    ];
}

// Сквозная нумерация таблиц и рисунков — общая для всех частей отчёта
let tableNo = 0;
let figureNo = 0;
const nextTable = () => ++tableNo;
const nextFigure = () => ++figureNo;

module.exports = {
    FONT, SIZE, PAGE, MARGIN, styles, cover, header, footer, nextTable, nextFigure,
    p, h1, h2, h3, figureCaption, tableCaption, table, gap, bullets, code, figure, runs,
};
