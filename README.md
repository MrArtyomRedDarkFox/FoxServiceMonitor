# FoxServiceMonitor — учебная практика ПМ.11

Вариант 1: сервис мониторинга доступности приложений. Java 21, Spring Boot 3.5.8, Spring JDBC, Spring Security, PostgreSQL 16, Maven. Версия проекта 0.1.0 — первая реализация, полная интеграционная проверка ещё требуется.

## 1. Запуск на Windows (PowerShell)

Установите Docker Desktop с Docker Compose и запустите его. Распакуйте архив и откройте терминал в папке `FoxServiceMonitor`. Выполните:

```powershell
Copy-Item .env.example .env
notepad .env
```

Замените три демонстрационных пароля на собственные (для admin и reader минимум 12 символов и разные). Для локального учебного стенда удобно использовать буквы, цифры и дефисы. Сохраните файл. Для более быстрой демонстрации можно изменить `MONITOR_CRON` на `*/10 * * * * *`. По умолчанию проверки запускаются каждую минуту.

```powershell
docker compose up -d --build
docker compose ps
docker compose logs -f monitor
```

После сообщения `Started FoxMonitorApplication` завершите просмотр логов Ctrl+C (контейнеры продолжат работать). Проверьте приложение:

```powershell
Invoke-RestMethod http://localhost:8080/actuator/health
```

Если порт 8080 или 5433 занят, измените **левую** часть соответствующего `ports` в compose.yaml, а также адреса в командах ниже. Порт контейнера не меняйте. Сборка требует интернет-доступа к Maven Central и реестру Docker.

## 2. Демонстрация API (PowerShell)

Введите пароль администратора и читателя из `.env`; заголовки формируются только для текущего терминала.

```powershell
function New-BasicHeader($user) {
    $credential = Get-Credential -UserName $user -Message 'Введите пароль из .env'
    $pair = $user + ':' + $credential.GetNetworkCredential().Password
    @{Authorization = 'Basic ' + [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($pair))}
}
$admin = New-BasicHeader 'admin'
$reader = New-BasicHeader 'reader'
$base = 'http://localhost:8080'
$body = @{name='Demo Service'; healthUrl='http://demo:8081/actuator/health'} | ConvertTo-Json
$app = Invoke-RestMethod "$base/api/admin/apps" -Method Post -Headers $admin -ContentType 'application/json' -Body $body
$id = $app.id
$from = [DateTime]::UtcNow.ToString('o')
```

URL `demo` используется внутри сети Docker. При повторном запуске с сохранённой БД вместо повторного POST получите ID через `GET /api/apps` или выберите другое имя.

После первого тика планировщика:

```powershell
Invoke-RestMethod "$base/api/apps/$id/health" -Headers $reader | ConvertTo-Json -Depth 8
Invoke-RestMethod http://localhost:8081/mode/down -Method Post
```

После следующего тика снова запросите статус, затем переключите демо в `slow`, `error`, `invalid` и `up` (после каждого переключения дождитесь записи проверки). Для проверки ошибки соединения выполните `docker compose stop demo`, дождитесь тика, затем `docker compose start demo`.

```powershell
Invoke-RestMethod "$base/api/apps/$id/checks" -Headers $reader | ConvertTo-Json -Depth 8
$to = [DateTime]::UtcNow.ToString('o')
$query = "appId=$id&from=$([uri]::EscapeDataString($from))&to=$([uri]::EscapeDataString($to))"
Invoke-RestMethod "$base/api/stats/uptime?$query" -Headers $reader | ConvertTo-Json -Depth 8
Invoke-RestMethod "$base/api/stats/downtimes?$query" -Headers $reader | ConvertTo-Json -Depth 8
```

Чтобы проверить весь интервал с известным исходным статусом, установите `$from` на время после первой успешной проверки, но до переключения в DOWN. Без начального наблюдения результат указывает неполное покрытие. Для проверки прав выполните POST из первого примера с `$reader` вместо `$admin` (ожидается 403), а GET `/api/apps` без заголовков — 401.

Примеры curl (в PowerShell используйте `curl.exe`):

```bash
curl -u admin http://localhost:8080/api/apps
curl -u reader 'http://localhost:8080/api/stats/uptime?appId=1&from=2026-12-08T10:00:00Z&to=2026-12-08T10:10:00Z'
```

Подставьте реально существующие ID и даты. curl запросит пароль.

## 3. API

| Метод | Путь | Доступ |
|---|---|---|
| GET | /actuator/health | Все (состояние самого монитора) |
| POST | /api/admin/apps | ADMIN |
| DELETE | /api/admin/apps/{id} | ADMIN (удаляет также историю!) |
| GET | /api/apps | ADMIN, USER |
| GET | /api/apps/{id}/health | ADMIN, USER |
| GET | /api/apps/{id}/checks?limit=100 | ADMIN, USER |
| GET | /api/stats/uptime?appId=1&from=...&to=... | ADMIN, USER |
| GET | /api/stats/downtimes?appId=1&from=...&to=... | ADMIN, USER |

Даты в ISO 8601 UTC, `from < to <= now`, максимум 31 день. Статус UNKNOWN до первой проверки — это отсутствие данных, не ответ целевого Actuator. После проверки возвращается UP или DOWN с деталями. Причины: OK, SERVICE_DOWN (в том числе корректный DOWN с HTTP 503), TIMEOUT, CONNECTION_ERROR, HTTP_5XX, HTTP_ERROR, INVALID_RESPONSE, INVALID_URL.

## 4. БД и вычисление статистики

`sql/schema.sql` содержит DDL. Spring JDBC автоматически выполняет его при старте из `src/main/resources/schema.sql`. Таблицы: users, apps, health_checks. Индекс `(app_id, checked_at DESC, id DESC)` поддерживает поиск последнего наблюдения и истории. Периоды недоступности вычисляются из истории, отдельная таблица не нужна.

Статус предполагается постоянным от момента наблюдения до следующей проверки. При полном покрытии процент = (длительность интервала − длительность DOWN) / длительность интервала × 100. До первого наблюдения состояние неизвестно; в таком случае процент вычисляется по наблюдаемой части, возвращается `completeCoverage=false`. При отсутствии наблюдений `uptimePercent=null`. Наблюдения на правой границе не включаются. Соседние интервалы DOWN одинаковой причины объединяются. Из-за дискретного опроса статистика является оценкой; остановка самого монитора пока не выделяется как отдельное неизвестное состояние, длительный разрыв может исказить результат. Опрос последовательный, рассчитан на небольшой учебный стенд.

## 5. Запуск без Docker для Java

Установите JDK 21, Maven 3.9+ и PostgreSQL 16. Создайте роль foxmonitor с паролем и базу foxmonitor; у роли должны быть права создания таблиц. Пример SQL для psql под администратором (замените пароль):

```sql
CREATE ROLE foxmonitor LOGIN PASSWORD 'replace-with-own-password';
CREATE DATABASE foxmonitor OWNER foxmonitor;
```

В PowerShell задайте переменные (укажите реальный порт и пароли):

```powershell
$env:DB_URL='jdbc:postgresql://localhost:5432/foxmonitor'
$env:DB_USER='foxmonitor'
$env:DB_PASSWORD='your-db-password'
$env:ADMIN_PASSWORD='your-admin-password'
$env:READER_PASSWORD='your-reader-password'
mvn clean verify
mvn spring-boot:run
```

Демо можно запустить отдельным терминалом `python demo/server.py` и регистрировать `http://localhost:8081/actuator/health` вместо docker-адреса. Учетные записи admin и reader создаются только при отсутствии в БД. Изменение `.env` не сбрасывает существующие пароли. При первом запуске DDL создаётся автоматически; дополнительно можно выполнить `psql -U foxmonitor -d foxmonitor -f sql/schema.sql`.

## 6. Проверки и ограничения

Фактически выполнены 14 автономных проверок Java 21: `docs/core-test-results.txt`. Повторить без Maven: `powershell -ExecutionPolicy Bypass -File scripts/check-core.ps1` или `bash scripts/check-core.sh`. Тесты JUnit (включая реальный локальный HTTP, таймаут и соединение) добавлены, но в среде подготовки не запускались: нет Maven, Docker и доступа к Maven Central. Проверка Spring Security, PostgreSQL и полного Docker-развёртывания ещё требуется. `mvn clean verify` или сборка Docker запустит JUnit. Для отчёта используйте реальные результаты и снимки экрана после запуска.

Basic Auth используется только в учебном локальном REST-клиенте. Пароли в БД — BCrypt, SQL параметризован, секреты исключены из Git. Не публикуйте стенд в интернет: HTTP не шифрует Basic Auth, CSRF отключена для CLI API, администратор может задавать внутренние адреса для мониторинга, нет строгого списка доверенных хостов и лимита тела ответа. Для публичной эксплуатации нужны HTTPS, отдельная защита от SSRF, ограничение запросов, управление учётными записями и миграции БД. PostgreSQL подключён под владельцем учебной базы, а роли ADMIN/USER реализованы на уровне приложения.

## 7. Структура проекта

- `src/main/java` — сервер, безопасность, JDBC, планировщик, статистика;
- `src/main/resources` — конфигурация и SQL;
- `src/test/java` — тесты;
- `sql` — схема БД;
- `demo` — эмулятор проверяемого приложения;
- `scripts` — автономная проверка Java;
- `docs` — диаграммы, проект главы 1 и чек-лист испытаний.

Остановка: `docker compose down` (данные сохраняются). `docker compose down -v` удаляет БД и всю историю — только для осознанного сброса учебного стенда.

## 8. GitHub

Создайте пустой репозиторий FoxServiceMonitor на GitHub. Выполните `git init`, `git add .`, `git commit -m "Initial PM11 monitoring project"`, `git branch -M main`, `git remote add origin <реальный URL репозитория>`, `git push -u origin main`. Не добавляйте `.env`. В приложение В отчёта внесите фактическую ссылку. Репозиторий не создан автоматически.
