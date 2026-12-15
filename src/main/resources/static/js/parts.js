// Общие фрагменты страниц: линия стадий дела, журнал действий (различия «до — после» и названия ссылок в нём)
// и диалог назначения прокурора — он нужен и в карточке дела, и в разделе прокуроров.

import { get, post } from './api.js';
import {
    ADMISSIBILITY, ATTENDANCE, CASE_STATUS, CASE_STATUS_ORDER, COLUMN_NAMES, DEADLINE_STATUS, DEADLINE_TYPE, HEARING_STATUS,
    PROCEDURAL_ROLE, ROLE_NAMES, VERDICT_OUTCOME, formatDate, formatDateTime,
} from './format.js';
import { badgeHtml, esc, field, formDialog, linkHtml, query, textarea, toast } from './ui.js';

/** Линия стадий дела: шесть стадий по порядку; пройденные отмечены, текущая выделена (FR-04). */
export function stepperHtml(statusCode) {
    const current = Math.max(CASE_STATUS_ORDER.indexOf(statusCode), 0);
    return '<div class="stepper">' + CASE_STATUS_ORDER.map((code, index) => {
        const state = index < current ? 'done' : index === current ? 'current' : '';
        const line = index ? '<span class="line' + (index <= current ? ' done' : '') + '"></span>' : '';
        return line + '<span class="step ' + state + '">' + esc(CASE_STATUS[code] ? CASE_STATUS[code].name : code) + '</span>';
    }).join('') + '</div>';
}

/** Коды справочников, которые встречаются в снимках журнала: код → русское название. */
const CODE_NAMES = {
    ...ADMISSIBILITY, ...ATTENDANCE, ...CASE_STATUS, ...DEADLINE_STATUS, ...DEADLINE_TYPE, ...HEARING_STATUS, ...PROCEDURAL_ROLE, ...ROLE_NAMES,
    ...VERDICT_OUTCOME,
};

/** Колонки снимка, в которых хранится идентификатор ссылки на другую таблицу, и справочник названий для них. */
const REFERENCES = {
    status_id: 'caseStatus',
    category_id: 'caseCategory',
    evidence_type_id: 'evidenceType',
    courtroom_id: 'courtroom',
    department_id: 'department',
    case_id: 'case',
    person_id: 'person',
    investigator_id: 'employee',
    judge_id: 'employee',
    prosecutor_id: 'employee',
    assigned_by: 'employee',
    created_by: 'employee',
    registered_by: 'employee',
    current_custodian_id: 'employee',
    loss_registered_by: 'employee',
    archived_by: 'employee',
    changed_by: 'employee',
};

/** Главный ключ каждой таблицы журнала: он повторяет номер из колонки «Объект», поэтому в изменениях не показывается. */
const OWN_KEYS = {
    criminal_cases: 'case_id',
    evidences: 'evidence_id',
    prosecutor_assignments: 'assignment_id',
    hearings: 'hearing_id',
    verdicts: 'verdict_id',
    archive_records: 'archive_id',
};

/** Служебные колонки строки: время создания и изменения записи не относится к предметной области. */
const SERVICE_COLUMNS = ['created_at', 'updated_at'];

/**
 * Названия для ссылок журнала по записям [entries]: в снимках строк ссылки хранятся идентификаторами.
 * Справочники и залы сервер отдаёт целиком, а дела, лиц и сотрудников запрашиваем только тех,
 * что встречаются в этих записях, — по идентификаторам; список не зависит от того, сколько их накопилось.
 * withBlocked добавляет заблокированных сотрудников — их действия остаются в журнале (список доступен администратору).
 */
export async function loadNames(ctx, entries, { withBlocked = false } = {}) {
    // идентификаторы ссылок из снимков «до» и «после»; для записи о самом деле — номер дела из колонки «Объект»
    const ids = { case: new Set(), person: new Set(), employee: new Set() };
    entries.forEach((entry) => {
        if (entry.entityName === 'criminal_cases' && entry.entityId) {
            ids.case.add(String(entry.entityId));
        }
        [entry.oldData, entry.newData].forEach((data) => {
            Object.entries(parseRow(data)).forEach(([key, value]) => {
                const reference = REFERENCES[key];
                if (reference && ids[reference] && value !== null && value !== undefined && value !== '') {
                    ids[reference].add(String(value));
                }
            });
        });
    });
    const byIds = (url, wanted) => (wanted.size
        ? get(url + query({ ids: [...wanted].join(',') })).then((page) => page.content)
        : Promise.resolve([]));
    // не удалось узнать названия (нет доступа, сервер не ответил) — записи журнала покажутся с номерами вместо названий
    const [staff, cases, persons, rooms, accounts] = await Promise.all([
        byIds('/api/employees', ids.employee).catch(() => []),
        byIds('/api/cases', ids.case).catch(() => []),
        byIds('/api/persons', ids.person).catch(() => []),
        get('/api/courtrooms?includeInactive=true').catch(() => []),
        withBlocked ? byIds('/api/admin/accounts', ids.employee).catch(() => []) : Promise.resolve(null),
    ]);
    const byId = (items, property) => new Map((items || []).map((item) => [String(item.id), item[property]]));
    return {
        employee: byId(withBlocked ? accounts : staff, 'fullName'),
        case: byId(cases, 'caseNumber'),
        person: byId(persons, 'fullName'),
        caseStatus: byId(ctx.dicts.caseStatuses, 'name'),
        caseCategory: byId(ctx.dicts.caseCategories, 'name'),
        evidenceType: byId(ctx.dicts.evidenceTypes, 'name'),
        courtroom: byId(rooms, 'name'),
        department: byId(ctx.dicts.departments, 'name'),
    };
}

/** Действие «Прочитано»: обработчик задаёт страница через onAction(). */
function readButton(kind, id) {
    return '<button type="button" class="btn-link" data-action="read" data-kind="' + kind + '" data-id="' + id + '">Прочитано</button>';
}

/** Строка списка уведомления о заседании: текст, время, ссылка на заседание; непрочитанное можно отметить прочитанным. */
export function noteItemHtml(note) {
    return '<li><div class="list-item"><div class="list-item-main"><div>' + esc(note.message) + '</div>'
        + '<div class="muted small">' + esc(formatDateTime(note.createdAt)) + (note.read ? '' : ' · не прочитано') + '</div></div>'
        + '<div class="list-item-side">' + (note.hearingId ? linkHtml('/hearing.html?id=' + note.hearingId, 'Заседание') : '')
        + (note.read ? '' : readButton('notification', note.id)) + '</div></div></li>';
}

/** Строка списка напоминания о сроке или сроке хранения: тема, текст, время; непрочитанное можно отметить прочитанным. */
export function alertItemHtml(alert) {
    return '<li><div class="list-item"><div class="list-item-main"><div>' + esc(alert.subject) + '</div>'
        + '<div class="muted small">' + esc(alert.body) + '</div>'
        + '<div class="muted small">' + esc(formatDateTime(alert.createdAt)) + '</div></div>'
        + '<div class="list-item-side">' + (alert.read ? '' : readButton('alert', alert.id)) + '</div></div></li>';
}

/** Разбирает снимок строки таблицы из журнала (JSON); пустой или повреждённый снимок даёт пустой объект. */
function parseRow(data) {
    if (!data) {
        return {};
    }
    try {
        const value = JSON.parse(data);
        return value && typeof value === 'object' ? value : {};
    } catch (parseError) {
        return {};
    }
}

/** Момент времени или дата из снимка; null, если значение другого вида. */
function parseMoment(value) {
    if (!/^\d{4}-\d{2}-\d{2}/.test(value)) {
        return null;
    }
    const date = new Date(value.length <= 10 ? value + 'T00:00:00' : value);
    return Number.isNaN(date.getTime()) ? null : date;
}

/** Значение ячейки для показа в журнале: ссылки — названиями, коды справочников — по-русски, даты — в местном формате, пустое — прочерком. */
function showCell(key, value, names) {
    if (value === null || value === undefined || value === '') {
        return '—';
    }
    if (typeof value === 'object') {
        return JSON.stringify(value);
    }
    if (typeof value === 'boolean') {
        return value ? 'да' : 'нет';
    }
    const text = String(value);
    // ссылка на другую таблицу — названием, если запись известна, иначе номером
    const reference = REFERENCES[key];
    if (reference) {
        return (names && names[reference] && names[reference].get(text)) || '№ ' + text;
    }
    if (key.endsWith('_id')) {
        return '№ ' + text;
    }
    if (key === 'document_path') {
        return 'файл приложен';
    }
    // дата или момент времени — в местном формате; коды справочников с цифры не начинаются
    if (parseMoment(text)) {
        return text.length <= 10 ? formatDate(text) : formatDateTime(text);
    }
    const known = CODE_NAMES[text];
    return typeof known === 'string' ? known : (known && known.name) || text;
}

/**
 * Различия снимков «до» и «после»: только те колонки, значение которых изменилось.
 * names — названия ссылок (loadNames); ownKey — главный ключ самой записи, он в изменениях не показывается.
 */
function diffRows(oldData, newData, { names = null, ownKey = '' } = {}) {
    const before = parseRow(oldData);
    const after = parseRow(newData);
    const keys = Object.keys(after).length ? Object.keys(after) : Object.keys(before);
    return keys
        .filter((key) => key !== ownKey && !SERVICE_COLUMNS.includes(key))
        .filter((key) => JSON.stringify(before[key]) !== JSON.stringify(after[key]))
        .map((key) => ({
            column: key,
            label: COLUMN_NAMES[key] || key,
            old: showCell(key, before[key], names),
            new: showCell(key, after[key], names),
        }));
}

/**
 * Разметка изменений из записи журнала: для изменения — «было → стало»,
 * для создания — новые значения, для удаления — прежние. names — названия ссылок (loadNames).
 */
export function changesHtml(entry, names = null) {
    // пустая колонка в записи о создании не показывается: значения в ней не появилось
    const rows = diffRows(entry.oldData, entry.newData, { names, ownKey: OWN_KEYS[entry.entityName] })
        .filter((row) => row.old !== '—' || row.new !== '—');
    if (!rows.length) {
        return '<span class="muted">—</span>';
    }
    return rows.map((row) => '<div class="change-row"><span class="change-label">' + esc(row.label) + ':</span> '
        + (row.old !== '—' ? '<span class="change-old">' + esc(row.old) + '</span> → ' : '')
        + '<span class="change-new">' + esc(row.new) + '</span></div>').join('');
}

/**
 * Диалог назначения прокурора на дело (FR-13, FR-14): кандидатов подбирает функция этапа 2
 * fn_recommend_prosecutor; для кандидата вне рекомендации нужна причина.
 * Разрешается true, если прокурор назначен.
 */
export async function prosecutorAssignmentDialog(caseId, caseNumber) {
    const recommendation = await get('/api/cases/' + caseId + '/prosecutor-candidates');
    if (!recommendation.candidates.length) {
        toast(recommendation.message || 'Подходящих кандидатов нет', 'warning');
        return false;
    }
    const candidates = recommendation.candidates.map((candidate, index) => ({
        fullName: esc(candidate.fullName) + (index === 0 ? ' ' + badgeHtml('Рекомендован', 'green') : ''),
        load: esc(candidate.activeCases) + ' из ' + esc(candidate.maxActiveCases),
        specialisation: badgeHtml(candidate.specializationMatch ? 'Совпадает' : 'Не совпадает', candidate.specializationMatch ? 'green' : 'amber'),
        id: candidate.prosecutorId,
        first: index === 0,
    }));
    const assigned = await formDialog({
        title: 'Назначение прокурора на дело ' + caseNumber,
        submitText: 'Назначить',
        wide: true,
        body: '<p class="muted">Первым идёт рекомендация системы: нужная специализация и наименьшая нагрузка.</p>'
            + '<div class="table-wrap"><table class="table"><thead><tr><th></th><th>Прокурор</th><th>Активных дел</th><th>Специализация</th></tr></thead><tbody>'
            + candidates.map((candidate) => '<tr' + (candidate.first ? ' class="is-selected"' : '') + '><td>'
                + '<input type="radio" name="prosecutorId" value="' + esc(candidate.id) + '"' + (candidate.first ? ' checked' : '') + '></td>'
                + '<td>' + candidate.fullName + '</td><td>' + candidate.load + '</td><td>' + candidate.specialisation + '</td></tr>').join('')
            + '</tbody></table></div>'
            + '<div class="form-grid mt-16">'
            + field('Причина назначения', textarea('reason', { rows: 2 }), { wide: true, hint: 'Обязательна, если выбран не первый рекомендованный кандидат' })
            + '</div>',
        onSubmit: (values) => post('/api/cases/' + caseId + '/prosecutor', { prosecutorId: values.prosecutorId, reason: values.reason }),
    });
    if (assigned) {
        toast('Прокурор назначен на дело', 'success');
    }
    return Boolean(assigned);
}
