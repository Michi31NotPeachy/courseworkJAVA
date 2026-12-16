# Заметки о проекте (для продолжения работы в новом чате)

**Проект:** «Система учёта успеваемости и посещаемости», курсовая работа. Папка `coursework/`.
**Стек:** Java 8+ сервлеты (javax.servlet 4.0.1, Tomcat 9), MySQL 8 (JDBC, без ORM), Gson, Maven (packaging war), фронтенд на чистых HTML/CSS/JS (fetch).
**Сборка:** `mvn clean package` → `target/coursework.war`. Контекст: `/coursework`. Вход: `http://localhost:8080/coursework/index.html`.
**БД:** `sql/schema.sql` (создаёт базу `coursework`, таблицы и демо-данные). Логин/пароль MySQL задаются в `src/main/java/coursework/util/Db.java` (сейчас root/root).
**Tomcat 10+:** нужен пакет `jakarta.*` вместо `javax.*` (замена импортов и версии зависимости в pom.xml).

## Структура
- `util/Db.java` — подключение и JDBC-хелперы `query/one/update/insert` (результат — список Map).
- `util/Web.java` — JSON (Gson), разбор параметров, SHA-256 пароля, отправка файлов.
- `util/BaseServlet.java` — базовый сервлет: метод `handle`, ошибки → 400/403/404/409/500 в JSON.
- `service/Analytics.java` — расчёты: итог по дисциплине (контрольные 40%, лабораторные 30%, экзамен 30%), посещаемость, задолженности, отчёт по группе с рейтингом, зона риска, проверка планировщика.
- `filter/AuthFilter.java` — RBAC по `/api/*`: сессия + роль (admin → /api/admin, teacher → /api/teacher, student → /api/student, curator → /api/curator; админ имеет доступ и к куратору).
- `listener/SchedulerListener.java` — еженедельная проверка пропусков (порог 25%), уведомления студенту и куратору.
- `servlet/AuthServlet` — `/api/auth/login|logout|me|notifications`.
- `servlet/AdminServlet` — `/api/admin/users|groups|disciplines|semesters|assignments`, `users/toggle`, `import` (CSV, multipart), `run-scheduler`.
- `servlet/TeacherServlet` — `/api/teacher/assignments`, `assignments/{id}/lessons|journal`, `lessons` (POST), `lessons/{id}` (GET, список группы), `lessons/{id}/attendance` (POST, пакетно), `control-points` (POST), `grades` (POST, проверка диапазона и владения дисциплиной).
- `servlet/StudentServlet` — `/api/student/overview|schedule|certificates` (GET/POST multipart), `certificates/{id}/file`.
- `servlet/CuratorServlet` — `/api/curator/assignments|report|risk|export (CSV)|certificates|certificates/{id}/decision|certificates/{id}/file`.
- `webapp/index.html` + `js/login.js` — вход с демо-кнопками (подставляют логин и пароль).
- `webapp/app.html` + `js/app.js` — единая панель, разделы зависят от роли (меню строится по роли).

## Бизнес-процессы (реализованы)
1. Регистрация и вход с ролями (админ создаёт учётки, RBAC в фильтре).
2. Занятие и отметка посещаемости одним действием («Все присутствуют» + сохранение, список группы подгружается из БД).
3. Выставление оценки: диапазон 0..max, проверка, что преподаватель ведёт дисциплину у группы студента.
4. Итоговая оценка и рейтинг: взвешенная сумма по видам работ, ранжирование в отчёте группы.
5. Справка: студент загружает (файл опционально), куратор подтверждает/отклоняет; при подтверждении ABSENT за период → EXCUSED.
6. Планировщик: раз в 7 дней считает пропуски, уведомляет студента и куратора (кнопка запуска у админа).
7. Зона риска: средний балл < 60, задолженности или пропуски > 25%.
8. Отчёт по группе с фильтрами: дисциплина, период с/по.
9. Экспорт ведомости в CSV (UTF-8 с BOM, разделитель «;», открывается в Excel).
10. Импорт студентов из CSV с валидацией и отчётом об ошибках по строкам.

## Правила расчётов
- Итог по дисциплине: среднее процентов по каждому виду работ (только выставленные оценки), затем взвешенная сумма; веса отсутствующих видов не учитываются.
- Пропуск = статус ABSENT. LATE и EXCUSED пропуском не считаются. Процент = пропуски / все занятия.
- Задолженность: оценка ниже 50% от максимума, или нет оценки и срок сдачи прошёл.

## Демо-аккаунты (пароли)
admin / admin123 · teacher1 / teacher123 (Иванова) · teacher2 / teacher123 (Петров) · curator1 / curator123 · student1, student2, student3 / student123

