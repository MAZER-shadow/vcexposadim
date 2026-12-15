# PostgreSQL без пакета contrib — как на сервере helios.
#
# Из официального образа удаляются все расширения, кроме встроенного plpgsql,
# вместе с их библиотеками. В таком образе CREATE EXTENSION btree_gist отвечает
# той же ошибкой, что и на helios: extension "btree_gist" is not available.
#
# Сборка и прогон тестов на этом образе (Docker запущен, переменные Testcontainers
# заданы так же, как для обычной сборки):
#   docker build -t pg-no-contrib -f docker/pg-no-contrib.Dockerfile docker
#   TEST_DB_IMAGE=pg-no-contrib ./gradlew cleanTest test
# cleanTest обязателен: переменная окружения — не вход задачи test, и после
# предыдущего прогона Gradle сочтёт тесты актуальными.
FROM postgres:16-alpine

USER root
RUN cd /usr/local/share/postgresql/extension \
 && for f in *.control; do n=${f%.control}; [ "$n" = plpgsql ] && continue; \
        rm -f "$n".control "$n"--*.sql "/usr/local/lib/postgresql/$n.so"; done
