// Реестр дел (UC-2): список с фильтрами, регистрация дела, переход к карточке.

import { get, post } from '../api.js';
import { employees, employeeOptions } from '../data.js';
import { CASE_STATUS, formatDate, statusOf, toDateInput } from '../format.js';
import { startPage } from '../shell.js';
import {
    alertHtml, badgeHtml, clearForm, dictOptions, esc, fallbackPage, field, formDialog, input, linkHtml, loadingHtml, pagination,
    param, query, select, table, textarea,
} from '../ui.js';

const PAGE_SIZE = 20;

startPage(async (ctx) => {
    const root = document.getElementById('page');
    const canCreate = ctx.can('INVESTIGATOR', 'ADMIN');
    const seesAll = ctx.can('ADMIN', 'JUDGE', 'COURT_CLERK', 'PROSECUTOR_HEAD', 'EVIDENCE_OFFICER');

    // Фильтры лежат в адресе страницы: возврат из карточки дела открывает прежний список
    const state = {
        query: param('query') || '',
        statusCode: param('statusCode') || '',
        categoryCode: param('categoryCode') || '',
        investigatorId: param('investigatorId') || '',
        page: Number(param('page') || 0),
    };

    const investigatorList = seesAll ? await employees('INVESTIGATOR') : [];

    root.innerHTML = '<div class="page-head"><div><h1>Дела</h1><p class="page-subtitle">'
        + (seesAll ? 'Реестр уголовных дел' : 'Дела, которые вы ведёте') + '</p></div>'
        + '<div class="page-actions">' + (canCreate ? '<button type="button" class="btn" id="new-case">+ Зарегистрировать дело</button>' : '') + '</div></div>'
        + '<section class="card"><form class="filters" id="filters" novalidate>'
        + field('Номер дела или описание', input('query', 'search', { value: state.query, placeholder: 'P-2026-0101' }), { className: 'grow' })
        + field('Статус', select('statusCode', dictOptions(ctx.dicts.caseStatuses, { selected: state.statusCode })))
        + field('Категория', select('categoryCode', dictOptions(ctx.dicts.caseCategories, { selected: state.categoryCode })))
        + (seesAll ? field('Следователь', select('investigatorId', employeeOptions(investigatorList, { selected: state.investigatorId }))) : '')
        + '<button type="submit" class="btn">Применить</button><button type="button" class="btn btn-secondary" id="reset-filters">Сбросить</button>'
        + '</form><div class="card-body tight" id="result"></div></section>';

    /** Запоминает фильтры в адресе страницы. */
    function saveState() {
        window.history.replaceState(null, '', '/cases.html' + query({
            query: state.query, statusCode: state.statusCode, categoryCode: state.categoryCode, investigatorId: state.investigatorId, page: state.page || '',
        }));
    }

    /** Загружает страницу реестра и рисует таблицу. */
    async function load() {
        const result = document.getElementById('result');
        result.innerHTML = loadingHtml();
        let data;
        try {
            data = await get('/api/cases' + query({ ...state, size: PAGE_SIZE }));
        } catch (error) {
            result.innerHTML = alertHtml('error', esc(error.message));
            return;
        }
        // запрошенной страницы уже нет — записей стало меньше: список уходит на последнюю существующую
        const fallback = fallbackPage(data);
        if (fallback !== null) {
            state.page = fallback;
            saveState();
            await load();
            return;
        }
        result.innerHTML = '';
        result.append(table([
            { title: 'Номер', cell: (item) => linkHtml('/case.html?id=' + item.id, item.caseNumber) },
            { title: 'Статус', nowrap: true, cell: (item) => badgeHtml(item.statusName || statusOf(CASE_STATUS, item.statusCode).name, statusOf(CASE_STATUS, item.statusCode).color) },
            { title: 'Категория', cell: (item) => esc(item.categoryName) + '<div class="muted small">ст. ' + esc(item.articleCode) + '</div>' },
            { title: 'Следователь', cell: (item) => esc(item.investigatorName) },
            { title: 'Прокурор', cell: (item) => esc(item.prosecutorName || '—') },
            { title: 'Зарегистрировано', nowrap: true, cell: (item) => esc(formatDate(item.registrationDate)) },
            { title: 'Срок расследования', nowrap: true, cell: (item) => esc(formatDate(item.investigationDeadline)) },
        ], data.content, {
            empty: 'По заданным фильтрам дел нет',
            onRowClick: (item) => {
                window.location.href = '/case.html?id=' + item.id;
            },
        }));
        result.append(pagination(data.page, data.totalPages, data.totalElements, (page) => {
            state.page = page;
            saveState();
            load();
        }));
    }

    document.getElementById('filters').addEventListener('submit', (event) => {
        event.preventDefault();
        Object.assign(state, readFilters(event.target));
        state.page = 0;
        saveState();
        load();
    });
    document.getElementById('reset-filters').addEventListener('click', () => {
        Object.assign(state, { query: '', statusCode: '', categoryCode: '', investigatorId: '', page: 0 });
        clearForm(document.getElementById('filters'));
        saveState();
        load();
    });
    if (canCreate) {
        document.getElementById('new-case').addEventListener('click', createCase);
    }
    await load();
    if (param('new') === '1') {
        window.history.replaceState(null, '', '/cases.html' + query({ ...state, page: state.page || '' }));
        createCase();
    }

    /** Читает фильтры из формы; пустые значения — пустые строки. */
    function readFilters(form) {
        return {
            query: form.elements.query.value.trim(),
            statusCode: form.elements.statusCode.value,
            categoryCode: form.elements.categoryCode.value,
            investigatorId: form.elements.investigatorId ? form.elements.investigatorId.value : '',
        };
    }

    /** Диалог регистрации дела (FR-03): номер уникален; администратор сам указывает следователя. */
    async function createCase() {
        const isAdmin = ctx.isAdmin();
        const investigators = isAdmin ? await employees('INVESTIGATOR') : [];
        const today = toDateInput(new Date().toISOString());
        const created = await formDialog({
            title: 'Регистрация уголовного дела',
            submitText: 'Зарегистрировать',
            body: '<div class="form-grid">'
                + field('Номер дела', input('caseNumber', 'text', { placeholder: 'P-2026-0102' }), { required: true, hint: 'Уникальный номер по номенклатуре' })
                + field('Дата регистрации', input('registrationDate', 'date', { value: today, attributes: 'max="' + today + '"' }), { hint: 'По умолчанию — сегодня' })
                + field('Статья УК', input('articleCode', 'text', { placeholder: '158.1' }), { required: true })
                + field('Категория', select('categoryCode', dictOptions(ctx.dicts.caseCategories)), { required: true })
                + (isAdmin ? field('Следователь', select('investigatorId', employeeOptions(investigators)), { required: true, hint: 'Администратор указывает следователя, который будет вести дело' }) : '')
                + field('Срок расследования', input('investigationDeadline', 'date', { attributes: 'min="' + today + '"' }))
                + field('Срок давности', input('limitationDate', 'date', { attributes: 'min="' + today + '"' }))
                + field('Краткое описание', textarea('shortDescription', { rows: 3 }), { wide: true })
                + '</div>',
            onSubmit: (values) => {
                if (!isAdmin) {
                    delete values.investigatorId;
                }
                return post('/api/cases', values);
            },
        });
        if (created) {
            window.location.href = '/case.html?id=' + created.id;
        }
    }
});
