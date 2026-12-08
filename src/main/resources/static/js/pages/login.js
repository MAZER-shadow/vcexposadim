// Страница входа (UC-1): POST /api/auth/login. После входа сессия действует для всех страниц и Swagger UI.

import { get, post } from '../api.js';
import { alertHtml, clearFieldErrors, esc, showFieldErrors } from '../ui.js';

const form = document.getElementById('login-form');
const message = document.getElementById('login-message');

/** Куда перейти после входа: страница из параметра next или рабочий стол. Посторонние адреса не принимаются. */
function nextUrl() {
    const next = new URLSearchParams(window.location.search).get('next');
    return next && next.startsWith('/') && !next.startsWith('//') ? next : '/index.html';
}

form.addEventListener('submit', async (event) => {
    event.preventDefault();
    message.hidden = true;
    clearFieldErrors(form);
    const button = form.querySelector('[type="submit"]');
    button.disabled = true;
    try {
        // Пароль не обрезается: пробелы в начале и конце могут быть частью пароля
        await post('/api/auth/login', { login: form.elements.login.value.trim(), password: form.elements.password.value });
        window.location.href = nextUrl();
    } catch (error) {
        const general = error.fieldErrors ? showFieldErrors(form, error.fieldErrors) : [];
        message.innerHTML = alertHtml('error', esc([error.message, ...general].join('. ')));
        message.hidden = false;
        button.disabled = false;
    }
});

// Уже вошедшего сотрудника сразу отправляем дальше
try {
    await get('/api/auth/me');
    window.location.replace(nextUrl());
} catch (error) {
    // сессии нет — показываем форму
}
