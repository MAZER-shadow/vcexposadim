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

/** Адрес страницы с параметрами: pageUrl('/case.html', {id: 5}) → /case.html?id=5. */
export function pageUrl(path, params) {
    return path + query(params);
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

/** Постраничная навигация; null, если страница одна. */
export function pagination(page, totalPages, totalElements, onPage) {
    if (totalPages <= 1) {
        return html('<div class="pager">Всего: ' + esc(totalElements) + '</div>');
    }
    const element = html('<div class="pager"><button type="button" class="btn btn-secondary btn-sm" data-dir="-1">← Назад</button>'
        + '<span>Страница ' + (page + 1) + ' из ' + totalPages + ' (всего ' + esc(totalElements) + ')</span>'
        + '<button type="button" class="btn btn-secondary btn-sm" data-dir="1">Вперёд →</button></div>');
    const back = element.querySelector('[data-dir="-1"]');
    const forward = element.querySelector('[data-dir="1"]');
    back.disabled = page <= 0;
    forward.disabled = page >= totalPages - 1;
    back.addEventListener('click', () => onPage(page - 1));
    forward.addEventListener('click', () => onPage(page + 1));
    return element;
}

/**
 * Читает значения формы: пустые строки дают null, числа — number, группа флажков с одним именем — массив значений.
 * Поля выбора файла не читаются — файл отправитель берёт из form.elements…files; из переключателей — только отмеченный.
 */
export function readForm(form) {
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

/** Ошибка поля «поле обязательно к заполнению». */
export function requiredLabel(text) {
    return '<span class="field-required">' + esc(text) + '</span>';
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

/** Прямоугольник сообщения на странице: show(kind, message) и hide(). */
export function messageBox() {
    const element = html('<div hidden></div>');
    return {
        element,
        /** Показывает сообщение; message — текст или готовая разметка (isHtml = true). */
        show(kind, message, isHtml = false) {
            element.innerHTML = alertHtml(kind, isHtml ? message : esc(message));
            element.hidden = false;
        },
        /** Прячет сообщение. */
        hide() {
            element.hidden = true;
            element.innerHTML = '';
        },
    };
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
