// Карточка доказательства (UC-3): реквизиты, файлы, статус допуска, передача, утеря,
// цепочка владения и история изменений. Действия — по тем же правилам, что проверяет сервер.

import { get, post } from '../api.js';
import { ADMISSIBILITY, AUDIT_ACTION, formatBytes, formatDate, formatDateTime, statusOf } from '../format.js';
import { changesHtml, loadNames } from '../parts.js';
import { startPage } from '../shell.js';
import {
    actionButton, alertHtml, attachPicker, badgeHtml, esc, field, formDialog, html, input, kvHtml, linkHtml, loadingHtml, onAction,
    options, pagination, param, PICKER_PAGE, pickerHtml, query, select, table, textarea, toast,
} from '../ui.js';

/** Максимальный размер файла — как у сервера (настройка Spring по умолчанию). */
const MAX_FILE_BYTES = 1024 * 1024;

const evidenceId = Number(param('id'));

startPage(async (ctx) => {
    const root = document.getElementById('page');
    if (!Number.isInteger(evidenceId) || evidenceId <= 0) {
        root.innerHTML = '<section class="card page-error"><h1>Доказательство не указано</h1><p>Откройте его из карточки дела.</p>'
            + '<p><a href="/cases.html">Перейти к реестру дел</a></p></section>';
        return;
    }
    root.innerHTML = loadingHtml('Загрузка доказательства…');
    let data = await loadAll();

    onAction(root, {
        transfer: transferEvidence,
        admissibility: changeAdmissibility,
        loss: registerLoss,
    });
    root.addEventListener('submit', (event) => {
        if (event.target.id !== 'upload-form') {
            return;
        }
        event.preventDefault();
        uploadFile(event.target).catch((error) => toast(error.message, 'error'));
    });
    render();

    /** Загружает доказательство, историю его изменений и карточку дела — по ней определяется право следователя. */
    async function loadAll() {
        const evidence = await get('/api/evidences/' + evidenceId);
        const history = await get('/api/evidences/' + evidenceId + '/history');
        let card = null;
        try {
            card = await get('/api/cases/' + evidence.caseId);
        } catch (error) {
            // к карточке дела сотрудника могли не допустить — тогда доказательство только просматривается
            if (error.status !== 403) {
                throw error;
            }
        }
        return { evidence, history, card };
    }

    /** Перечитывает данные и рисует карточку заново. */
    async function reload() {
        data = await loadAll();
        render();
    }

    /** Что текущий сотрудник может делать с доказательством — те же правила, что проверяет сервер. */
    function permissions() {
        const item = data.evidence;
        const isAdmin = ctx.isAdmin();
        const owner = Boolean(data.card) && ctx.can('INVESTIGATOR') && data.card.case.investigatorId === ctx.user.id;
        const custodian = item.currentCustodianId === ctx.user.id;
        const storageRoles = ctx.can('INVESTIGATOR', 'EVIDENCE_OFFICER', 'ADMIN');
        return {
            // файлы прикрепляет тот, кто вправе менять доказательства дела (FR-10)
            attach: !item.lost && (isAdmin || owner || ctx.can('EVIDENCE_OFFICER')),
            // передаёт только текущий держатель; администратору передача недоступна (FR-08)
            transfer: !item.lost && custodian && ctx.can('INVESTIGATOR', 'EVIDENCE_OFFICER'),
            // допуск меняет любой, кто работает с хранением доказательств (FR-09)
            admissibility: storageRoles,
            // утерю регистрируют один раз (FR-11)
            loss: !item.lost && storageRoles,
        };
    }

    /** Рисует карточку целиком. */
    function render() {
        const item = data.evidence;
        const allowed = permissions();
        const status = statusOf(ADMISSIBILITY, item.admissibilityStatus);
        // у первой записи цепочки нет «откуда» — берём место хранения первой передачи
        const firstLocation = item.transfers.length ? item.transfers[0].fromLocation : item.currentLocation;

        root.innerHTML = '<div class="page-head"><div><h1>Доказательство</h1><p class="page-subtitle">Дело '
            + linkHtml('/case.html?id=' + item.caseId, item.caseNumber) + ' · ' + esc(item.evidenceTypeName) + '</p></div>'
            + '<div class="page-actions">'
            + (allowed.transfer ? actionButton('Передать', 'transfer') : '')
            + (allowed.admissibility ? actionButton('Сменить статус допуска', 'admissibility') : '')
            + (allowed.loss ? actionButton('Зарегистрировать утерю', 'loss', { danger: true }) : '')
            + '</div></div>'
            + '<section class="card mb-16"><div class="card-header"><h2>Реквизиты</h2><div class="card-actions">'
            + badgeHtml(status.name, status.color) + '</div></div><div class="card-body">'
            + kvHtml([
                ['Описание', '<span class="pre-wrap">' + esc(item.description) + '</span>'],
                ['Получено', esc(formatDateTime(item.receivedAt))],
                ['Зарегистрировал', esc(item.registeredByName)],
                ['Текущий держатель', esc(item.currentCustodianName)],
                ['Место хранения', esc(item.currentLocation)],
                ['Срок хранения', esc(formatDate(item.storageExpiresAt))],
                ['Основание статуса допуска', item.admissibilityReason ? esc(item.admissibilityReason) : null],
                ['Состояние', item.lost
                    ? badgeHtml('Утеряно', 'red') + (item.lossNote ? ' ' + esc(item.lossNote) : '')
                    : badgeHtml('На хранении', 'green')],
            ])
            + '</div></section>'
            + '<div class="grid grid-sidebar"><div id="main-col"></div><div id="side-col"></div></div>';

        const main = root.querySelector('#main-col');
        const side = root.querySelector('#side-col');

        // Файлы доказательства
        main.append(html('<section class="card mb-16"><div class="card-header"><h2>Файлы</h2><div class="card-actions">'
            + '<span class="muted small">' + item.files.length + ' файл(ов)</span></div></div><div class="card-body tight" id="files"></div></section>'));
        const files = root.querySelector('#files');
        if (allowed.attach) {
            files.insertAdjacentHTML('afterbegin', '<form class="upload-form" id="upload-form">'
                + '<input type="file" name="file" aria-label="Файл для прикрепления">'
                + '<button type="submit" class="btn btn-secondary">Прикрепить файл</button><span class="muted small">до 1 МБ</span></form>');
        }
        files.append(table([
            { title: 'Файл', cell: (file) => linkHtml('/api/evidences/files/' + file.id, file.originalName) },
            { title: 'Размер', nowrap: true, cell: (file) => esc(formatBytes(file.sizeBytes)) },
            { title: 'Загружен', nowrap: true, cell: (file) => esc(formatDateTime(file.uploadedAt)) },
            { title: 'Кто загрузил', cell: (file) => esc(file.uploadedByName || '—') },
        ], item.files, { empty: 'Файлы не прикреплены' }));

        // История изменений из журнала аудита
        main.append(html('<section class="card mb-16"><div class="card-header"><h2>История изменений</h2></div>'
            + '<div class="card-body tight" id="history"></div></section>'));
        renderHistory();

        // Цепочка владения: регистрация и все передачи по порядку
        side.append(html('<section class="card"><div class="card-header"><h2>Цепочка владения</h2></div><div class="card-body">'
            + '<ul class="timeline"><li><time>' + esc(formatDateTime(item.receivedAt)) + '</time>'
            + '<div><strong>Регистрация</strong> · ' + esc(item.registeredByName) + '</div>'
            + '<div class="muted small">Место хранения: ' + esc(firstLocation) + '</div></li>'
            + item.transfers.map((transfer) => '<li><time>' + esc(formatDateTime(transfer.transferredAt)) + '</time>'
                + '<div><strong>' + esc(transfer.fromEmployeeName) + ' → ' + esc(transfer.toEmployeeName) + '</strong></div>'
                + '<div class="muted small">' + esc(transfer.fromLocation) + ' → ' + esc(transfer.toLocation) + '</div>'
                + (transfer.note ? '<div class="muted small">' + esc(transfer.note) + '</div>' : '') + '</li>').join('')
            + '</ul></div></section>'));
    }

    /** Рисует список истории изменений с постраничной навигацией; ссылки в записях показываются названиями. */
    async function renderHistory() {
        const history = root.querySelector('#history');
        // названия дел, лиц и сотрудников берутся по идентификаторам из записей этой страницы истории
        const names = await loadNames(ctx, data.history.content);
        // сотрудник без прав администратора видит в истории только собственные действия
        const empty = ctx.isAdmin() ? 'Записей нет' : 'Ваших изменений нет. Весь журнал действий видит администратор';
        history.innerHTML = '';
        history.append(table([
            { title: 'Когда', nowrap: true, cell: (entry) => esc(formatDateTime(entry.createdAt)) },
            { title: 'Кто', cell: (entry) => esc(entry.employeeName || 'система') },
            { title: 'Действие', nowrap: true, cell: (entry) => badgeHtml(AUDIT_ACTION[entry.actionCode] || entry.actionCode, 'gray') },
            { title: 'Что изменилось', cell: (entry) => changesHtml(entry, names) },
        ], data.history.content, { empty }));
        history.append(pagination(data.history.page, data.history.totalPages, data.history.totalElements, loadHistoryPage));
    }

    /** Загружает указанную страницу истории изменений и рисует только список истории. */
    async function loadHistoryPage(page) {
        data.history = await get('/api/evidences/' + evidenceId + '/history' + query({ page }));
        renderHistory();
    }

    /** Прикрепляет файл к доказательству (FR-10): файл уходит составным запросом с частью file. */
    async function uploadFile(form) {
        const file = form.elements.file.files[0];
        if (!file) {
            toast('Выберите файл', 'error');
            return;
        }
        if (file.size > MAX_FILE_BYTES) {
            toast('Файл больше 1 МБ', 'error');
            return;
        }
        const payload = new FormData();
        payload.append('file', file);
        await post('/api/evidences/' + evidenceId + '/files', payload);
        toast('Файл прикреплён', 'success');
        await reload();
    }

    /** Диалог передачи доказательства (FR-08): утерянное не передаётся, получатель — другой активный сотрудник. */
    async function transferEvidence() {
        const item = data.evidence;
        const transferred = await formDialog({
            title: 'Передача доказательства',
            submitText: 'Передать',
            body: alertHtml('info', 'Вы передаёте доказательство «' + esc(item.description) + '». Новым держателем станет получатель, '
                + 'а запись о передаче попадёт в цепочку владения.')
                + '<div class="form-grid">'
                + field('Кому', pickerHtml('toEmployeeId', { placeholder: 'Фамилия или логин сотрудника', required: true }), { required: true, wide: true })
                + field('Новое место хранения', input('toLocation', 'text', { value: item.currentLocation }), { required: true, wide: true })
                + field('Заметка о передаче', textarea('note', { rows: 2 }), { wide: true })
                + '</div>',
            afterOpen: (form) => attachPicker(form.querySelector('.picker'), {
                search: (text, page) => get('/api/employees' + query({ query: text, page, size: PICKER_PAGE })),
                item: (employee) => ({ value: employee.id, label: employee.fullName }),
                exclude: [ctx.user.id], // получатель — другой сотрудник
            }),
            onSubmit: (values) => post('/api/evidences/' + evidenceId + '/transfers', values),
        });
        if (transferred) {
            toast('Доказательство передано', 'success');
            await reload();
        }
    }

    /** Диалог смены статуса допуска (FR-09): основание обязательно, прежние значения остаются в истории. */
    async function changeAdmissibility() {
        const changed = await formDialog({
            title: 'Статус допуска доказательства',
            submitText: 'Сменить статус',
            body: '<div class="form-grid">'
                + field('Новый статус', select('status', options([
                    { value: 'admitted', label: 'Допущено' },
                    { value: 'excluded', label: 'Исключено' },
                ], { placeholder: '— выберите —' })), { required: true })
                + field('Основание', textarea('reason', { rows: 3 }), { required: true, wide: true })
                + '</div>',
            onSubmit: (values) => post('/api/evidences/' + evidenceId + '/admissibility', values),
        });
        if (changed) {
            toast('Статус допуска изменён', 'success');
            await reload();
        }
    }

    /** Диалог регистрации утери (FR-11): утерянное доказательство нельзя передать, держатель получит уведомление. */
    async function registerLoss() {
        const lost = await formDialog({
            title: 'Регистрация утери доказательства',
            submitText: 'Зарегистрировать утерю',
            body: alertHtml('warning', 'Утерянное доказательство нельзя будет передать. Держатель получит уведомление.')
                + '<div class="form-grid">'
                + field('Что произошло с доказательством', textarea('note', { rows: 3 }), { required: true, wide: true })
                + '</div>',
            onSubmit: (values) => post('/api/evidences/' + evidenceId + '/loss', values),
        });
        if (lost) {
            toast('Утеря зарегистрирована', 'warning');
            await reload();
        }
    }
});
