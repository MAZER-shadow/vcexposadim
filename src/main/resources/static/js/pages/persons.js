// Физические лица: поиск, добавление лица и карточка с его ролями в делах и итогами суда (FR-05, FR-23).

import { get, post } from '../api.js';
import { PROCEDURAL_ROLE_COLORS, VERDICT_OUTCOME, formatDate, statusOf, toDateInput } from '../format.js';
import { startPage } from '../shell.js';
import {
    badgeHtml, esc, field, formDialog, infoDialog, input, kvHtml, linkHtml, loadingHtml, pagination, param, query,
    table, toast,
} from '../ui.js';

const PAGE_SIZE = 20;

startPage(async (ctx) => {
    const root = document.getElementById('page');
    const canEdit = ctx.can('INVESTIGATOR', 'ADMIN');

    // Поиск и номер страницы лежат в адресе: возврат из дела открывает прежний список
    const state = { query: param('query') || '', page: Number(param('page') || 0) };

    root.innerHTML = '<div class="page-head"><div><h1>Лица</h1><p class="page-subtitle">Физические лица и их участие в делах</p></div>'
        + '<div class="page-actions">' + (canEdit ? '<button type="button" class="btn" id="new-person">+ Добавить лицо</button>' : '') + '</div></div>'
        + '<section class="card"><form class="filters" id="filters" novalidate>'
        + field('Фамилия или имя', input('query', 'search', { value: state.query }), { className: 'grow' })
        + '<button type="submit" class="btn">Найти</button></form>'
        + '<div class="card-body tight" id="result"></div></section>';

    /** Запоминает поиск в адресе страницы. */
    function saveState() {
        window.history.replaceState(null, '', '/persons.html' + query({ query: state.query, page: state.page || '' }));
    }

    /** Загружает страницу списка и рисует таблицу. */
    async function load() {
        const result = document.getElementById('result');
        result.innerHTML = loadingHtml();
        const data = await get('/api/persons' + query({ query: state.query, page: state.page, size: PAGE_SIZE }));
        result.innerHTML = '';
        result.append(table([
            { title: 'ФИО', cell: (person) => linkHtml('/persons.html?id=' + person.id, person.fullName) },
            { title: 'Дата рождения', nowrap: true, cell: (person) => esc(formatDate(person.birthDate)) },
            { title: 'Телефон', cell: (person) => esc(person.phone || '—') },
            { title: 'Почта', cell: (person) => esc(person.email || '—') },
            { title: 'Дел', nowrap: true, cell: (person) => esc(person.caseCount) },
        ], data.content, {
            empty: state.query ? 'Лица не найдены' : 'Лица ещё не добавлены',
            onRowClick: (person) => openCard(person.id),
        }));
        result.append(pagination(data.page, data.totalPages, data.totalElements, (page) => {
            state.page = page;
            saveState();
            load();
        }));
    }

    document.getElementById('filters').addEventListener('submit', (event) => {
        event.preventDefault();
        state.query = event.target.elements.query.value.trim();
        state.page = 0;
        saveState();
        load();
    });
    if (canEdit) {
        document.getElementById('new-person').addEventListener('click', createPerson);
    }
    await load();
    if (param('id')) {
        await openCard(Number(param('id')));
    } else if (param('new') === '1') {
        window.history.replaceState(null, '', '/persons.html' + query({ query: state.query, page: state.page || '' }));
        if (canEdit) {
            createPerson();
        }
    }

    /**
     * Карточка лица: данные и роли в делах. Итог суда идёт отдельным столбцом —
     * процессуальная роль сама по себе не означает виновности (FR-23).
     */
    async function openCard(personId) {
        const [person, cases] = await Promise.all([get('/api/persons/' + personId), get('/api/persons/' + personId + '/cases')]);
        window.history.replaceState(null, '', '/persons.html' + query({ id: personId }));
        await infoDialog({
            title: person.fullName,
            wide: true,
            body: kvHtml([
                ['Дата рождения', esc(formatDate(person.birthDate))],
                ['Телефон', person.phone ? esc(person.phone) : null],
                ['Электронная почта', person.email ? esc(person.email) : null],
                ['Участвует в делах', esc(person.caseCount)],
            ]) + '<h3 class="mt-16">Роли в делах и итог суда</h3>',
            afterOpen: (dialog) => dialog.querySelector('.modal-body').append(table([
                { title: 'Дело', cell: (item) => linkHtml('/case.html?id=' + item.caseId, item.caseNumber) },
                {
                    title: 'Роль в деле',
                    nowrap: true,
                    cell: (item) => badgeHtml(item.proceduralRole, PROCEDURAL_ROLE_COLORS[item.proceduralRoleCode] || 'gray'),
                },
                {
                    title: 'Итог суда',
                    nowrap: true,
                    cell: (item) => (item.courtOutcome
                        ? badgeHtml(statusOf(VERDICT_OUTCOME, item.courtOutcome).name, statusOf(VERDICT_OUTCOME, item.courtOutcome).color)
                        : '<span class="muted">приговора нет</span>'),
                },
                { title: 'Дата приговора', nowrap: true, cell: (item) => esc(formatDate(item.verdictDate)) },
            ], cases, { empty: 'Лицо не участвует в доступных вам делах' })),
        });
        window.history.replaceState(null, '', '/persons.html' + query({ query: state.query, page: state.page || '' }));
    }

    /** Диалог добавления лица; участие в делах задаётся отдельно, в карточке дела. */
    async function createPerson() {
        const today = toDateInput(new Date().toISOString());
        const created = await formDialog({
            title: 'Новое физическое лицо',
            submitText: 'Добавить',
            body: '<div class="form-grid">'
                + field('Фамилия', input('lastName'), { required: true })
                + field('Имя', input('firstName'), { required: true })
                + field('Отчество', input('middleName'))
                + field('Дата рождения', input('birthDate', 'date', { attributes: 'max="' + today + '"' }))
                + field('Телефон', input('phone', 'tel', { placeholder: '+7 911 000-00-00' }))
                + field('Электронная почта', input('email', 'email'))
                + '</div>',
            onSubmit: (values) => post('/api/persons', values),
        });
        if (created) {
            toast('Лицо добавлено', 'success');
            state.page = 0;
            saveState();
            await load();
        }
    }
});
