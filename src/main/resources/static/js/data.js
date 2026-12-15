// Справочные данные для форм и списков: сотрудники по ролям.

import { getAll } from './api.js';
import { options } from './ui.js';

/**
 * Все активные сотрудники — всеми страницами, а не первыми ста; если заданы роли — только сотрудники
 * с одной из них (отбирает сервер). Список отсортирован по ФИО.
 */
export async function employees(...roles) {
    const lists = roles.length
        ? await Promise.all(roles.map((role) => getAll('/api/employees', { params: { role } })))
        : [await getAll('/api/employees')];
    const unique = [...new Map(lists.flatMap((loaded) => loaded.items).map((item) => [item.id, item])).values()];
    return unique.sort((first, second) => first.fullName.localeCompare(second.fullName, 'ru'));
}

/** Варианты <select> для выбора сотрудника: значение — идентификатор, подпись — ФИО. */
export function employeeOptions(list, { selected = null, placeholder = '— выберите —' } = {}) {
    return options(list.map((item) => ({ value: item.id, label: item.fullName })), { selected, placeholder });
}
