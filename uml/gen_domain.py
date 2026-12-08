#!/usr/bin/env python3
"""Собирает диаграмму классов хранения (domain.puml) из кода: сущностей JPA и внешних ключей миграций.

Что делает:
  1. Читает сущности из src/main/kotlin/.../domain/entity: класс, таблица, свойства с типами Kotlin.
  2. Читает внешние ключи из src/main/resources/db/changelog/*.sql: у какой таблицы какой столбец
     на какую таблицу ссылается, обязательно ли значение, уникально ли оно.
  3. Пишет uml/domain.puml (ключи, связи и главные поля) и uml/domain-full.puml (все поля).

Диаграмма получается из кода, поэтому имена классов, полей и таблиц в ней не приходится сверять руками.

Использование: python3 -I gen_domain.py <корень проекта>
"""
import glob
import os
import re
import sys

ROOT = sys.argv[1].rstrip("/")
ENTITY_DIR = os.path.join(ROOT, "src/main/kotlin/ru/se/ifmo/presumption/domain/entity")
SQL_DIR = os.path.join(ROOT, "src/main/resources/db/changelog")
OUT_DIR = os.path.join(ROOT, "uml")

# Модель разбита на три рисунка по предметным областям — так же группировались кластеры
# ER-модели отчёта этапа 2. В каждом: группы классов (пакеты на рисунке) и, если нужно,
# классы-справки из других рисунков — они показаны только первичным ключом, чтобы было
# куда прийти связям.
FIGURES = [
    dict(
        name="domain-cases",
        groups=[
            ("Справочники дел", ["Department", "Role", "CaseCategory", "CaseStatus", "ProceduralRole"]),
            ("Сотрудники и роли", ["Employee", "EmployeeRole"]),
            ("Дела, лица и сроки", ["Person", "CriminalCase", "CasePerson", "CaseDeadline", "CaseStatusHistory"]),
            ("Прокуроры", ["ProsecutorProfile", "ProsecutorCategory", "ProsecutorAssignment"]),
        ],
        stubs=[],
        direction="left to right direction",
    ),
    dict(
        name="domain-evidence-hearings",
        groups=[
            ("Справочники", ["EvidenceType", "Courtroom"]),
            ("Доказательства", ["Evidence", "EvidenceFile", "EvidenceTransfer"]),
            ("Заседания", ["Hearing", "HearingParticipant", "HearingDocument", "HearingHistory"]),
        ],
        stubs=["CriminalCase", "Person"],
        direction="left to right direction",
    ),
    dict(
        name="domain-verdict-notifications",
        groups=[
            ("Уведомления", ["Notification", "UserNotification"]),
            ("Приговор, архив и аудит", ["Verdict", "ArchiveRecord", "AuditLogEntry"]),
        ],
        # Связи уведомлений со сроком, доказательством и заседанием показаны в полях классов
        stubs=["CriminalCase", "Person"],
        skip_edges=[("Notification", "CaseDeadline"), ("Notification", "Evidence"),
                    ("Notification", "Hearing"), ("UserNotification", "Hearing")],
        direction="left to right direction",
    ),
]

# Полная схема всех 29 классов со всеми полями (файл domain-full) — для проекта, в отчёт не входит.
FULL_GROUPS = [g for figure in FIGURES for g in figure["groups"]]

# Главные поля для рисунков отчёта: первичные и внешние ключи добавляются автоматически.
# Не больше двух полей на класс — иначе рисунок не помещается на страницу читаемым.
# Полная схема со всеми полями — domain-full.puml — в отчёт не входит.
KEY_FIELDS = {
    "Department": ["name", "departmentType"],
    "Role": ["code", "name"],
    "CaseCategory": ["code", "name"],
    "CaseStatus": ["code", "isFinal"],
    "ProceduralRole": ["code", "name"],
    "EvidenceType": ["code", "name"],
    "Courtroom": ["name", "isActive"],
    "Employee": ["login", "isActive"],
    "EmployeeRole": ["assignedAt"],
    "Person": ["birthDate"],
    "CriminalCase": ["caseNumber", "articleCode"],
    "CasePerson": ["validFrom", "validTo"],
    "CaseDeadline": ["deadlineType", "dueAt"],
    "CaseStatusHistory": ["changedAt"],
    "ProsecutorProfile": ["maxActiveCases", "isAvailable"],
    "ProsecutorAssignment": ["assignedAt", "endedAt"],
    "Evidence": ["admissibilityStatus", "currentLocation"],
    "EvidenceFile": ["originalName", "checksumSha256"],
    "EvidenceTransfer": ["transferredAt"],
    "Hearing": ["startsAt", "status"],
    "HearingParticipant": ["attendanceStatus"],
    "HearingDocument": ["originalName"],
    "HearingHistory": ["eventType", "changedAt"],
    "Notification": ["subject", "readAt"],
    "UserNotification": ["eventType", "readAt"],
    "Verdict": ["verdictDate", "outcome"],
    "ArchiveRecord": ["archiveNumber", "archivedAt"],
    "AuditLogEntry": ["entityName", "actionCode"],
}

SKIN = """@startuml %(name)s
' Сформировано скриптом uml/gen_domain.py из сущностей JPA и внешних ключей миграций.
' Править не вручную, а через скрипт: группы и главные поля — в его настройках.
skinparam defaultFontName Helvetica
skinparam defaultFontSize 12
skinparam shadowing false
skinparam roundcorner 4
skinparam packageStyle rectangle
skinparam classAttributeIconSize 0
skinparam ArrowColor #3C4B5D
skinparam class {
    BackgroundColor #FFFFFF
    BorderColor #3C4B5D
}
skinparam package {
    BorderColor #7C8A9A
    FontStyle italic
}
skinparam nodesep 14
skinparam ranksep 28
hide circle
hide empty members
top to bottom direction
"""


def strip_comments(src):
    src = re.sub(r"/\*.*?\*/", lambda m: re.sub(r"[^\n]", "", m.group(0)), src, flags=re.S)
    return re.sub(r"//[^\n]*", "", src)


def parse_entities():
    entities = []
    for fn in sorted(os.listdir(ENTITY_DIR)):
        if not fn.endswith(".kt"):
            continue
        src = strip_comments(open(os.path.join(ENTITY_DIR, fn), encoding="utf-8").read())
        for m in re.finditer(r"^((?:@[\w.]+(?:\([^@\n]*?\))?\s*)*)^(?:data\s+)?class\s+(\w+)(\([^)]*\))?\s*(?::\s*([^{@\n]+?))?\s*\{", src, re.M):
            anns, name, ctor = " ".join(m.group(1).split()), m.group(2), m.group(3) or ""
            start = m.end()
            depth, i = 1, start
            while depth and i < len(src):
                if src[i] == "{":
                    depth += 1
                elif src[i] == "}":
                    depth -= 1
                i += 1
            body = src[start:i - 1]
            # Составной ключ: у поля с @EmbeddedId тип — класс вида …Id с параметрами конструктора
            fields = []
            id_class = re.search(r"@EmbeddedId\s+(?:val|var)\s+id\s*:\s*(\w+)", body)
            if id_class:
                params = re.search(r"class\s+%s\((.*?)\)\s*:" % id_class.group(1), src, re.S)
                for prm in re.finditer(r"(?:var|val)\s+(\w+)\s*:\s*([\w<>?]+)", params.group(1)):
                    fields.append(dict(name=prm.group(1), type=prm.group(2), pk=True, embedded=True))
            table = re.search(r'@Table\(name = "(\w+)"', anns)
            if ctor.strip():
                # Составной ключ: @Embeddable-класс с параметрами конструктора
                for p in re.finditer(r"(?:var|val)\s+(\w+)\s*:\s*([\w<>?]+)", ctor):
                    fields.append(dict(name=p.group(1), type=p.group(2), pk=True, embedded=True))
            for p in re.finditer(r"((?:^\s*@[\w.]+(?:\([^@\n]*?\))?\s*\n)*)^\s*(?:override\s+)?(val|var)\s+(\w+)\s*:\s*([^\n=]+?)(?:\s*=\s*([^\n]+?))?\s*(?:\n|$)", body, re.M):
                ann = " ".join(p.group(1).split())
                fields.append(dict(name=p.group(3), type=" ".join(p.group(4).split()), pk="@Id" in ann and "@EmbeddedId" not in ann,
                                   embedded=False, column=None))
            entities.append(dict(name=name, table=table.group(1) if table else None, fields=fields))
    return entities


def parse_foreign_keys():
    """Возвращает {(table, column): dict(ref=table, nullable=bool, unique=bool)} и множество столбцов-первичных ключей."""
    sql = "\n".join(open(f, encoding="utf-8").read() for f in sorted(glob.glob(os.path.join(SQL_DIR, "*.sql"))))
    sql = re.sub(r"--[^\n]*", "", sql)
    fks, pks, uniques = {}, {}, {}
    for m in re.finditer(r"CREATE TABLE (\w+) \((.*?)\n\);", sql, re.S):
        table, body = m.group(1), m.group(2)
        pk = re.search(r"PRIMARY KEY \(([^)]*)\)", body)
        pks[table] = [c.strip() for c in pk.group(1).split(",")] if pk else []
        uniques[table] = set()
        # Уникальными считаем только одиночные столбцы: составной ключ не делает уникальным каждый из них
        for u in re.finditer(r"UNIQUE \(([^)]*)\)", body):
            if "," not in u.group(1):
                uniques[table].add(u.group(1).strip())
        # Столбцы: от начала строки до запятой, которая закрывает определение столбца
        for col in re.finditer(r"^\s{4}(\w+)\s+([^,\n]*(?:\n(?!\s{4}\w)[^,\n]*)*)", body, re.M):
            definition = col.group(2)
            if "PRIMARY KEY" in definition and not pks.get(table):
                pks[table] = [col.group(1)]
            if "UNIQUE" in definition:
                uniques[table].add(col.group(1))
            ref = re.search(r"REFERENCES (\w+)", definition)
            if ref:
                # Первичный ключ столбца означает и обязательность значения
                required = "NOT NULL" in definition or "PRIMARY KEY" in definition
                fks[(table, col.group(1))] = dict(ref=ref.group(1), nullable=not required, unique=False)
    # Добавленные позже столбки: ALTER TABLE … ADD COLUMN … REFERENCES …
    for stmt in re.finditer(r"ALTER TABLE (\w+)((?:\s+ADD COLUMN\s+[^;]+))", sql):
        table = stmt.group(1)
        for col in re.finditer(r"ADD COLUMN\s+(\w+)\s+(.*?)(?=ADD COLUMN|ALTER|$)", stmt.group(2), re.S):
            definition = col.group(2).strip().rstrip(",")
            ref = re.search(r"REFERENCES (\w+)", definition)
            if ref:
                fks[(table, col.group(1))] = dict(ref=ref.group(1), nullable="NOT NULL" not in definition, unique=False)
    return fks, pks, uniques


def column_of(entity, field):
    """Имя столбца: snake_case от имени свойства, если у поля нет явного @Column(name = …)."""
    return re.sub(r"(?<!^)(?=[A-Z])", "_", field["name"]).lower()


def class_block(e, fks, pks, uniques, by_table, full, stub=False):
    """Блок класса: таблица, ключи, внешние ключи и главные (или все) поля с типами Kotlin."""
    table = e["table"]
    pk_cols = pks.get(table, [])
    fk_cols = {c: fk for (t, c), fk in fks.items() if t == table}
    if stub:
        # Класс-справка: только таблица и первичный ключ
        shown = [f for f in e["fields"] if f["pk"] or f["embedded"]]
        rows = ["class %s <<entity>> {" % e["name"], "    %s" % e["table"]]
        rows += ["    <u>%s: %s</u>" % (f["name"], f["type"]) for f in shown]
        rows.append("}")
        return "\n".join(rows)
    shown = [f for f in e["fields"] if f["pk"] or f["embedded"]]
    shown += [f for f in e["fields"] if not f["pk"] and not f["embedded"] and column_of(e, f) in fk_cols]
    if full:
        shown += [f for f in e["fields"] if f not in shown]
    else:
        for n in KEY_FIELDS.get(e["name"], []):
            f = next((x for x in e["fields"] if x["name"] == n), None)
            if f and f not in shown:
                shown.append(f)
    rows = ["class %s <<entity>> {" % e["name"], "    %s" % e["table"]]
    for f in shown:
        col = column_of(e, f)
        text = "%s: %s" % (f["name"], f["type"])
        if f["pk"] or f["embedded"] or col in pk_cols:
            text = "<u>%s</u>" % text
        fk = fk_cols.get(col)
        if fk and not f["embedded"]:
            text += "  → %s" % by_table.get(fk["ref"], {}).get("name", fk["ref"])
        rows.append("    %s" % text)
    rows.append("}")
    return "\n".join(rows)


def indent(text, prefix):
    return "\n".join(prefix + ln if ln.strip() else ln for ln in text.split("\n"))


def build(entities, fks, pks, uniques, figure=None, full=False):
    """Рисует одну фигуру модели (figure задан) или полную схему всех классов со всеми полями."""
    by_table = {e["table"]: e for e in entities if e["table"]}
    if figure is None:
        name, groups, stubs = "domain-full", FULL_GROUPS, []
    else:
        name, groups, stubs = figure["name"] + ("-full" if full else ""), figure["groups"], figure["stubs"]
    skin = (SKIN % dict(name=name)).replace("top to bottom direction", figure.get("direction", "top to bottom direction") if figure else "top to bottom direction")
    lines = skin.rstrip("\n").split("\n")
    present = {n for _, names in groups for n in names} | set(stubs)
    missing = [e["name"] for e in entities if e["name"] not in present and figure is None]
    assert not missing, "классы вне групп: %s" % missing
    class_text = {e["name"]: class_block(e, fks, pks, uniques, by_table, full, stub=e["name"] in stubs) for e in entities}
    if stubs:
        lines.append('package "Классы других рисунков — показаны только ключом" as refs #F4F4F4 {')
        for n in stubs:
            lines.append(indent(class_text[n], "    "))
        lines.append("}")
    for title, names in groups:
        lines.append('package "%s" {' % title)
        for n in names:
            lines.append(indent(class_text[n], "    "))
        lines.append("}")
    lines.append("")
    lines.append("' Связи по внешним ключам. На стороне цели: 1 — значение обязательно, 0..1 — может быть пустым;")
    lines.append("' у ссылающейся таблицы: * — много строк, 0..1 — не более одной (уникальный ключ).")
    for (table, col), fk in sorted(fks.items()):
        owner, target = by_table.get(table), by_table.get(fk["ref"])
        if not owner or not target:
            continue
        # Связь рисуется, только если оба класса есть на этом рисунке и связь не исключена
        if owner["name"] not in present or target["name"] not in present:
            continue
        if figure and (owner["name"], target["name"]) in figure.get("skip_edges", []):
            continue
        # Ролевые ссылки на сотрудников показаны в полях классов, чтобы не загромождать схему
        if target["name"] == "Employee" and owner["name"] != "EmployeeRole" and owner["name"] != "ProsecutorProfile":
            continue
        one = "0..1" if fk["nullable"] else "1"
        many = "0..1" if (col in uniques.get(table, set()) or pks.get(table) == [col]) else "*"
        field = next((f["name"] for f in owner["fields"] if column_of(owner, f) == col), col)
        lines.append('%s "%s" -- "%s" %s : %s' % (owner["name"], many, one, target["name"], field))
    lines.append("@enduml")
    return "\n".join(lines) + "\n"


def main():
    entities = parse_entities()
    fks, pks, uniques = parse_foreign_keys()
    assert len(entities) == 29, "сущностей: %d" % len(entities)
    os.makedirs(OUT_DIR, exist_ok=True)
    # Для каждого рисунка — компактный вариант (ключи и главные поля) и полный (все поля)
    outputs = [(f, False) for f in FIGURES] + [(f, True) for f in FIGURES] + [(None, True)]
    for figure, full in outputs:
        text = build(entities, fks, pks, uniques, figure, full)
        name = (figure["name"] if figure else "domain-full") + ("-full" if full and figure else "") + ".puml"
        open(os.path.join(OUT_DIR, name), "w", encoding="utf-8").write(text)
        shown = len({n for _, names in (figure["groups"] if figure else FULL_GROUPS) for n in names})
        print("%-26s %2d классов, %d строк" % (name, shown, text.count("\n")))
    print("внешних ключей: %d" % len(fks))


if __name__ == "__main__":
    main()
