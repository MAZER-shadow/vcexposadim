// Уведомления сотрудника: о заседаниях и о сроках и хранении доказательств — постранично,
// с отбором непрочитанных. Последние записи тех же списков показывают рабочий стол и значок в шапке.

import { get, patch } from '../api.js';
import { refreshNotifications, startPage } from '../shell.js';
import { alertItemHtml, noteItemHtml } from '../parts.js';
import { alertHtml, esc, fallbackPage, html, loadingHtml, onAction, pagination, param, query } from '../ui.js';

const PAGE_SIZE = 20;

/** Списки страницы: адрес, заголовок, адрес счётчика непрочитанных и сообщения пустого списка. */
const LISTS = {
    notes: {
        title: 'О заседаниях',
        url: '/api/notifications',
        countUrl: '/api/notifications/unread-count',
        empty: 'Уведомлений нет',
        unreadEmpty: 'Непрочитанных уведомлений нет',
    },
    alerts: {
        title: 'О сроках и хранении',
        url: '/api/alerts',
        countUrl: '/api/alerts/unread-count',
        empty: 'Напоминаний нет',
        unreadEmpty: 'Непрочитанных напоминаний нет',
    },
};

startPage(async (ctx) => {
    const root = document.getElementById('page');

    // Вкладка, отбор непрочитанных и номер страницы лежат в адресе: возврат на страницу открывает прежний список
    const state = {
        tab: LISTS[param('tab')] ? param('tab') : 'notes',
        unread: param('unread') === '1',
        page: Number(param('page') || 0),
    };
    let request = 0;

    root.innerHTML = '<div class="page-head"><div><h1>Уведомления</h1><p class="page-subtitle">О заседаниях, о сроках и хранении доказательств</p></div></div>'
        + '<section class="card"><div class="tabs" id="tabs">' + Object.entries(LISTS).map(([id, list]) => '<button type="button" data-tab="' + id + '">'
            + esc(list.title) + '<span class="count" id="count-' + id + '" hidden></span></button>').join('') + '</div>'
        + '<form class="filters" id="filters"><label class="checkbox-field"><input type="checkbox" name="unread"'
        + (state.unread ? ' checked' : '') + '> Только непрочитанные</label></form>'
        + '<div class="card-body tight" id="result"></div></section>';

    /** Запоминает вкладку, отбор непрочитанных и номер страницы в адресе страницы. */
    function saveState() {
        window.history.replaceState(null, '', '/notifications.html' + query({
            tab: state.tab === 'notes' ? '' : state.tab, unread: state.unread ? '1' : '', page: state.page || '',
        }));
    }

    /** Рисует ярлыки вкладок — числа непрочитанных из счётчиков сервера; ярлык скрыт, пока непрочитанных нет. */
    async function loadCounts() {
        try {
            const counts = await Promise.all(Object.values(LISTS).map((list) => get(list.countUrl)));
            Object.keys(LISTS).forEach((id, index) => {
                const badge = root.querySelector('#count-' + id);
                badge.textContent = counts[index].count;
                badge.hidden = !counts[index].count;
            });
        } catch (error) {
            // счётчики не получились — ярлыки остаются прежними, число на значке сверится само
        }
    }

    /** Загружает страницу списка открытой вкладки и рисует записи с переключателем страниц. */
    async function load() {
        const mine = ++request;
        const result = root.querySelector('#result');
        result.innerHTML = loadingHtml();
        const list = LISTS[state.tab];
        let data;
        try {
            data = await get(list.url + query({ unread: state.unread ? 'true' : '', page: state.page, size: PAGE_SIZE }));
        } catch (error) {
            if (mine === request) {
                result.innerHTML = alertHtml('error', esc(error.message));
            }
            return;
        }
        if (mine !== request) {
            return; // список уже перечитывают заново
        }
        // после прочтения последней записи на последней странице список уходит на страницу назад
        const fallback = fallbackPage(data);
        if (fallback !== null) {
            state.page = fallback;
            saveState();
            await load();
            return;
        }
        const items = state.tab === 'notes' ? data.content.map(noteItemHtml) : data.content.map(alertItemHtml);
        result.innerHTML = '';
        result.append(html('<ul class="list">' + (items.join('') || '<li class="empty">' + esc(state.unread ? list.unreadEmpty : list.empty) + '</li>') + '</ul>'));
        result.append(pagination(data.page, data.totalPages, data.totalElements, (page) => {
            state.page = page;
            saveState();
            load();
        }));
    }

    /** Показывает вкладку; при смене вкладки её список начинают с первой страницы. */
    function activate(tab) {
        root.querySelectorAll('#tabs [data-tab]').forEach((button) => button.classList.toggle('active', button.dataset.tab === tab));
        if (tab !== state.tab) {
            state.tab = tab;
            state.page = 0;
            saveState();
            load();
        }
    }

    root.querySelectorAll('#tabs [data-tab]').forEach((button) => button.addEventListener('click', () => activate(button.dataset.tab)));
    activate(state.tab);
    const unreadBox = root.querySelector('#filters input');
    unreadBox.addEventListener('change', () => {
        state.unread = unreadBox.checked;
        state.page = 0;
        saveState();
        load();
    });
    onAction(root, {
        /** Отмечает уведомление прочитанным и перечитывает список и счётчики. */
        read: async (button) => {
            await patch('/api/' + (button.dataset.kind === 'alert' ? 'alerts' : 'notifications') + '/' + button.dataset.id + '/read');
            await Promise.all([load(), loadCounts(), refreshNotifications()]);
        },
    });
    // после прочтения из панели в шапке список и ярлыки тоже пересчитываются
    document.addEventListener('presumption:read', () => {
        load();
        loadCounts();
    });

    saveState();
    await Promise.all([load(), loadCounts()]);
});
