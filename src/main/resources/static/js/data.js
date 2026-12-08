// Справочные данные для форм и списков: сотрудники по ролям.

import { get } from './api.js';
import { options } from './ui.js';

/** Все активные сотрудники (не больше 100); если заданы роли — только сотрудники с одной из них. */
export async function employees(...roles) {
    const page = await get('/api/employees?size=100');
    const all = page.content;
    return roles.length ? all.filter((item) => item.roles.some((code) => roles.includes(code))) : all;
}

/** Варианты <select> для выбора сотрудника: значение — идентификатор, подпись — ФИО. */
export function employeeOptions(list, { selected = null, placeholder = '— выберите —' } = {}) {
    return options(list.map((item) => ({ value: item.id, label: item.fullName })), { selected, placeholder });
}
