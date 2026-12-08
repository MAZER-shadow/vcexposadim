// Русские названия кодов справочников и форматирование дат для страниц интерфейса.

/** Роли сотрудников. */
export const ROLE_NAMES = {
    INVESTIGATOR: 'Следователь',
    PROSECUTOR: 'Прокурор',
    PROSECUTOR_HEAD: 'Прокурорский руководитель',
    JUDGE: 'Судья',
    COURT_CLERK: 'Секретарь суда',
    EVIDENCE_OFFICER: 'Сотрудник хранения доказательств',
    ADMIN: 'Администратор',
};

/** Стадии дела по порядку: русское название и цвет метки (FR-04). */
export const CASE_STATUS = {
    registered: { name: 'Зарегистрировано', color: 'gray' },
    investigation: { name: 'Расследование', color: 'blue' },
    transferred_to_court: { name: 'Передано в суд', color: 'violet' },
    hearing: { name: 'Судебное рассмотрение', color: 'amber' },
    completed: { name: 'Завершено', color: 'green' },
    archived: { name: 'В архиве', color: 'dark' },
};

/** Порядок стадий дела для линии статусов. */
export const CASE_STATUS_ORDER = ['registered', 'investigation', 'transferred_to_court', 'hearing', 'completed', 'archived'];

/** Состояния заседания. */
export const HEARING_STATUS = {
    scheduled: { name: 'Запланировано', color: 'blue' },
    confirmed: { name: 'Подтверждено', color: 'violet' },
    completed: { name: 'Проведено', color: 'green' },
    postponed: { name: 'Перенесено', color: 'amber' },
    cancelled: { name: 'Отменено', color: 'gray' },
};

/** Результаты приговора. */
export const VERDICT_OUTCOME = {
    conviction: { name: 'Обвинительный', color: 'red' },
    acquittal: { name: 'Оправдательный', color: 'green' },
    dismissal: { name: 'Прекращение дела', color: 'gray' },
};

/** Статус допуска доказательства (FR-09). */
export const ADMISSIBILITY = {
    under_review: { name: 'На проверке', color: 'amber' },
    admitted: { name: 'Допущено', color: 'green' },
    excluded: { name: 'Исключено', color: 'red' },
};

/** Явка участника заседания (FR-17). */
export const ATTENDANCE = {
    pending: { name: 'Нет ответа', color: 'gray' },
    confirmed: { name: 'Подтверждена', color: 'blue' },
    declined: { name: 'Отклонена', color: 'amber' },
    present: { name: 'Присутствует', color: 'green' },
    absent: { name: 'Не явился', color: 'red' },
};

/** Состояния контрольного срока. */
export const DEADLINE_STATUS = {
    open: { name: 'Открыт', color: 'blue' },
    overdue: { name: 'Просрочен', color: 'red' },
    completed: { name: 'Исполнен', color: 'green' },
    cancelled: { name: 'Отменён', color: 'gray' },
};

/** Типы контрольных сроков, которые встречаются в делах; неизвестный тип показывается как есть. */
export const DEADLINE_TYPE = {
    investigation: 'Расследование',
    court: 'Судебное разбирательство',
    expertise: 'Экспертиза',
    appeal: 'Апелляция',
    hearing_preparation: 'Подготовка к заседанию',
};

/** Процессуальные роли лица в деле. Сам по себе статус не означает виновности (FR-23). */
export const PROCEDURAL_ROLE = {
    suspect: 'Подозреваемый',
    accused: 'Обвиняемый',
    victim: 'Потерпевший',
    witness: 'Свидетель',
    other: 'Другой участник',
};

/** Цвет метки процессуальной роли участника дела. */
export const PROCEDURAL_ROLE_COLORS = { suspect: 'amber', accused: 'red', victim: 'violet', witness: 'blue', other: 'gray' };

/** События уведомлений о заседаниях. */
export const NOTIFICATION_EVENT = {
    HEARING_CREATED: 'Назначено заседание',
    HEARING_RESCHEDULED: 'Заседание перенесено',
    HEARING_CANCELLED: 'Заседание отменено',
};

/** Действия журнала аудита. */
export const AUDIT_ACTION = {
    INSERT: 'Создание',
    UPDATE: 'Изменение',
    DELETE: 'Удаление',
};

/** Русские названия таблиц для журнала аудита; неизвестное имя показывается как есть. */
export const ENTITY_NAMES = {
    criminal_cases: 'Уголовное дело',
    persons: 'Физическое лицо',
    case_persons: 'Участник дела',
    case_deadlines: 'Контрольный срок',
    evidences: 'Доказательство',
    evidence_files: 'Файл доказательства',
    evidence_transfers: 'Передача доказательства',
    hearings: 'Судебное заседание',
    hearing_participants: 'Участник заседания',
    hearing_documents: 'Документ заседания',
    hearing_history: 'Событие заседания',
    verdicts: 'Приговор',
    archive_records: 'Архивная запись',
    prosecutor_profiles: 'Профиль прокурора',
    prosecutor_assignments: 'Назначение прокурора',
    notifications: 'Уведомление',
    user_notification: 'Уведомление сотрудника',
    employees: 'Сотрудник',
    employee_roles: 'Роль сотрудника',
    courtrooms: 'Зал заседаний',
    departments: 'Подразделение',
};

/** Русские названия колонок снимков журнала действий (шесть аудитируемых таблиц) и истории объекта; неизвестная колонка показывается как есть. */
export const COLUMN_NAMES = {
    // уголовное дело
    case_number: 'Номер дела',
    registration_date: 'Дата регистрации',
    article_code: 'Статья УК',
    category_id: 'Категория',
    status_id: 'Стадия дела',
    investigator_id: 'Следователь',
    department_id: 'Подразделение',
    investigation_deadline: 'Срок расследования',
    limitation_date: 'Срок давности',
    short_description: 'Краткое описание',
    // доказательство
    case_id: 'Дело',
    evidence_type_id: 'Тип доказательства',
    description: 'Описание',
    received_at: 'Когда получено',
    registered_by: 'Кто зарегистрировал',
    current_custodian_id: 'Держатель',
    current_location: 'Место хранения',
    admissibility_status: 'Статус допуска',
    admissibility_reason: 'Основание допуска',
    status_updated_at: 'Время смены допуска',
    storage_expires_at: 'Срок хранения',
    lost_at: 'Время утери',
    loss_note: 'Заметка об утере',
    loss_registered_by: 'Кто зарегистрировал утерю',
    // назначение прокурора
    prosecutor_id: 'Прокурор',
    assigned_by: 'Кто назначил',
    assigned_at: 'Когда назначено',
    ended_at: 'Действует до',
    reason: 'Причина',
    // заседание
    judge_id: 'Судья',
    courtroom_id: 'Зал',
    starts_at: 'Начало',
    ends_at: 'Окончание',
    status: 'Статус',
    result_summary: 'Итог заседания',
    created_by: 'Кто создал',
    // приговор и архивная запись
    verdict_date: 'Дата приговора',
    outcome: 'Результат',
    penalty_description: 'Наказание',
    imprisonment_months: 'Срок лишения свободы, мес.',
    summary: 'Описательная часть',
    is_final: 'Итоговый',
    effective_date: 'Дата вступления в силу',
    document_path: 'Документ',
    verdict_id: 'Приговор',
    archive_number: 'Архивный номер',
    archived_at: 'Дата архивирования',
    archived_by: 'Кто архивировал',
    annotation: 'Аннотация',
    // служебные колонки любой таблицы
    created_at: 'Когда создано',
    updated_at: 'Когда изменено',
    // прочие таблицы: их записи может показать история объекта
    deadline_type: 'Тип срока',
    due_at: 'Срок',
    attendance_status: 'Явка',
    response_at: 'Время ответа',
    person_id: 'Лицо',
    procedural_role_id: 'Процессуальная роль',
    valid_from: 'Действует с',
    valid_to: 'Действует по',
    hearing_id: 'Заседание',
    evidence_id: 'Доказательство',
    assignment_id: 'Назначение',
    archive_id: 'Архивная запись',
    note: 'Заметка',
    event_type: 'Событие',
    changed_by: 'Кто изменил',
    delivery_status: 'Состояние доставки',
    recipient_employee_id: 'Получатель',
    // учётные записи и справочники
    login: 'Логин',
    last_name: 'Фамилия',
    first_name: 'Имя',
    middle_name: 'Отчество',
    full_name: 'ФИО',
    role_id: 'Роль',
    is_active: 'Активен',
    blocked_at: 'Заблокирован',
    name: 'Название',
    location: 'Расположение',
    capacity: 'Вместимость',
    department_type: 'Тип подразделения',
    max_active_cases: 'Лимит дел',
    is_available: 'Доступен',
    specialization_note: 'Заметка о специализации',
};

const TWO = (value) => String(value).padStart(2, '0');

/** Разбирает дату или дату-время сервера; дата без времени трактуется как местная. */
function parseDate(value) {
    return new Date(value.length <= 10 ? value + 'T00:00:00' : value);
}

/** Дата в виде 08.12.2026; для пустого значения — прочерк. */
export function formatDate(value) {
    if (!value) {
        return '—';
    }
    const date = parseDate(String(value));
    return Number.isNaN(date.getTime()) ? String(value) : TWO(date.getDate()) + '.' + TWO(date.getMonth() + 1) + '.' + date.getFullYear();
}

/** Дата и время в виде 08.12.2026 16:05 по часам браузера. */
export function formatDateTime(value) {
    if (!value) {
        return '—';
    }
    const date = new Date(value);
    if (Number.isNaN(date.getTime())) {
        return String(value);
    }
    return formatDate(date.getFullYear() + '-' + TWO(date.getMonth() + 1) + '-' + TWO(date.getDate()))
        + ' ' + TWO(date.getHours()) + ':' + TWO(date.getMinutes());
}

/** Время момента в виде 15:00 по часам браузера. */
export function formatTime(value) {
    const date = new Date(value);
    if (Number.isNaN(date.getTime())) {
        return String(value);
    }
    return TWO(date.getHours()) + ':' + TWO(date.getMinutes());
}

/** Дата в формате поля ввода даты (2026-12-08). */
export function toDateInput(value) {
    if (!value) {
        return '';
    }
    const date = parseDate(String(value));
    return date.getFullYear() + '-' + TWO(date.getMonth() + 1) + '-' + TWO(date.getDate());
}

/** Значение поля «дата и время» в метку времени: браузер подставляет свой пояс, сервер требует пояс в метке. */
export function fromDateTimeInput(value) {
    if (!value) {
        return null;
    }
    const date = new Date(value);
    return Number.isNaN(date.getTime()) ? null : date.toISOString();
}

/** Дата-время сервера в формате поля «дата и время» (2026-12-18T13:00) по часам браузера. */
export function toDateTimeInput(value) {
    if (!value) {
        return '';
    }
    const date = new Date(value);
    if (Number.isNaN(date.getTime())) {
        return '';
    }
    return date.getFullYear() + '-' + TWO(date.getMonth() + 1) + '-' + TWO(date.getDate())
        + 'T' + TWO(date.getHours()) + ':' + TWO(date.getMinutes());
}

/** Сегодняшняя дата плюс несколько дней — в формате поля ввода даты. */
export function daysFromNow(days) {
    const date = new Date();
    date.setDate(date.getDate() + days);
    return toDateInput(date.getFullYear() + '-' + TWO(date.getMonth() + 1) + '-' + TWO(date.getDate()));
}

/** Размер файла в килобайтах или мегабайтах. */
export function formatBytes(bytes) {
    if (bytes === null || bytes === undefined) {
        return '—';
    }
    if (bytes < 1024) {
        return bytes + ' Б';
    }
    if (bytes < 1024 * 1024) {
        return (bytes / 1024).toFixed(1).replace('.', ',') + ' КБ';
    }
    return (bytes / (1024 * 1024)).toFixed(1).replace('.', ',') + ' МБ';
}

/** Русское название и цвет по коду из справочника-объекта вида {name, color}; неизвестный код показывается как есть. */
export function statusOf(dictionary, code) {
    return dictionary[code] || { name: code || '—', color: 'gray' };
}

/** Доля в процентах с одним знаком. */
export function percent(part, total) {
    return total ? Math.round((part * 1000) / total) / 10 : 0;
}
