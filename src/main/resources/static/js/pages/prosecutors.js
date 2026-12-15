// Прокуроры (UC-4): профили, специализация и нагрузка; ведение профиля (FR-12)
// и назначение прокурора на дело (FR-13, FR-14).

import { get, put } from '../api.js';
import { prosecutorAssignmentDialog } from '../parts.js';
import { startPage } from '../shell.js';
import {
    alertHtml, attachPicker, badgeHtml, buttonHtml, checkboxes, esc, fallbackPage, field, formDialog, input, loadingHtml, onAction,
    pagination, param, PICKER_PAGE, pickerHtml, query, table, textarea, toast,
} from '../ui.js';

/** Доля нагрузки, с которой шкала становится жёлтой, и с которой — красной. */
const LOAD_WARN = 0.8;
const LOAD_FULL = 1;

const PAGE_SIZE = 20;

startPage(async (ctx) => {
    const root = document.getElementById('page');
    const canManage = ctx.can('PROSECUTOR_HEAD', 'ADMIN');
    // поиск и номер страницы лежат в адресе: возврат на страницу открывает прежний список
    const state = { search: param('query') || '', page: Number(param('page') || 0) };

    root.innerHTML = '<div class="page-head"><div><h1>Прокуроры</h1><p class="page-subtitle">Специализация, доступность и нагрузка</p></div></div>'
        + (canManage ? '<section class="card mb-16" id="assign"><div class="card-header"><h2>Назначение прокурора на дело</h2></div>'
            + '<div class="card-body"><form class="filters mb-0" id="assign-form" novalidate></form></div></section>' : '')
        + '<section class="card"><form class="filters" id="filters" novalidate>'
        + field('Фамилия прокурора', input('query', 'search', { value: state.search }), { className: 'grow' })
        + '<button type="submit" class="btn">Найти</button></form>'
        + '<div class="card-body tight" id="result"></div></section>';

    if (canManage) {
        // кандидатов подбирают по делу: дело выбирают поиском по реестру, а не из первых ста записей
        const form = root.querySelector('#assign-form');
        form.innerHTML = field('Дело', pickerHtml('caseId', { placeholder: 'Номер или описание дела', required: true }), { className: 'grow' })
            + '<button type="submit" class="btn">Подобрать кандидатов</button>';
        attachPicker(form.querySelector('.picker'), {
            search: (text, page) => get('/api/cases' + query({ query: text, page, size: PICKER_PAGE })),
            item: (item) => ({ value: item.id, label: item.caseNumber + ' — ' + item.categoryName }),
        });
        form.addEventListener('submit', (event) => {
            event.preventDefault();
            // ошибка подбора кандидатов показывается коротким сообщением, как и у остальных действий
            Promise.resolve().then(() => assign(form.elements.caseId.value)).catch((error) => toast(error.message, 'error'));
        });
        if (location.hash === '#assign') {
            root.querySelector('#assign').scrollIntoView({ block: 'start' });
            form.querySelector('.picker-search').focus();
        }
    }

    /** Запоминает поиск и номер страницы в адресе страницы. */
    function saveState() {
        window.history.replaceState(null, '', '/prosecutors.html' + query({ query: state.search, page: state.page || '' }));
    }

    root.querySelector('#filters').addEventListener('submit', (event) => {
        event.preventDefault();
        state.search = event.target.elements.query.value.trim();
        state.page = 0; // с новым поиском результат начинают с первой страницы
        saveState();
        load();
    });
    await load();

    /** Назначает прокурора на выбранное дело и обновляет нагрузку в списке. */
    async function assign(caseId) {
        if (!caseId) {
            toast('Выберите дело', 'error');
            return;
        }
        const number = (await get('/api/cases/' + caseId)).case.caseNumber;
        if (await prosecutorAssignmentDialog(caseId, number)) {
            await load();
        }
    }

    /** Загружает страницу профилей и рисует таблицу с переключателем страниц. */
    async function load() {
        const result = root.querySelector('#result');
        result.innerHTML = loadingHtml();
        let data;
        try {
            data = await get('/api/prosecutors' + query({ query: state.search, page: state.page, size: PAGE_SIZE }));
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
            {
                title: 'Прокурор',
                cell: (profile) => '<strong>' + esc(profile.fullName) + '</strong>' + (profile.active ? '' : ' ' + badgeHtml('Учётная запись заблокирована', 'red')),
            },
            {
                title: 'Специализация',
                cell: (profile) => (profile.categories.length
                    ? profile.categories.map((category) => badgeHtml(category.name, 'violet')).join(' ')
                    : '<span class="muted">не задана</span>')
                    + (profile.specializationNote ? '<div class="muted small">' + esc(profile.specializationNote) + '</div>' : ''),
            },
            { title: 'Нагрузка', nowrap: true, cell: loadHtml },
            {
                title: 'Доступен для назначений',
                nowrap: true,
                cell: (profile) => badgeHtml(profile.available ? 'Да' : 'Нет', profile.available ? 'green' : 'gray'),
            },
            {
                title: '',
                nowrap: true,
                cell: (profile) => (canManage && profile.active ? buttonHtml('Изменить профиль', 'edit', 'data-id="' + profile.employeeId + '"') : ''),
            },
        ], data.content, { empty: state.search ? 'Прокуроры не найдены' : 'Профили прокуроров не заведены' }));
        result.append(pagination(data.page, data.totalPages, data.totalElements, (page) => {
            state.page = page;
            saveState();
            load();
        }));
    }

    /** Нагрузка прокурора: число активных дел, лимит и шкала. */
    function loadHtml(profile) {
        const share = profile.maxActiveCases ? profile.activeAssignments / profile.maxActiveCases : 0;
        const color = share >= LOAD_FULL ? 'red' : share >= LOAD_WARN ? 'amber' : 'green';
        return '<div class="nowrap">' + esc(profile.activeAssignments) + ' из ' + esc(profile.maxActiveCases) + '</div>'
            + '<div class="bar"><span class="' + color + '" style="width:' + Math.min(share * 100, 100) + '%"></span></div>';
    }

    // таблица перерисовывается, поэтому клики по кнопкам делегируются контейнеру
    onAction(root.querySelector('#result'), { edit: (button) => editProfile(Number(button.dataset.id)) });

    /** Диалог ведения профиля прокурора (FR-12): лимит дел, доступность и специализация. */
    async function editProfile(employeeId) {
        const profile = await get('/api/prosecutors/' + employeeId);
        const saved = await formDialog({
            title: 'Профиль прокурора: ' + profile.fullName,
            submitText: 'Сохранить',
            wide: true,
            body: '<div class="form-grid">'
                + field('Лимит активных дел', input('maxActiveCases', 'number', { value: profile.maxActiveCases, attributes: 'min="1"' }), { required: true })
                + field('Доступен для новых назначений', '<label class="checkbox-field"><input type="checkbox" name="available"'
                    + (profile.available ? ' checked' : '') + '> брать новые дела</label>')
                + field('Заметка о специализации', textarea('specializationNote', { value: profile.specializationNote || '', rows: 2 }), { wide: true })
                + field('Категории специализации', checkboxes('categoryCodes', ctx.dicts.caseCategories.map((category) => ({
                    value: category.code,
                    label: category.name,
                })), { checked: profile.categories.map((category) => category.code), columns: 3 }), { wide: true })
                + '</div>',
            onSubmit: (values) => put('/api/prosecutors/' + employeeId + '/profile', values),
        });
        if (saved) {
            toast('Профиль прокурора сохранён', 'success');
            await load();
        }
    }
});
