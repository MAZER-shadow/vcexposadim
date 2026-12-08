// Рабочий стол: сводка по роли сотрудника — дела, ближайшие заседания, уведомления и напоминания о сроках.

import { get, patch } from '../api.js';
import { startPage, refreshNotifications } from '../shell.js';
import { CASE_STATUS, HEARING_STATUS, formatDateTime, statusOf } from '../format.js';
import { badgeHtml, emptyHtml, esc, html, linkHtml, onAction, query, statCardsHtml, table } from '../ui.js';

startPage(async (ctx) => {
    const root = document.getElementById('page');
    const onlyInvestigator = ctx.roles.size === 1 && ctx.roles.has('INVESTIGATOR');

    // Быстрые действия — по тем операциям, которые доступны роли
    const quick = [];
    if (ctx.can('INVESTIGATOR', 'ADMIN')) {
        quick.push('<a class="btn" href="/cases.html?new=1">Зарегистрировать дело</a>');
    }
    if (ctx.can('COURT_CLERK', 'ADMIN')) {
        quick.push('<a class="btn" href="/hearings.html?plan=1">Запланировать заседание</a>');
    }
    if (ctx.can('PROSECUTOR_HEAD', 'ADMIN')) {
        quick.push('<a class="btn" href="/prosecutors.html#assign">Назначить прокурора</a>');
    }
    if (ctx.isAdmin()) {
        quick.push('<a class="btn btn-secondary" href="/admin.html">Учётные записи</a>');
    }

    root.innerHTML = '<div class="page-head"><div><h1>Рабочий стол</h1>'
        + '<p class="page-subtitle">' + esc(ctx.user.fullName) + ' · ' + esc(ctx.user.departmentName || 'Без подразделения') + '</p></div>'
        + '<div class="page-actions">' + quick.join('') + '</div></div>'
        + '<div class="mb-16" id="stats">' + emptyHtml('Загрузка…') + '</div>'
        + '<div class="grid grid-sidebar"><div id="main-col"></div><div id="side-col"></div></div>';

    const monthLater = new Date(Date.now() + 30 * 24 * 3600 * 1000).toISOString();
    const [cases, hearings] = await Promise.all([
        get('/api/cases?size=8'),
        get('/api/hearings' + query({ from: new Date().toISOString(), to: monthLater, size: 100 })),
    ]);

    // предстоящие заседания: отменённые и проведённые в список не попадают
    const upcoming = hearings.content.filter((hearing) => ['scheduled', 'confirmed', 'postponed'].includes(hearing.status));

    // Дела
    const caseTitle = onlyInvestigator ? 'Мои дела' : (ctx.roles.has('PROSECUTOR') ? 'Дела в моей работе' : 'Последние дела');
    const main = document.getElementById('main-col');
    main.append(html('<section class="card"><div class="card-header"><h2>' + esc(caseTitle) + '</h2>'
        + '<div class="card-actions"><a class="btn btn-ghost" href="/cases.html">Весь реестр →</a></div></div><div class="card-body tight"></div></section>'));
    main.querySelector('.card-body').append(table([
        { title: 'Номер', cell: (item) => linkHtml('/case.html?id=' + item.id, item.caseNumber) },
        { title: 'Статус', nowrap: true, cell: (item) => badgeHtml(item.statusName || statusOf(CASE_STATUS, item.statusCode).name, statusOf(CASE_STATUS, item.statusCode).color) },
        { title: 'Категория', cell: (item) => esc(item.categoryName) + '<div class="muted small">ст. ' + esc(item.articleCode) + '</div>' },
        { title: 'Следователь', cell: (item) => esc(item.investigatorName) },
        { title: 'Прокурор', cell: (item) => esc(item.prosecutorName || '—') },
    ], cases.content, { empty: onlyInvestigator ? 'У вас пока нет дел' : 'Дел нет' }));

    // Ближайшие заседания
    const hearingItems = upcoming.slice(0, 8).map((item) => '<li><div class="list-item"><div class="list-item-main">'
        + '<div><strong>' + esc(formatDateTime(item.startsAt)) + '</strong> ' + badgeHtml(statusOf(HEARING_STATUS, item.status).name, statusOf(HEARING_STATUS, item.status).color) + '</div>'
        + '<div>' + linkHtml('/case.html?id=' + item.caseId, item.caseNumber) + ' · судья ' + esc(item.judgeName) + ' · ' + esc(item.courtroomName) + '</div>'
        + '</div><div class="list-item-side"><a class="btn btn-secondary btn-sm" href="/hearing.html?id=' + item.id + '">Открыть</a></div></div></li>').join('');
    main.append(html('<section class="card"><div class="card-header"><h2>Ближайшие заседания</h2>'
        + '<div class="card-actions"><a class="btn btn-ghost" href="/hearings.html">Календарь →</a></div></div>'
        + '<ul class="list">' + (hearingItems || '<li>' + emptyHtml('На ближайшие 30 дней заседаний нет') + '</li>') + '</ul></section>'));

    // Уведомления и напоминания
    const side = document.getElementById('side-col');
    side.append(html('<section class="card"><div class="card-header"><h2>Уведомления</h2></div><ul class="list" id="notes"></ul></section>'));
    side.append(html('<section class="card"><div class="card-header"><h2>Напоминания о сроках и хранении</h2></div><ul class="list" id="reminder-list"></ul></section>'));

    /** Рисует показатели: дела и заседания известны, а непрочитанные пересчитываются после прочтения. */
    function renderStats(unreadNotes, unreadAlerts) {
        document.getElementById('stats').innerHTML = statCardsHtml([
            ['Дел доступно', cases.totalElements, onlyInvestigator ? 'зарегистрированных вами' : 'в реестре'],
            ['Ближайших заседаний', upcoming.length, 'на 30 дней вперёд'],
            ['Уведомления', unreadNotes.totalElements, 'непрочитанных о заседаниях'],
            ['Напоминания', unreadAlerts.totalElements, 'непрочитанных о сроках и хранении'],
        ]);
    }

    /**
     * Загружает оба списка заново и пересчитывает показатели.
     * С unread=true сервер отдаёт все непрочитанные записи одного вида — их число и нужно для показателей.
     */
    async function loadLists() {
        const [notes, alerts, unreadNotes, unreadAlerts] = await Promise.all([
            get('/api/notifications?size=6'),
            get('/api/alerts?size=6'),
            get('/api/notifications?unread=true'),
            get('/api/alerts?unread=true'),
        ]);
        document.getElementById('notes').innerHTML = notes.content.map(noteItem).join('') || '<li>' + emptyHtml('Уведомлений нет') + '</li>';
        document.getElementById('reminder-list').innerHTML = alerts.content.map(alertItem).join('') || '<li>' + emptyHtml('Напоминаний нет') + '</li>';
        renderStats(unreadNotes, unreadAlerts);
    }

    onAction(side, {
        /** Отмечает уведомление или напоминание прочитанным. */
        read: async (button) => {
            await patch('/api/' + (button.dataset.kind === 'alert' ? 'alerts' : 'notifications') + '/' + button.dataset.id + '/read');
            await Promise.all([loadLists(), refreshNotifications()]);
        },
    });
    // после прочтения из панели в шапке показатели рабочего стола тоже пересчитываются
    document.addEventListener('presumption:read', loadLists);
    await loadLists();
});

/** Строка уведомления о заседании. */
function noteItem(note) {
    return '<li><div class="list-item"><div class="list-item-main"><div>' + esc(note.message) + '</div>'
        + '<div class="muted small">' + esc(formatDateTime(note.createdAt)) + (note.read ? '' : ' · не прочитано') + '</div></div>'
        + '<div class="list-item-side">' + (note.hearingId ? linkHtml('/hearing.html?id=' + note.hearingId, 'Заседание') : '')
        + (note.read ? '' : '<button type="button" class="btn-link" data-action="read" data-kind="notification" data-id="' + note.id + '">Прочитано</button>')
        + '</div></div></li>';
}

/** Строка напоминания о сроке или сроке хранения. */
function alertItem(alert) {
    return '<li><div class="list-item"><div class="list-item-main"><div>' + esc(alert.subject) + '</div>'
        + '<div class="muted small">' + esc(alert.body) + '</div>'
        + '<div class="muted small">' + esc(formatDateTime(alert.createdAt)) + '</div></div>'
        + '<div class="list-item-side">' + (alert.read ? '' : '<button type="button" class="btn-link" data-action="read" data-kind="alert" data-id="' + alert.id + '">Прочитано</button>')
        + '</div></div></li>';
}
