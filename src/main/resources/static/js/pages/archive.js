// Архив и статистика (UC-6): поиск по архиву дел (FR-20) и показатели судей за период (FR-21).

import { get } from '../api.js';
import { employees, employeeOptions } from '../data.js';
import { VERDICT_OUTCOME, formatDate, statusOf, toDateInput } from '../format.js';
import { startPage } from '../shell.js';
import {
    alertHtml, badgeHtml, clearForm, emptyHtml, esc, fallbackPage, field, html, input, linkHtml, loadingHtml, options, pagination,
    param, query, select, statCardsHtml, table,
} from '../ui.js';

/** Доля в процентах с одним знаком: 0.256 → «25,6 %»; для пустой доли — прочерк. */
function shareText(value) {
    return value === null || value === undefined ? '—' : (Math.round(value * 1000) / 10).toString().replace('.', ',') + ' %';
}

startPage(async (ctx) => {
    const root = document.getElementById('page');
    const judges = await employees('JUDGE');

    // Фильтры поиска, номер его страницы и период статистики лежат в адресе страницы; период по умолчанию — с начала года
    const search = {
        articleCode: param('articleCode') || '',
        judgeId: param('judgeId') || '',
        outcome: param('outcome') || '',
        year: param('year') || '',
        minMonths: param('minMonths') || '',
        maxMonths: param('maxMonths') || '',
    };
    let page = Number(param('page') || 0);
    const period = {
        from: param('from') || new Date().getFullYear() + '-01-01',
        to: param('to') || toDateInput(new Date().toISOString()),
    };
    const outcomeOptions = options(
        Object.entries(VERDICT_OUTCOME).map(([code, item]) => ({ value: code, label: item.name })),
        { selected: search.outcome, placeholder: '— все —' },
    );

    root.innerHTML = '<div class="page-head"><div><h1>Архив и статистика</h1><p class="page-subtitle">Завершённые дела и показатели судей</p></div></div>'
        + '<section class="card mb-16"><div class="card-header"><h2>Поиск по архиву</h2></div>'
        + '<form class="filters" id="search" novalidate>'
        + field('Статья УК', input('articleCode', 'text', { value: search.articleCode, placeholder: '158.1' }))
        + field('Судья', select('judgeId', employeeOptions(judges, { selected: search.judgeId })))
        + field('Результат приговора', select('outcome', outcomeOptions))
        + field('Год приговора', input('year', 'number', { value: search.year, attributes: 'min="2000" max="2100"' }))
        + field('Срок наказания, месяцев', '<div class="inline-controls">'
            + input('minMonths', 'number', { value: search.minMonths, attributes: 'min="0" placeholder="от"' })
            + '<span>—</span>'
            + input('maxMonths', 'number', { value: search.maxMonths, attributes: 'min="0" placeholder="до"' }) + '</div>')
        + '<button type="submit" class="btn">Найти</button><button type="button" class="btn btn-secondary" id="reset-filters">Сбросить</button>'
        + '</form><div class="card-body tight" id="search-result"></div></section>'
        + '<section class="card"><div class="card-header"><h2>Статистика по судьям</h2></div>'
        + '<form class="filters" id="stats" novalidate>'
        + field('Период', '<div class="inline-controls">' + input('from', 'date', { value: period.from }) + '<span>—</span>'
            + input('to', 'date', { value: period.to }) + '</div>')
        + '<button type="submit" class="btn">Показать</button></form>'
        + '<div class="card-body tight" id="stats-result"></div></section>';

    /** Запоминает фильтры поиска, номер страницы и период статистики в адресе страницы. */
    function saveState() {
        window.history.replaceState(null, '', '/archive.html' + query({ ...search, page: page || '', from: period.from, to: period.to }));
    }

    root.querySelector('#search').addEventListener('submit', (event) => {
        event.preventDefault();
        const form = event.target.elements;
        search.articleCode = form.articleCode.value.trim();
        search.judgeId = form.judgeId.value;
        search.outcome = form.outcome.value;
        search.year = form.year.value;
        search.minMonths = form.minMonths.value;
        search.maxMonths = form.maxMonths.value;
        page = 0; // с новыми фильтрами результат начинают с первой страницы
        saveState();
        runSearch();
    });
    root.querySelector('#reset-filters').addEventListener('click', () => {
        Object.keys(search).forEach((name) => {
            search[name] = '';
        });
        page = 0;
        clearForm(root.querySelector('#search'));
        saveState();
        runSearch();
    });
    root.querySelector('#stats').addEventListener('submit', (event) => {
        event.preventDefault();
        const form = event.target.elements;
        // обе границы обязательны: без них статистику не посчитать
        if (form.from.value && form.to.value) {
            period.from = form.from.value;
            period.to = form.to.value;
        }
        saveState();
        runStatistics();
    });
    await Promise.all([runSearch(), runStatistics()]);

    /**
     * Выполняет поиск по архиву (FR-20): фильтры комбинируются, поиск делает функция этапа 2 fn_search_archive.
     * Результат приходит страницами; чужие дела отсеивает сервер ещё до разбиения.
     */
    async function runSearch() {
        const result = root.querySelector('#search-result');
        result.innerHTML = loadingHtml();
        let data;
        try {
            data = await get('/api/archive' + query({ ...search, page }));
        } catch (error) {
            result.innerHTML = alertHtml('error', esc(error.message));
            return;
        }
        // запрошенной страницы уже нет — записей стало меньше: список уходит на последнюю существующую
        const fallback = fallbackPage(data);
        if (fallback !== null) {
            page = fallback;
            saveState();
            await runSearch();
            return;
        }
        result.innerHTML = '';
        if (!data.content.length) {
            result.append(html(emptyHtml('По заданным фильтрам ничего не найдено')));
            return;
        }
        result.append(table([
            {
                title: 'Архивный номер',
                nowrap: true,
                cell: (row) => linkHtml('/case.html?id=' + row.caseId, row.archiveNumber),
            },
            { title: 'Номер дела', cell: (row) => esc(row.caseNumber) },
            { title: 'Статья УК', nowrap: true, cell: (row) => esc(row.articleCode) },
            { title: 'Дата приговора', nowrap: true, cell: (row) => esc(formatDate(row.verdictDate)) },
            {
                title: 'Результат',
                nowrap: true,
                cell: (row) => badgeHtml(statusOf(VERDICT_OUTCOME, row.outcome).name, statusOf(VERDICT_OUTCOME, row.outcome).color),
            },
            {
                title: 'Срок наказания',
                nowrap: true,
                cell: (row) => (row.imprisonmentMonths !== null && row.imprisonmentMonths !== undefined ? esc(row.imprisonmentMonths) + ' мес.' : '—'),
            },
            { title: 'Судья', cell: (row) => esc(row.judgeName) },
        ], data.content));
        result.append(pagination(data.page, data.totalPages, data.totalElements, (next) => {
            page = next;
            saveState();
            runSearch();
        }));
    }

    /** Считает показатели судей за период (FR-21) и рисует сводные карточки и таблицу по судьям. */
    async function runStatistics() {
        const result = root.querySelector('#stats-result');
        result.innerHTML = loadingHtml();
        let data;
        try {
            data = await get('/api/statistics' + query(period));
        } catch (error) {
            result.innerHTML = alertHtml('error', esc(error.message));
            return;
        }
        const total = (pick) => data.judges.reduce((sum, judge) => sum + pick(judge), 0);
        const part = (count) => (data.totalCases ? count / data.totalCases : null);

        result.innerHTML = '<div class="mb-16">' + statCardsHtml([
            ['Приговоров за период', data.totalCases, 'с ' + formatDate(data.from) + ' по ' + formatDate(data.to)],
            ['Обвинительных', total((judge) => judge.convictions), 'доля ' + shareText(part(total((judge) => judge.convictions)))],
            ['Оправдательных', total((judge) => judge.acquittals), 'доля ' + shareText(part(total((judge) => judge.acquittals)))],
            ['Прекращённых дел', total((judge) => judge.dismissals), 'доля ' + shareText(part(total((judge) => judge.dismissals)))],
        ]) + '</div>';
        result.append(table([
            { title: 'Судья', cell: (judge) => esc(judge.judgeName) },
            { title: 'Приговоров', nowrap: true, cell: (judge) => esc(judge.cases) },
            { title: 'Обвинительных', nowrap: true, cell: (judge) => esc(judge.convictions) + ' · ' + shareText(judge.convictionShare) },
            { title: 'Оправдательных', nowrap: true, cell: (judge) => esc(judge.acquittals) + ' · ' + shareText(judge.acquittalShare) },
            { title: 'Прекращённых', nowrap: true, cell: (judge) => esc(judge.dismissals) + ' · ' + shareText(judge.dismissalShare) },
            {
                title: 'Доля обвинительных',
                nowrap: true,
                cell: (judge) => (judge.convictionShare === null
                    ? '—'
                    : '<div class="bar"><span class="' + (judge.convictionShare >= 0.8 ? 'amber' : 'green') + '" style="width:'
                        + Math.round(judge.convictionShare * 100) + '%"></span></div>'),
            },
            {
                title: 'Средний срок наказания',
                nowrap: true,
                cell: (judge) => (judge.averageImprisonmentMonths === null || judge.averageImprisonmentMonths === undefined
                    ? '—'
                    : esc((Math.round(judge.averageImprisonmentMonths * 10) / 10).toString().replace('.', ',')) + ' мес.'),
            },
        ], data.judges, { empty: 'За период приговоров нет' }));
    }
});
