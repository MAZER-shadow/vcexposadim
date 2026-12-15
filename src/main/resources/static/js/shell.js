// Общая оболочка страниц: проверка входа, шапка с меню по ролям, уведомления, выход.
// Каждая страница вызывает startPage(init): сначала проверяется сессия и рисуется шапка,
// затем init получает контекст {user, dicts, can, isAdmin} и заполняет содержимое.

import { get, patch, post } from './api.js';
import { ROLE_NAMES } from './format.js';
import { esc, html, toast } from './ui.js';

/** Разделы меню и роли, которые их видят; без поля roles раздел виден всем. */
const SECTIONS = [
    { href: '/index.html', label: 'Рабочий стол' },
    { href: '/cases.html', label: 'Дела' },
    { href: '/persons.html', label: 'Лица' },
    { href: '/prosecutors.html', label: 'Прокуроры', roles: ['PROSECUTOR_HEAD', 'PROSECUTOR', 'ADMIN'] },
    { href: '/hearings.html', label: 'Заседания' },
    { href: '/archive.html', label: 'Архив и статистика' },
    { href: '/audit.html', label: 'Журнал действий' },
    { href: '/admin.html', label: 'Администрирование', roles: ['ADMIN'] },
];

/** Значок системы в шапке и на вкладке браузера (весы правосудия). */
const LOGO = '<svg width="28" height="28" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8"'
    + ' stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M12 3v18M5 21h14M4 7h16"/>'
    + '<path d="M6 7l-3 6a3.5 3.5 0 0 0 6 0zM18 7l-3 6a3.5 3.5 0 0 0 6 0z"/></svg>';

const BELL = '<svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"'
    + ' stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M18 8a6 6 0 0 0-12 0c0 7-3 9-3 9h18s-3-2-3-9"/>'
    + '<path d="M13.7 21a2 2 0 0 1-3.4 0"/></svg>';

/**
 * Проверяет вход и подготавливает страницу: шапка, меню, уведомления. Затем вызывает init(ctx).
 * Без сессии уходит на страницу входа; ошибка init показывается на самой странице.
 */
export async function startPage(init) {
    const root = document.getElementById('page');
    let user;
    let dicts;
    try {
        [user, dicts] = await Promise.all([get('/api/auth/me'), get('/api/dictionaries')]);
    } catch (error) {
        if (error.status === 401) {
            return; // запрос уже ушёл на страницу входа
        }
        root.innerHTML = errorHtml(error);
        return;
    }

    const roles = new Set(user.roles || []);
    const ctx = {
        user,
        dicts,
        roles,
        /** Есть ли у сотрудника хотя бы одна из перечисленных ролей. */
        can(...codes) {
            return codes.some((code) => roles.has(code));
        },
        /** Администратор ли текущий сотрудник. */
        isAdmin() {
            return roles.has('ADMIN');
        },
    };

    root.innerHTML = '';
    renderShell(ctx);
    refreshNotifications = setupNotifications();
    try {
        await init(ctx);
    } catch (error) {
        root.innerHTML = errorHtml(error);
    }
}

/** Страница ошибки: заголовок по коду и сообщение сервера. */
function errorHtml(error) {
    const titles = { 403: 'Недостаточно полномочий', 404: 'Не найдено' };
    const title = titles[error.status] || (error.status === 0 ? 'Сервер недоступен' : 'Не удалось загрузить страницу');
    return '<section class="card page-error"><h1>' + esc(title) + '</h1><p>' + esc(error.message) + '</p>'
        + '<p><a href="/index.html">Вернуться на рабочий стол</a></p></section>';
}

/** Рисует шапку: значок, меню по ролям, уведомления, сотрудник и выход. */
function renderShell(ctx) {
    const here = window.location.pathname;
    const nav = SECTIONS.filter((section) => !section.roles || section.roles.some((code) => ctx.roles.has(code)))
        .map((section) => '<a href="' + section.href + '"' + (section.href === here ? ' class="active"' : '') + ' aria-current="' + (section.href === here ? 'page' : 'false') + '">' + esc(section.label) + '</a>')
        .join('');
    const roleNames = (ctx.user.roles || []).map((code) => ROLE_NAMES[code] || code).join(', ');
    const bar = html('<header class="topbar">'
        + '<a class="brand" href="/index.html">' + LOGO + '<span>Presumption</span></a>'
        + '<nav class="nav" aria-label="Разделы">' + nav + '</nav>'
        + '<div class="topbar-right">'
        + '<div class="dropdown-wrap" id="notifications-wrap">'
        + '<button type="button" class="btn-icon" id="bell" title="Уведомления" aria-label="Уведомления" aria-expanded="false">' + BELL
        + '<span class="bell-count" id="bell-count" hidden></span></button>'
        + '<div class="dropdown" id="notifications-panel" hidden></div>'
        + '</div>'
        + '<div class="who"><div class="who-name">' + esc(ctx.user.fullName) + '</div><div class="who-role">' + esc(roleNames) + '</div></div>'
        + '<button type="button" class="btn btn-sm btn-outline" id="logout">Выйти</button>'
        + '</div></header>');
    bar.querySelector('#logout').addEventListener('click', logout);
    document.body.prepend(bar);
}

/** Закрывает сессию и уходит на страницу входа. */
async function logout() {
    try {
        await post('/api/auth/logout');
    } catch (error) {
        // сессия могла закончиться раньше — это не мешает уйти на страницу входа
    }
    window.location.href = '/login.html';
}

/** Обновляет число непрочитанных на значке; задаётся при запуске страницы. */
export let refreshNotifications = () => {};

/**
 * Уведомления в шапке: значок с числом непрочитанных и панель со списком.
 * Число приходит из REST, а о новых событиях страница узнаёт по потоку SSE («Приложение Б» отчёта этапа 1).
 * Возвращает функцию обновления числа — её вызывают страницы после того, как отметили уведомление прочитанным.
 */
function setupNotifications() {
    const wrap = document.getElementById('notifications-wrap');
    const bell = document.getElementById('bell');
    const count = document.getElementById('bell-count');
    const panel = document.getElementById('notifications-panel');

    /** Обновляет число на значке. */
    async function refreshCount() {
        try {
            const data = await get('/api/notifications/unread-count');
            count.textContent = data.count > 99 ? '99+' : data.count;
            count.hidden = !data.count;
        } catch (error) {
            count.hidden = true;
        }
    }

    /** Рисует панель: уведомления о заседаниях и напоминания о сроках и хранении. */
    async function loadPanel() {
        panel.innerHTML = '<div class="dropdown-empty">Загрузка…</div>';
        let notes;
        let alerts;
        try {
            [notes, alerts] = await Promise.all([get('/api/notifications?size=8'), get('/api/alerts?size=8')]);
        } catch (error) {
            panel.innerHTML = '<div class="dropdown-empty">' + esc(error.message) + '</div>';
            return;
        }
        const noteItems = notes.content.map((note) => '<div class="dropdown-item ' + (note.read ? 'read' : 'unread') + '"><span class="dot"></span><div>'
            + '<div>' + esc(note.message) + '</div><time>' + esc(new Date(note.createdAt).toLocaleString('ru-RU')) + '</time>'
            + (note.hearingId ? '<a href="/hearing.html?id=' + note.hearingId + '">Открыть заседание</a> ' : '')
            + (note.read ? '' : '<button type="button" class="btn-link" data-read="notification" data-id="' + note.id + '">Отметить прочитанным</button>')
            + '</div></div>').join('');
        const alertItems = alerts.content.map((alert) => '<div class="dropdown-item ' + (alert.read ? 'read' : 'unread') + '"><span class="dot"></span><div>'
            + '<div>' + esc(alert.subject) + '</div><div class="muted">' + esc(alert.body) + '</div><time>' + esc(new Date(alert.createdAt).toLocaleString('ru-RU')) + '</time>'
            + (alert.read ? '' : '<button type="button" class="btn-link" data-read="alert" data-id="' + alert.id + '">Отметить прочитанным</button>')
            + '</div></div>').join('');
        panel.innerHTML = '<div class="dropdown-header">Уведомления о заседаниях<a class="btn-link" href="/notifications.html">Все уведомления →</a></div>'
            + (noteItems || '<div class="dropdown-empty">Уведомлений нет</div>')
            + '<div class="dropdown-header">Напоминания о сроках и хранении<a class="btn-link" href="/notifications.html?tab=alerts">Все напоминания →</a></div>'
            + (alertItems || '<div class="dropdown-empty">Напоминаний нет</div>');
    }

    /** Открывает или закрывает панель. */
    function toggle() {
        panel.hidden = !panel.hidden;
        bell.setAttribute('aria-expanded', String(!panel.hidden));
        if (!panel.hidden) {
            loadPanel();
        }
    }

    bell.addEventListener('click', toggle);
    document.addEventListener('click', (event) => {
        if (!wrap.contains(event.target)) {
            panel.hidden = true;
            bell.setAttribute('aria-expanded', 'false');
        }
    });
    panel.addEventListener('click', async (event) => {
        const button = event.target.closest('[data-read]');
        if (!button) {
            return;
        }
        const kind = button.dataset.read;
        try {
            await patch('/api/' + (kind === 'alert' ? 'alerts' : 'notifications') + '/' + button.dataset.id + '/read');
            await Promise.all([refreshCount(), loadPanel()]);
            // страница тоже может показывать непрочитанные — например, показатели рабочего стола
            document.dispatchEvent(new Event('presumption:read'));
        } catch (error) {
            toast(error.message, 'error');
        }
    });

    refreshCount();

    const source = new EventSource('/api/notifications/stream');
    source.addEventListener('notification', async () => {
        refreshCount();
        if (!panel.hidden) {
            loadPanel();
        }
        try {
            const latest = await get('/api/notifications?unread=true&size=1');
            const note = latest.content[0];
            if (note) {
                const link = note.hearingId ? '<a class="toast-link" href="/hearing.html?id=' + note.hearingId + '">Открыть заседание</a>' : '';
                toast(note.message, 'info', link);
            }
        } catch (error) {
            // сообщение о событии показать не удалось — число на значке уже обновлено
        }
    });
    // Страховка на случай обрыва потока: браузер переподключает SSE сам, число сверяется раз в минуту
    window.setInterval(refreshCount, 60000);
    return refreshCount;
}
