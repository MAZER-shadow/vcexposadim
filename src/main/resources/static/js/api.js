// Обращение к REST API из страниц интерфейса.
//
// Сессия — обычная cookie сервера. Изменяющие запросы несут CSRF-токен: он лежит в cookie XSRF-TOKEN
// и возвращается заголовком X-XSRF-TOKEN. Ошибки приходят JSON-ом с понятным сообщением (NFR-09).

/** Ошибка запроса: код ответа, сообщение для пользователя и ошибки по полям формы. */
export class ApiError extends Error {
    /** Создаёт ошибку ответа сервера. */
    constructor(status, message, fieldErrors = null, code = null) {
        super(message);
        this.name = 'ApiError';
        this.status = status;
        this.code = code;
        this.fieldErrors = fieldErrors;
    }
}

/** Читает значение cookie по имени. */
function cookie(name) {
    const prefix = name + '=';
    const found = document.cookie.split(';').map((item) => item.trim()).find((item) => item.startsWith(prefix));
    return found ? decodeURIComponent(found.substring(prefix.length)) : null;
}

/** Возвращает CSRF-токен; если cookie ещё не выдан, делает любой запрос — сервер выдаст токен в ответе. */
async function csrfToken() {
    let token = cookie('XSRF-TOKEN');
    if (!token) {
        await fetch('/api/auth/me', { credentials: 'same-origin' });
        token = cookie('XSRF-TOKEN');
    }
    return token;
}

/** Готовит тело запроса: объект уходит JSON-ом, FormData — как есть. */
function prepare(body) {
    if (body === undefined || body === null) {
        return undefined;
    }
    return body instanceof FormData ? body : JSON.stringify(body);
}

/** Уходит на страницу входа, когда сессия закончилась; адрес запоминается, чтобы вернуться после входа. */
function redirectToLogin() {
    const next = window.location.pathname + window.location.search;
    window.location.href = '/login.html?next=' + encodeURIComponent(next);
}

/** true для операций входа и выхода: для них 401 — обычный ответ, а не конец сессии. */
function isAuthOperation(url) {
    return url.startsWith('/api/auth/');
}

/**
 * Выполняет запрос к API и возвращает разобранный JSON (null, если тела нет).
 * При ошибке выбрасывает ApiError с сообщением сервера; при 401 уходит на страницу входа.
 */
export async function request(method, url, body) {
    const headers = { Accept: 'application/json' };
    const payload = prepare(body);
    if (payload !== undefined && !(body instanceof FormData)) {
        headers['Content-Type'] = 'application/json';
    }
    if (method !== 'GET') {
        headers['X-XSRF-TOKEN'] = await csrfToken();
    }

    let response;
    try {
        response = await fetch(url, { method, headers, credentials: 'same-origin', body: payload });
    } catch (networkError) {
        throw new ApiError(0, 'Сервер не отвечает. Проверьте, что приложение запущено.');
    }

    if (response.status === 401 && !isAuthOperation(url)) {
        redirectToLogin();
        throw new ApiError(401, 'Требуется вход в систему');
    }

    const text = await response.text();
    let data = null;
    if (text) {
        try {
            data = JSON.parse(text);
        } catch (parseError) {
            data = null;
        }
    }
    if (!response.ok) {
        const message = data && data.message ? data.message : 'Ошибка запроса (HTTP ' + response.status + ')';
        throw new ApiError(response.status, message, data && data.fieldErrors, data && data.errorCode);
    }
    return data;
}

/** GET-запрос. */
export const get = (url) => request('GET', url);

/**
 * Читает постраничный список целиком: страницами по [pageSize], пока не кончатся страницы.
 * Страниц больше [maxPages] не читает — защита от бесконечного цикла; вернувшееся `complete` говорит,
 * дочитан ли список. Параметры [params] уходят в каждый запрос вместе с номером страницы.
 */
export async function getAll(url, { params = {}, pageSize = 100, maxPages = 50 } = {}) {
    const items = [];
    for (let page = 0; page < maxPages; page++) {
        const search = new URLSearchParams();
        Object.entries({ ...params, page, size: pageSize }).forEach(([name, value]) => {
            if (value !== undefined && value !== null && value !== '') {
                search.set(name, value);
            }
        });
        const line = search.toString();
        const data = await get(url + (line ? '?' + line : ''));
        items.push(...(data.content || []));
        if (page + 1 >= (data.totalPages || 0)) {
            return { items, complete: true };
        }
    }
    return { items, complete: false };
}
/** POST-запрос с телом (объект или FormData). */
export const post = (url, body) => request('POST', url, body);
/** PUT-запрос с телом. */
export const put = (url, body) => request('PUT', url, body);
/** PATCH-запрос с телом. */
export const patch = (url, body) => request('PATCH', url, body);
