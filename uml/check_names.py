#!/usr/bin/env python3
"""Проверяет, что имена на диаграммах (uml/*.puml) взяты из кода, а не придуманы.

Словарь кода: классы, функции и свойства Kotlin; функции, процедуры, параметры, триггеры,
таблицы, индексы и ограничения из миграций; файлы статических страниц.

Из диаграммы берутся имена в характерных позициях: объявления классов и участников,
методы в блоках классов, поля «имя: тип», слова в перечислях внутри кавычек, вызовы вида
«имя(» в сообщениях. Слово с «верблюжьей» записью должно быть в словаре кода или в списке
посторонних слов ALLOW (технологии, русские и служебные слова).

Использование: python3 -I check_names.py <корень проекта>
"""
import glob
import os
import re
import sys

ROOT = sys.argv[1].rstrip("/")
KT = os.path.join(ROOT, "src/main/kotlin")
SQL = os.path.join(ROOT, "src/main/resources/db/changelog")
STATIC = os.path.join(ROOT, "src/main/resources/static")

# Слова на диаграммах, которые не являются именем класса или метода проекта
ALLOW = {
    "Presumption", "PostgreSQL", "Spring", "Liquibase", "Kotlin", "Java", "JSON", "REST", "API", "SSE", "CSRF",
    "HTML", "CSS", "JS", "JPQL", "JPA", "DDL", "SQLSTATE", "LISTEN", "SELECT", "INSERT", "UPDATE", "RETURNING",
    "SET", "FROM", "WHERE", "Long", "String", "Int", "Boolean", "Instant", "LocalDate", "List", "PageResponse",
    "Request", "View", "Response", "PageRequest", "DataAccessException", "BusinessRuleException",
    "ValidationException", "ApiException", "ApiExceptionHandler", "DbErrorTranslationAspect",
    "ProsecutorCandidateRow", "RecommendationView", "AssignmentView", "EntityManager", "MultipartFile",
    "HttpSession", "SQLException", "UUID", "Hikari", "Tomcat", "BCrypt", "Swagger", "OpenAPI", "Bean",
}


def kotlin_vocabulary():
    types, functions, properties = set(), set(), set()
    for path in glob.glob(os.path.join(KT, "**", "*.kt"), recursive=True):
        src = open(path, encoding="utf-8").read()
        for m in re.finditer(r"^\s*(?:(?:public|internal|private|protected|abstract|open|sealed|data|enum|value|inner|annotation|companion)\s+)*(class|interface|object)\s+(\w+)", src, re.M):
            types.add(m.group(2))
        for m in re.finditer(r"\bfun\s+(?:<[^>]+>\s+)?(\w+)\s*\(", src):
            functions.add(m.group(1))
        for m in re.finditer(r"^\s*(?:@\w+(?:\([^)\n]*\))?\s*)*(?:override\s+)?(val|var)\s+(\w+)", src, re.M):
            properties.add(m.group(2))
    return types, functions, properties


def sql_vocabulary():
    text = "\n".join(open(f, encoding="utf-8").read() for f in glob.glob(os.path.join(SQL, "*.sql")))
    names = set()
    for pattern in (
        r"CREATE OR REPLACE (?:FUNCTION|PROCEDURE) (\w+)", r"TRIGGER (\w+)", r"CREATE TABLE (\w+)",
        r"ALTER TABLE (\w+)", r"\b(p_\w+)\b", r"\b(fn_\w+)\b", r"\b(pr_\w+)\b", r"\b(trg_\w+)\b",
        r"\b(ux_\w+)\b", r"\b(idx_\w+)\b", r"\b(ex_\w+)\b", r"\b(pg_notify)\b", r"app\.employee_id",
        r"presumption_notifications",
    ):
        for m in re.finditer(pattern, text):
            names.add(m.group(1) if m.groups() else m.group(0))
    return names


def static_files():
    found = set()
    for path in glob.glob(os.path.join(STATIC, "**/*.*"), recursive=True):
        rel = os.path.relpath(path, STATIC)
        found.add(rel)
        found.add(os.path.basename(rel))
    return found


def check(path, types, functions, properties, sql, statics):
    problems = []
    src = open(path, encoding="utf-8").read()
    body_depth, members = 0, []
    framework = {"findById", "findAll", "save", "now", "count", "existsById"}
    for n, raw in enumerate(src.split("\n"), 1):
        if not raw.strip() or raw.strip().startswith("'"):
            continue
        # Псевдонимы (as x) и переносы строк внутри имён — не имена из кода
        line = raw.replace("\\n", " ").replace("\n", " ")
        line = re.sub(r"\s+as\s+\w+", "", line)
        stripped = line.strip()
        # 1. Объявления: class Name / class "A, B" as x / participant "X" as y
        m = re.match(r'(?:class|interface|object|enum|actor|participant|database|collections?)\s+"([^"]+)"', stripped) \
            or re.match(r'(?:class|interface|object|enum|actor|participant|database)\s+(\w+)', stripped)
        if m:
            names = m.group(1) if m.groups() else m.group(0)
            for word in re.split(r"[,]+|\s+—\s+", names):
                word = word.strip()
                if re.fullmatch(r"[A-Z]\w+", word) and word not in types and word not in ALLOW:
                    problems.append("строка %d: неизвестный класс %s" % (n, word))
                if re.fullmatch(r"[\w.-]+\.(?:html|js|css)", word) and word not in statics:
                    problems.append("строка %d: нет файла %s" % (n, word))
        # 2. Внутри блока класса: методы и поля
        if body_depth > 0:
            if stripped == "}":
                body_depth -= 1
                continue
            if stripped == "{":
                continue
            for m in re.finditer(r"(\w+)\(\.\.\.\)|(\w+)\(\)", stripped):
                name = m.group(1) or m.group(2)
                if name not in functions and name not in sql and name not in ALLOW:
                    problems.append("строка %d: неизвестный метод %s" % (n, name))
            for m in re.finditer(r"(?:<u>)?(\w+): ([\w?]+)", stripped):
                field, type_ = m.group(1), m.group(2)
                if field not in properties:
                    problems.append("строка %d: неизвестное поле %s" % (n, field))
                base = type_.rstrip("?")
                if base not in types and base not in ALLOW and base not in {"Long", "String", "Int", "Boolean", "Instant", "LocalDate"}:
                    problems.append("строка %d: неизвестный тип %s" % (n, type_))
            first = re.match(r"^([a-z_]+)$", stripped)
            if first and n and src.split("\n")[n - 2].strip().endswith("<<entity>> {") and first.group(1) not in sql:
                problems.append("строка %d: неизвестная таблица %s" % (n, first.group(1)))
            continue
        # 3. SQL-имена где угодно
        for m in re.finditer(r"\b((?:fn|pr|trg|p|ux|idx|ex)_\w+)\b", stripped):
            if m.group(1) not in sql:
                problems.append("строка %d: в SQL нет %s" % (n, m.group(1)))
        # 4. Вызовы и типы в сообщениях диаграммы последовательности
        for m in re.finditer(r"\b([a-z]\w*)\(", stripped):
            if m.group(1) not in functions and m.group(1) not in sql and m.group(1) not in framework:
                problems.append("строка %d: неизвестный вызов %s(" % (n, m.group(1)))
        # Тип в угловых скобках: List<ProsecutorCandidateRow>
        for m in re.finditer(r"<([A-Z]\w+)>", stripped):
            if m.group(1) not in types and m.group(1) not in ALLOW:
                problems.append("строка %d: неизвестный тип %s" % (n, m.group(1)))
        # Исключение в ответе: BusinessRuleException → 422
        for m in re.finditer(r"\b([A-Z][a-z]\w+)\s*→\s*\d{3}", stripped):
            if m.group(1) not in types and m.group(1) not in ALLOW:
                problems.append("строка %d: неизвестный класс %s" % (n, m.group(1)))
        if re.match(r'(?:class|interface|object|enum)\b.*\{\s*$', stripped):
            body_depth += 1
    return problems


def main():
    types, functions, properties = kotlin_vocabulary()
    sql = sql_vocabulary() | {"pg_notify", "presumption_notifications"}
    statics = static_files()
    failed = False
    for path in sorted(glob.glob(os.path.join(ROOT, "uml", "*.puml"))):
        problems = check(path, types, functions, properties, sql, statics)
        name = os.path.basename(path)
        if problems:
            failed = True
            print("%s: %d замечаний" % (name, len(problems)))
            for p in problems:
                print("   ", p)
        else:
            print("%s: имена совпадают с кодом" % name)
    sys.exit(1 if failed else 0)


if __name__ == "__main__":
    main()
