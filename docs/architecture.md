# Проектирование системы

```mermaid
flowchart TD
    A[Администратор или пользователь API] --> S[Spring Security / Basic Auth]
    S --> R[REST контроллер]
    R --> J[Spring JDBC]
    R --> C[Расчёт статистики]
    P[Cron планировщик] --> J
    P --> H[HTTP модуль опроса]
    H --> T[Целевой сервис /actuator/health]
    J --> D[(PostgreSQL)]
```

```mermaid
erDiagram
    USERS ||--o{ APPS : creates
    APPS ||--o{ HEALTH_CHECKS : records
    USERS {
        varchar username PK
        varchar password_hash
        varchar role
    }
    APPS {
        bigint id PK
        varchar name UK
        varchar health_url
        timestamptz created_at
        varchar created_by FK
    }
    HEALTH_CHECKS {
        bigint id PK
        bigint app_id FK
        varchar status
        varchar reason
        int http_status
        bigint response_ms
        timestamptz checked_at
    }
```

Диаграммы отражают фактическую структуру исходного кода первой версии. Интервалы недоступности рассчитываются по history, не хранятся отдельно.
