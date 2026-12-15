// Построение элементов интерфейса: таблицы, формы, диалоги, сообщения.
// Все подстановки в разметку проходят через esc() — серверные данные экранируются.

import { ApiError } from './api.js';

/** Экранирует текст для вставки в разметку. */
export function esc(value) {
    const symbols = { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' };
    return String(value === null || value === undefined ? '' : value).replace(/[&<>"']/g, (symbol) => symbols[symbol]);
}

/** Создаёт элемент из строки разметки. */
export function html(markup) {
    const template = document.createElement('template');
    template.innerHTML = markup.trim();
    return template.content.firstElementChild;
}

/** Собирает строку запроса только из непустых параметров. */
export function query(params) {
    const search = new URLSearchParams();
    Object.entries(params || {}).forEach(([name, value]) => {
        if (value !== undefined && value !== null && value !== '') {
            search.set(name, value);
        }
    });
    const line = search.toString();
    return line ? '?' + line : '';
}

/** Параметр адресной строки или null. */
export function param(name) {
    return new URLSearchParams(window.location.search).get(name);
}

/** Метка со цветом: gray, blue, violet, amber, green, red, dark. */
export function badgeHtml(text, color = 'gray') {
    return '<span class="badge badge-' + esc(color) + '">' + esc(text) + '</span>';
}

/** Ссылка. */
export function linkHtml(href, text) {
    return '<a href="' + esc(href) + '">' + esc(text) + '</a>';
}

/** Кнопка второстепенного вида с признаком data-action — обработчик задаётся через onAction(). */
export function buttonHtml(label, action, extra = '') {
    return '<button type="button" class="btn btn-secondary btn-sm" data-action="' + esc(action) + '" ' + extra + '>' + esc(label) + '</button>';
}

/** Кнопка действия обычного размера с признаком data-action — обработчик задаётся через onAction(); extra — атрибуты разметки. */
export function actionButton(label, action, { extra = '', danger = false } = {}) {
    return '<button type="button" class="btn ' + (danger ? 'btn-danger' : 'btn-secondary') + '" data-action="' + esc(action) + '"'
        + (extra ? ' ' + extra : '') + '>' + esc(label) + '</button>';
}

/** Блок-сообщение: error, success, info, warning. message — уже размеченный текст. */
export function alertHtml(kind, message) {
    return '<div class="alert alert-' + esc(kind) + '">' + message + '</div>';
}

/** Строка состояния загрузки. */
export function loadingHtml(text = 'Загрузка…') {
    return '<div class="loading">' + esc(text) + '</div>';
}

/** Пустой список или таблица. */
export function emptyHtml(text = 'Нет данных') {
    return '<div class="empty">' + esc(text) + '</div>';
}

/** Список «атрибут — значение»; value — уже размеченный текст, пустое значение показывается прочерком. */
export function kvHtml(pairs) {
    return '<dl class="kv">' + pairs.map(([label, value]) => '<dt>' + esc(label) + '</dt><dd>'
        + (value === null || value === undefined || value === '' ? '<span class="muted">—</span>' : value) + '</dd>').join('') + '</dl>';
}

/**
 * Таблица. columns: [{title, cell, nowrap}], где cell(row) возвращает разметку ячейки.
 * onRowClick(row) делает строки кликабельными.
 */
export function table(columns, rows, { empty = 'Нет данных', onRowClick } = {}) {
    const head = columns.map((column) => '<th' + (column.nowrap ? ' class="nowrap"' : '') + '>' + esc(column.title) + '</th>').join('');
    const body = rows.length
        ? rows.map((row, index) => '<tr' + (onRowClick ? ' class="row-link" data-index="' + index + '"' : '') + '>'
            + columns.map((column) => '<td' + (column.nowrap ? ' class="nowrap"' : '') + '>' + column.cell(row) + '</td>').join('') + '</tr>').join('')
        : '<tr><td colspan="' + columns.length + '">' + emptyHtml(empty) + '</td></tr>';
    const element = html('<div class="table-wrap"><table class="table"><thead><tr>' + head + '</tr></thead><tbody>' + body + '</tbody></table></div>');
    if (onRowClick) {
        element.querySelector('tbody').addEventListener('click', (event) => {
            if (event.target.closest('a, button, input, select')) {
                return;
            }
            const line = event.target.closest('tr[data-index]');
            if (line) {
                onRowClick(rows[Number(line.dataset.index)], event);
            }
        });
    }
    return element;
}

/** Ряд показателей: items — [[название, значение, пояснение]]. */
export function statCardsHtml(items) {
    return '<div class="stat-cards">' + items.map(([label, value, note]) => '<div class="stat-card"><div class="stat-card-label">' + esc(label)
        + '</div><div class="stat-card-value">' + esc(value) + '</div><div class="stat-card-note">' + esc(note) + '</div></div>').join('') + '</div>';
}

/**
 * Страница, открытая последней через поле номера, и момент перехода: когда список с ней перерисовался,
 * фокус возвращается в поле — следующий номер можно вводить сразу. null — возвращать нечего.
 */
let pagerJump = null;

/** Как долго после перехода через поле номера фокус возвращается в него (миллисекунд). */
const PAGER_FOCUS_WINDOW = 10000;

/**
 * Постраничная навигация: «← Назад / Страница [X] из Y (всего N) / Перейти / Вперёд →»; для единственной страницы — «Всего: N».
 * Номер страницы можно ввести: Enter или «Перейти» открывает её; число за пределами списка заменяется ближайшей существующей
 * страницей, пустое поле или не целое число — прежним номером.
 */
export function pagination(page, totalPages, totalElements, onPage) {
    if (totalPages <= 1) {
        return html('<div class="pager">Всего: ' + esc(totalElements) + '</div>');
    }
    // поле текстовое, а не number: в числовом браузер не выделяет показанный номер, и печать дописывает его, а не заменяет
    const element = html('<div class="pager"><button type="button" class="btn btn-secondary btn-sm" data-dir="-1">← Назад</button>'
        + '<span>Страница <input class="pager-page" type="text" inputmode="numeric" autocomplete="off" value="' + (page + 1) + '"'
        + ' title="Введите номер страницы и нажмите Enter" aria-label="Номер страницы"> из ' + totalPages + ' (всего ' + esc(totalElements) + ')</span>'
        + '<button type="button" class="btn btn-secondary btn-sm" data-go>Перейти</button>'
        + '<button type="button" class="btn btn-secondary btn-sm" data-dir="1">Вперёд →</button></div>');
    const back = element.querySelector('[data-dir="-1"]');
    const forward = element.querySelector('[data-dir="1"]');
    const field = element.querySelector('.pager-page');
    back.disabled = page <= 0;
    forward.disabled = page >= totalPages - 1;
    back.addEventListener('click', () => onPage(page - 1));
    forward.addEventListener('click', () => onPage(page + 1));
    /** Открывает страницу с введённым номером. */
    const go = () => {
        const typed = field.value.trim();
        const next = /^-?\d+$/.test(typed) ? Math.min(Math.max(Number(typed), 1), totalPages) - 1 : page;
        if (next === page) {
            field.value = page + 1; // текущая страница или поле без целого числа — показываем настоящий номер выделенным
            field.select();
            return;
        }
        pagerJump = { page: next, at: Date.now() };
        onPage(next);
    };
    element.querySelector('[data-go]').addEventListener('click', go);
    field.addEventListener('keydown', (event) => {
        if (event.key === 'Enter') { // нажатие в поле не отправляет форму, внутри которой оказался переключатель
            event.preventDefault();
            go();
        }
    });
    // при входе в поле показанный номер выделяется — печать заменяет его
    field.addEventListener('focus', () => field.select());
    if (pagerJump && pagerJump.page === page && Date.now() - pagerJump.at < PAGER_FOCUS_WINDOW) {
        pagerJump = null;
        // страница добавляет переключатель на экран после этого вызова — фокус ставится следующим шагом
        setTimeout(() => {
            if (field.isConnected) {
                field.focus({ preventScroll: true });
            }
        }, 0);
    }
    return element;
}

/**
 * Страница, на которую нужно вернуть список, когда запрошенной уже нет: записей стало меньше, пока
 * страница была открыта (дело закрыли, роль прекратили, запись прочитали) или адрес устарел.
 * null — запрошенная страница существует. data — страница ответа сервера (content, page, totalPages).
 */
export function fallbackPage(data) {
    return !data.content.length && data.page > 0 ? Math.max(data.totalPages - 1, 0) : null;
}

/**
 * Читает значения формы: пустые строки дают null, числа — number, группа флажков с одним именем — массив значений.
 * Поля выбора файла не читаются — файл отправитель берёт из form.elements…files; из переключателей — только отмеченный.
 */
function readForm(form) {
    const values = {};
    const groups = {};
    form.querySelectorAll('[name]').forEach((input) => {
        if (input.type === 'file' || (input.type === 'radio' && !input.checked)) {
            return;
        }
        if (input.type === 'checkbox') {
            if ('group' in input.dataset) { // признак data-group без значения: сама строка в dataset пустая
                (groups[input.name] = groups[input.name] || []).push(input);
            } else {
                values[input.name] = input.checked;
            }
            return;
        }
        const raw = input.value.trim();
        values[input.name] = raw === '' ? null : input.type === 'number' ? Number(raw) : raw;
    });
    Object.entries(groups).forEach(([name, inputs]) => {
        values[name] = inputs.filter((input) => input.checked).map((input) => input.value);
    });
    return values;
}

/** Убирает сообщения об ошибках по полям формы. */
export function clearFieldErrors(form) {
    form.querySelectorAll('.field.has-error').forEach((field) => field.classList.remove('has-error'));
    form.querySelectorAll('.field-error').forEach((note) => note.remove());
}

/**
 * Очищает значения полей формы — для кнопки «Сбросить».
 * form.reset() не годится: он возвращает значения из разметки, то есть фильтры, с которыми страница была открыта.
 */
export function clearForm(form) {
    form.querySelectorAll('input, select, textarea').forEach((control) => {
        control.value = '';
    });
}

/** Показывает ошибки по полям под самими полями; возвращает сообщения, к полю не привязанные. */
export function showFieldErrors(form, fieldErrors) {
    clearFieldErrors(form);
    const general = [];
    Object.entries(fieldErrors || {}).forEach(([name, message]) => {
        const input = form.querySelector('[name="' + name.replace(/^request\./, '') + '"]');
        const field = input ? input.closest('.field') : null;
        if (field) {
            field.classList.add('has-error');
            field.insertAdjacentHTML('beforeend', '<div class="field-error">' + esc(message) + '</div>');
        } else {
            general.push(message);
        }
    });
    return general;
}

/** Поле формы: подпись над элементом ввода; wide растягивает поле на всю ширину формы, className добавляет класс. */
export function field(label, inputHtml, { hint = '', required = false, wide = false, className = '' } = {}) {
    // обязательное поле получает атрибут required — formDialog проверяет его до отправки
    const control = required ? inputHtml.replace(/^<(input|select|textarea)\b/, '<$1 required') : inputHtml;
    return '<div class="field' + (wide ? ' span-2' : '') + (className ? ' ' + className : '') + '"><label'
        + (required ? ' class="field-required"' : '') + '>' + esc(label)
        + '</label>' + control + (hint ? '<div class="hint">' + esc(hint) + '</div>' : '') + '</div>';
}

/** Однострочное поле ввода; attributes — дополнительные атрибуты разметки (min, max, step). */
export function input(name, type = 'text', { value = '', placeholder = '', attributes = '' } = {}) {
    return '<input name="' + esc(name) + '" type="' + esc(type) + '" value="' + esc(value) + '"'
        + (placeholder ? ' placeholder="' + esc(placeholder) + '"' : '') + (attributes ? ' ' + attributes : '') + '>';
}

/** Многострочное поле ввода. */
export function textarea(name, { value = '', placeholder = '', rows = 3, attributes = '' } = {}) {
    return '<textarea name="' + esc(name) + '" rows="' + rows + '"' + (placeholder ? ' placeholder="' + esc(placeholder) + '"' : '')
        + (attributes ? ' ' + attributes : '') + '>' + esc(value) + '</textarea>';
}

/** Список выбора; inner — разметка вариантов <option>. */
export function select(name, inner, { attributes = '' } = {}) {
    return '<select name="' + esc(name) + '"' + (attributes ? ' ' + attributes : '') + '>' + inner + '</select>';
}

/** Группа флажков с одним именем: в запросе они уходят массивом значений отмеченных. items — [{value, label}]. */
export function checkboxes(name, items, { checked = [], hint = '', columns = 2 } = {}) {
    return '<div class="checkbox-group" style="grid-template-columns:repeat(' + columns + ',minmax(0,1fr))">'
        + items.map((item) => '<label class="checkbox-field mb-0"><input type="checkbox" name="' + esc(name) + '" data-group value="' + esc(item.value) + '"'
            + (checked.includes(item.value) ? ' checked' : '') + '> ' + esc(item.label) + '</label>').join('') + '</div>'
        + (hint ? '<div class="hint">' + esc(hint) + '</div>' : '');
}

/** Варианты для <select>: items — [{value, label}]. */
export function options(items, { selected = null, placeholder = null } = {}) {
    const list = (items || []).map((item) => '<option value="' + esc(item.value) + '"' + (String(item.value) === String(selected) ? ' selected' : '') + '>'
        + esc(item.label) + '</option>').join('');
    return (placeholder === null ? '' : '<option value="">' + esc(placeholder) + '</option>') + list;
}

/** Варианты <select> из справочника сервера вида [{code, name}] или [{id, name}]. */
export function dictOptions(items, { selected = null, placeholder = '— выберите —' } = {}) {
    const list = (items || []).map((item) => ({ value: item.code !== undefined ? item.code : item.id, label: item.name }));
    return options(list, { selected, placeholder });
}

/**
 * Модальное окно с формой. body — разметка полей внутри <form>; afterOpen(form) вызывается до показа.
 * onSubmit(values) выполняет запрос и возвращает результат: успех закрывает окно, ошибка показывается в нём.
 * Промис разрешается результатом или null, если окно закрыли без отправки.
 */
export function formDialog({ title, submitText = 'Сохранить', body, wide = false, onSubmit, afterOpen = null }) {
    const dialog = html('<dialog class="modal' + (wide ? ' wide' : '') + '">'
        + '<div class="modal-header"><h2>' + esc(title) + '</h2><button type="button" class="modal-close" aria-label="Закрыть">×</button></div>'
        + '<form novalidate><div class="modal-body">' + body + '</div>'
        + '<div class="modal-footer"><div class="modal-message" style="flex:1 1 auto"></div>'
        + '<button type="button" class="btn btn-secondary" data-cancel>Отмена</button>'
        + '<button type="submit" class="btn">' + esc(submitText) + '</button></div></form></dialog>');
    const form = dialog.querySelector('form');
    const submit = form.querySelector('[type="submit"]');
    const messageBox = dialog.querySelector('.modal-message');

    return new Promise((resolve) => {
        let settled = false;
        /** Закрывает окно и разрешает промис. */
        const close = (result) => {
            if (settled) {
                return;
            }
            settled = true;
            dialog.close();
            dialog.remove();
            resolve(result);
        };
        dialog.querySelector('.modal-close').addEventListener('click', () => close(null));
        dialog.querySelector('[data-cancel]').addEventListener('click', () => close(null));
        dialog.addEventListener('cancel', (event) => {
            event.preventDefault();
            close(null);
        });
        form.addEventListener('submit', async (event) => {
            event.preventDefault();
            messageBox.innerHTML = '';
            clearFieldErrors(form);
            const missing = requiredMissing(form);
            if (missing.length) {
                messageBox.innerHTML = alertHtml('error', 'Заполните обязательные поля: ' + esc(missing.join(', ')));
                return;
            }
            submit.disabled = true;
            try {
                close(await onSubmit(readForm(form), form));
            } catch (error) {
                // общее сообщение сервера — в окно, ошибки по полям — под самими полями
                const general = error instanceof ApiError
                    ? [error.message, ...showFieldErrors(form, error.fieldErrors)]
                    : [error.message];
                messageBox.innerHTML = alertHtml('error', esc(general.join('. ') || 'Не удалось выполнить запрос'));
            } finally {
                submit.disabled = false;
            }
        });
        document.body.append(dialog);
        if (afterOpen) {
            afterOpen(form, dialog);
        }
        dialog.showModal();
        const first = form.querySelector('input:not([type=hidden]), select, textarea');
        if (first) {
            first.focus();
        }
    });
}

/** Обязательные поля, оставленные пустыми: имена по подписи поля. */
function requiredMissing(form) {
    return [...form.querySelectorAll('[required]')].filter((control) => control.value.trim() === '').map((control) => {
        const wrapper = control.closest('.field');
        const label = wrapper ? wrapper.querySelector('label') : null;
        return label ? label.textContent.trim() : control.name;
    });
}

/** Пауза после ввода, прежде чем элемент выбора уходит с поиском на сервер. */
const PICKER_DELAY = 300;

/** Сколько совпадений элемент выбора запрашивает за один раз. */
export const PICKER_PAGE = 20;

/**
 * Разметка элемента выбора записи из большого списка: поле поиска и скрытое поле с именем [name] —
 * форма читает его как значение обычного поля. Поведение подключает attachPicker().
 * required ставит признак обязательности на скрытое поле: formDialog проверяет его до отправки.
 */
export function pickerHtml(name, { placeholder = 'Начните вводить название', required = false } = {}) {
    return '<div class="picker">'
        + '<input type="hidden" name="' + esc(name) + '"' + (required ? ' required' : '') + '>'
        + '<input type="text" class="picker-search" placeholder="' + esc(placeholder) + '" autocomplete="off" aria-expanded="false">'
        + '<div class="picker-list" hidden></div>'
        + '</div>';
}

/**
 * Подключает выбор к элементу разметки pickerHtml(): по мере ввода текста ищет записи страницами
 * по PICKER_PAGE и предлагает списком; «Показать ещё» добавляет следующую страницу. Выбранная запись
 * попадает в скрытое поле, а её название показывается в поле поиска; новый текст сбрасывает выбор.
 * search(text, page) возвращает страницу {content, totalPages, totalElements}; item(row) — {value, label};
 * preset — выбранная заранее запись {value, label}; exclude — значения, которые не предлагаются.
 */
export function attachPicker(root, { search, item, preset = null, exclude = [] }) {
    const hidden = root.querySelector('input[type=hidden]');
    const input = root.querySelector('.picker-search');
    const list = root.querySelector('.picker-list');
    const skip = new Set(exclude.map(String));
    let text = '';
    let fetched = 0;
    let request = 0;
    let timer;

    /** Показывает или прячет список вариантов. */
    function showList(visible) {
        list.hidden = !visible;
        input.setAttribute('aria-expanded', visible ? 'true' : 'false');
    }

    /** Записывает выбор в скрытое поле и показывает название записи вместо текста поиска. */
    function choose(value, label) {
        hidden.value = value;
        input.value = label;
        showList(false);
    }

    /** Добавляет в список страницу совпадений [page] для текущего текста. */
    async function drawPage(page) {
        const mine = ++request;
        list.querySelector('.picker-more')?.remove();
        let data;
        try {
            data = await search(text, page);
        } catch (error) {
            if (mine !== request) {
                return;
            }
            list.innerHTML = '<div class="picker-empty">' + esc(error.message) + '</div>';
            showList(true);
            return;
        }
        if (mine !== request) {
            return; // текст поиска уже изменился
        }
        if (!page) {
            list.innerHTML = '';
            fetched = 0;
        }
        const shown = data.content.filter((row) => !skip.has(String(item(row).value)));
        shown.forEach((row) => {
            const option = item(row);
            const button = html('<button type="button" class="picker-option">' + esc(option.label) + '</button>');
            button.addEventListener('click', () => choose(String(option.value), option.label));
            list.append(button);
        });
        fetched += data.content.length;
        if (page + 1 < data.totalPages) {
            const more = html('<button type="button" class="picker-more">Показать ещё (осталось '
                + Math.max(data.totalElements - fetched, 0) + ')</button>');
            more.addEventListener('click', () => {
                more.disabled = true;
                drawPage(page + 1);
            });
            list.append(more);
        } else if (!list.querySelector('.picker-option')) {
            list.append(html('<div class="picker-empty">Ничего не найдено</div>'));
        }
        showList(true);
    }

    input.addEventListener('input', () => {
        hidden.value = ''; // текст изменился — прежний выбор к нему не относится
        text = input.value.trim();
        window.clearTimeout(timer);
        timer = window.setTimeout(() => drawPage(0), PICKER_DELAY);
    });
    input.addEventListener('focus', () => {
        if (!hidden.value) {
            drawPage(0);
        }
    });
    input.addEventListener('keydown', (event) => {
        // открытый список закрывается первым, а не окно, в котором он показан
        if (event.key === 'Escape' && !list.hidden) {
            event.preventDefault();
            showList(false);
        }
    });
    // щелчок мимо списка закрывает его; обработчик снимается сам, когда элемент убран со страницы
    document.addEventListener('click', function onOutside(event) {
        if (!root.isConnected) {
            document.removeEventListener('click', onOutside);
        } else if (!root.contains(event.target)) {
            showList(false);
        }
    });

    if (preset) {
        choose(String(preset.value), preset.label);
    }
}

/** Модальное окно без формы — для карточек и справок; afterOpen(dialog) вызывается до показа. Разрешается null при закрытии. */
export function infoDialog({ title, body, wide = false, afterOpen = null }) {
    const dialog = html('<dialog class="modal' + (wide ? ' wide' : '') + '">'
        + '<div class="modal-header"><h2>' + esc(title) + '</h2><button type="button" class="modal-close" aria-label="Закрыть">×</button></div>'
        + '<div class="modal-body">' + body + '</div>'
        + '<div class="modal-footer"><button type="button" class="btn btn-secondary" data-cancel>Закрыть</button></div></dialog>');
    return new Promise((resolve) => {
        let settled = false;
        /** Закрывает окно и разрешает промис. */
        const close = () => {
            if (settled) {
                return;
            }
            settled = true;
            dialog.close();
            dialog.remove();
            resolve(null);
        };
        dialog.querySelector('.modal-close').addEventListener('click', close);
        dialog.querySelector('[data-cancel]').addEventListener('click', close);
        dialog.addEventListener('cancel', (event) => {
            event.preventDefault();
            close();
        });
        document.body.append(dialog);
        if (afterOpen) {
            afterOpen(dialog);
        }
        dialog.showModal();
    });
}

/** Диалог подтверждения; разрешается true, если пользователь подтвердил. */
export async function confirmDialog({ title, text, confirmText = 'Подтвердить', danger = false }) {
    const dialog = html('<dialog class="modal narrow"><div class="modal-header"><h2>' + esc(title) + '</h2></div>'
        + '<div class="modal-body"><p class="mb-0">' + text + '</p></div>'
        + '<div class="modal-footer"><button type="button" class="btn btn-secondary" data-cancel>Отмена</button>'
        + '<button type="button" class="btn ' + (danger ? 'btn-danger' : '') + '" data-ok>' + esc(confirmText) + '</button></div></dialog>');
    return new Promise((resolve) => {
        let settled = false;
        /** Закрывает окно и разрешает промис. */
        const close = (result) => {
            if (settled) {
                return;
            }
            settled = true;
            dialog.close();
            dialog.remove();
            resolve(result);
        };
        dialog.querySelector('[data-cancel]').addEventListener('click', () => close(false));
        dialog.querySelector('[data-ok]').addEventListener('click', () => close(true));
        dialog.addEventListener('cancel', (event) => {
            event.preventDefault();
            close(false);
        });
        document.body.append(dialog);
        dialog.showModal();
        dialog.querySelector('[data-ok]').focus();
    });
}

/** Короткое сообщение в углу экрана, исчезает само через 6 секунд. kind: info, success, error, warning. */
export function toast(message, kind = 'info', extra = '') {
    let stack = document.querySelector('.toast-stack');
    if (!stack) {
        stack = html('<div class="toast-stack"></div>');
        document.body.append(stack);
    }
    const item = html('<div class="toast toast-' + esc(kind) + '"><div>' + esc(message) + '</div>' + extra + '</div>');
    stack.append(item);
    setTimeout(() => item.remove(), 6000);
}

/** Включает вкладки внутри контейнера: кнопки [data-tab] показывают панели с тем же id. */
export function initTabs(root, { onChange = null } = {}) {
    const buttons = [...root.querySelectorAll('.tabs [data-tab]')];
    /** Показывает вкладку и запоминает её в адресе страницы. */
    const activate = (name, updateAddress) => {
        buttons.forEach((button) => button.classList.toggle('active', button.dataset.tab === name));
        root.querySelectorAll('.tab-panel').forEach((panel) => {
            panel.hidden = panel.id !== name;
        });
        if (updateAddress) {
            history.replaceState(null, '', name === buttons[0].dataset.tab ? location.pathname + location.search : '#' + name);
        }
        if (onChange) {
            onChange(name);
        }
    };
    buttons.forEach((button) => button.addEventListener('click', () => activate(button.dataset.tab, true)));
    const wanted = location.hash.substring(1);
    activate(buttons.some((button) => button.dataset.tab === wanted) ? wanted : buttons[0].dataset.tab, false);
}

/**
 * Делегирует клики по кнопкам с data-action обработчикам: handlers = {action: (button, event) => {}}.
 * Обработчик может быть асинхронным; его ошибка показывается коротким сообщением в углу экрана.
 */
export function onAction(root, handlers) {
    root.addEventListener('click', (event) => {
        const button = event.target.closest('[data-action]');
        if (!button || !root.contains(button)) {
            return;
        }
        const handler = handlers[button.dataset.action];
        if (handler) {
            Promise.resolve().then(() => handler(button, event)).catch((error) => toast(error.message, 'error'));
        }
    });
}
