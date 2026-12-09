# Список задач на Java и PostgreSQL

За основу взято приложение списка задач на Java. Оно хранит данные в PostgreSQL и предоставляет HTTP API для создания и чтения задач. У каждой задачи есть числовой `id` и название `title`.

## Запуск

```console
docker compose up -d --build --wait
docker compose ps
```

API доступен по адресу `http://localhost:8080/tasks`. Если первый запрос получит ошибку соединения, повторите его через несколько секунд, когда HTTP-сервер приложения начнёт принимать запросы на порту `8080`.

## Логи

```console
docker compose logs -f app
docker compose logs --tail=50 app db
```

Первая команда показывает логи приложения в реальном времени. Вторая выводит до 50 последних строк для каждого сервиса. В `stderr` приложение пишет сообщение о запуске и результаты запросов, обработанных API. В запись о запросе попадают только метод, путь и HTTP-статус, например `GET /tasks -> 200`. При сбое базы данных приложение также выводит стек исключения.

## Проверка API

| Запрос | Результат |
|---|---|
| `POST /tasks` с JSON `{"title":"Test task"}` | `201 Created` и объект с полями `id` и `title` |
| `GET /tasks` | `200 OK` и массив задач, отсортированный по `id`. Пустой список возвращается как `[]` |

**CMD на Windows**

```console
curl -i -X POST http://localhost:8080/tasks -H "Content-Type: application/json" -d "{\"title\": \"Test task\"}"
```

**Linux и macOS**

```bash
curl -i -H 'Content-Type: application/json' --data-binary '{"title":"Test task"}' http://localhost:8080/tasks
curl -i http://localhost:8080/tasks
```

## Контейнеризация

- **Сборка образа.** В первой стадии `Dockerfile` Maven под Java получает только `pom.xml` и скачивает зависимости и плагины командой `mvn -B dependency:go-offline`. После копирования `src/` команда `mvn -B package -o` собирает JAR в офлайн-режиме Maven. Правка исходника затрагивает слои начиная с `COPY src ./src`, поэтому шаг загрузки зависимостей может использовать кэш.
- **Образ для запуска.** В образ с Java JRE через `COPY --from=build` переносится только `tasks.jar` со всеми необходимыми библиотеками. Контейнер запускает его командой `java -jar tasks.jar`. Файл `.dockerignore` исключает из контекста сборки `.git`, настройки IDE, `target/`, ZIP-архивы и файлы `.env`.
- **Сервисы и сеть.** Compose собирает сервис `app` из `Dockerfile` и запускает сервис `db` из официального образа `postgres:17-bookworm`. Приложение обращается к `db:5432` по внутренней сети Compose. На хост публикуется порт приложения `8080`.
- **Первый старт.** На пустом томе образ PostgreSQL создаёт базу и пользователя по переменным `POSTGRES_*`. Compose ждёт, пока проверка `pg_isready` подтвердит готовность PostgreSQL по TCP. После этого приложение запускается и выполняет `CREATE TABLE IF NOT EXISTS tasks` перед открытием HTTP-порта.
- **Хранение данных.** Именованный том `pgdata` подключён к `/var/lib/postgresql/data`. Команда `docker compose down` удаляет контейнеры, а данные в томе сохраняются для следующего запуска того же проекта Compose.

## Переменные окружения

В `compose.yaml` сервис `app` получает параметры подключения через окружение.

| Переменная | Учебное значение | Назначение |
|---|---|---|
| `DB_HOST` | `db` | Имя сервиса PostgreSQL в сети Compose |
| `DB_PORT` | `5432` | Порт PostgreSQL внутри сети Compose |
| `DB_NAME` | `tasks` | Имя базы, совпадает с `POSTGRES_DB` |
| `DB_USER` | `tasks` | Пользователь, совпадает с `POSTGRES_USER` |
| `DB_PASSWORD` | `tasks_dev_password` | Пароль пользователя, совпадает с `POSTGRES_PASSWORD` |

Учебные значения заданы прямо в `compose.yaml`, поэтому для запуска достаточно команды из раздела "Запуск".

### Шаблон `.env.example`

```console
TASKS_DB_NAME=tasks
TASKS_DB_USER=tasks
TASKS_DB_PASSWORD=tasks_dev_password
```

Скопируйте шаблон в `.env`. Чтобы Compose подставлял значения из этого файла, в секциях `environment` обоих сервисов укажите `${TASKS_DB_NAME:-tasks}`, `${TASKS_DB_USER:-tasks}` и `${TASKS_DB_PASSWORD:-tasks_dev_password}` для соответствующих параметров. Если меняете имя базы или пользователя, согласуйте с ними аргументы `pg_isready`. Значения `POSTGRES_*` применяются при инициализации пустого тома.

## Эксперименты

### 1. Запуск из чистой копии

**1. Клонирование репозитория и запуск с новым именем проекта**
```bash
git clone https://github.com/gigabytia/docker-practice clean-test

cd clean-test

docker compose -p clean-project up -d --build --wait

docker compose -p clean-project ps
```

**Вывод**
```bash
[+] up 5/5
 ✔ Image clean-project-app       Built                                                                          3.4s
 ✔ Network clean-project_default Created                                                                        0.1s
 ✔ Volume clean-project_pgdata   Created                                                                        0.0s
 ✔ Container clean-project-db-1  Healthy                                                                        6.7s
 ✔ Container clean-project-app-1 Healthy                                                                        6.6s

---

NAME                  IMAGE                  COMMAND                  SERVICE   CREATED          STATUS                    PORTS
clean-project-app-1   clean-project-app      "/__cacert_entrypoin…"   app       20 seconds ago   Up 14 seconds             0.0.0.0:8080->8080/tcp, [::]:8080->8080/tcp
clean-project-db-1    postgres:17-bookworm   "docker-entrypoint.s…"   db        20 seconds ago   Up 19 seconds (healthy)   5432/tcp
```

**2. Создание и чтение записи через HTTP**
```bash
curl -i -X POST http://localhost:8080/tasks -H "Content-Type: application/json" -d "{\"title\": \"Test task\"}"

curl -i http://localhost:8080/tasks
```

**Вывод**
```bash
HTTP/1.1 201 Created
Date: Tue, 08 Dec 2026 17:10:20 GMT
Content-type: application/json; charset=utf-8
Content-length: 28

{"id":1,"title":"Test task"}

---

HTTP/1.1 200 OK
Date: Tue, 08 Dec 2026 17:12:10 GMT
Content-type: application/json; charset=utf-8
Content-length: 30

[{"id":1,"title":"Test task"}]
```

**Остановка и удаление контейнеров**
```bash
docker compose -p clean-project down
```

**Короткое объяснение**
При запуске клонированного репозитория с новым именем проекта (-p clean-project) Docker Compose создаёт изолированную сеть и новый пустой именованный том. Благодаря настройке depends_on с условием service_healthy приложение дожидается полной инициализации PostgreSQL, при старте автоматически создаёт необходимую схему/таблицу и корректно обрабатывает запросы на создание и чтение записей.

---

### 2. Кэш сборки

**1. Старт**
```bash
docker compose build
```

**Вывод**
```bash
[+] build 1/1
 ✔ Image docker-practice-app Built 
```

**2. Изменение исходного кода и пересборка с подробным выводом**
```bash
echo "// cache test" >> src/main/java/tasks/TaskApplication.java

docker compose build --progress=plain
```

**Ключевые строки фактического вывода:**
```bash
#10 [build 3/6] COPY pom.xml .
#10 CACHED

#11 [build 4/6] RUN mvn -B dependency:go-offline
#11 CACHED

#12 [build 5/6] COPY src ./src
#12 DONE 0.1s

#13 [build 6/6] RUN mvn -B package -o
...
#13 2.365 [INFO] Recompiling the module because of changed source code.
#13 3.626 [INFO] BUILD SUCCESS
#13 DONE 3.7s

#15 [stage-1 3/3] COPY --from=build /build/target/tasks.jar ./tasks.jar
#15 DONE 0.1s
```

**Короткое объяснение**
В Dockerfile копирование pom.xml и загрузка зависимостей выполнены отдельными шагами до копирования исходного кода (src/). Поэтому при изменении только файла TaskApplication.java Docker использует готовый слой с зависимостями из кэша (CACHED), а заново выполняет только копирование исходников и пересборку JAR-файла.

---

### 3. Пересоздание окружения

**1. Запуск, создание записи и остановка с удалением контейнеров**
```bash
docker compose up -d --build --wait

curl -i -X POST http://localhost:8080/tasks -H "Content-Type: application/json" -d "{\"title\": \"Test task\"}"

docker compose down
```

**Вывод**
```bash
[+] up 5/5
 ✔ Image docker-practice-app       Built                                                                                                                                7.4s
 ✔ Network docker-practice_default Created                                                                                                                              0.0s
 ✔ Volume docker-practice_pgdata   Created                                                                                                                              0.0s
 ✔ Container docker-practice-db-1  Healthy                                                                                                                              6.7s
 ✔ Container docker-practice-app-1 Healthy

---

HTTP/1.1 201 Created
Date: Tue, 08 Dec 2026 17:26:42 GMT
Content-type: application/json; charset=utf-8
Content-length: 28

{"id":1,"title":"Test task"}

---

[+] down 3/3
 ✔ Container docker-practice-app-1 Removed                                                                                                                              0.7s
 ✔ Container docker-practice-db-1  Removed                                                                                                                              0.3s
 ✔ Network docker-practice_default Removed                                                                                                                              0.2s
```

**2. Повторный запуск и проверка сохранности данных**
```bash
docker compose up -d --wait

curl -i http://localhost:8080/tasks

docker volume ls
```

**Вывод**
```bash
[+] up 3/3
 ✔ Network docker-practice_default Created                                                                                                                              0.0s
 ✔ Container docker-practice-db-1  Healthy                                                                                                                              6.6s
 ✔ Container docker-practice-app-1 Healthy                                                                                                                              6.5s

---

HTTP/1.1 200 OK
Date: Tue, 08 Dec 2026 17:30:40 GMT
Content-type: application/json; charset=utf-8
Content-length: 30

[{"id":1,"title":"Test task"}]

---

DRIVER    VOLUME NAME
local     docker-practice_pgdata
```

**Имя тома** - docker-practice_pgdata

**Короткое объяснение**
Команда docker compose down останавливает и удаляет контейнеры и сеть проекта, но не затрагивает именованные тома. После повторного запуска (docker compose up -d) новый контейнер PostgreSQL подключается к существующему тому docker-practice_pgdata, поэтому созданная ранее запись остаётся доступной через HTTP-API.

---

### 4. Недоступность СУБД

**1. Остановка БД и проверка поведения приложения:**
```bash
docker compose stop db

curl -i http://localhost:8080/tasks
```

**Вывод**
```bash
[+] stop 1/1
 ✔ Container docker-practice-db-1 Stopped                                                                                                                               0.2s

---

HTTP/1.1 500 Internal Server Error
Date: Tue, 08 Dec 2026 17:33:15 GMT
Content-type: application/json; charset=utf-8
Content-length: 26

{"error":"Database error"}
```

Приложение остаётся в сети, но отвечает ошибкой HTTP `500 Internal Server Error`

**2. Диагностика по логам приложения:**
```bash
docker compose logs app
```

**Ключевые строки вывода:**
```text
app-1  |        at tasks.TaskApplication.listTasks(TaskApplication.java:100)
...
app-1  | Caused by: java.net.UnknownHostException: db
app-1  |        at org.postgresql.core.PGStream.createSocket(PGStream.java:270)
```

**3. Восстановление работы:**
```bash
docker compose start --wait db

curl -i http://localhost:8080/tasks
```
**Результат**
```bash
[+] start 1/1
 ✔ Container docker-practice-db-1 Started                                                                                                                               0.2s

---

HTTP/1.1 200 OK
Date: Tue, 08 Dec 2026 17:39:43 GMT
Content-type: application/json; charset=utf-8
Content-length: 30

[{"id":1,"title":"Test task"}]
```

**Короткое объяснение**
При остановке контейнера базы данных (docker compose stop db) приложение остаётся запущенным, но при попытке обратиться к данным возвращает ошибку сервера (500 Internal Server Error), а в его логах фиксируется ошибка подключения к PostgreSQL. После обратного запуска БД (docker compose start db) пул соединений восстанавливается, и API снова штатно возвращает данные.
