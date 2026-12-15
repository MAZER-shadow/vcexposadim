// Карточка дела (UC-2): стадии дела и всё, что к нему относится, — участники, сроки, доказательства,
// прокурор, заседания, приговор и история статусов.
// Действия показываются по тем же правилам, которые сервер проверяет при выполнении запроса.

import { ApiError, get, patch, post } from '../api.js';
import {
    ADMISSIBILITY, CASE_STATUS, DEADLINE_STATUS, DEADLINE_TYPE, HEARING_STATUS, VERDICT_OUTCOME, formatDate, formatDateTime,
    PROCEDURAL_ROLE_COLORS, fromDateTimeInput, statusOf, toDateInput, toDateTimeInput,
} from '../format.js';
import { prosecutorAssignmentDialog, stepperHtml } from '../parts.js';
import { startPage } from '../shell.js';
import {
    actionButton, alertHtml, attachPicker, badgeHtml, buttonHtml, confirmDialog, dictOptions, emptyHtml, esc, fallbackPage, field, formDialog,
    html, initTabs, input, kvHtml, linkHtml, loadingHtml, onAction, options, pagination, param, PICKER_PAGE, pickerHtml, query, select,
    table, textarea, toast,
} from '../ui.js';

const caseId = Number(param('id'));

const PAGE_SIZE = 20;

/** Вкладки карточки дела: идентификатор (он же якорь в адресе) и заголовок. */
const TABS = [
    ['persons', 'Участники'],
    ['deadlines', 'Сроки'],
    ['evidence', 'Доказательства'],
    ['prosecutor', 'Прокурор'],
    ['hearings', 'Заседания'],
    ['verdict', 'Приговор'],
    ['history', 'История статусов'],
];

/**
 * Вкладки с записями постранично: идентификатор вкладки и адрес её страницы.
 * Карточка дела приносит для них только числа — сами записи вкладка грузит, когда её открывают.
 */
const PAGED_TABS = {
    persons: '/persons',
    deadlines: '/deadlines',
    evidence: '/evidence',
    hearings: '/hearings',
};

/** Сообщение пустой вкладки. */
const EMPTY_TEXT = {
    persons: 'Участники не добавлены',
    deadlines: 'Контрольные сроки не заданы',
    evidence: 'Доказательства не зарегистрированы',
    hearings: 'Заседания по делу не запланированы',
};

/** Значение списка «Тип срока», при котором показывается поле своего типа. */
const OWN_DEADLINE_TYPE = 'own';

/** Следующая стадия, на которую дело переводит сотрудник; завершение и архив — только через приговор (FR-04). */
const NEXT_STATUS = { registered: 'investigation', investigation: 'transferred_to_court', transferred_to_court: 'hearing' };

startPage(async (ctx) => {
    const root = document.getElementById('page');
    if (!Number.isInteger(caseId) || caseId <= 0) {
        root.innerHTML = '<section class="card page-error"><h1>Дело не указано</h1><p>Откройте дело из реестра.</p>'
            + '<p><a href="/cases.html">Перейти к реестру дел</a></p></section>';
        return;
    }
    root.innerHTML = loadingHtml('Загрузка дела…');
    let data = await loadAll();

    // Номер страницы каждой вкладки лежит в адресе рядом с делом; записи хранятся только для открытой страницы —
    // действия над записью берут её со своей страницы, а не из карточки дела
    const pages = {};
    const rows = {};
    const requests = {};
    Object.keys(PAGED_TABS).forEach((tab) => {
        pages[tab] = Number(param(tab + 'Page') || 0);
    });

    onAction(root, {
        edit: editCase,
        move: () => moveStatus(NEXT_STATUS[data.card.case.statusCode]),
        'link-person': linkPerson,
        unlink: (button) => unlinkPerson(button.dataset.person, button.dataset.role),
        'add-deadline': createDeadline,
        'complete-deadline': (button) => closeDeadline(button.dataset.id, 'complete'),
        'cancel-deadline': (button) => closeDeadline(button.dataset.id, 'cancel'),
        'add-evidence': createEvidence,
        'assign-prosecutor': async () => {
            if (await prosecutorAssignmentDialog(caseId, data.card.case.caseNumber)) {
                await reload();
            }
        },
        'register-verdict': registerVerdict,
    });
    render();

    /** Загружает карточку и связанное: приговор, архивную запись и историю назначений прокурора. */
    async function loadAll() {
        const [card, verdict, archive, assignments] = await Promise.all([
            get('/api/cases/' + caseId),
            get('/api/cases/' + caseId + '/verdict'),
            get('/api/cases/' + caseId + '/archive'),
            get('/api/cases/' + caseId + '/prosecutor/history'),
        ]);
        return { card, verdict, archive, assignments };
    }

    /** Перечитывает данные и рисует карточку заново; открытая вкладка сохраняется в адресе страницы. */
    async function reload() {
        data = await loadAll();
        render();
    }

    /** Что текущий сотрудник может делать с делом — те же правила, что проверяет сервер. */
    function permissions(item) {
        const isAdmin = ctx.isAdmin();
        const owner = ctx.can('INVESTIGATOR') && item.investigatorId === ctx.user.id;
        const stage = item.statusCode;
        return {
            // реквизиты дела, участники и сроки
            edit: isAdmin || owner,
            // регистрация доказательств и файлов к ним
            evidence: isAdmin || owner || ctx.can('EVIDENCE_OFFICER'),
            moveNext: (isAdmin || owner) && ['registered', 'investigation'].includes(stage),
            moveToHearing: ctx.can('COURT_CLERK', 'JUDGE', 'ADMIN') && stage === 'transferred_to_court',
            planHearing: ctx.can('COURT_CLERK', 'ADMIN') && ['transferred_to_court', 'hearing'].includes(stage),
            verdict: ctx.can('JUDGE') && stage === 'hearing',
            assignProsecutor: ctx.can('PROSECUTOR_HEAD', 'ADMIN'),
            completeDeadline: ctx.can('INVESTIGATOR', 'PROSECUTOR', 'PROSECUTOR_HEAD', 'ADMIN'),
            cancelDeadline: isAdmin || owner,
        };
    }

    /** Рисует карточку целиком: шапку страницы, стадию дела и вкладки. */
    function render() {
        const item = data.card.case;
        const status = statusOf(CASE_STATUS, item.statusCode);
        const next = NEXT_STATUS[item.statusCode];
        const allowed = permissions(item);
        const canMove = allowed.moveNext || allowed.moveToHearing;

        root.innerHTML = '<div class="page-head"><div><h1>Дело ' + esc(item.caseNumber) + '</h1><p class="page-subtitle">Зарегистрировано '
            + esc(formatDate(item.registrationDate)) + ' · ' + esc(item.categoryName) + ' · ст. ' + esc(item.articleCode) + '</p></div>'
            + '<div class="page-actions">'
            + (allowed.edit ? actionButton('Изменить реквизиты', 'edit') : '')
            + (allowed.planHearing
                ? '<a class="btn btn-secondary" href="/hearings.html' + query({ plan: 1, caseId }) + '">Запланировать заседание</a>' : '')
            + (canMove && next
                ? '<button type="button" class="btn" data-action="move">Перевести на «' + esc(statusOf(CASE_STATUS, next).name) + '»</button>' : '')
            + '</div></div>'
            + '<section class="card mb-16"><div class="card-header"><h2>Стадия дела</h2><div class="card-actions">'
            + badgeHtml(status.name, status.color) + '</div></div>'
            + '<div class="card-body">' + stepperHtml(item.statusCode)
            + '<p class="muted small mt-8">Последнее изменение: ' + esc(formatDateTime(item.updatedAt)) + '</p><hr>'
            + kvHtml([
                ['Категория', esc(item.categoryName)],
                ['Статья УК', esc(item.articleCode)],
                ['Следователь', esc(item.investigatorName)],
                ['Подразделение', item.departmentName ? esc(item.departmentName) : null],
                ['Прокурор', item.prosecutorName ? esc(item.prosecutorName) : null],
                ['Срок расследования', esc(formatDate(item.investigationDeadline))],
                ['Срок давности', esc(formatDate(item.limitationDate))],
                ['Описание', item.shortDescription ? '<span class="pre-wrap">' + esc(item.shortDescription) + '</span>' : null],
            ])
            + '</div></section>'
            + '<section class="card"><div class="tabs">' + TABS.map(([id, label]) => tabButton(id, label)).join('') + '</div>'
            + TABS.map(([id]) => '<div class="tab-panel" id="' + id + '"><div class="panel-toolbar">' + toolbar(id) + '</div>'
                + '<div class="panel-body"></div></div>').join('')
            + '</section>';
        fillPanels();
        initTabs(root, { onChange: loadTab });
    }

    /** Запоминает номера страниц вкладок в адресе страницы; открытая вкладка остаётся в якоре. */
    function savePages() {
        const params = new URLSearchParams(window.location.search);
        Object.entries(pages).forEach(([tab, page]) => {
            if (page) {
                params.set(tab + 'Page', page);
            } else {
                params.delete(tab + 'Page');
            }
        });
        window.history.replaceState(null, '', window.location.pathname + '?' + params.toString() + window.location.hash);
    }

    /** Загружает страницу записей вкладки и рисует таблицу с переключателем страниц. */
    async function loadTab(tab) {
        if (!PAGED_TABS[tab]) {
            return;
        }
        const ticket = (requests[tab] || 0) + 1;
        requests[tab] = ticket;
        const body = panelBody(tab);
        body.innerHTML = loadingHtml();
        let pageData;
        try {
            pageData = await get('/api/cases/' + caseId + PAGED_TABS[tab] + query({ page: pages[tab], size: PAGE_SIZE }));
        } catch (error) {
            body.innerHTML = alertHtml('error', esc(error.message));
            return;
        }
        if (requests[tab] !== ticket) {
            return; // по этой вкладке уже ждут другую страницу
        }
        // после закрытия последней записи на последней странице список уходит на страницу назад
        const fallback = fallbackPage(pageData);
        if (fallback !== null) {
            pages[tab] = fallback;
            savePages();
            await loadTab(tab);
            return;
        }
        rows[tab] = pageData.content;
        body.innerHTML = '';
        body.append(table(tabColumns(tab), pageData.content, { empty: EMPTY_TEXT[tab] }));
        body.append(pagination(pageData.page, pageData.totalPages, pageData.totalElements, (next) => {
            pages[tab] = next;
            savePages();
            loadTab(tab);
        }));
    }

    /** Кнопка вкладки с числом записей — его карточка дела приносит для ярлыков. */
    function tabButton(id, label) {
        return '<button type="button" data-tab="' + id + '">' + esc(label)
            + (data.card.counts[id] !== undefined ? '<span class="count">' + data.card.counts[id] + '</span>' : '') + '</button>';
    }

    /** Кнопки действий над вкладкой — только разрешённые роли. */
    function toolbar(tab) {
        const allowed = permissions(data.card.case);
        switch (tab) {
            case 'persons':
                return allowed.edit ? actionButton('+ Добавить участника', 'link-person') : '';
            case 'deadlines':
                return allowed.edit ? actionButton('+ Задать срок', 'add-deadline') : '';
            case 'evidence':
                return allowed.evidence ? actionButton('+ Зарегистрировать доказательство', 'add-evidence') : '';
            case 'prosecutor':
                return allowed.assignProsecutor ? actionButton('Назначить прокурора', 'assign-prosecutor') : '';
            case 'verdict':
                return allowed.verdict && !data.verdict
                    ? '<button type="button" class="btn" data-action="register-verdict">Зарегистрировать приговор</button>' : '';
            default:
                return '';
        }
    }

    /** Элемент с содержимым вкладки по её идентификатору. */
    function panelBody(id) {
        return root.querySelector('#' + id + ' .panel-body');
    }

    /** Столбцы таблицы вкладки с записями. */
    function tabColumns(tab) {
        const allowed = permissions(data.card.case);
        if (tab === 'persons') {
            return [
                { title: 'ФИО', cell: (person) => linkHtml('/persons.html?id=' + person.personId, person.fullName) },
                {
                    title: 'Процессуальная роль',
                    nowrap: true,
                    cell: (person) => badgeHtml(person.proceduralRoleName, PROCEDURAL_ROLE_COLORS[person.proceduralRoleCode] || 'gray'),
                },
                {
                    title: 'Действует',
                    nowrap: true,
                    cell: (person) => esc(formatDate(person.validFrom)) + ' — '
                        + (person.validTo ? esc(formatDate(person.validTo)) : 'по наст. время'),
                },
                {
                    title: 'Состояние',
                    nowrap: true,
                    // дата окончания включительна: закрытая сегодня роль действует до конца дня
                    cell: (person) => badgeHtml(
                        person.active ? (person.validTo ? 'Действует до ' + formatDate(person.validTo) : 'Действует') : 'Роль закрыта',
                        person.active ? 'green' : 'gray',
                    ),
                },
                { title: 'Заметка', cell: (person) => esc(person.note || '') },
                {
                    title: '',
                    nowrap: true,
                    // закрыть можно только роль без даты окончания — повторно сервер откажет
                    cell: (person) => (allowed.edit && person.validTo == null
                        ? buttonHtml('Закрыть роль', 'unlink', 'data-person="' + person.personId + '" data-role="' + esc(person.proceduralRoleCode) + '"') : ''),
                },
            ];
        }
        if (tab === 'deadlines') {
            return [
                { title: 'Тип срока', cell: (deadline) => esc(DEADLINE_TYPE[deadline.deadlineType] || deadline.deadlineType) },
                { title: 'Что нужно сделать', cell: (deadline) => esc(deadline.description) },
                {
                    title: 'Срок',
                    nowrap: true,
                    cell: (deadline) => '<span' + (deadline.status === 'overdue' ? ' class="text-danger"' : '') + '>'
                        + esc(formatDateTime(deadline.dueAt)) + '</span>',
                },
                {
                    title: 'Статус',
                    nowrap: true,
                    cell: (deadline) => badgeHtml(statusOf(DEADLINE_STATUS, deadline.status).name, statusOf(DEADLINE_STATUS, deadline.status).color),
                },
                { title: 'Кто задал', cell: (deadline) => esc(deadline.createdByName || '—') },
                {
                    title: '',
                    nowrap: true,
                    cell: (deadline) => {
                        if (deadline.status !== 'open' && deadline.status !== 'overdue') {
                            return '';
                        }
                        return (allowed.completeDeadline ? buttonHtml('Исполнен', 'complete-deadline', 'data-id="' + deadline.id + '"') : '')
                            + (allowed.cancelDeadline ? buttonHtml('Отменить', 'cancel-deadline', 'data-id="' + deadline.id + '"') : '');
                    },
                },
            ];
        }
        if (tab === 'evidence') {
            return [
                {
                    title: 'Доказательство',
                    cell: (item) => linkHtml('/evidence.html?id=' + item.id, item.description) + (item.lost ? ' ' + badgeHtml('Утеряно', 'red') : ''),
                },
                { title: 'Тип', cell: (item) => esc(item.evidenceTypeName) },
                {
                    title: 'Допуск',
                    nowrap: true,
                    cell: (item) => badgeHtml(statusOf(ADMISSIBILITY, item.admissibilityStatus).name, statusOf(ADMISSIBILITY, item.admissibilityStatus).color),
                },
                { title: 'Держатель', cell: (item) => esc(item.currentCustodianName) },
                { title: 'Место хранения', cell: (item) => esc(item.currentLocation) },
                { title: 'Срок хранения', nowrap: true, cell: (item) => esc(formatDate(item.storageExpiresAt)) },
                { title: 'Файлов', nowrap: true, cell: (item) => esc(item.fileCount) },
            ];
        }
        return [
            { title: 'Начало', nowrap: true, cell: (hearing) => linkHtml('/hearing.html?id=' + hearing.id, formatDateTime(hearing.startsAt)) },
            { title: 'Окончание', nowrap: true, cell: (hearing) => esc(formatDateTime(hearing.endsAt)) },
            {
                title: 'Статус',
                nowrap: true,
                cell: (hearing) => badgeHtml(statusOf(HEARING_STATUS, hearing.status).name, statusOf(HEARING_STATUS, hearing.status).color),
            },
            { title: 'Судья', cell: (hearing) => esc(hearing.judgeName) },
            { title: 'Зал', cell: (hearing) => esc(hearing.courtroomName) },
            { title: 'Итог', cell: (hearing) => esc(hearing.resultSummary || '') },
        ];
    }

    /** Заполняет вкладки без записей постранично: прокурора, приговор и историю статусов. */
    function fillPanels() {
        const card = data.card;
        const allowed = permissions(card.case);

        // Прокурор: действующее назначение и история
        const assignment = card.prosecutorAssignment;
        const prosecutor = panelBody('prosecutor');
        prosecutor.innerHTML = assignment
            ? kvHtml([
                ['Прокурор', esc(assignment.prosecutorName)],
                ['Назначил', esc(assignment.assignedByName)],
                ['Дата назначения', esc(formatDateTime(assignment.assignedAt))],
                ['Причина', assignment.reason ? esc(assignment.reason) : null],
            ])
            : emptyHtml('Прокурор на дело не назначен');
        if (data.assignments.length) {
            prosecutor.append(html('<h3 class="mt-16">История назначений</h3>'));
            prosecutor.append(table([
                { title: 'Прокурор', cell: (item) => esc(item.prosecutorName) },
                { title: 'Назначил', cell: (item) => esc(item.assignedByName) },
                { title: 'Дата назначения', nowrap: true, cell: (item) => esc(formatDateTime(item.assignedAt)) },
                {
                    title: 'Действует до',
                    nowrap: true,
                    cell: (item) => (item.endedAt ? esc(formatDateTime(item.endedAt)) : '<span class="muted">по наст. время</span>'),
                },
                { title: 'Причина', cell: (item) => esc(item.reason || '') },
            ], data.assignments));
        }

        // Приговор и архивная запись
        const verdictPanel = panelBody('verdict');
        if (data.verdict) {
            const outcome = statusOf(VERDICT_OUTCOME, data.verdict.outcome);
            verdictPanel.innerHTML = kvHtml([
                ['Дата приговора', esc(formatDate(data.verdict.verdictDate))],
                ['Результат', badgeHtml(outcome.name, outcome.color)],
                ['Наказание', data.verdict.penaltyDescription ? esc(data.verdict.penaltyDescription) : null],
                ['Срок лишения свободы', data.verdict.imprisonmentMonths !== null && data.verdict.imprisonmentMonths !== undefined
                    ? esc(data.verdict.imprisonmentMonths) + ' мес.' : null],
                ['Вступил в силу', data.verdict.effectiveDate ? esc(formatDate(data.verdict.effectiveDate)) : null],
                ['Судья', esc(data.verdict.judgeName)],
                ['Документ приговора', data.verdict.documentAttached ? badgeHtml('Приложен', 'green') : '<span class="muted">не приложен</span>'],
            ]) + '<h3 class="mt-16">Описательная часть</h3><p class="pre-wrap">' + esc(data.verdict.summary) + '</p>';
            if (data.archive) {
                verdictPanel.innerHTML += '<h3 class="mt-16">Архивная запись</h3>' + kvHtml([
                    ['Архивный номер', esc(data.archive.archiveNumber)],
                    ['Дата архивирования', esc(formatDateTime(data.archive.archivedAt))],
                    ['Кто архивировал', data.archive.archivedByEmployeeName ? esc(data.archive.archivedByEmployeeName) : null],
                    ['Аннотация', data.archive.annotation ? '<span class="pre-wrap">' + esc(data.archive.annotation) + '</span>' : null],
                ]);
            }
        } else if (allowed.verdict) {
            verdictPanel.innerHTML = alertHtml('info', 'Дело находится в судебном рассмотрении. После регистрации приговора оно завершится и попадёт в архив.');
        } else {
            verdictPanel.innerHTML = emptyHtml('Приговор по делу ещё не зарегистрирован');
        }

        // История статусов — самые свежие изменения сверху
        panelBody('history').innerHTML = card.statusHistory.length
            ? '<ul class="timeline">' + card.statusHistory.slice().reverse().map((change) => '<li><time>' + esc(formatDateTime(change.changedAt)) + '</time>'
                + '<div><strong>' + esc(change.oldStatusName || '—') + ' → ' + esc(change.newStatusName) + '</strong>'
                + (change.changedByEmployeeName ? ' · ' + esc(change.changedByEmployeeName) : '') + '</div>'
                + (change.comment ? '<div class="muted small">' + esc(change.comment) + '</div>' : '') + '</li>').join('') + '</ul>'
            : emptyHtml('История статусов пуста');
    }

    /** Диалог изменения реквизитов дела: статья, категория, сроки и описание. Номер и статус не меняются. */
    async function editCase() {
        const item = data.card.case;
        const minDate = 'min="' + toDateInput(item.registrationDate) + '"';
        const updated = await formDialog({
            title: 'Реквизиты дела ' + item.caseNumber,
            submitText: 'Сохранить',
            body: '<div class="form-grid">'
                + field('Статья УК', input('articleCode', 'text', { value: item.articleCode }), { required: true })
                + field('Категория', select('categoryCode', dictOptions(ctx.dicts.caseCategories, { selected: item.categoryCode, placeholder: null })), { required: true })
                + field('Срок расследования', input('investigationDeadline', 'date', { value: toDateInput(item.investigationDeadline), attributes: minDate }))
                + field('Срок давности', input('limitationDate', 'date', { value: toDateInput(item.limitationDate), attributes: minDate }))
                + field('Краткое описание', textarea('shortDescription', { value: item.shortDescription || '', rows: 4 }), { wide: true })
                + '</div>',
            onSubmit: (values) => patch('/api/cases/' + caseId, values),
        });
        if (updated) {
            toast('Реквизиты дела сохранены', 'success');
            await reload();
        }
    }

    /** Переводит дело на следующую стадию (FR-04) после подтверждения сотрудника. */
    async function moveStatus(target) {
        if (!target) {
            return;
        }
        const item = data.card.case;
        const from = statusOf(CASE_STATUS, item.statusCode).name;
        const to = statusOf(CASE_STATUS, target).name;
        const confirmed = await confirmDialog({
            title: 'Смена стадии дела',
            text: 'Дело <strong>' + esc(item.caseNumber) + '</strong> перейдёт со стадии «' + esc(from) + '» на стадию «' + esc(to) + '».',
            confirmText: 'Перевести на «' + esc(to) + '»',
        });
        if (!confirmed) {
            return;
        }
        await post('/api/cases/' + caseId + '/status', { statusCode: target });
        toast('Дело переведено на стадию «' + to + '»', 'success');
        await reload();
    }

    /** Диалог добавления участника дела с процессуальной ролью (FR-05); лицо выбирают поиском по всему списку лиц. */
    async function linkPerson() {
        const today = toDateInput(new Date().toISOString());
        const linked = await formDialog({
            title: 'Добавление участника дела',
            submitText: 'Добавить',
            body: '<div class="form-grid">'
                + field('Лицо', pickerHtml('personId', { placeholder: 'Фамилия или имя', required: true }), {
                    required: true,
                    wide: true,
                    hint: 'В подписи — число дел лица. Лица нет в списке — сначала добавьте его в разделе «Лица»',
                })
                + field('Процессуальная роль', select('proceduralRoleCode', dictOptions(ctx.dicts.proceduralRoles)), {
                    required: true,
                    hint: 'Роль хранится отдельно для каждой связи лица с делом',
                })
                + field('Действует с', input('validFrom', 'date', { value: today }), { hint: 'По умолчанию — сегодня' })
                + field('Действует по', input('validTo', 'date', { attributes: 'min="' + today + '"' }))
                + field('Заметка', textarea('note', { rows: 2 }), { wide: true })
                + '</div>',
            afterOpen: (form) => attachPicker(form.querySelector('.picker'), {
                search: (text, page) => get('/api/persons' + query({ query: text, page, size: PICKER_PAGE })),
                item: (person) => ({ value: person.id, label: person.fullName + ' (дел: ' + person.caseCount + ')' }),
            }),
            onSubmit: (values) => post('/api/cases/' + caseId + '/persons', values),
        });
        if (linked) {
            toast('Участник добавлен', 'success');
            await reload();
        }
    }

    /** Закрывает роль лица в деле: дата окончания — сегодня, запись об участии остаётся в истории. */
    async function unlinkPerson(personId, roleCode) {
        const person = rows.persons.find((item) => String(item.personId) === String(personId) && item.proceduralRoleCode === roleCode);
        const confirmed = await confirmDialog({
            title: 'Закрытие роли участника',
            text: 'Роль «' + esc(person.proceduralRoleName) + '» лица ' + esc(person.fullName)
                + ' закроется сегодня и будет действовать до конца дня. Запись об участии останется в истории.',
            confirmText: 'Закрыть роль',
        });
        if (!confirmed) {
            return;
        }
        await post('/api/cases/' + caseId + '/persons/' + personId + '/unlink', { proceduralRoleCode: roleCode });
        toast('Роль участника закрыта', 'success');
        await reload();
    }

    /** Диалог нового контрольного срока (FR-06): напоминания создаёт суточная процедура этапа 2. */
    async function createDeadline() {
        const created = await formDialog({
            title: 'Новый контрольный срок',
            submitText: 'Задать срок',
            body: '<div class="form-grid">'
                + field('Тип срока', select('deadlineType', options(
                    Object.entries(DEADLINE_TYPE).map(([code, name]) => ({ value: code, label: name })).concat({ value: OWN_DEADLINE_TYPE, label: 'Другой тип…' }),
                )), { required: true })
                + field('Когда наступает', input('dueAt', 'datetime-local'), { required: true })
                // поле своего типа показывается только при выборе «Другой тип…»
                + '<div class="own-type-wrap" hidden>' + field('Свой тип срока', input('ownType', 'text', { attributes: 'maxlength="40"' })) + '</div>'
                + field('Что нужно сделать', textarea('description', { rows: 3 }), { required: true, wide: true })
                + '</div>',
            afterOpen: (form) => {
                const type = form.elements.deadlineType;
                const ownType = form.querySelector('.own-type-wrap');
                const showOwnType = () => { ownType.hidden = type.value !== OWN_DEADLINE_TYPE; };
                type.addEventListener('change', showOwnType);
                showOwnType();
            },
            onSubmit: (values) => {
                const deadlineType = values.deadlineType === OWN_DEADLINE_TYPE ? values.ownType : values.deadlineType;
                if (!deadlineType) {
                    throw new ApiError(400, 'Укажите свой тип срока');
                }
                delete values.ownType;
                return post('/api/cases/' + caseId + '/deadlines', { ...values, deadlineType, dueAt: fromDateTimeInput(values.dueAt) });
            },
        });
        if (created) {
            toast('Контрольный срок задан', 'success');
            await reload();
        }
    }

    /** Закрывает срок исполненным или отменяет его. */
    async function closeDeadline(deadlineId, action) {
        if (action === 'cancel') {
            const deadline = rows.deadlines.find((item) => String(item.id) === String(deadlineId));
            const confirmed = await confirmDialog({
                title: 'Отмена срока',
                text: 'Срок «' + esc(deadline.description) + '» будет отменён. Напоминания по нему больше не придут.',
                confirmText: 'Отменить срок',
                danger: true,
            });
            if (!confirmed) {
                return;
            }
        }
        await post('/api/deadlines/' + deadlineId + '/' + action);
        toast(action === 'cancel' ? 'Срок отменён' : 'Срок закрыт как исполненный', 'success');
        await reload();
    }

    /** Диалог регистрации доказательства (FR-07): регистратор становится первым держателем. */
    async function createEvidence() {
        const today = toDateInput(new Date().toISOString());
        const created = await formDialog({
            title: 'Регистрация доказательства',
            submitText: 'Зарегистрировать',
            body: '<div class="form-grid">'
                + field('Тип доказательства', select('evidenceTypeCode', dictOptions(ctx.dicts.evidenceTypes)), { required: true })
                + field('Когда получено', input('receivedAt', 'datetime-local', { value: toDateTimeInput(new Date().toISOString()) }), { hint: 'По умолчанию — сейчас' })
                + field('Место хранения', input('location', 'text', { placeholder: 'Сейф 12, ящик 3' }), { required: true })
                + field('Срок хранения', input('storageExpiresAt', 'date', { attributes: 'min="' + today + '"' }), { hint: 'За 3 дня до срока придёт напоминание держателю' })
                + field('Описание', textarea('description', { rows: 4 }), { required: true, wide: true })
                + '</div>',
            onSubmit: (values) => post('/api/evidences', { caseId, ...values, receivedAt: fromDateTimeInput(values.receivedAt) }),
        });
        if (created) {
            window.location.href = '/evidence.html?id=' + created.id;
        }
    }

    /**
     * Диалог регистрации итогового приговора (FR-19). Запрос уходит составным: часть request — JSON,
     * часть document — необязательный файл. Судьёй становится текущий сотрудник.
     */
    async function registerVerdict() {
        const today = toDateInput(new Date().toISOString());
        const registered = await formDialog({
            title: 'Регистрация итогового приговора',
            submitText: 'Зарегистрировать приговор',
            wide: true,
            body: alertHtml('warning', 'После регистрации приговора дело завершится и попадёт в архив. Итоговый приговор регистрируется один раз.')
                + '<div class="form-grid">'
                + field('Дата приговора', input('verdictDate', 'date', { value: today, attributes: 'max="' + today + '"' }), { required: true })
                + field('Результат', select('outcome', options(
                    Object.entries(VERDICT_OUTCOME).map(([code, item]) => ({ value: code, label: item.name })),
                    { placeholder: '— выберите —' },
                )), { required: true })
                + field('Наказание', input('penaltyDescription', 'text'), { hint: 'Обязательно для обвинительного приговора' })
                + field('Срок лишения свободы, месяцев', input('imprisonmentMonths', 'number', { attributes: 'min="0" max="6000"' }), { hint: 'Только для обвинительного приговора' })
                + field('Дата вступления в силу', input('effectiveDate', 'date'))
                + field('Документ приговора', '<input type="file" name="document">', { hint: 'Файл до 1 МБ' })
                + field('Описательная часть', textarea('summary', { rows: 5 }), { required: true, wide: true })
                + '</div>',
            onSubmit: (values, form) => {
                if (values.outcome !== 'conviction' && values.imprisonmentMonths) {
                    throw new ApiError(400, 'Срок лишения свободы указывается только для обвинительного приговора');
                }
                const request = {
                    verdictDate: values.verdictDate,
                    outcome: values.outcome,
                    summary: values.summary,
                    penaltyDescription: values.penaltyDescription,
                    imprisonmentMonths: values.imprisonmentMonths,
                    effectiveDate: values.effectiveDate,
                };
                const payload = new FormData();
                payload.append('request', new Blob([JSON.stringify(request)], { type: 'application/json' }));
                const file = form.elements.document.files[0];
                if (file) {
                    payload.append('document', file);
                }
                return post('/api/cases/' + caseId + '/verdict', payload);
            },
        });
        if (registered) {
            toast('Приговор зарегистрирован. Дело завершено и передано в архив.', 'success');
            await reload();
        }
    }
});
