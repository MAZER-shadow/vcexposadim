// Журнал действий (UC-7): кто, когда и что менял. Записи создаёт триггер этапа 2 (FR-22);
// администратор видит весь журнал, остальные — только собственные действия.

import { get } from '../api.js';
import { AUDIT_ACTION, ENTITY_NAMES, formatDateTime } from '../format.js';
import { changesHtml, loadNames } from '../parts.js';
import { startPage } from '../shell.js';
import {
    alertHtml, attachPicker, badgeHtml, clearForm, esc, fallbackPage, field, input, loadingHtml, options, pagination, param,
    PICKER_PAGE, pickerHtml, query, select, table, toast,
} from '../ui.js';

const PAGE_SIZE = 20;
/** Таблицы, изменения которых пишет триггер журнала (FR-22). */
const AUDITED_TABLES = ['criminal_cases', 'evidences', 'hearings', 'prosecutor_assignments', 'verdicts', 'archive_records'];

startPage(async (ctx) => {
    const root = document.getElementById('page');
    const isAdmin = ctx.isAdmin();

    // Фильтры лежат в адресе страницы: так ссылка на историю объекта открывает нужные записи
    const state = {
        entityName: param('entityName') || '',
        entityId: param('entityId') || '',
        employeeId: param('employeeId') || '',
        page: Number(param('page') || 0),
    };

    root.innerHTML = '<div class="page-head"><div><h1>Журнал действий</h1><p class="page-subtitle">'
        + (isAdmin ? 'Все значимые операции системы' : 'Ваши действия в системе') + '</p></div></div>'
        + '<section class="card"><form class="filters" id="filters" novalidate>'
        + field('Объект', select('entityName', options(AUDITED_TABLES.map((name) => ({ value: name, label: ENTITY_NAMES[name] || name })), { selected: state.entityName, placeholder: '— все —' })))
        + field('Номер объекта', input('entityId', 'number', { value: state.entityId, attributes: 'min="1" placeholder="любой"' }))
        + (isAdmin ? field('Сотрудник', pickerHtml('employeeId', { placeholder: 'Фамилия или логин; пусто — все' })) : '')
        + '<button type="submit" class="btn">Применить</button><button type="button" class="btn btn-secondary" id="reset-filters">Сбросить</button>'
        + '</form><div class="card-body tight" id="result"></div></section>';

    /** Запоминает фильтры в адресе страницы. */
    function saveState() {
        window.history.replaceState(null, '', '/audit.html' + query({
            entityName: state.entityName, entityId: state.entityId, employeeId: state.employeeId, page: state.page || '',
        }));
    }

    if (isAdmin) {
        // сотрудник для фильтра выбирается поиском по всем учётным записям, включая заблокированные
        const chosen = state.employeeId ? await get('/api/employees/' + state.employeeId).catch(() => null) : null;
        attachPicker(root.querySelector('.picker'), {
            search: (text, page) => get('/api/admin/accounts' + query({ query: text, page, size: PICKER_PAGE })),
            item: (employee) => ({ value: employee.id, label: employee.fullName + (employee.active ? '' : ' (заблокирована)') }),
            // страница открыта по ссылке с уже выбранным сотрудником — показываем его фамилию
            preset: chosen ? { value: chosen.id, label: chosen.fullName + (chosen.active ? '' : ' (заблокирована)') } : null,
        });
    }

    // при возврате к «— все —» номер объекта больше не нужен: иначе форма потребует заново выбрать тип
    root.querySelector('#filters select[name=entityName]').addEventListener('change', (event) => {
        if (!event.target.value) {
            root.querySelector('#filters input[name=entityId]').value = '';
        }
    });
    root.querySelector('#filters').addEventListener('submit', (event) => {
        event.preventDefault();
        const form = event.target.elements;
        const entityName = form.entityName.value;
        const entityId = form.entityId.value.trim();
        // журнал отбирается по конкретному объекту, поэтому тип и номер задаются вместе
        if ((entityName || entityId) && !(entityName && entityId)) {
            toast('Выберите тип объекта и укажите его номер', 'warning');
            return;
        }
        state.entityName = entityName;
        state.entityId = entityId;
        state.employeeId = form.employeeId ? form.employeeId.value : '';
        state.page = 0;
        saveState();
        load();
    });
    root.querySelector('#reset-filters').addEventListener('click', () => {
        Object.assign(state, { entityName: '', entityId: '', employeeId: '', page: 0 });
        clearForm(root.querySelector('#filters'));
        saveState();
        load();
    });
    await load();

    /** Загружает страницу журнала с названиями для её ссылок и рисует таблицу записей. */
    async function load() {
        const result = root.querySelector('#result');
        result.innerHTML = loadingHtml();
        let data;
        try {
            data = await get('/api/audit' + query({ ...state, page: state.page, size: PAGE_SIZE }));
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
        // ссылки в записях журнала показываются названиями: дела, лица и сотрудники — по идентификаторам из записей этой страницы
        const names = await loadNames(ctx, data.content, { withBlocked: isAdmin });
        result.innerHTML = '';
        result.append(table([
            { title: 'Когда', nowrap: true, cell: (entry) => esc(formatDateTime(entry.createdAt)) },
            {
                title: 'Сотрудник',
                cell: (entry) => esc(entry.employeeName || 'система или запрос напрямую к базе'),
            },
            {
                title: 'Действие',
                nowrap: true,
                cell: (entry) => badgeHtml(AUDIT_ACTION[entry.actionCode] || entry.actionCode, 'gray'),
            },
            {
                title: 'Объект',
                nowrap: true,
                cell: (entry) => esc(ENTITY_NAMES[entry.entityName] || entry.entityName) + (entry.entityId ? ' № ' + esc(entry.entityId) : ''),
            },
            { title: 'Что изменилось', cell: (entry) => changesHtml(entry, names) },
        ], data.content, { empty: 'Записей по заданным фильтрам нет' }));
        result.append(pagination(data.page, data.totalPages, data.totalElements, (page) => {
            state.page = page;
            saveState();
            load();
        }));
    }
});
