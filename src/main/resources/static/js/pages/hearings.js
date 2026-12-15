// Календарь судебных заседаний (FR-15): неделя по дням и список за период с фильтрами;
// планирование заседания секретарём суда (FR-16, FR-17).

import { getAll, get, post } from '../api.js';
import { employees, employeeOptions } from '../data.js';
import { HEARING_STATUS, formatDateTime, formatTime, fromDateTimeInput, statusOf, toDateInput, toDateTimeInput } from '../format.js';
import { startPage } from '../shell.js';
import {
    alertHtml, attachPicker, badgeHtml, esc, fallbackPage, field, formDialog, html, input, linkHtml, loadingHtml, onAction, options,
    pagination, param, PICKER_PAGE, pickerHtml, query, select, table, toast,
} from '../ui.js';

const PAGE_SIZE = 20;
/** Число заседаний, которое доска недели запрашивает за один раз. */
const WEEK_LIMIT = 100;
const WEEKDAYS = ['Вс', 'Пн', 'Вт', 'Ср', 'Чт', 'Пт', 'Сб'];

/** Понедельник недели, на которую приходится дата. */
function mondayOf(date) {
    const day = new Date(date.getFullYear(), date.getMonth(), date.getDate());
    day.setDate(day.getDate() - ((day.getDay() + 6) % 7));
    return day;
}

/** Дата через несколько дней после заданной. */
function daysLater(date, days) {
    return new Date(date.getFullYear(), date.getMonth(), date.getDate() + days);
}

/** Дата из поля ввода (2026-12-08) как местная полночь. */
function localDate(value) {
    return new Date(value + 'T00:00:00');
}

/** Дата в виде 8 декабря. */
function dayLabel(date) {
    return date.getDate() + ' ' + ['января', 'февраля', 'марта', 'апреля', 'мая', 'июня', 'июля', 'августа', 'сентября', 'октября', 'ноября', 'декабря'][date.getMonth()];
}

startPage(async (ctx) => {
    const root = document.getElementById('page');
    const canPlan = ctx.can('COURT_CLERK', 'ADMIN');
    // в фильтре зала нужны и выключенные залы — по ним остались прежние заседания
    const [judges, rooms] = await Promise.all([employees('JUDGE'), get('/api/courtrooms?includeInactive=true')]);

    // Период, фильтры и режим просмотра лежат в адресе страницы
    const state = {
        view: param('view') === 'list' ? 'list' : 'week',
        from: param('from') || '',
        to: param('to') || '',
        judgeId: param('judgeId') || '',
        courtroomId: param('courtroomId') || '',
        status: param('status') || '',
        page: Number(param('page') || 0),
    };
    // по умолчанию неделя начинается с текущего понедельника, а список — с недели назад
    if (!state.from) {
        state.from = toDateInput((state.view === 'week' ? mondayOf(new Date()) : daysLater(new Date(), -7)).toISOString());
    }
    if (state.view === 'list' && !state.to) {
        state.to = toDateInput(daysLater(localDate(state.from), 60).toISOString());
    }

    onAction(root, {
        'prev-week': () => shiftWeek(-7),
        'next-week': () => shiftWeek(7),
        'this-week': () => {
            state.from = '';
            state.page = 0;
            saveState();
            return render();
        },
        'view-week': () => switchView('week'),
        'view-list': () => switchView('list'),
    });
    await render();
    const presetCase = param('caseId');
    if (param('plan') === '1') {
        window.history.replaceState(null, '', '/hearings.html' + query({
            view: state.view === 'week' ? '' : 'list', from: state.from, to: state.view === 'list' ? state.to : '', judgeId: state.judgeId,
            courtroomId: state.courtroomId, status: state.status, page: state.page || '',
        }));
        if (canPlan) {
            planHearing();
        }
    }

    /** Рисует страницу с фильтрами и загружает данные. */
    async function render() {
        const activeView = (view, label) => '<button type="button" class="btn ' + (state.view === view ? '' : 'btn-secondary')
            + '" data-action="view-' + view + '">' + esc(label) + '</button>';
        const period = state.view === 'week'
            ? '<div class="field week-nav"><label>Неделя с понедельника</label><div class="inline-controls">'
                + '<button type="button" class="btn btn-secondary btn-sm" data-action="prev-week" aria-label="Предыдущая неделя">‹</button>'
                + input('from', 'date', { value: state.from })
                + '<button type="button" class="btn btn-secondary btn-sm" data-action="next-week" aria-label="Следующая неделя">›</button>'
                + '<button type="button" class="btn btn-ghost btn-sm" data-action="this-week">Текущая</button></div></div>'
            : field('Период', '<div class="inline-controls">' + input('from', 'date', { value: state.from }) + '<span>—</span>'
                + input('to', 'date', { value: state.to }) + '</div>');

        root.innerHTML = '<div class="page-head"><div><h1>Заседания</h1><p class="page-subtitle">Календарь судебных заседаний</p></div>'
            + '<div class="page-actions">'
            + (canPlan ? '<a class="btn" href="/hearings.html' + query({ plan: 1 }) + '">+ Запланировать заседание</a>' : '')
            + '</div></div>'
            + '<section class="card"><form class="filters" id="filters" novalidate>' + period
            + field('Судья', select('judgeId', employeeOptions(judges, { selected: state.judgeId })))
            + field('Зал', select('courtroomId', options(rooms.map((room) => ({ value: room.id, label: room.name })), { selected: state.courtroomId, placeholder: '— все —' })))
            + field('Состояние', select('status', options(
                Object.entries(HEARING_STATUS).map(([code, item]) => ({ value: code, label: item.name })),
                { selected: state.status, placeholder: '— все —' },
            )))
            + '<button type="submit" class="btn">Применить</button>'
            + '<div class="btn-group">' + activeView('week', 'Неделя') + activeView('list', 'Список') + '</div>'
            + '</form><div class="card-body tight" id="result"></div></section>';
        root.querySelector('#filters').addEventListener('submit', (event) => {
            event.preventDefault();
            const form = event.target.elements;
            // для недели достаточно любой даты внутри неё — период начинается с понедельника
            state.from = form.from.value ? toDateInput(mondayOf(localDate(form.from.value)).toISOString()) : '';
            state.to = state.view === 'list' ? form.to.value : '';
            state.judgeId = form.judgeId.value;
            state.courtroomId = form.courtroomId.value;
            state.status = form.status.value;
            state.page = 0;
            saveState();
            load();
        });
        await load();
    }

    /** Запоминает период и фильтры в адресе страницы. */
    function saveState() {
        window.history.replaceState(null, '', '/hearings.html' + query({
            view: state.view === 'week' ? '' : 'list', from: state.from, to: state.view === 'list' ? state.to : '', judgeId: state.judgeId,
            courtroomId: state.courtroomId, status: state.status, page: state.page || '',
        }));
    }

    /** Сдвигает показанную неделю на семь дней вперёд или назад. */
    async function shiftWeek(days) {
        state.from = toDateInput(daysLater(localDate(state.from), days).toISOString());
        state.page = 0;
        saveState();
        await render();
    }

    /** Переключает режим просмотра; у списка нет границы периода — ставим 60 дней. */
    async function switchView(view) {
        state.view = view;
        state.page = 0;
        if (view === 'list' && !state.to) {
            state.to = toDateInput(daysLater(localDate(state.from), 60).toISOString());
        }
        saveState();
        await render();
    }

    /** Загружает заседания за период и рисует неделю или список. */
    async function load() {
        const result = root.querySelector('#result');
        result.innerHTML = loadingHtml();
        const start = localDate(state.from);
        const end = state.view === 'week' ? daysLater(start, 7) : daysLater(localDate(state.to), 1);
        const filters = {
            from: start.toISOString(),
            to: end.toISOString(),
            judgeId: state.judgeId,
            courtroomId: state.courtroomId,
            status: state.status,
        };
        if (state.view === 'week') {
            // в сетке недели должны быть все заседания периода: страницы читаются до конца
            let loaded;
            try {
                loaded = await getAll('/api/hearings', { params: filters, pageSize: WEEK_LIMIT });
            } catch (error) {
                result.innerHTML = alertHtml('error', esc(error.message));
                return;
            }
            result.innerHTML = loaded.complete ? '' : alertHtml('warning', 'Показаны первые ' + loaded.items.length + ' заседаний. Уточните фильтры.');
            result.append(weekBoard(start, loaded.items));
            return;
        }
        let data;
        try {
            data = await get('/api/hearings' + query({ ...filters, page: state.page, size: PAGE_SIZE }));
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
            { title: 'Начало', nowrap: true, cell: (hearing) => linkHtml('/hearing.html?id=' + hearing.id, formatDateTime(hearing.startsAt)) },
            { title: 'Окончание', nowrap: true, cell: (hearing) => esc(formatDateTime(hearing.endsAt)) },
            { title: 'Дело', cell: (hearing) => linkHtml('/case.html?id=' + hearing.caseId, hearing.caseNumber) },
            {
                title: 'Статус',
                nowrap: true,
                cell: (hearing) => badgeHtml(statusOf(HEARING_STATUS, hearing.status).name, statusOf(HEARING_STATUS, hearing.status).color),
            },
            { title: 'Судья', cell: (hearing) => esc(hearing.judgeName) },
            { title: 'Зал', cell: (hearing) => esc(hearing.courtroomName) },
            { title: 'Итог', cell: (hearing) => esc(hearing.resultSummary || '') },
        ], data.content, {
            empty: 'Заседания за период не найдены',
            onRowClick: (hearing) => {
                window.location.href = '/hearing.html?id=' + hearing.id;
            },
        }));
        result.append(pagination(data.page, data.totalPages, data.totalElements, (page) => {
            state.page = page;
            saveState();
            load();
        }));
    }

    /** Доска недели: семь дней, в каждом — заседания этого дня по времени. */
    function weekBoard(start, hearings) {
        const today = toDateInput(new Date().toISOString());
        return html('<div class="week">' + [0, 1, 2, 3, 4, 5, 6].map((offset) => {
            const day = daysLater(start, offset);
            const nextDay = daysLater(day, 1);
            const items = hearings.filter((hearing) => {
                const time = new Date(hearing.startsAt).getTime();
                return time >= day.getTime() && time < nextDay.getTime();
            });
            return '<div class="week-day' + (toDateInput(day.toISOString()) === today ? ' today' : '') + '">'
                + '<div class="week-day-head">' + WEEKDAYS[day.getDay()] + ', ' + dayLabel(day)
                + '<span class="small">' + (items.length ? 'заседаний: ' + items.length : '') + '</span></div>'
                + (items.length ? items.map(weekItem).join('') : '<div class="week-empty">Нет заседаний</div>')
                + '</div>';
        }).join('') + '</div>');
    }

    /** Заседание на доске недели. */
    function weekItem(hearing) {
        return '<a class="week-item ' + esc(hearing.status) + '" href="/hearing.html?id=' + hearing.id + '">'
            + '<time>' + esc(formatTime(hearing.startsAt)) + '–' + esc(formatTime(hearing.endsAt)) + '</time>'
            + '<strong>' + esc(hearing.caseNumber) + '</strong>'
            + '<div>' + esc(hearing.courtroomName) + ' · ' + esc(hearing.judgeName) + '</div></a>';
    }

    /**
     * Диалог планирования заседания (FR-16, FR-17). Заседание планируется по делу, переданному в суд;
     * конфликт судьи или зала отклонит сервер, участники дела получат уведомления.
     */
    async function planHearing() {
        // заседание планируется для дела, переданного в суд или уже в судебном рассмотрении
        const statuses = ['transferred_to_court', 'hearing'];
        const eligible = await get('/api/cases' + query({ statusCode: statuses.join(','), size: 1 }));
        if (!eligible.totalElements) {
            toast('Нет дел, переданных в суд', 'warning');
            return;
        }
        // дело можно выбрать заранее — из карточки дела
        let preset = null;
        if (presetCase) {
            try {
                const card = await get('/api/cases/' + presetCase);
                if (statuses.includes(card.case.statusCode)) {
                    preset = { value: card.case.id, label: card.case.caseNumber };
                }
            } catch (error) {
                // дело недоступно или удалено — тогда его выбирают в самой форме
            }
        }
        const courtrooms = ctx.dicts.courtrooms.filter((room) => room.active);
        const start = daysLater(new Date(), 1);
        start.setHours(10, 0, 0, 0);
        const end = new Date(start);
        end.setHours(11, 0, 0, 0);
        const planned = await formDialog({
            title: 'Планирование судебного заседания',
            submitText: 'Запланировать',
            body: alertHtml('info', 'Участники дела получат уведомление. На одно время судьи или зала можно назначить только одно заседание.')
                + '<div class="form-grid">'
                + field('Дело', pickerHtml('caseId', { placeholder: 'Номер или описание дела', required: true }), {
                    required: true,
                    wide: true,
                    hint: 'Только дела, переданные в суд или уже в судебном рассмотрении',
                })
                + field('Судья', select('judgeId', employeeOptions(judges)), { required: true })
                + field('Зал', select('courtroomId', options(courtrooms.map((room) => ({ value: room.id, label: room.name })), { placeholder: '— выберите зал —' })), {
                    required: true,
                })
                + field('Начало', input('startsAt', 'datetime-local', { value: toDateTimeInput(start.toISOString()) }), { required: true })
                + field('Окончание', input('endsAt', 'datetime-local', { value: toDateTimeInput(end.toISOString()) }), { required: true })
                + '</div>',
            afterOpen: (form) => attachPicker(form.querySelector('.picker'), {
                search: (text, page) => get('/api/cases' + query({ query: text, statusCode: statuses.join(','), page, size: PICKER_PAGE })),
                item: (item) => ({ value: item.id, label: item.caseNumber + ' — ' + item.categoryName }),
                preset,
            }),
            onSubmit: (values) => post('/api/hearings', {
                caseId: values.caseId,
                judgeId: values.judgeId,
                courtroomId: values.courtroomId,
                startsAt: fromDateTimeInput(values.startsAt),
                endsAt: fromDateTimeInput(values.endsAt),
            }),
        });
        if (planned) {
            toast('Заседание запланировано. Участники получат уведомления.', 'success');
            window.location.href = '/hearing.html?id=' + planned.id;
        }
    }
});
