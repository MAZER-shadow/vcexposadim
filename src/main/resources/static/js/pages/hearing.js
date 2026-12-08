// Карточка судебного заседания (UC-5): участники и явка, документы, перенос, отмена и итог заседания.

import { get, post, put } from '../api.js';
import { ATTENDANCE, HEARING_STATUS, formatBytes, formatDateTime, fromDateTimeInput, statusOf, toDateTimeInput } from '../format.js';
import { startPage } from '../shell.js';
import {
    actionButton, alertHtml, badgeHtml, buttonHtml, esc, field, formDialog, html, input, kvHtml, linkHtml, loadingHtml,
    onAction, options, param, select, table, textarea, toast,
} from '../ui.js';

/** Максимальный размер файла — как у сервера (настройка Spring по умолчанию). */
const MAX_FILE_BYTES = 1024 * 1024;

/** Ответы участника о явке, которые фиксирует секретарь суда; «нет ответа» ставится только при планировании. */
const ATTENDANCE_ANSWERS = ['confirmed', 'declined', 'present', 'absent'];

const hearingId = Number(param('id'));

startPage(async (ctx) => {
    const root = document.getElementById('page');
    if (!Number.isInteger(hearingId) || hearingId <= 0) {
        root.innerHTML = '<section class="card page-error"><h1>Заседание не указано</h1><p>Откройте его из календаря.</p>'
            + '<p><a href="/hearings.html">Перейти к календарю</a></p></section>';
        return;
    }
    root.innerHTML = loadingHtml('Загрузка заседания…');
    let hearing = await get('/api/hearings/' + hearingId);

    onAction(root, {
        reschedule: rescheduleHearing,
        cancel: cancelHearing,
        result: recordResult,
        attendance: (button) => recordAttendance(button.dataset.person),
    });
    root.addEventListener('submit', (event) => {
        if (event.target.id !== 'upload-form') {
            return;
        }
        event.preventDefault();
        uploadDocument(event.target).catch((error) => toast(error.message, 'error'));
    });
    render();

    /** Перечитывает заседание и рисует карточку заново. */
    async function reload() {
        hearing = await get('/api/hearings/' + hearingId);
        render();
    }

    /** Что текущий сотрудник может делать с заседанием — те же правила, что проверяет сервер. */
    function permissions() {
        const clerk = ctx.can('COURT_CLERK', 'ADMIN');
        const open = hearing.status !== 'completed' && hearing.status !== 'cancelled';
        return {
            // перенос и отмена — секретарь суда или администратор (FR-16)
            reschedule: clerk && open,
            cancel: clerk && open,
            // факт проведения и итог — судья или секретарь суда (FR-18)
            result: ctx.can('JUDGE', 'COURT_CLERK') && open,
            // явку фиксирует секретарь суда; отменённое заседание не меняется (FR-17)
            attendance: clerk && hearing.status !== 'cancelled',
            // документы прикрепляют судья, секретарь суда и администратор (FR-18)
            documents: ctx.can('JUDGE', 'COURT_CLERK', 'ADMIN'),
        };
    }

    /** Рисует карточку целиком. */
    function render() {
        const allowed = permissions();
        const status = statusOf(HEARING_STATUS, hearing.status);

        root.innerHTML = '<div class="page-head"><div><h1>Заседание ' + esc(formatDateTime(hearing.startsAt)) + '</h1>'
            + '<p class="page-subtitle">Дело ' + linkHtml('/case.html?id=' + hearing.caseId, hearing.caseNumber)
            + ' · судья ' + esc(hearing.judgeName) + ' · ' + esc(hearing.courtroomName) + '</p></div>'
            + '<div class="page-actions">'
            + (allowed.reschedule ? actionButton('Перенести', 'reschedule') : '')
            + (allowed.cancel ? actionButton('Отменить', 'cancel', { danger: true }) : '')
            + (allowed.result ? '<button type="button" class="btn" data-action="result">Итог заседания</button>' : '')
            + '</div></div>'
            + '<section class="card mb-16"><div class="card-header"><h2>Заседание</h2><div class="card-actions">'
            + badgeHtml(status.name, status.color) + '</div></div><div class="card-body">'
            + kvHtml([
                ['Дело', linkHtml('/case.html?id=' + hearing.caseId, hearing.caseNumber)],
                ['Начало', esc(formatDateTime(hearing.startsAt))],
                ['Окончание', esc(formatDateTime(hearing.endsAt))],
                ['Судья', esc(hearing.judgeName)],
                ['Зал', esc(hearing.courtroomName)],
                ['Запланировал', hearing.createdByName ? esc(hearing.createdByName) : null],
                ['Итог заседания', hearing.resultSummary ? '<span class="pre-wrap">' + esc(hearing.resultSummary) + '</span>' : null],
            ])
            + '</div></section>'
            + '<div class="grid grid-sidebar"><div id="main-col"></div><div id="side-col"></div></div>';

        const main = root.querySelector('#main-col');
        const side = root.querySelector('#side-col');

        // Участники заседания и их явка
        main.append(html('<section class="card mb-16"><div class="card-header"><h2>Участники и явка</h2>'
            + '<div class="card-actions"><span class="muted small">' + esc(attendanceSummary()) + '</span></div></div>'
            + '<div class="card-body tight" id="participants"></div></section>'));
        root.querySelector('#participants').append(table([
            { title: 'Участник', cell: (participant) => linkHtml('/persons.html?id=' + participant.personId, participant.fullName) },
            {
                title: 'Явка',
                nowrap: true,
                cell: (participant) => badgeHtml(statusOf(ATTENDANCE, participant.attendanceStatus).name, statusOf(ATTENDANCE, participant.attendanceStatus).color),
            },
            {
                title: 'Ответ зарегистрирован',
                cell: (participant) => (participant.responseAt
                    ? esc(formatDateTime(participant.responseAt)) + (participant.responseRegisteredByName ? ' · ' + esc(participant.responseRegisteredByName) : '')
                    : '<span class="muted">—</span>'),
            },
            {
                title: '',
                nowrap: true,
                cell: (participant) => (allowed.attendance
                    ? '<div class="inline-controls">' + select('attendance-' + participant.personId,
                        options(ATTENDANCE_ANSWERS.map((code) => ({ value: code, label: ATTENDANCE[code].name })), { selected: participant.attendanceStatus }),
                        { attributes: 'data-person="' + esc(participant.personId) + '" aria-label="Явка участника"' })
                        + buttonHtml('Отметить', 'attendance', 'data-person="' + esc(participant.personId) + '"') + '</div>'
                    : ''),
            },
        ], hearing.participants, { empty: 'Участники не указаны' }));

        // Документы заседания
        side.append(html('<section class="card"><div class="card-header"><h2>Документы</h2></div><div class="card-body tight" id="documents"></div></section>'));
        const documents = root.querySelector('#documents');
        if (allowed.documents) {
            documents.insertAdjacentHTML('afterbegin', '<form class="upload-form" id="upload-form">'
                + '<input type="file" name="file" aria-label="Документ заседания">'
                + '<button type="submit" class="btn btn-secondary">Прикрепить документ</button><span class="muted small">до 1 МБ</span></form>');
        }
        documents.append(table([
            { title: 'Документ', cell: (document) => linkHtml('/api/hearings/documents/' + document.id, document.originalName) },
            { title: 'Размер', nowrap: true, cell: (document) => esc(formatBytes(document.sizeBytes)) },
            { title: 'Загружен', nowrap: true, cell: (document) => esc(formatDateTime(document.uploadedAt)) },
        ], hearing.documents, { empty: 'Документы не прикреплены' }));
    }

    /** Число участников по ответам о явке: «Подтверждена — 2, нет ответа — 1». */
    function attendanceSummary() {
        const counts = {};
        hearing.participants.forEach((participant) => {
            counts[participant.attendanceStatus] = (counts[participant.attendanceStatus] || 0) + 1;
        });
        return Object.entries(counts).map(([code, count]) => ATTENDANCE[code].name + ' — ' + count).join(', ');
    }

    /** Фиксирует ответ участника о явке (FR-17) по значению выбранному в его строке. */
    async function recordAttendance(personId) {
        const control = root.querySelector('select[data-person="' + personId + '"]');
        await put('/api/hearings/' + hearingId + '/attendance/' + personId, { status: control.value });
        toast('Явка отмечена', 'success');
        await reload();
    }

    /** Прикрепляет документ к заседанию (FR-18): файл уходит составным запросом с частью file. */
    async function uploadDocument(form) {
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
        await post('/api/hearings/' + hearingId + '/documents', payload);
        toast('Документ прикреплён', 'success');
        await reload();
    }

    /** Диалог переноса заседания (FR-16): новое время и, при необходимости, другой зал; участники получат уведомления. */
    async function rescheduleHearing() {
        const rooms = ctx.dicts.courtrooms.filter((room) => room.active);
        const moved = await formDialog({
            title: 'Перенос заседания',
            submitText: 'Перенести',
            body: alertHtml('info', 'Статус заседания станет «Перенесено». Судья, сотрудники и участники получат уведомление.')
                + '<div class="form-grid">'
                + field('Судья', input('judge', 'text', { value: hearing.judgeName, attributes: 'disabled' }), { hint: 'Судья заседания не меняется' })
                + field('Зал', select('courtroomId', options(rooms.map((room) => ({ value: room.id, label: room.name })), { selected: hearing.courtroomId, placeholder: null })))
                + field('Новое начало', input('startsAt', 'datetime-local', { value: toDateTimeInput(hearing.startsAt) }), { required: true })
                + field('Новое окончание', input('endsAt', 'datetime-local', { value: toDateTimeInput(hearing.endsAt) }), { required: true })
                + field('Причина переноса', textarea('reason', { rows: 2 }), { wide: true })
                + '</div>',
            onSubmit: (values) => post('/api/hearings/' + hearingId + '/reschedule', {
                startsAt: fromDateTimeInput(values.startsAt),
                endsAt: fromDateTimeInput(values.endsAt),
                courtroomId: values.courtroomId,
                reason: values.reason,
            }),
        });
        if (moved) {
            toast('Заседание перенесено', 'success');
            await reload();
        }
    }

    /** Диалог отмены заседания (FR-16): время судьи и зала освобождается. */
    async function cancelHearing() {
        const cancelled = await formDialog({
            title: 'Отмена заседания',
            submitText: 'Отменить заседание',
            body: alertHtml('warning', 'Отменённое заседание нельзя изменить. Время судьи и зала освободится, участники и сотрудники получат уведомление.')
                + '<div class="form-grid">'
                + field('Причина отмены', textarea('reason', { rows: 3 }), { wide: true })
                + '</div>',
            onSubmit: (values) => post('/api/hearings/' + hearingId + '/cancel', { reason: values.reason }),
        });
        if (cancelled) {
            toast('Заседание отменено', 'warning');
            await reload();
        }
    }

    /** Диалог итога заседания (FR-18): фиксирует факт проведения и закрывает заседание. */
    async function recordResult() {
        const recorded = await formDialog({
            title: 'Итог заседания',
            submitText: 'Заседание проведено',
            body: alertHtml('warning', 'Статус станет «Проведено». После этого перенести или отменить заседание будет нельзя.')
                + '<div class="form-grid">'
                + field('Краткий итог заседания', textarea('summary', { rows: 4 }), { required: true, wide: true })
                + '</div>',
            onSubmit: (values) => post('/api/hearings/' + hearingId + '/result', { summary: values.summary }),
        });
        if (recorded) {
            toast('Итог заседания зафиксирован', 'success');
            await reload();
        }
    }
});
