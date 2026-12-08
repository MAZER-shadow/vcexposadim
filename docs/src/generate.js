// Сборка отчёта по третьему этапу: node generate.js [--out файл.docx]
// Разделы: титул → содержание и разделы 1–2 (книжная) → раздел 3 с рисунками (альбомная) → разделы 4–8.
const fs = require("fs");
const path = require("path");
const { Document, Packer, Paragraph, TextRun, TableOfContents, AlignmentType, SectionType } = require("docx");
const L = require("./lib");
const C = require("./content");
const C2 = require("./content2");

const args = process.argv.slice(2);
const outIndex = args.indexOf("--out");
const OUT = outIndex >= 0 ? args[outIndex + 1] : path.join(__dirname, "..", "Отчет_этап_3_Presumption.docx");

const page = (orientation) => ({ size: L.PAGE[orientation], margin: L.MARGIN[orientation] });
const withHeader = (orientation, children) => ({
    properties: { type: SectionType.NEXT_PAGE, page: page(orientation) },
    headers: { default: L.header() },
    footers: { default: L.footer() },
    children,
});

// Раздел 1 начинается с новой страницы после содержания
const section1 = C.section1();
section1[0] = L.h1("1 Исходные положения", { pageBreakBefore: true });

const title = "Информационная система сопровождения уголовных дел и судебных процедур «Presumption»";
const tocTitle = new Paragraph({
    alignment: AlignmentType.LEFT,
    indent: { firstLine: 0 },
    spacing: { before: 240, after: 120, line: 324 },
    children: [new TextRun({ text: "Содержание", bold: true, font: L.FONT, size: 28 })],
});

const doc = new Document({
    creator: "Полуянов И. А., Девятых П. Л.",
    title: "Отчет по третьему этапу курсовой работы — Presumption",
    styles: L.styles(),
    sections: [
        // Титульная страница — без колонтитулов
        { properties: { page: page("portrait") }, children: L.cover({
            stage: "ТРЕТЬЕМУ",
            title,
            authors: ["Девятых Павел Леонидович", "Полуянов Игорь Андреевич"],
            group: "Группа: P3310",
            teacher: "Карасёва Мария Александровна",
            city: "Санкт-Петербург",
            year: "2026",
        }) },
        withHeader("portrait", [
            tocTitle,
            new TableOfContents("Содержание", { hyperlink: true, headingStyleRange: "1-2" }),
            ...section1,
            ...C.section2(),
        ]),
        withHeader("landscape", C.section3()),
        withHeader("portrait", [
            ...C.section4(),
            ...C2.section5(),
            ...C2.section6(),
            ...C2.section7(),
            ...C2.section8(),
            ...C2.sources(),
        ]),
        // Приложение с рисунками — альбомная ориентация
        withHeader("landscape", C2.appendix()),
    ],
});

Packer.toBuffer(doc).then((buffer) => {
    fs.writeFileSync(OUT, buffer);
    console.log("Записан " + OUT + " (" + Math.round(buffer.length / 1024) + " КБ)");
});
