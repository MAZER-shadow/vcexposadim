// Администрирование: учётные записи и роли сотрудников (FR-02), залы суда, подразделения и справочники.

import { ApiError, get, post, put } from '../api.js';
import { ROLE_NAMES } from '../format.js';
import { startPage } from '../shell.js';
import {
    actionButton, badgeHtml, buttonHtml, checkboxes, confirmDialog, dictOptions, esc, fallbackPage, field, formDialog, initTabs, input,
    html, onAction, options, pagination, query, select, table, toast,
} from '../ui.js';

const PAGE_SIZE = 20;

/** Русские названия типов подразделений. */
const DEPARTMENT_TYPES = {
    investigation: 'Следственное подразделение',
    prosecution: 'Прокуратура',
    court: 'Суд',
    evidence: 'Подразделение хранения доказательств',
    administration: 'Администрация',
};

/** Вкладки раздела: идентификатор и заголовок. */
const TABS = [
    ['accounts', 'Учётные записи'],
    ['courtrooms', 'Залы суда'],
    ['departments', 'Подразделения'],
    ['dictionaries', 'Справочники'],
];

startPage(async (ctx) => {
    const root = document.getElementById('page');
    let accounts;
    let courtrooms;
    // справочники перечитываются после добавления зала или подразделения
    let dicts = ctx.dicts;

    onAction(root, {
        'new-account': createAccount,
        roles: (button) => changeRoles(Number(button.dataset.id)),
        block: (button) => setBlocked(Number(button.dataset.id), true),
        unblock: (button) => setBlocked(Number(button.dataset.id), false),
        'new-courtroom': createCourtroom,
        'toggle-courtroom': (button) => toggleCourtroom(Number(button.dataset.id)),
        'new-department': createDepartment,
    });

    root.innerHTML = '<div class="page-head"><div><h1>Администрирование</h1><p class="page-subtitle">Учётные записи, залы, подразделения и справочники</p></div></div>'
        + '<section class="card"><div class="tabs">'
        + TABS.map(([id, label]) => '<button type="button" data-tab="' + id + '">' + esc(label) + '</button>').join('')
        + '</div>'
        + TABS.map(([id]) => '<div class="tab-panel" id="' + id + '"><div class="panel-toolbar"></div><div class="panel-body"></div></div>').join('')
        + '</section>';
    await loadAll();
    render();
    initTabs(root);

    /** Загружает учётные записи, все залы и справочники. */
    async function loadAll() {
        [accounts, courtrooms, dicts] = await Promise.all([
            get('/api/admin/accounts' + query({ page: accounts ? accounts.page : 0, size: PAGE_SIZE })),
            get('/api/courtrooms?includeInactive=true'),
            get('/api/dictionaries'),
        ]);
        // запрошенной страницы уже нет — записей стало меньше: список уходит на последнюю существующую
        const fallback = fallbackPage(accounts);
        if (fallback !== null) {
            accounts = await get('/api/admin/accounts' + query({ page: fallback, size: PAGE_SIZE }));
        }
    }

    /** Перечитывает данные и заполняет вкладки заново. */
    async function reload() {
        await loadAll();
        render();
    }

    /** Содержимое вкладки по её идентификатору: панель кнопок и тело. */
    function panel(id) {
        const tab = root.querySelector('#' + id);
        return { toolbar: tab.querySelector('.panel-toolbar'), body: tab.querySelector('.panel-body') };
    }

    /** Заполняет все вкладки. */
    function render() {
        renderAccounts();
        renderCourtrooms();
        renderDepartments();
        renderDictionaries();
    }

    /** Учётные записи, включая заблокированные. Со своей учётной записью администратор ничего не делает. */
    function renderAccounts() {
        const { toolbar, body } = panel('accounts');
        toolbar.innerHTML = actionButton('+ Создать учётную запись', 'new-account');
        body.innerHTML = '';
        body.append(table([
            { title: 'Сотрудник', cell: (account) => '<strong>' + esc(account.fullName) + '</strong>' },
            { title: 'Логин', cell: (account) => esc(account.login) },
            {
                title: 'Роли',
                cell: (account) => account.roles.map((code) => badgeHtml(ROLE_NAMES[code] || code, 'blue')).join(' ') || '<span class="muted">—</span>',
            },
            { title: 'Подразделение', cell: (account) => esc(account.departmentName || '—') },
            {
                title: 'Контакты',
                cell: (account) => esc(account.email || '—') + '<div class="muted small">' + esc(account.phone || '') + '</div>',
            },
            {
                title: 'Состояние',
                nowrap: true,
                cell: (account) => badgeHtml(account.active ? 'Активна' : 'Заблокирована', account.active ? 'green' : 'red'),
            },
            {
                title: '',
                nowrap: true,
                cell: (account) => {
                    if (account.id === ctx.user.id) {
                        return '<span class="muted small">это вы</span>';
                    }
                    return buttonHtml('Роли', 'roles', 'data-id="' + account.id + '"')
                        + (account.active
                            ? buttonHtml('Заблокировать', 'block', 'data-id="' + account.id + '"')
                            : buttonHtml('Разблокировать', 'unblock', 'data-id="' + account.id + '"'));
                },
            },
        ], accounts.content, { empty: 'Учётных записей нет' }));
        body.append(pagination(accounts.page, accounts.totalPages, accounts.totalElements, async (page) => {
            accounts = await get('/api/admin/accounts' + query({ page, size: PAGE_SIZE }));
            renderAccounts();
        }));
    }

    /** Проверяет, что выбрана хотя бы одна роль — у учётной записи всегда должна быть роль. */
    function requireRoles(values) {
        if (!values.roles || !values.roles.length) {
            throw new ApiError(400, 'Выберите хотя бы одну роль');
        }
    }

    /** Диалог создания учётной записи (FR-02): логин уникален, роли выдаются сразу. */
    async function createAccount() {
        const created = await formDialog({
            title: 'Новая учётная запись',
            submitText: 'Создать',
            wide: true,
            body: '<div class="form-grid">'
                + field('Логин', input('login'), { required: true, hint: 'Уникальный логин сотрудника' })
                + field('Начальный пароль', input('password', 'password', { attributes: 'minlength="6" autocomplete="new-password"' }), { required: true, hint: 'Не короче 6 символов' })
                + field('Фамилия', input('lastName'), { required: true })
                + field('Имя', input('firstName'), { required: true })
                + field('Отчество', input('middleName'))
                + field('Подразделение', select('departmentId', dictOptions(dicts.departments)))
                + field('Электронная почта', input('email', 'email'))
                + field('Телефон', input('phone', 'tel', { placeholder: '+7 911 000-00-00' }))
                + field('Роли', checkboxes('roles', dicts.roles.map((role) => ({ value: role.code, label: role.name })), { columns: 3 }), { required: true, wide: true })
                + '</div>',
            onSubmit: (values) => {
                requireRoles(values);
                return post('/api/admin/accounts', values);
            },
        });
        if (created) {
            toast('Учётная запись создана', 'success');
            await reload();
        }
    }

    /** Диалог смены ролей учётной записи; новые роли действуют уже на следующем запросе. */
    async function changeRoles(employeeId) {
        const account = accounts.content.find((item) => item.id === employeeId);
        const changed = await formDialog({
            title: 'Роли: ' + account.fullName,
            submitText: 'Сохранить',
            body: field('Роли сотрудника', checkboxes('roles', dicts.roles.map((role) => ({ value: role.code, label: role.name })), {
                checked: account.roles,
                columns: 2,
            }), { required: true }),
            onSubmit: (values) => {
                requireRoles(values);
                return put('/api/admin/accounts/' + employeeId + '/roles', { roles: values.roles });
            },
        });
        if (changed) {
            toast('Роли сохранены', 'success');
            await reload();
        }
    }

    /** Блокирует учётную запись после подтверждения; разблокирует без подтверждения. */
    async function setBlocked(employeeId, blocked) {
        const account = accounts.content.find((item) => item.id === employeeId);
        if (blocked) {
            const confirmed = await confirmDialog({
                title: 'Блокировка учётной записи',
                text: 'Сотрудник <strong>' + esc(account.fullName) + '</strong> не сможет войти в систему, пока запись заблокирована.',
                confirmText: 'Заблокировать',
                danger: true,
            });
            if (!confirmed) {
                return;
            }
        }
        await post('/api/admin/accounts/' + employeeId + '/block', { blocked });
        toast(blocked ? 'Учётная запись заблокирована' : 'Учётная запись разблокирована', 'success');
        await reload();
    }

    /** Залы суда: активные и выключенные — выключенный зал можно включить снова. */
    function renderCourtrooms() {
        const { toolbar, body } = panel('courtrooms');
        toolbar.innerHTML = actionButton('+ Добавить зал', 'new-courtroom');
        body.innerHTML = '';
        body.append(table([
            { title: 'Название', cell: (room) => '<strong>' + esc(room.name) + '</strong>' },
            { title: 'Расположение', cell: (room) => esc(room.location || '—') },
            { title: 'Вместимость', nowrap: true, cell: (room) => esc(room.capacity) },
            {
                title: 'Состояние',
                nowrap: true,
                cell: (room) => badgeHtml(room.active ? 'Активен' : 'Выключен', room.active ? 'green' : 'gray'),
            },
            {
                title: '',
                nowrap: true,
                cell: (room) => (room.active ? buttonHtml('Выключить', 'toggle-courtroom', 'data-id="' + room.id + '"')
                    : buttonHtml('Включить', 'toggle-courtroom', 'data-id="' + room.id + '"')),
            },
        ], courtrooms, { empty: 'Залы не добавлены' }));
    }

    /** Диалог добавления зала: новый зал сразу активен. */
    async function createCourtroom() {
        const created = await formDialog({
            title: 'Новый зал суда',
            submitText: 'Добавить',
            body: '<div class="form-grid">'
                + field('Название', input('name'), { required: true })
                + field('Расположение', input('location', 'text', { placeholder: 'Главный корпус, 3 этаж' }))
                + field('Вместимость', input('capacity', 'number', { value: 20, attributes: 'min="1"' }), { required: true })
                + '</div>',
            onSubmit: (values) => post('/api/courtrooms', values),
        });
        if (created) {
            toast('Зал добавлен', 'success');
            await reload();
        }
    }

    /** Включает или выключает зал: в выключенный зал нельзя назначать заседания. */
    async function toggleCourtroom(courtroomId) {
        const room = courtrooms.find((item) => item.id === courtroomId);
        await post('/api/courtrooms/' + courtroomId + '/active', { active: !room.active });
        toast(room.active ? 'Зал выключен: в него нельзя назначать заседания' : 'Зал включён', 'success');
        await reload();
    }

    /** Подразделения системы. */
    function renderDepartments() {
        const { toolbar, body } = panel('departments');
        toolbar.innerHTML = actionButton('+ Добавить подразделение', 'new-department');
        body.innerHTML = '';
        body.append(table([
            { title: 'Название', cell: (department) => '<strong>' + esc(department.name) + '</strong>' },
        ], dicts.departments, { empty: 'Подразделения не добавлены' }));
    }

    /** Диалог добавления подразделения с его типом. */
    async function createDepartment() {
        const created = await formDialog({
            title: 'Новое подразделение',
            submitText: 'Добавить',
            body: '<div class="form-grid">'
                + field('Название', input('name'), { required: true })
                + field('Тип', select('departmentType', options(
                    Object.entries(DEPARTMENT_TYPES).map(([code, label]) => ({ value: code, label })),
                )), { required: true })
                + '</div>',
            onSubmit: (values) => post('/api/departments', values),
        });
        if (created) {
            toast('Подразделение добавлено', 'success');
            await reload();
        }
    }

    /** Справочники системы — только для чтения: их заполняют миграции. */
    function renderDictionaries() {
        const { toolbar, body } = panel('dictionaries');
        toolbar.innerHTML = '';
        body.innerHTML = '';
        const sections = [
            ['Роли сотрудников', dicts.roles],
            ['Стадии дела', dicts.caseStatuses],
            ['Категории дел', dicts.caseCategories],
            ['Процессуальные роли', dicts.proceduralRoles],
            ['Типы доказательств', dicts.evidenceTypes],
        ];
        sections.forEach(([title, items]) => {
            body.append(html('<h3 class="mt-16">' + esc(title) + '</h3>'));
            body.append(table([
                { title: 'Код', cell: (item) => '<code>' + esc(item.code) + '</code>' },
                { title: 'Название', cell: (item) => esc(item.name) },
            ], items));
        });
    }
});
