#!/bin/bash
# Демо-сценарий Presumption: наполнение базы и обход REST API по ролям.
#
# Каждый шаг — один запрос, то же самое, что «Try it out» в Swagger UI.
# Ручная версия с пояснениями: docs/Демо-сценарий.md.
#
# Требования: приложение запущено (по умолчанию http://localhost:8080) на ПУСТОЙ базе,
# где есть только администратор admin/admin. Иначе шаги создания учётных записей и дела
# получат 409. Пересоздание локальной базы: docker compose down -v && docker compose up -d.
#
# Запуск:  bash docs/demo-flow.sh
#          BASE=http://localhost:8090 bash docs/demo-flow.sh      — другой порт
# Пароль всех созданных сотрудников: demo123 (у sorokin в конце сценария меняется на newpass1).

BASE=${BASE:-http://localhost:8080}
DIR=${DIR:-$(mktemp -d "${TMPDIR:-/tmp}/presumption-demo.XXXXXX")}
PW=demo123
TODAY=$(date +%F); Y=$(date +%Y)
D1=$(date -v+10d +%F); D2=$(date -v+11d +%F)           # дни заседаний: сегодня +10 и +11 дней
TZ3="+03:00"                                            # время заседаний — московское
OK=0; BAD=0; TOTAL=0; STEP=""; CODE=""; BODY=""
IDS=""

login() { # логин пароль — сессия сохраняется в cookie-файл сотрудника
  local jar="$DIR/cj.$1"; rm -f "$jar"
  curl -s -o /dev/null -c "$jar" "$BASE/api/auth/me"   # любой запрос выдаёт CSRF-cookie
  CODE=$(curl -s -o "$DIR/out.json" -w '%{http_code}' -b "$jar" -c "$jar" -H 'Content-Type: application/json' \
    -H "X-XSRF-TOKEN: $(csrf "$1")" -X POST "$BASE/api/auth/login" -d "{\"login\":\"$1\",\"password\":\"$2\"}")
  BODY=$(cat "$DIR/out.json")
}
csrf() { awk '$6=="XSRF-TOKEN"{print $7}' "$DIR/cj.$1"; }
call() { # сотрудник METHOD путь [json]
  local who=$1 m=$2 url=$3 data=$4 jar="$DIR/cj.$1"
  local args=(curl -s -o "$DIR/out.json" -w '%{http_code}' -b "$jar" -c "$jar" -X "$m" "$BASE$url")
  [ -n "$data" ] && args+=(-H 'Content-Type: application/json' --data-binary "$data")
  [ "$m" != GET ] && args+=(-H "X-XSRF-TOKEN: $(csrf "$who")")
  CODE=$("${args[@]}"); BODY=$(cat "$DIR/out.json")
}
anon() { # METHOD путь [json] — без входа и без CSRF
  CODE=$(curl -s -o "$DIR/out.json" -w '%{http_code}' -X "$1" ${3:+-H 'Content-Type: application/json' --data-binary "$3"} "$BASE$2")
  BODY=$(cat "$DIR/out.json")
}
download() { # сотрудник путь — файл сохраняется в $DIR/download
  CODE=$(curl -s -o "$DIR/download" -w '%{http_code}' -b "$DIR/cj.$1" "$BASE$2")
  BODY=""; echo "{\"httpCode\":$CODE}" > "$DIR/out.json"
}
upload() { # сотрудник путь файл [json-часть request] — multipart
  local who=$1 url=$2 file=$3 part=$4 jar="$DIR/cj.$1"
  local args=(curl -s -o "$DIR/out.json" -w '%{http_code}' -b "$jar" -c "$jar" -X POST -H "X-XSRF-TOKEN: $(csrf "$who")")
  if [ -n "$part" ]; then printf '%s' "$part" > "$DIR/part.json"; args+=(-F "request=<$DIR/part.json;type=application/json" -F "document=@$file;type=application/pdf")
  else args+=(-F "file=@$file;type=application/pdf"); fi
  CODE=$("${args[@]}" "$BASE$url"); BODY=$(cat "$DIR/out.json")
}
j() { # выражение Python над телом последнего ответа в переменной d
  python3 -c 'import json,sys
d=json.load(open(sys.argv[1]))
v=eval(sys.argv[2])
print(json.dumps(v,ensure_ascii=False) if isinstance(v,(dict,list)) else v)' "$DIR/out.json" "$1" 2>/dev/null
}
enc() { python3 -c 'import sys,urllib.parse; print(urllib.parse.quote(sys.argv[1]))' "$1"; } # кириллица в адресе запроса
step() { STEP="$1"; }
check() { # ожидаемый код [подстроки в теле]
  local want=$1; shift
  TOTAL=$((TOTAL+1)); local good=1 why=""
  [ "$CODE" = "$want" ] || { good=0; why="код $CODE, ожидался $want"; }
  local s
  for s in "$@"; do
    python3 -c 'import sys; sys.exit(0 if sys.argv[1] in open(sys.argv[2],encoding="utf-8").read() else 1)' "$s" "$DIR/out.json" \
      || { good=0; why="$why; в ответе нет «$s»"; }
  done
  if [ $good = 1 ]; then OK=$((OK+1)); echo "  ok   $STEP -> $CODE"
  else BAD=$((BAD+1)); echo "  FAIL $STEP -> $why"; echo "       ответ: $(head -c 500 "$DIR/out.json")"; fi
}
header() { echo; echo "== $1"; }

mkdir -p "$DIR"
printf '%%PDF-1.4\n1 0 obj<</Type/Catalog/Pages 2 0 R>>endobj\n2 0 obj<</Type/Pages/Kids[3 0 R]/Count 1>>endobj\n3 0 obj<</Type/Page/Parent 2 0 R/MediaBox[0 0 200 200]>>endobj\ntrailer<</Root 1 0 R>>\n%%%%EOF\n' > "$DIR/scan.pdf"

echo "Сервер: $BASE   каталог запросов: $DIR"

# ---------------------------------------------------------------- 0
header "0. Администратор: справочники и учётные записи"
step "0.1 POST /api/auth/login {admin}"; login admin admin
if [ "$CODE" != 200 ]; then
  echo "Вход admin/admin не удался ($CODE). Сценарий рассчитан на пустую базу: docker compose down -v и запуск заново."; exit 2
fi
check 200 '"login":"admin"'
step "0.2 GET  /api/auth/me"; call admin GET /api/auth/me; check 200 '"ADMIN"'
step "0.3 GET  /api/admin/accounts (база должна быть пустой)"; call admin GET "/api/admin/accounts?size=100"
if [ "$(j "d['totalElements']")" != 1 ]; then
  echo "В базе уже есть сотрудники ($(j "d['totalElements']")): сценарий рассчитан на базу с одним администратором."; exit 2
fi
check 200 '"totalElements":1'
step "0.4 GET  /api/dictionaries"; call admin GET /api/dictionaries; check 200 '"INVESTIGATOR"' '"THEFT"'
cp "$DIR/out.json" "$DIR/dict.json"
step "0.5 GET  /api/courtrooms"; call admin GET /api/courtrooms; check 200 '"id":1' '"id":2'
step "0.6 POST /api/courtrooms"; call admin POST /api/courtrooms '{"name":"Зал № 305","location":"Главный корпус, 3 этаж","capacity":30}'; check 201 '"active":true'
ROOM3=$(j "d['id']")
step "0.7 POST /api/courtrooms/$ROOM3/active (выключить; до этапа 6 зал остаётся неактивным)"; call admin POST /api/courtrooms/$ROOM3/active '{"active":false}'; check 200 '"active":false'
step "0.8 POST /api/departments"; call admin POST /api/departments '{"name":"Отдел по расследованию киберпреступлений","departmentType":"investigation"}'; check 201 '"name":"Отдел по расследованию киберпреступлений"'
dept() { # идентификатор подразделения из справочника по названию
  python3 -c 'import json,sys
d=json.load(open(sys.argv[1],encoding="utf-8"))
print(next(x["id"] for x in d["departments"] if x["name"]==sys.argv[2]))' "$DIR/dict.json" "$1"
}
account() { # логин фамилия имя роль подразделение [отчество] -> идентификатор сотрудника
  local middle=null; [ $# -ge 6 ] && middle="\"$6\""
  call admin POST /api/admin/accounts "{\"login\":\"$1\",\"password\":\"$PW\",\"lastName\":\"$2\",\"firstName\":\"$3\",\"middleName\":$middle,\"departmentId\":$(dept "$5"),\"roles\":[\"$4\"]}"
  j "d['id']"
}
step "0.9 POST /api/admin/accounts (следователь sorokin)"; SOROKIN=$(account sorokin Сорокин Андрей INVESTIGATOR "Следственное управление" Ильич); check 201 '"INVESTIGATOR"'
step "0.10 POST /api/admin/accounts (второй следователь morozov)"; MOROZOV=$(account morozov Морозов Денис INVESTIGATOR "Следственное управление"); check 201 '"INVESTIGATOR"'
step "0.11 POST /api/admin/accounts (руководитель прокуратуры belova)"; BELOVA=$(account belova Белова Марина PROSECUTOR_HEAD "Прокуратура города"); check 201 '"PROSECUTOR_HEAD"'
step "0.12 POST /api/admin/accounts (прокурор prohorova)"; PROHOROVA=$(account prohorova Прохорова Вера PROSECUTOR "Прокуратура города"); check 201 '"PROSECUTOR"'
step "0.13 POST /api/admin/accounts (судья lebedev)"; JUDGE=$(account lebedev Лебедев Пётр JUDGE "Судебный участок № 1"); check 201 '"JUDGE"'
step "0.14 POST /api/admin/accounts (второй судья lebedeva)"; JUDGE2=$(account lebedeva Лебедева Анна JUDGE "Судебный участок № 1"); check 201 '"JUDGE"'
step "0.15 POST /api/admin/accounts (секретарь суда gromova)"; GROMOVA=$(account gromova Громова Ольга COURT_CLERK "Судебный участок № 1"); check 201 '"COURT_CLERK"'
step "0.16 POST /api/admin/accounts (сотрудник хранения fedorov)"; FEDOROV=$(account fedorov Фёдоров Игорь EVIDENCE_OFFICER "Центр хранения доказательств"); check 201 '"EVIDENCE_OFFICER"'
IDS="$IDS
сотрудники: admin=1, sorokin=$SOROKIN, morozov=$MOROZOV, belova=$BELOVA, prohorova=$PROHOROVA, lebedev=$JUDGE, lebedeva=$JUDGE2, gromova=$GROMOVA, fedorov=$FEDOROV"
step "0.17 POST /api/admin/accounts (повтор логина)"; call admin POST /api/admin/accounts "{\"login\":\"sorokin\",\"password\":\"$PW\",\"lastName\":\"Сорокин\",\"firstName\":\"Андрей\",\"roles\":[\"INVESTIGATOR\"]}"; check 409 'уже занят'
step "0.18 POST /api/admin/accounts (пароль короче 6 символов)"; call admin POST /api/admin/accounts "{\"login\":\"weak\",\"password\":\"123\",\"lastName\":\"Иванов\",\"firstName\":\"Иван\",\"roles\":[\"INVESTIGATOR\"]}"; check 400 '"password"'
step "0.19 GET  /api/admin/accounts"; call admin GET "/api/admin/accounts?size=50"; check 200 '"totalElements":9'
step "0.20 GET  /api/employees?query=сорокин"; call admin GET "/api/employees?query=$(enc сорокин)"; check 200 'Сорокин Андрей Ильич'
step "0.21 GET  /api/employees/$SOROKIN"; call admin GET /api/employees/$SOROKIN; check 200 '"departmentName":"Следственное управление"'
step "0.22 GET  /api/employees?ids=$SOROKIN,$FEDOROV (запрошенные сотрудники — для названий в журнале)"; call admin GET "/api/employees?ids=$SOROKIN,$FEDOROV"; check 200 '"totalElements":2' '"login":"sorokin"' '"login":"fedorov"'
step "0.23 GET  /api/admin/accounts?query=$(enc фёдоров) (поиск до разбиения на страницы)"; call admin GET "/api/admin/accounts?query=$(enc фёдоров)&size=1"; check 200 '"totalElements":1' '"lastName":"Фёдоров"'

# ---------------------------------------------------------------- 1
header "1. Следователь sorokin: лица, дело, сроки, стадии"
step "1.1 POST /api/auth/login {sorokin}"; login sorokin $PW; check 200
step "1.2 POST /api/persons (подозреваемый)"; call sorokin POST /api/persons '{"lastName":"Смирнов","firstName":"Аркадий","middleName":"Петрович","birthDate":"1988-03-02","phone":"+7 911 100-10-10"}'; check 201 '"Смирнов"'
SUSPECT=$(j "d['id']")
step "1.3 POST /api/persons (потерпевшая)"; call sorokin POST /api/persons '{"lastName":"Кузнецова","firstName":"Ольга","middleName":"Викторовна","birthDate":"1975-11-20"}'; check 201 '"Кузнецова"'
VICTIM=$(j "d['id']")
step "1.4 POST /api/persons (свидетель)"; call sorokin POST /api/persons '{"lastName":"Тихонов","firstName":"Игорь","middleName":"Сергеевич","birthDate":"1990-05-14"}'; check 201 '"Тихонов"'
WITNESS=$(j "d['id']")
step "1.5 POST /api/persons (второй свидетель)"; call sorokin POST /api/persons '{"lastName":"Ершов","firstName":"Павел","middleName":"Дмитриевич","birthDate":"2000-01-15"}'; check 201 '"Ершов"'
WITNESS2=$(j "d['id']")
step "1.6 GET  /api/persons?query=Смирн"; call sorokin GET "/api/persons?query=$(enc Смирн)"; check 200 '"totalElements":1'
step "1.7 GET  /api/persons/$SUSPECT"; call sorokin GET /api/persons/$SUSPECT; check 200 '"fullName":"Смирнов Аркадий Петрович"'
step "1.8 POST /api/cases"; call sorokin POST /api/cases "{\"caseNumber\":\"P-$Y-0101\",\"registrationDate\":\"$TODAY\",\"articleCode\":\"158.1\",\"categoryCode\":\"THEFT\",\"investigationDeadline\":\"$(date -v+30d +%F)\",\"shortDescription\":\"Кража имущества из квартиры\"}"; check 201 '"statusCode":"registered"'
CASE=$(j "d['id']")
step "1.9 POST /api/cases/$CASE/persons (подозреваемый)"; call sorokin POST /api/cases/$CASE/persons "{\"personId\":$SUSPECT,\"proceduralRoleCode\":\"suspect\",\"note\":\"Задержан на месте происшествия\"}"; check 201 '"proceduralRoleCode":"suspect"'
step "1.10 POST /api/cases/$CASE/persons (потерпевшая)"; call sorokin POST /api/cases/$CASE/persons "{\"personId\":$VICTIM,\"proceduralRoleCode\":\"victim\"}"; check 201 '"proceduralRoleCode":"victim"'
step "1.11 POST /api/cases/$CASE/persons (свидетель)"; call sorokin POST /api/cases/$CASE/persons "{\"personId\":$WITNESS,\"proceduralRoleCode\":\"witness\"}"; check 201 '"proceduralRoleCode":"witness"'
step "1.12 POST /api/cases/$CASE/persons (второй свидетель)"; call sorokin POST /api/cases/$CASE/persons "{\"personId\":$WITNESS2,\"proceduralRoleCode\":\"witness\"}"; check 201 '"proceduralRoleCode":"witness"'
step "1.13 POST /api/cases/$CASE/persons (повторная связь)"; call sorokin POST /api/cases/$CASE/persons "{\"personId\":$WITNESS,\"proceduralRoleCode\":\"witness\"}"; check 409 'уже участвует'
step "1.14 POST /api/cases/$CASE/persons/$WITNESS2/unlink (роль свидетеля закрыта)"; call sorokin POST /api/cases/$CASE/persons/$WITNESS2/unlink "{\"proceduralRoleCode\":\"witness\",\"validTo\":\"$TODAY\"}"; check 200 "\"validTo\":\"$TODAY\""
step "1.15 GET  /api/cases/$CASE/persons (страница участников)"; call sorokin GET /api/cases/$CASE/persons; check 200 '"totalElements":4' '"proceduralRoleCode":"witness"' '"validTo":"'
step "1.15a GET /api/cases/$CASE/persons?page=1&size=3 (вторая страница вкладки)"; call sorokin GET "/api/cases/$CASE/persons?page=1&size=3"; check 200 '"page":1' '"size":3' '"totalElements":4' '"totalPages":2'
step "1.16 POST /api/cases/$CASE/deadlines (расследование)"; call sorokin POST /api/cases/$CASE/deadlines "{\"deadlineType\":\"investigation\",\"dueAt\":\"$(date -v+30d +%F)T09:00:00$TZ3\",\"description\":\"Срок предварительного расследования (ст. 162 УПК РФ)\"}"; check 201 '"status":"open"'
DEADLINE=$(j "d['id']")
step "1.17 POST /api/cases/$CASE/deadlines (судебное разбирательство)"; call sorokin POST /api/cases/$CASE/deadlines "{\"deadlineType\":\"court\",\"dueAt\":\"$(date -v+60d +%F)T09:00:00$TZ3\",\"description\":\"Срок судебного разбирательства\"}"; check 201 '"status":"open"'
DEADLINE2=$(j "d['id']")
step "1.18 POST /api/cases/$CASE/deadlines (экспертиза)"; call sorokin POST /api/cases/$CASE/deadlines "{\"deadlineType\":\"expertise\",\"dueAt\":\"$(date -v+20d +%F)T09:00:00$TZ3\",\"description\":\"Заключение баллистической экспертизы\"}"; check 201 '"status":"open"'
DEADLINE3=$(j "d['id']")
step "1.19 POST /api/deadlines/$DEADLINE2/complete"; call sorokin POST /api/deadlines/$DEADLINE2/complete; check 200 '"status":"completed"'
step "1.20 POST /api/deadlines/$DEADLINE3/cancel"; call sorokin POST /api/deadlines/$DEADLINE3/cancel; check 200 '"status":"cancelled"'
step "1.21 POST /api/deadlines/$DEADLINE2/cancel (срок уже закрыт)"; call sorokin POST /api/deadlines/$DEADLINE2/cancel; check 422 'Срок уже закрыт'
step "1.22 GET  /api/cases/$CASE/deadlines (страница сроков)"; call sorokin GET /api/cases/$CASE/deadlines; check 200 '"totalElements":3' '"status":"completed"' '"status":"cancelled"' '"status":"open"'
step "1.22a GET /api/cases/$CASE/deadlines?size=2 (страница короче списка)"; call sorokin GET "/api/cases/$CASE/deadlines?size=2"; check 200 '"page":0' '"size":2' '"totalElements":3' '"totalPages":2'
step "1.23 GET  /api/cases/$CASE (карточка дела: числа для ярлыков вкладок, без списков)"; call sorokin GET /api/cases/$CASE; check 200 '"counts":{"persons":4,"deadlines":3,"evidence":0,"hearings":0}' '"statusHistory"' '"prosecutorAssignment":null'
step "1.24 POST /api/cases/$CASE/status (перескок: registered -> hearing)"; call sorokin POST /api/cases/$CASE/status '{"statusCode":"hearing"}'; check 422 'registered -> hearing' 'Допустимый следующий статус: investigation'
step "1.25 POST /api/cases/$CASE/status (расследование)"; call sorokin POST /api/cases/$CASE/status '{"statusCode":"investigation"}'; check 200 '"statusCode":"investigation"'
step "1.26 POST /api/cases (повторный номер)"; call sorokin POST /api/cases "{\"caseNumber\":\"P-$Y-0101\",\"articleCode\":\"158.1\",\"categoryCode\":\"THEFT\"}"; check 409 'уже зарегистрировано'
step "1.27 POST /api/cases (пустой номер)"; call sorokin POST /api/cases '{"caseNumber":"","articleCode":"158.1","categoryCode":"THEFT"}'; check 400 '"caseNumber"'
step "1.28 GET  /api/cases?query=P-$Y-0101"; call sorokin GET "/api/cases?query=P-$Y-0101"; check 200 '"totalElements":1'
step "1.28a GET /api/cases?ids=$CASE (запрошенные дела — для названий в журнале)"; call sorokin GET "/api/cases?ids=$CASE"; check 200 '"totalElements":1' "\"caseNumber\":\"P-$Y-0101\""
step "1.29 GET  /api/persons/$SUSPECT/cases (до приговора; страница дел лица)"; call sorokin GET /api/persons/$SUSPECT/cases; check 200 '"totalElements":1' '"proceduralRole":"Подозреваемый"' '"courtOutcome":null'
step "1.29a GET /api/persons?ids=$SUSPECT,$VICTIM (запрошенные лица)"; call sorokin GET "/api/persons?ids=$SUSPECT,$VICTIM"; check 200 '"totalElements":2'
step "1.30 PATCH /api/cases/$CASE (уточнить описание)"; call sorokin PATCH /api/cases/$CASE "{\"articleCode\":\"158.1\",\"categoryCode\":\"THEFT\",\"investigationDeadline\":\"$(date -v+30d +%F)\",\"shortDescription\":\"Кража имущества из квартиры, ч. 2 (с причинением значительного ущерба)\"}"; check 200 'значительного ущерба'
step "1.31 POST /api/cases/$CASE/status (передача в суд)"; call sorokin POST /api/cases/$CASE/status '{"statusCode":"transferred_to_court"}'; check 200 '"statusCode":"transferred_to_court"'
step "1.32 GET  /api/cases/$CASE/history"; call sorokin GET /api/cases/$CASE/history; check 200 '"newStatusCode":"transferred_to_court"'
step "1.33 GET  /api/cases/$CASE/evidence (пока пусто)"; call sorokin GET /api/cases/$CASE/evidence; check 200 '"content":[]' '"totalElements":0'

# ---------------------------------------------------------------- 2
header "2. Прокурорский руководитель belova: профиль и назначение прокурора"
step "2.1 POST /api/auth/login {prohorova}"; login prohorova $PW; check 200
step "2.2 GET  /api/cases/$CASE/prosecutor-candidates (прокурором — отказ)"; call prohorova GET /api/cases/$CASE/prosecutor-candidates; check 403 '"FORBIDDEN"'
step "2.3 POST /api/auth/login {belova}"; login belova $PW; check 200
step "2.4 GET  /api/prosecutors (профилей ещё нет; ответ — страница)"; call belova GET /api/prosecutors; check 200 '"content":[]' '"totalElements":0'
step "2.4a GET  /api/employees?role=PROSECUTOR (справочник отбирает сервер)"; call belova GET "/api/employees?role=PROSECUTOR"; check 200 '"totalElements":1' '"login":"prohorova"'
step "2.5 PUT  /api/prosecutors/$SOROKIN/profile (следователю — отказ)"; call belova PUT /api/prosecutors/$SOROKIN/profile '{"maxActiveCases":10,"available":true,"categoryCodes":[]}'; check 400 'ролью PROSECUTOR'
step "2.6 PUT  /api/prosecutors/$PROHOROVA/profile"; call belova PUT /api/prosecutors/$PROHOROVA/profile '{"maxActiveCases":10,"available":true,"specializationNote":"Дела о хищениях и мошенничестве","categoryCodes":["THEFT","FRAUD"]}'; check 200 '"maxActiveCases":10' '"THEFT"'
step "2.7 GET  /api/prosecutors (страница профилей)"; call belova GET "/api/prosecutors?size=1"; check 200 '"page":0' '"size":1' '"totalElements":1' '"totalPages":1' 'Прохорова Вера'
step "2.7a GET  /api/prosecutors?query=$(enc прохор) (поиск до разбиения на страницы)"; call belova GET "/api/prosecutors?query=$(enc прохор)&size=1"; check 200 '"totalElements":1' 'Прохорова Вера'
step "2.8 GET  /api/prosecutors/$PROHOROVA"; call belova GET /api/prosecutors/$PROHOROVA; check 200 '"available":true' '"categories"'
step "2.9 GET  /api/cases/$CASE/prosecutor-candidates"; call belova GET /api/cases/$CASE/prosecutor-candidates; check 200 '"recommended"' '"specializationMatch":true'
step "2.10 POST /api/cases/$CASE/prosecutor (не первый кандидат и без причины)"; call belova POST /api/cases/$CASE/prosecutor "{\"prosecutorId\":$JUDGE}"; check 400 'укажите причину'
step "2.11 POST /api/cases/$CASE/prosecutor (назначение рекомендованного)"; call belova POST /api/cases/$CASE/prosecutor "{\"prosecutorId\":$PROHOROVA}"; check 201 "\"prosecutorId\":$PROHOROVA"
step "2.12 GET  /api/cases/$CASE/prosecutor/history"; call belova GET /api/cases/$CASE/prosecutor/history; check 200 'Прохорова Вера' 'Белова Марина'

# ---------------------------------------------------------------- 3
header "3. Доказательства: регистрация, файл, допуск, передача, утеря"
step "3.1 POST /api/auth/login {sorokin}"; login sorokin $PW; check 200
step "3.2 POST /api/evidences (следователь регистрирует протокол)"; call sorokin POST /api/evidences "{\"caseId\":$CASE,\"evidenceTypeCode\":\"document\",\"description\":\"Протокол осмотра места происшествия\",\"location\":\"Сейф № 3, каб. 12\",\"storageExpiresAt\":\"$(date -v+180d +%F)\"}"; check 201 '"admissibilityStatus":"under_review"' "\"currentCustodianId\":$SOROKIN"
EVID=$(j "d['id']")
step "3.3 POST /api/evidences/$EVID/files (скан-копия)"; upload sorokin /api/evidences/$EVID/files "$DIR/scan.pdf"; check 201 '"originalName":"scan.pdf"'
FILE=$(j "[f['id'] for f in d['files']][-1]")
step "3.4 GET  /api/evidences/files/$FILE (скачать файл)"; download sorokin /api/evidences/files/$FILE; check 200 '"httpCode":200'
step "3.5 POST /api/evidences/$EVID/admissibility (пустое основание)"; call sorokin POST /api/evidences/$EVID/admissibility '{"status":"admitted","reason":"  "}'; check 400 '"reason"'
step "3.6 POST /api/evidences/$EVID/admissibility (недопустимый статус)"; call sorokin POST /api/evidences/$EVID/admissibility '{"status":"under_review","reason":"вернуть"}'; check 400 'admitted или excluded'
step "3.7 POST /api/evidences/$EVID/admissibility (допущено с основанием)"; call sorokin POST /api/evidences/$EVID/admissibility '{"status":"admitted","reason":"Получен в порядке ст. 164, 177 УПК РФ, нарушений не выявлено"}'; check 200 '"admissibilityStatus":"admitted"' 'ст. 164'
step "3.8 POST /api/evidences/$EVID/transfers (следователь -> сотрудник хранения)"; call sorokin POST /api/evidences/$EVID/transfers "{\"toEmployeeId\":$FEDOROV,\"toLocation\":\"Комната хранения № 2, стеллаж 4\",\"note\":\"Передан на ответственное хранение\"}"; check 200 "\"currentCustodianId\":$FEDOROV" 'Комната хранения № 2, стеллаж 4'
step "3.9 POST /api/evidences/$EVID/transfers (прежним держателем — конфликт)"; call sorokin POST /api/evidences/$EVID/transfers "{\"toEmployeeId\":$FEDOROV,\"toLocation\":\"Комната хранения № 2\"}"; check 409 'только текущий держатель'
step "3.10 GET  /api/evidences/$EVID (карточка с цепочкой владения)"; call sorokin GET /api/evidences/$EVID; check 200 '"transfers"' 'Фёдоров Игорь'
step "3.11 GET  /api/evidences/$EVID/history (действия следователя с доказательством)"; call sorokin GET /api/evidences/$EVID/history; check 200 '"entityName":"evidences"' '"INSERT"'
step "3.12 GET  /api/cases/$CASE/evidence (страница доказательств)"; call sorokin GET /api/cases/$CASE/evidence; check 200 '"totalElements":1' '"evidenceTypeName"' '"fileCount":1'
step "3.13 POST /api/auth/login {fedorov}"; login fedorov $PW; check 200
step "3.14 POST /api/evidences (сотрудник хранения регистрирует вещество)"; call fedorov POST /api/evidences "{\"caseId\":$CASE,\"evidenceTypeCode\":\"physical\",\"description\":\"Нож складной, изъят при осмотре места происшествия\",\"location\":\"Комната хранения № 2, стеллаж 4, ящик 7\",\"storageExpiresAt\":\"$(date -v+365d +%F)\"}"; check 201 '"registeredByName":"Фёдоров Игорь"' "\"currentCustodianId\":$FEDOROV"
step "3.15 POST /api/evidences/$EVID/loss (утеря при хранении)"; call fedorov POST /api/evidences/$EVID/loss '{"note":"Нарушена упаковка при перевозке, ведётся служебная проверка"}'; check 200 '"lost":true'
step "3.16 POST /api/evidences/$EVID/transfers (утерянное не передаётся)"; call fedorov POST /api/evidences/$EVID/transfers "{\"toEmployeeId\":$SOROKIN,\"toLocation\":\"Сейф № 1\"}"; check 422 'Утерянное доказательство передать нельзя'
step "3.17 POST /api/evidences/$EVID/loss (повторно)"; call fedorov POST /api/evidences/$EVID/loss '{"note":"Повторно"}'; check 422 'Утеря уже зарегистрирована'
step "3.18 GET  /api/alerts?unread=true (держателю пришло уведомление)"; call fedorov GET "/api/alerts?unread=true"; check 200 'Зарегистрирована утеря доказательства' '"totalElements":1'
ALERT=$(j "d['content'][0]['id']")
step "3.19 PATCH /api/alerts/$ALERT/read"; call fedorov PATCH /api/alerts/$ALERT/read; check 204
step "3.20 GET  /api/alerts?unread=true (после прочтения)"; call fedorov GET "/api/alerts?unread=true"; check 200 '"totalElements":0'
step "3.20a GET  /api/alerts/unread-count (счётчик непрочитанных напоминаний)"; call fedorov GET /api/alerts/unread-count; check 200 '"count":0'
step "3.21 POST /api/auth/login {morozov}"; login morozov $PW; check 200
step "3.22 POST /api/evidences (чужое дело — отказ)"; call morozov POST /api/evidences "{\"caseId\":$CASE,\"evidenceTypeCode\":\"photo\",\"description\":\"Фотографии\",\"location\":\"Сейф 1\"}"; check 403 'Менять доказательства этого дела'
step "3.23 GET  /api/evidences/$EVID (чужое дело — отказ)"; call morozov GET /api/evidences/$EVID; check 403 'Нет доступа к делу'
step "3.24 GET  /api/persons/$SUSPECT/cases (чужое дело скрыто)"; call morozov GET /api/persons/$SUSPECT/cases; check 200 '"content":[]' '"totalElements":0'

# ---------------------------------------------------------------- 4
header "4. Заседания: планирование, конфликты, явка, перенос, отмена, итог"
step "4.1 POST /api/auth/login {sorokin}"; login sorokin $PW; check 200
step "4.2 POST /api/hearings (следователем — отказ)"; call sorokin POST /api/hearings "{\"caseId\":$CASE,\"judgeId\":$JUDGE,\"courtroomId\":1,\"startsAt\":\"${D1}T13:00:00$TZ3\",\"endsAt\":\"${D1}T14:00:00$TZ3\"}"; check 403 '"FORBIDDEN"'
step "4.3 POST /api/auth/login {gromova}"; login gromova $PW; check 200
step "4.4 POST /api/hearings (судьёй указан не судья)"; call gromova POST /api/hearings "{\"caseId\":$CASE,\"judgeId\":$SOROKIN,\"courtroomId\":1,\"startsAt\":\"${D1}T13:00:00$TZ3\",\"endsAt\":\"${D1}T14:00:00$TZ3\"}"; check 400 'ролью JUDGE'
step "4.5 POST /api/hearings (на прошедшее время)"; call gromova POST /api/hearings "{\"caseId\":$CASE,\"judgeId\":$JUDGE,\"courtroomId\":1,\"startsAt\":\"$(date -v-1d +%F)T13:00:00$TZ3\",\"endsAt\":\"$(date -v-1d +%F)T14:00:00$TZ3\"}"; check 422 'на будущее время'
step "4.6 POST /api/hearings (окончание раньше начала)"; call gromova POST /api/hearings "{\"caseId\":$CASE,\"judgeId\":$JUDGE,\"courtroomId\":1,\"startsAt\":\"${D1}T14:00:00$TZ3\",\"endsAt\":\"${D1}T13:00:00$TZ3\"}"; check 400 'позже начала'
step "4.7 POST /api/hearings (зал не активен)"; call gromova POST /api/hearings "{\"caseId\":$CASE,\"judgeId\":$JUDGE,\"courtroomId\":$ROOM3,\"startsAt\":\"${D1}T13:00:00$TZ3\",\"endsAt\":\"${D1}T14:00:00$TZ3\"}"; check 400 'Зал не активен'
step "4.8 POST /api/hearings (планирование)"; call gromova POST /api/hearings "{\"caseId\":$CASE,\"judgeId\":$JUDGE,\"courtroomId\":1,\"startsAt\":\"${D1}T13:00:00$TZ3\",\"endsAt\":\"${D1}T14:00:00$TZ3\"}"; check 201 '"status":"scheduled"' '"courtroomName":"Зал № 101"'
HEARING=$(j "d['id']")
step "4.9 (участники скопированы из дела функцией fn_plan_hearing: трое с действующими ролями)"; echo "{\"n\":$(j "len(d['participants'])"),\"caseId\":$(j "d['caseId']")}" > "$DIR/out.json"; check 201 '"n":3' "\"caseId\":$CASE"
step "4.10 POST /api/hearings (второе заседание: другой судья, зал 204)"; call gromova POST /api/hearings "{\"caseId\":$CASE,\"judgeId\":$JUDGE2,\"courtroomId\":2,\"startsAt\":\"${D1}T15:00:00$TZ3\",\"endsAt\":\"${D1}T16:00:00$TZ3\"}"; check 201 "\"judgeId\":$JUDGE2"
HEARING2=$(j "d['id']")
step "4.11 POST /api/hearings (судья занят в это время)"; call gromova POST /api/hearings "{\"caseId\":$CASE,\"judgeId\":$JUDGE2,\"courtroomId\":1,\"startsAt\":\"${D1}T15:30:00$TZ3\",\"endsAt\":\"${D1}T16:30:00$TZ3\"}"; check 422 'Судья уже занят в указанное время'
step "4.12 POST /api/hearings (зал занят в это время)"; call gromova POST /api/hearings "{\"caseId\":$CASE,\"judgeId\":$JUDGE,\"courtroomId\":2,\"startsAt\":\"${D1}T15:30:00$TZ3\",\"endsAt\":\"${D1}T16:30:00$TZ3\"}"; check 422 'Зал уже занят в указанное время'
step "4.13 PUT  /api/hearings/$HEARING/attendance/$SUSPECT (явка подтверждена)"; call gromova PUT /api/hearings/$HEARING/attendance/$SUSPECT '{"status":"confirmed"}'; check 200 '"attendanceStatus":"confirmed"'
step "4.14 PUT  /api/hearings/$HEARING/attendance/$WITNESS (явка отклонена)"; call gromova PUT /api/hearings/$HEARING/attendance/$WITNESS '{"status":"declined"}'; check 200 '"attendanceStatus":"declined"'
step "4.15 PUT  /api/hearings/$HEARING/attendance/$WITNESS (недопустимый статус)"; call gromova PUT /api/hearings/$HEARING/attendance/$WITNESS '{"status":"maybe"}'; check 400 'confirmed, declined, present или absent'
step "4.16 POST /api/hearings/$HEARING/reschedule (перенос)"; call gromova POST /api/hearings/$HEARING/reschedule "{\"startsAt\":\"${D2}T13:00:00$TZ3\",\"endsAt\":\"${D2}T14:00:00$TZ3\",\"reason\":\"Судья занят в другом процессе\"}"; check 200 '"status":"postponed"' "\"startsAt\":\"${D2}T10:00:00Z\""
step "4.17 GET  /api/hearings/$HEARING"; call gromova GET /api/hearings/$HEARING; check 200 '"status":"postponed"' '"resultSummary":null'
step "4.18 GET  /api/hearings?from=…&to=… (календарь)"; call gromova GET "/api/hearings?from=${TODAY}T00:00:00Z&to=$(date -v+30d +%F)T00:00:00Z"; check 200 '"totalElements":2'
step "4.19 GET  /api/cases/$CASE/hearings (страница заседаний)"; call gromova GET /api/cases/$CASE/hearings; check 200 '"totalElements":2' "\"caseNumber\":\"P-$Y-0101\""
step "4.19a GET /api/cases/$CASE/hearings?size=1 (вторая страница вкладки)"; call gromova GET "/api/cases/$CASE/hearings?page=1&size=1"; check 200 '"page":1' '"totalElements":2' '"totalPages":2'
step "4.20 POST /api/hearings/$HEARING2/cancel"; call gromova POST /api/hearings/$HEARING2/cancel '{"reason":"Отменено по распоряжению председателя суда"}'; check 200 '"status":"cancelled"'
step "4.21 POST /api/hearings (то же время и зал после отмены — слот свободен)"; call gromova POST /api/hearings "{\"caseId\":$CASE,\"judgeId\":$JUDGE2,\"courtroomId\":2,\"startsAt\":\"${D1}T15:00:00$TZ3\",\"endsAt\":\"${D1}T16:00:00$TZ3\"}"; check 201 '"status":"scheduled"'
HEARING3=$(j "d['id']")
# Уведомление в реальном времени: поток SSE второго судьи открыт, когда секретарь отменяет её заседание
step "4.22 POST /api/auth/login {lebedeva}"; login lebedeva $PW; check 200
rm -f "$DIR/sse.txt"
curl -s -N -m 8 -b "$DIR/cj.lebedeva" -H 'Accept: text/event-stream' -o "$DIR/sse.txt" "$BASE/api/notifications/stream" &
SSEPID=$!
sleep 1
step "4.23 POST /api/hearings/$HEARING3/cancel (при открытом потоке SSE)"; call gromova POST /api/hearings/$HEARING3/cancel '{"reason":"Отменено: судья уходит в отпуск"}'; check 200 '"status":"cancelled"'
wait $SSEPID 2>/dev/null
step "4.24 GET  /api/notifications/stream (в поток пришёл сигнал)"; cp "$DIR/sse.txt" "$DIR/out.json"; CODE=200; check 200 'event:notification'
SSEID=$(sed -n 's/^data://p' "$DIR/sse.txt" | tail -1)
step "4.25 GET  /api/notifications?unread=true (что за сигнал: id $SSEID)"; call lebedeva GET "/api/notifications?unread=true"; check 200 "\"id\":$SSEID" 'HEARING_CANCELLED' 'отменено'
step "4.26 POST /api/auth/login {lebedev}"; login lebedev $PW; check 200
step "4.27 GET  /api/notifications/unread-count"; call lebedev GET /api/notifications/unread-count; check 200 '"count":2'
step "4.28 GET  /api/notifications?unread=true"; call lebedev GET "/api/notifications?unread=true"; check 200 'HEARING_CREATED' 'HEARING_RESCHEDULED' '"totalElements":2'
NOTE=$(j "[n['id'] for n in d['content'] if n['eventType']=='HEARING_RESCHEDULED'][0]")
step "4.29 PATCH /api/notifications/$NOTE/read"; call lebedev PATCH /api/notifications/$NOTE/read; check 204
step "4.30 GET  /api/notifications/unread-count (после прочтения)"; call lebedev GET /api/notifications/unread-count; check 200 '"count":1'
step "4.31 POST /api/hearings/$HEARING/result (итог заседания)"; call lebedev POST /api/hearings/$HEARING/result '{"summary":"Заседание проведено. Исследованы доказательства, заслушаны стороны."}'; check 200 '"status":"completed"' 'Заседание проведено'
step "4.32 POST /api/hearings/$HEARING/result (повторно)"; call lebedev POST /api/hearings/$HEARING/result '{"summary":"Ещё раз"}'; check 422 'completed -> completed'
step "4.33 POST /api/hearings/$HEARING/documents (протокол заседания)"; upload lebedev /api/hearings/$HEARING/documents "$DIR/scan.pdf"; check 201 '"originalName":"scan.pdf"'
DOC=$(j "[x['id'] for x in d['documents']][-1]")
step "4.34 GET  /api/hearings/documents/$DOC (скачать документ)"; download lebedev /api/hearings/documents/$DOC; check 200 '"httpCode":200'
step "4.35 GET  /api/cases/$CASE (дело перешло в статус hearing; ярлыки вкладок считают записи)"; call lebedev GET /api/cases/$CASE; check 200 '"statusCode":"hearing"' '"prosecutorAssignment"' '"counts":{"persons":4,"deadlines":3,"evidence":2,"hearings":3}'

# ---------------------------------------------------------------- 5
header "5. Приговор и архив"
step "5.1 POST /api/auth/login {gromova}"; login gromova $PW; check 200
step "5.2 POST /api/cases/$CASE/verdict (секретарём — отказ)"; upload gromova "/api/cases/$CASE/verdict" "$DIR/scan.pdf" "{\"verdictDate\":\"$TODAY\",\"outcome\":\"acquittal\",\"summary\":\"Оправдан за отсутствием состава преступления\"}"; check 403 '"FORBIDDEN"'
step "5.3 POST /api/auth/login {lebedev}"; login lebedev $PW; check 200
step "5.4 POST /api/cases/$CASE/verdict (обвинительный без наказания)"; upload lebedev "/api/cases/$CASE/verdict" "$DIR/scan.pdf" "{\"verdictDate\":\"$TODAY\",\"outcome\":\"conviction\",\"summary\":\"Виновен\"}"; check 400 'укажите наказание'
step "5.5 POST /api/cases/$CASE/verdict (приговор с документом)"; upload lebedev "/api/cases/$CASE/verdict" "$DIR/scan.pdf" "{\"verdictDate\":\"$TODAY\",\"outcome\":\"conviction\",\"summary\":\"Признан виновным в совершении преступления, предусмотренного п. «в» ч. 2 ст. 158 УК РФ\",\"penaltyDescription\":\"Лишение свободы сроком 2 года с отбыванием в колонии-поселении\",\"imprisonmentMonths\":24,\"effectiveDate\":\"$(date -v+10d +%F)\"}"; check 201 '"outcome":"conviction"' '"final":true' '"documentAttached":true' "\"judgeName\":\"Лебедев Пётр\""
step "5.6 GET  /api/cases/$CASE/archive (архивная запись создана функцией fn_record_verdict)"; call lebedev GET /api/cases/$CASE/archive; check 200 "ARC-$Y-000001" 'Лебедев Пётр'
step "5.7 GET  /api/cases/$CASE/verdict"; call lebedev GET /api/cases/$CASE/verdict; check 200 '"imprisonmentMonths":24' 'колонии-поселении'
step "5.8 GET  /api/cases/$CASE (статус archived)"; call lebedev GET /api/cases/$CASE; check 200 '"statusCode":"archived"'
step "5.9 GET  /api/cases/$CASE/history (вся цепочка статусов)"; call lebedev GET /api/cases/$CASE/history; check 200 '"newStatusCode":"hearing"' '"newStatusCode":"completed"' '"newStatusCode":"archived"'
step "5.10 POST /api/cases/$CASE/verdict (повторно)"; upload lebedev "/api/cases/$CASE/verdict" "$DIR/scan.pdf" "{\"verdictDate\":\"$TODAY\",\"outcome\":\"acquittal\",\"summary\":\"Повторно\"}"; check 422 'статус hearing'
step "5.11 GET  /api/persons/$SUSPECT/cases (FR-23: статус лица не изменился)"; call lebedev GET /api/persons/$SUSPECT/cases; check 200 '"proceduralRoleCode":"suspect"' '"courtOutcome":"conviction"'
step "5.12 GET  /api/archive?year=$Y"; call lebedev GET "/api/archive?year=$Y"; check 200 "ARC-$Y-000001"
step "5.13 GET  /api/archive?outcome=conviction&minMonths=12 (ответ — страница)"; call lebedev GET "/api/archive?outcome=conviction&minMonths=12"; check 200 '"totalElements":1' "\"caseNumber\":\"P-$Y-0101\""
step "5.14 GET  /api/archive?outcome=conviction&maxMonths=12 (срок больше — пусто)"; call lebedev GET "/api/archive?outcome=conviction&maxMonths=12"; check 200 '"content":[]' '"totalElements":0'
step "5.15 GET  /api/archive?minMonths=120&maxMonths=12"; call lebedev GET "/api/archive?minMonths=120&maxMonths=12"; check 400 'больше максимального'
step "5.16 GET  /api/archive?outcome=acquittal"; call lebedev GET "/api/archive?outcome=acquittal"; check 200 '"content":[]'
step "5.16a GET  /api/cases?statusCode=transferred_to_court,hearing,archived&query=P-$Y-0101 (несколько статусов в фильтре)"; call lebedev GET "/api/cases?statusCode=transferred_to_court,hearing,archived&query=P-$Y-0101"; check 200 '"totalElements":1' '"statusCode":"archived"'
step "5.17 GET  /api/statistics?from=$Y-01-01&to=$Y-12-31"; call lebedev GET "/api/statistics?from=$Y-01-01&to=$Y-12-31"; check 200 '"totalCases":1' '"convictions":1' '"averageImprisonmentMonths":24.0'
step "5.18 POST /api/auth/login {gromova}"; login gromova $PW; check 200
step "5.19 POST /api/cases/$CASE/status (в архив вручную — нельзя)"; call gromova POST /api/cases/$CASE/status '{"statusCode":"archived"}'; check 422 'вместе с регистрацией итогового приговора'
step "5.20 POST /api/auth/login {admin}"; login admin admin; check 200
step "5.21 POST /api/cases/$CASE/status (завершить вручную — нельзя)"; call admin POST /api/cases/$CASE/status '{"statusCode":"completed"}'; check 422 'Дело завершается регистрацией итогового приговора'

# ---------------------------------------------------------------- 6
header "6. Доступ по ролям, аудит, блокировка, сессия"
step "6.1 POST /api/auth/login {morozov}"; login morozov $PW; check 200
step "6.2 GET  /api/cases/$CASE (чужой следователь — отказ)"; call morozov GET /api/cases/$CASE; check 403 'Нет доступа к делу'
step "6.3 GET  /api/cases?size=200 (в реестре чужих дел нет)"; call morozov GET "/api/cases?size=200"; check 200 '"totalElements":0'
step "6.3a GET  /api/cases?ids=$CASE (чужое дело не открывается и по идентификатору)"; call morozov GET "/api/cases?ids=$CASE"; check 200 '"content":[]' '"totalElements":0'
step "6.3b GET  /api/archive (поиск по архиву видит только свои дела)"; call morozov GET "/api/archive"; check 200 '"content":[]' '"totalElements":0'
step "6.4 POST /api/auth/login {prohorova}"; login prohorova $PW; check 200
step "6.5 GET  /api/cases/$CASE (назначенный прокурор читает дело)"; call prohorova GET /api/cases/$CASE; check 200 '"statusCode":"archived"'
step "6.6 GET  /api/cases/$CASE/prosecutor/history"; call prohorova GET /api/cases/$CASE/prosecutor/history; check 200 'Прохорова Вера'
step "6.7 POST /api/auth/login {sorokin}"; login sorokin $PW; check 200
step "6.8 GET  /api/audit?size=5 (следователь видит свои действия)"; call sorokin GET "/api/audit?size=5"; check 200 '"employeeName":"Сорокин Андрей Ильич"'
step "6.9 GET  /api/audit?employeeId=1 (чужие действия — отказ)"; call sorokin GET "/api/audit?employeeId=1"; check 403 'собственных действий'
step "6.10 GET  /api/audit/object?entityName=criminal_cases&entityId=$CASE (история объекта)"; call sorokin GET "/api/audit/object?entityName=criminal_cases&entityId=$CASE"; check 200 '"actionCode"'
step "6.11 POST /api/auth/login {admin}"; login admin admin; check 200
step "6.12 PUT  /api/admin/accounts/1/roles (собственные роли — нельзя)"; call admin PUT /api/admin/accounts/1/roles '{"roles":["ADMIN","JUDGE"]}'; check 422 'собственной учётной записи'
step "6.13 POST /api/admin/accounts/1/block (самого себя — нельзя)"; call admin POST /api/admin/accounts/1/block '{"blocked":true}'; check 422 'заблокировать собственную'
step "6.14 POST /api/courtrooms/$ROOM3/active (снова включить зал)"; call admin POST /api/courtrooms/$ROOM3/active '{"active":true}'; check 200 '"active":true'
step "6.15 GET  /api/audit?size=200 (администратор видит весь журнал)"; call admin GET "/api/audit?size=200"; check 200 '"employeeName":"Сорокин' '"employeeName":"Громова' '"employeeName":"Лебедев' '"employeeName":"Фёдоров'
step "6.16 PUT  /api/admin/accounts/$MOROZOV/roles (добавлена роль сотрудника хранения)"; call admin PUT /api/admin/accounts/$MOROZOV/roles '{"roles":["INVESTIGATOR","EVIDENCE_OFFICER"]}'; check 200 '"EVIDENCE_OFFICER"'
step "6.17 GET  /api/cases/$CASE (та же сессия: новая роль действует сразу)"; call morozov GET /api/cases/$CASE; check 200 '"statusCode":"archived"'
step "6.18 POST /api/admin/accounts/$MOROZOV/block"; call admin POST /api/admin/accounts/$MOROZOV/block '{"blocked":true}'; check 200 '"active":false'
step "6.18a GET  /api/employees?ids=$MOROZOV (заблокированный не попадает в справочник для форм)"; call admin GET "/api/employees?ids=$MOROZOV"; check 200 '"content":[]' '"totalElements":0'
step "6.18b GET  /api/admin/accounts?ids=$MOROZOV (а среди учётных записей находится)"; call admin GET "/api/admin/accounts?ids=$MOROZOV"; check 200 '"totalElements":1' '"active":false'
step "6.19 GET  /api/cases (заблокированный: сессия больше не действует)"; call morozov GET /api/cases; check 401 '"UNAUTHENTICATED"'
step "6.20 POST /api/auth/login (заблокированный)"; login morozov $PW; check 401
step "6.21 GET  /api/cases (без входа)"; anon GET /api/cases; check 401 'Требуется вход в систему'
step "6.22 POST /api/cases (без CSRF-токена)"; anon POST /api/cases "{\"caseNumber\":\"X\",\"articleCode\":\"158.1\",\"categoryCode\":\"THEFT\"}"; check 403 'Недостаточно полномочий'
step "6.23 POST /api/auth/login {sorokin}"; login sorokin $PW; check 200
step "6.24 POST /api/auth/password (смена пароля)"; call sorokin POST /api/auth/password '{"newPassword":"newpass1"}'; check 200
step "6.25 POST /api/auth/login (прежний пароль)"; login sorokin $PW; check 401
step "6.26 POST /api/auth/login (новый пароль)"; login sorokin newpass1; check 200
step "6.27 POST /api/auth/logout"; call sorokin POST /api/auth/logout; check 200
step "6.28 GET  /api/auth/me (после выхода)"; call sorokin GET /api/auth/me; check 401
step "6.29 POST /api/auth/login {admin}"; login admin admin; check 200
step "6.30 GET  /api/cases/999999 (нет такого дела)"; call admin GET /api/cases/999999; check 404 'Дело не найдено'
step "6.31 GET  /api/unknown (адрес не найден)"; call admin GET /api/unknown; check 404 'Адрес не найден'
step "6.32 DELETE /api/cases/$CASE (метод не поддерживается)"; call admin DELETE /api/cases/$CASE; check 405 'Метод DELETE не поддерживается'

IDS="$IDS
лица: подозреваемый=$SUSPECT, потерпевшая=$VICTIM, свидетель=$WITNESS, свидетель (роль закрыта)=$WITNESS2
дело: id=$CASE, номер P-$Y-0101; сроки: расследование=$DEADLINE, суд=$DEADLINE2 (исполнен), экспертиза=$DEADLINE3 (отменён)
доказательства: протокол=$EVID (файл $FILE, утерян), нож=$((EVID+1))
заседания: lebedev/зал 101=$HEARING (проведено), отменённые=$HEARING2, $HEARING3; документ заседания=$DOC
приговор и архивная запись ARC-$Y-000001; зал № 305=$ROOM3
вход: все сотрудники с паролем demo123, кроме sorokin (newpass1); morozov заблокирован"
echo
echo "ИТОГО: успешно $OK, ошибок $BAD (проверок $TOTAL)"
echo "$IDS"
echo "Файлы запросов: $DIR"
[ "$BAD" = 0 ]
