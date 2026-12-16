-- Система учёта успеваемости и посещаемости (MySQL 8)
-- Запуск: mysql -u root -p < schema.sql
CREATE DATABASE IF NOT EXISTS coursework CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE coursework;

SET FOREIGN_KEY_CHECKS = 0;
DROP TABLE IF EXISTS notifications, certificates, grades, attendance, lessons, control_points,
    teaching_assignments, students, study_groups, disciplines, semesters, users;
SET FOREIGN_KEY_CHECKS = 1;

CREATE TABLE users (
    id INT AUTO_INCREMENT PRIMARY KEY,
    login VARCHAR(50) NOT NULL UNIQUE,
    password_hash VARCHAR(64) NOT NULL,            -- SHA-256 hex
    full_name VARCHAR(150) NOT NULL,
    role ENUM('STUDENT','TEACHER','CURATOR','ADMIN') NOT NULL,
    active TINYINT(1) NOT NULL DEFAULT 1
);

CREATE TABLE semesters (
    id INT AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    start_date DATE NOT NULL,
    end_date DATE NOT NULL
);

CREATE TABLE disciplines (
    id INT AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(150) NOT NULL UNIQUE
);

CREATE TABLE study_groups (
    id INT AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(50) NOT NULL UNIQUE,
    curator_id INT NULL,
    FOREIGN KEY (curator_id) REFERENCES users(id)
);

CREATE TABLE students (
    id INT AUTO_INCREMENT PRIMARY KEY,
    user_id INT NOT NULL UNIQUE,
    group_id INT NOT NULL,
    record_book VARCHAR(20) NOT NULL UNIQUE,
    FOREIGN KEY (user_id) REFERENCES users(id),
    FOREIGN KEY (group_id) REFERENCES study_groups(id)
);

-- Преподаватель ведёт дисциплину у группы в семестре
CREATE TABLE teaching_assignments (
    id INT AUTO_INCREMENT PRIMARY KEY,
    teacher_id INT NOT NULL,
    discipline_id INT NOT NULL,
    group_id INT NOT NULL,
    semester_id INT NOT NULL,
    UNIQUE KEY uq_assignment (teacher_id, discipline_id, group_id, semester_id),
    FOREIGN KEY (teacher_id) REFERENCES users(id),
    FOREIGN KEY (discipline_id) REFERENCES disciplines(id),
    FOREIGN KEY (group_id) REFERENCES study_groups(id),
    FOREIGN KEY (semester_id) REFERENCES semesters(id)
);

CREATE TABLE lessons (
    id INT AUTO_INCREMENT PRIMARY KEY,
    assignment_id INT NOT NULL,
    lesson_date DATE NOT NULL,
    topic VARCHAR(200),
    FOREIGN KEY (assignment_id) REFERENCES teaching_assignments(id)
);

CREATE TABLE attendance (
    id INT AUTO_INCREMENT PRIMARY KEY,
    lesson_id INT NOT NULL,
    student_id INT NOT NULL,
    status ENUM('PRESENT','ABSENT','LATE','EXCUSED') NOT NULL,
    UNIQUE KEY uq_attendance (lesson_id, student_id),
    FOREIGN KEY (lesson_id) REFERENCES lessons(id),
    FOREIGN KEY (student_id) REFERENCES students(id)
);

-- Контрольные точки (work_type: CONTROL 40%, LAB 30%, EXAM 30%)
CREATE TABLE control_points (
    id INT AUTO_INCREMENT PRIMARY KEY,
    assignment_id INT NOT NULL,
    title VARCHAR(150) NOT NULL,
    work_type ENUM('CONTROL','LAB','EXAM') NOT NULL,
    max_score DECIMAL(5,2) NOT NULL DEFAULT 100,
    due_date DATE NULL,
    FOREIGN KEY (assignment_id) REFERENCES teaching_assignments(id)
);

CREATE TABLE grades (
    id INT AUTO_INCREMENT PRIMARY KEY,
    control_point_id INT NOT NULL,
    student_id INT NOT NULL,
    score DECIMAL(5,2) NOT NULL,
    UNIQUE KEY uq_grade (control_point_id, student_id),
    FOREIGN KEY (control_point_id) REFERENCES control_points(id),
    FOREIGN KEY (student_id) REFERENCES students(id)
);

CREATE TABLE certificates (
    id INT AUTO_INCREMENT PRIMARY KEY,
    student_id INT NOT NULL,
    date_from DATE NOT NULL,
    date_to DATE NOT NULL,
    description VARCHAR(500) NOT NULL,
    file_name VARCHAR(255) NULL,
    file_data LONGBLOB NULL,
    status ENUM('PENDING','APPROVED','REJECTED') NOT NULL DEFAULT 'PENDING',
    curator_comment VARCHAR(500) NULL,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY (student_id) REFERENCES students(id)
);

CREATE TABLE notifications (
    id INT AUTO_INCREMENT PRIMARY KEY,
    user_id INT NOT NULL,
    message VARCHAR(500) NOT NULL,
    is_read TINYINT(1) NOT NULL DEFAULT 0,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY (user_id) REFERENCES users(id)
);

-- ===== Демо-данные (пароли: admin123, teacher123, curator123, student123) =====
INSERT INTO users (id, login, password_hash, full_name, role) VALUES
(1, 'admin',    SHA2('admin123', 256),   'Администратор системы',       'ADMIN'),
(2, 'teacher1', SHA2('teacher123', 256), 'Иванова Мария Петровна',      'TEACHER'),
(3, 'teacher2', SHA2('teacher123', 256), 'Петров Сергей Иванович',      'TEACHER'),
(4, 'curator1', SHA2('curator123', 256), 'Соколова Елена Викторовна',   'CURATOR'),
(5, 'student1', SHA2('student123', 256), 'Смирнов Алексей Олегович',    'STUDENT'),
(6, 'student2', SHA2('student123', 256), 'Кузнецова Анна Игоревна',     'STUDENT'),
(7, 'student3', SHA2('student123', 256), 'Новиков Дмитрий Сергеевич',   'STUDENT');

INSERT INTO semesters (id, name, start_date, end_date) VALUES (1, 'Весенний семестр 2026', '2026-02-01', '2026-06-30');
INSERT INTO disciplines (id, name) VALUES (1, 'Программирование на Java'), (2, 'Базы данных'), (3, 'Веб-технологии');
INSERT INTO study_groups (id, name, curator_id) VALUES (1, 'ИС-21', 4);
INSERT INTO students (id, user_id, group_id, record_book) VALUES (1, 5, 1, 'ЗК-2101'), (2, 6, 1, 'ЗК-2102'), (3, 7, 1, 'ЗК-2103');
INSERT INTO teaching_assignments (id, teacher_id, discipline_id, group_id, semester_id) VALUES
(1, 2, 1, 1, 1), (2, 3, 2, 1, 1), (3, 2, 3, 1, 1);

INSERT INTO lessons (id, assignment_id, lesson_date, topic) VALUES
(1, 1, '2026-02-10', 'Введение в Java'),
(2, 1, '2026-02-17', 'Классы и объекты'),
(3, 1, '2026-02-24', 'Наследование'),
(4, 2, '2026-02-11', 'Модель ER'),
(5, 2, '2026-02-18', 'SQL: SELECT');

INSERT INTO attendance (lesson_id, student_id, status)
SELECT l.id, s.id, CASE WHEN (l.id + s.id) % 4 = 0 THEN 'ABSENT' ELSE 'PRESENT' END
FROM lessons l
JOIN teaching_assignments ta ON ta.id = l.assignment_id
JOIN students s ON s.group_id = ta.group_id;

INSERT INTO control_points (id, assignment_id, title, work_type, max_score, due_date) VALUES
(1, 1, 'Контрольная работа №1', 'CONTROL', 100, '2026-03-15'),
(2, 1, 'Лабораторная работа №1', 'LAB', 100, '2026-03-01'),
(3, 1, 'Экзамен', 'EXAM', 100, '2026-06-20'),
(4, 2, 'Контрольная работа №1', 'CONTROL', 100, '2026-03-10'),
(5, 2, 'Лабораторная работа №1', 'LAB', 100, '2026-03-05');

INSERT INTO grades (control_point_id, student_id, score) VALUES
(1, 1, 85), (1, 2, 45), (1, 3, 72),
(2, 1, 90), (2, 2, 68), (2, 3, 55),
(4, 1, 78), (4, 2, 39), (4, 3, 91);

INSERT INTO certificates (student_id, date_from, date_to, description, status) VALUES
(2, '2026-02-10', '2026-02-11', 'Болезнь (справка из поликлиники)', 'PENDING');
