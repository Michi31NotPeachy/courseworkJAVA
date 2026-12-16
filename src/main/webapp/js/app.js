const ROLE_NAMES = { ADMIN: 'Администратор', TEACHER: 'Преподаватель', CURATOR: 'Куратор / деканат', STUDENT: 'Студент' };
const STATUS_NAMES = { PRESENT: 'Присутствовал', ABSENT: 'Отсутствовал', LATE: 'Опоздал', EXCUSED: 'Уважительная причина' };
const WORK_NAMES = { CONTROL: 'Контрольная (40%)', LAB: 'Лабораторная (30%)', EXAM: 'Экзамен (30%)' };
const CERT_NAMES = { PENDING: 'На рассмотрении', APPROVED: 'Подтверждена', REJECTED: 'Отклонена' };

const ATTENDANCE_MIN = 75;
const RISK_AVERAGE = 3;

const $ = sel => document.querySelector(sel);
const esc = s => String(s ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const opts = (items, val, label) => items.map(x => `<option value="${esc(val(x))}">${esc(label(x))}</option>`).join('');

// Оценка 2..5 в виде цветной пилюли
const markBadge = m => m == null
    ? '<span class="hint">—</span>'
    : `<span class="mark mark-${Math.round(m)}">${Math.round(m)}</span>`;

// Полоска посещаемости; null — занятий ещё не было
const attBar = p => {
    if (p == null) return '<span class="hint">—</span>';
    const w = Math.min(100, Math.max(0, p));
    return `<div class="bar ${p < ATTENDANCE_MIN ? 'low' : ''}"><span style="width:${w}%"></span></div>${p}%`;
};

let ME = null;

// Запрос к API; 401 — возврат на страницу входа
async function api(method, url, body) {
    const opt = { method, headers: {} };
    if (body instanceof FormData) {
        opt.body = body;
    } else if (body !== undefined) {
        opt.headers['Content-Type'] = 'application/json';
        opt.body = JSON.stringify(body);
    }
    const res = await fetch('api/' + url, opt);
    if (res.status === 401) {
        location.href = 'index.html';
        throw new Error('Сессия истекла, войдите снова');
    }
    const ct = res.headers.get('Content-Type') || '';
    if (ct.includes('json')) {
        const data = await res.json();
        if (!res.ok) throw new Error(data.error || ('Ошибка ' + res.status));
        return data;
    }
    if (!res.ok) throw new Error('Ошибка ' + res.status);
    return res;
}

function toast(msg, ok = false) {
    const t = $('#toast');
    if (!t) { alert(msg); return; }
    t.textContent = msg;
    t.className = 'toast show ' + (ok ? 'ok' : 'err');
    clearTimeout(t._h);
    t._h = setTimeout(() => (t.className = 'toast'), 3000);
}

// Выполнить действие, показать результат и перерисовать раздел
async function run(fn, reload, okMsg = null) {
    try {
        const r = await fn();
        if (okMsg) toast(okMsg, true);
        if (reload) await reload();
        return r;
    } catch (e) {
        toast(e.message);
    }
}

// Привязка формы к API (multipart — для файлов)
function bindForm(id, method, url, after, multipart = false) {
    $('#' + id).onsubmit = e => {
        e.preventDefault();
        const f = e.target;
        const body = multipart ? new FormData(f) : Object.fromEntries(new FormData(f));
        run(() => api(method, url, body), after, 'Сохранено');
    };
}

function table(head, rows) {
    if (!rows.length) return '<div class="empty">Нет данных</div>';
    return `<div class="table-wrap"><table><thead><tr>${head.map(h => `<th>${h}</th>`).join('')}</tr></thead>
        <tbody>${rows.map(r => `<tr>${r.map(c => `<td>${c ?? ''}</td>`).join('')}</tr>`).join('')}</tbody></table></div>`;
}

/* ================= АДМИНИСТРАТОР ================= */

async function vUsers() {
    const [users, groups] = await Promise.all([api('GET', 'admin/users'), api('GET', 'admin/groups')]);
    $('#view').innerHTML = `
    <section class="card"><h2>Новая учётная запись</h2>
      <form id="f" class="grid">
        <label>Логин<input name="login" required></label>
        <label>Пароль<input name="password" required></label>
        <label>ФИО<input name="fullName" required></label>
        <label>Роль<select name="role">${Object.entries(ROLE_NAMES).map(([k, n]) => `<option value="${k}">${n}</option>`).join('')}</select></label>
        <label>Группа (для студента)<select name="groupId"><option value="">—</option>${opts(groups, g => g.id, g => g.name)}</select></label>
        <label>Номер зачётки (для студента)<input name="recordBook"></label>
        <button>Создать</button>
      </form></section>
    <section class="card"><h2>Пользователи</h2>${table(['Логин', 'ФИО', 'Роль', 'Группа', 'Зачётка', 'Статус'],
        users.map(u => [esc(u.login), esc(u.full_name), ROLE_NAMES[u.role], esc(u.group_name || ''), esc(u.record_book || ''),
            `<button class="small ${u.active ? 'danger' : ''}" data-id="${u.id}" data-active="${u.active ? 1 : 0}">${u.active ? 'Отключить' : 'Включить'}</button>`]))}
    </section>`;
    bindForm('f', 'POST', 'admin/users', vUsers);
    $('#view').querySelectorAll('[data-id]').forEach(b => b.onclick = () =>
        run(() => api('POST', 'admin/users/toggle', { id: +b.dataset.id, active: b.dataset.active !== '1' }), vUsers, 'Статус изменён'));
}

async function vDict() {
    const [groups, disc, sems, users] = await Promise.all([api('GET', 'admin/groups'), api('GET', 'admin/disciplines'),
        api('GET', 'admin/semesters'), api('GET', 'admin/users')]);
    const curators = users.filter(u => u.role === 'CURATOR');
    $('#view').innerHTML = `
    <section class="card"><h2>Группы</h2>
      <form id="fg" class="inline"><input name="name" placeholder="Название группы" required>
        <select name="curatorId"><option value="">Без куратора</option>${opts(curators, u => u.id, u => u.full_name)}</select>
        <button>Добавить</button></form>
      ${table(['Группа', 'Куратор', 'Студентов'], groups.map(g => [esc(g.name), esc(g.curator_name || '—'), g.students_count]))}</section>
    <section class="card"><h2>Дисциплины</h2>
      <form id="fd" class="inline"><input name="name" placeholder="Название дисциплины" required><button>Добавить</button></form>
      ${table(['Дисциплина'], disc.map(d => [esc(d.name)]))}</section>
    <section class="card"><h2>Семестры</h2>
      <form id="fs" class="inline"><input name="name" placeholder="Название" required>
        <input type="date" name="startDate" required><input type="date" name="endDate" required><button>Добавить</button></form>
      ${table(['Семестр', 'Начало', 'Конец'], sems.map(s => [esc(s.name), s.start_date, s.end_date]))}</section>`;
    bindForm('fg', 'POST', 'admin/groups', vDict);
    bindForm('fd', 'POST', 'admin/disciplines', vDict);
    bindForm('fs', 'POST', 'admin/semesters', vDict);
}

async function vAssign() {
    const [asg, users, disc, groups, sems] = await Promise.all([api('GET', 'admin/assignments'), api('GET', 'admin/users'),
        api('GET', 'admin/disciplines'), api('GET', 'admin/groups'), api('GET', 'admin/semesters')]);
    const teachers = users.filter(u => u.role === 'TEACHER');
    $('#view').innerHTML = `
    <section class="card"><h2>Назначение преподавателя на дисциплину группы</h2>
      <form id="fa" class="grid">
        <label>Преподаватель<select name="teacherId">${opts(teachers, u => u.id, u => u.full_name)}</select></label>
        <label>Дисциплина<select name="disciplineId">${opts(disc, d => d.id, d => d.name)}</select></label>
        <label>Группа<select name="groupId">${opts(groups, g => g.id, g => g.name)}</select></label>
        <label>Семестр<select name="semesterId">${opts(sems, s => s.id, s => s.name)}</select></label>
        <button>Назначить</button>
      </form></section>
    <section class="card">${table(['Преподаватель', 'Дисциплина', 'Группа', 'Семестр'],
        asg.map(a => [esc(a.teacher), esc(a.discipline), esc(a.group_name), esc(a.semester)]))}</section>`;
    bindForm('fa', 'POST', 'admin/assignments', vAssign);
}

async function vImport() {
    $('#view').innerHTML = `
    <section class="card"><h2>Импорт студентов из CSV</h2>
      <p class="hint">Формат строки: <code>login;password;full_name;group;record_book</code> (разделитель «;» или «,»,
      строка заголовка необязательна). Группа должна существовать. Строки с ошибками пропускаются, отчёт выводится ниже.</p>
      <form id="imp" class="inline"><input type="file" name="file" accept=".csv,text/csv" required><button>Импортировать</button></form>
      <div id="impRes"></div></section>`;
    $('#imp').onsubmit = e => {
        e.preventDefault();
        run(() => api('POST', 'admin/import', new FormData(e.target))).then(r => {
            if (!r) return;
            $('#impRes').innerHTML = `<p>Всего строк: <b>${r.total}</b>, импортировано: <b>${r.imported}</b>, с ошибками: <b>${r.errors.length}</b></p>` +
                (r.errors.length ? table(['Строка', 'Ошибка'], r.errors.map(x => [x.line, esc(x.message)])) : '<p class="ok">Ошибок нет</p>');
        });
    };
}

async function vNotif() {
    const list = await api('GET', 'auth/notifications');
    const sched = ME.role === 'ADMIN' ? '<p><button id="sched">Запустить проверку посещаемости (планировщик)</button></p>' : '';
    $('#view').innerHTML = `
    <section class="card"><h2>Уведомления</h2>${sched}
      ${table(['Дата', 'Сообщение'], list.map(n => [esc(n.created_at), esc(n.message)]))}
      <p><button id="readAll" class="small">Отметить прочитанными</button></p></section>`;
    $('#readAll').onclick = () => run(() => api('POST', 'auth/notifications/read'), vNotif, 'Отмечено');
    if ($('#sched')) {
        $('#sched').onclick = () => run(async () => {
            const r = await api('POST', 'admin/run-scheduler');
            toast('Студентов с низкой посещаемостью: ' + r.flagged, true);
        }, vNotif);
    }
}

/* ================= ПРЕПОДАВАТЕЛЬ ================= */

function rosterHtml(lesson, roster) {
    const statusOpts = ['', 'PRESENT', 'ABSENT', 'LATE', 'EXCUSED'];
    return `<h2>${esc(lesson.lesson_date)} · ${esc(lesson.discipline)} (${esc(lesson.group_name)})</h2>
    <p class="hint">${esc(lesson.topic || '')}</p>
    ${table(['ФИО', 'Зачётка', 'Статус'], roster.map(r => [esc(r.full_name), esc(r.record_book),
        `<select data-sid="${r.student_id}" data-status="${r.status || ''}">${statusOpts.map(k =>
            `<option value="${k}" ${k === (r.status || '') ? 'selected' : ''}>${k ? STATUS_NAMES[k] : '— не отмечен —'}</option>`).join('')}</select>`]))}
    <div class="actions"><button id="allP" class="small">Все присутствуют</button><button id="saveA">Сохранить</button></div>`;
}

// after — функция, которую вызываем после сохранения (обновить список занятий)
async function openRoster(lid, after) {
    const { lesson, roster } = await api('GET', `teacher/lessons/${lid}`);
    const box = $('#roster');
    box.hidden = false;
    box.innerHTML = rosterHtml(lesson, roster);
    box.onchange = e => {
        if (e.target.matches('select[data-sid]')) e.target.dataset.status = e.target.value;
    };
    $('#allP').onclick = () => box.querySelectorAll('select[data-sid]').forEach(s => {
        s.value = 'PRESENT';
        s.dataset.status = 'PRESENT';
    });
    $('#saveA').onclick = () => {
        const statuses = {};
        box.querySelectorAll('select[data-sid]').forEach(s => (statuses[s.dataset.sid] = s.value));
        run(() => api('POST', `teacher/lessons/${lid}/attendance`, { statuses }),
            async () => {
                await openRoster(lid, after);
                if (after) await after();
            },
            'Посещаемость сохранена');
    };
}

async function vLessons() {
    const asg = await api('GET', 'teacher/assignments');
    if (!asg.length) {
        $('#view').innerHTML = '<div class="empty">У вас пока нет назначений. Обратитесь к администратору.</div>';
        return;
    }
    $('#view').innerHTML = `
    <section class="card"><h2>Занятие</h2>
      <label>Дисциплина и группа<select id="asg">${opts(asg, a => a.id, a => `${a.discipline} — ${a.group_name} (${a.semester})`)}</select></label>
      <form id="fl" class="inline" style="margin-top:12px">
        <input type="date" name="lessonDate" required><input name="topic" placeholder="Тема занятия"><button>Создать занятие</button>
      </form></section>
    <section class="card"><h2>Занятия</h2><div id="lessons"></div></section>
    <section class="card" id="roster" hidden></section>`;
    const sel = $('#asg');
    const loadLessons = async () => {
        const list = await api('GET', `teacher/assignments/${sel.value}/lessons`);
        $('#lessons').innerHTML = table(['Дата', 'Тема', 'Отмечено студентов', ''],
            list.map(l => [esc(l.lesson_date), esc(l.topic || ''), l.marked,
                `<button class="small" data-lesson="${l.id}">Посещаемость</button>`]));
        $('#lessons').querySelectorAll('[data-lesson]').forEach(b => {
            b.onclick = () => run(() => openRoster(b.dataset.lesson, loadLessons));
        });
    };
    sel.onchange = () => {
        $('#roster').hidden = true;
        run(loadLessons);
    };
    $('#fl').onsubmit = e => {
        e.preventDefault();
        const d = Object.fromEntries(new FormData(e.target));
        run(() => api('POST', 'teacher/lessons', { assignmentId: +sel.value, lessonDate: d.lessonDate, topic: d.topic }),
            async () => {
                e.target.reset();
                await loadLessons();
            }, 'Занятие создано');
    };
    await run(loadLessons);
}

async function vJournal() {
    const asg = await api('GET', 'teacher/assignments');
    if (!asg.length) {
        $('#view').innerHTML = '<div class="empty">У вас пока нет назначений.</div>';
        return;
    }
    $('#view').innerHTML = `
    <section class="card"><label>Дисциплина и группа<select id="asg">${opts(asg, a => a.id, a => `${a.discipline} — ${a.group_name} (${a.semester})`)}</select></label></section>
    <section class="card"><h2>Новая контрольная точка</h2>
      <form id="fc" class="inline">
        <input name="title" placeholder="Название" required>
        <select name="workType">${Object.entries(WORK_NAMES).map(([k, n]) => `<option value="${k}">${n}</option>`).join('')}</select>
        <input name="dueDate" type="date">
        <button>Добавить</button>
      </form></section>
    <section class="card"><h2>Журнал оценок</h2>
      <p class="hint">Оценка — целое число от 2 до 5. Введите её в ячейку и выйдите из поля, она сохранится.
      Итог — взвешенная сумма (контрольная 40%, лабораторная 30%, экзамен 30%).</p>
      <div id="journal"></div></section>`;
    const sel = $('#asg');
    const load = async () => {
        const j = await api('GET', `teacher/assignments/${sel.value}/journal`);
        if (!j.students.length) {
            $('#journal').innerHTML = '<div class="empty">В группе нет студентов</div>';
            return;
        }
        $('#journal').innerHTML = `<div class="table-wrap"><table class="journal"><thead><tr><th>ФИО</th>
          ${j.controlPoints.map(c => `<th>${esc(c.title)}<br><small>${WORK_NAMES[c.work_type] || c.work_type}${c.due_date ? ', до ' + c.due_date : ''}</small></th>`).join('')}
          <th>Итог</th></tr></thead><tbody>
          ${j.students.map(s => `<tr><td>${esc(s.full_name)}</td>
            ${j.controlPoints.map(c => `<td><input type="number" class="grade" min="2" max="5" step="1"
              value="${s.grades[c.id] ?? ''}" data-cp="${c.id}" data-sid="${s.student_id}"></td>`).join('')}
            <td>${markBadge(s.final)} <small class="hint">${s.finalPercent == null ? '' : s.finalPercent + '%'}</small></td></tr>`).join('')}
          </tbody></table></div>`;
        $('#journal').querySelectorAll('.grade').forEach(inp => {
            inp.onchange = () => {
                if (inp.value === '') return;
                run(() => api('POST', 'teacher/grades', { controlPointId: +inp.dataset.cp, studentId: +inp.dataset.sid, score: inp.value }),
                    load, 'Оценка сохранена');
            };
        });
    };
    sel.onchange = () => run(load);
    $('#fc').onsubmit = e => {
        e.preventDefault();
        const d = Object.fromEntries(new FormData(e.target));
        run(() => api('POST', 'teacher/control-points', { assignmentId: +sel.value, title: d.title, workType: d.workType, dueDate: d.dueDate }),
            async () => {
                e.target.reset();
                await load();
            }, 'Контрольная точка создана');
    };
    await run(load);
}

/* ================= КУРАТОР / ДЕКАНАТ ================= */

async function renderGroupView(mode, gid = '') {
    const [asg, groups] = await Promise.all([
        api('GET', 'curator/assignments' + (gid ? '?groupId=' + gid : '')),
        ME.role === 'ADMIN' ? api('GET', 'admin/groups') : Promise.resolve([])
    ]);
    $('#view').innerHTML = `
    <section class="card"><h2>${mode === 'report' ? 'Отчёт по группе' : 'Зона риска группы'}</h2>
      <p class="hint">В зону риска попадают студенты со средним баллом ниже 3, задолженностями
      или посещаемостью ниже 75%.</p>
      <form id="flt" class="grid">
        ${ME.role === 'ADMIN' ? `<label>Группа<select name="groupId">${opts(groups, g => g.id, g => g.name)}</select></label>` : ''}
        <label>Дисциплина<select name="assignmentId"><option value="">Все дисциплины</option>${opts(asg, a => a.id, a => `${a.discipline} (${a.teacher})`)}</select></label>
        <label>Период с<input type="date" name="from"></label>
        <label>Период по<input type="date" name="to"></label>
        <button>Показать</button>
        ${mode === 'report' ? '<a id="csv" class="button-link" href="#">Экспорт ведомости (CSV)</a>' : ''}
      </form></section>
    <div id="res"></div>`;
    if (ME.role === 'ADMIN') {
        $('#flt [name=groupId]').onchange = e => renderGroupView(mode, e.target.value);
    }
    const form = $('#flt');
    const load = async () => {
        const p = new URLSearchParams();
        for (const [k, v] of new FormData(form)) if (v) p.set(k, v);
        const q = p.toString();
        if (mode === 'report') $('#csv').href = 'api/curator/export?' + q;
        const d = await api('GET', `curator/${mode}?${q}`);
        const s = d.summary || {};

        const summaryHtml = mode === 'report' ? `<section class="card"><div class="stats">
            <div><b>${s.students}</b><span>студентов</span></div>
            <div><b>${s.avg_score ?? '—'}</b><span>средний балл (из 5)</span></div>
            <div class="${s.attendance != null && s.attendance < ATTENDANCE_MIN ? 'danger' : 'ok'}">
                <b>${s.attendance == null ? '—' : s.attendance + '%'}</b><span>средняя посещаемость</span></div>
            <div class="${s.debts > 0 ? 'danger' : 'ok'}"><b>${s.debts}</b><span>задолженностей</span></div>
            <div class="${s.risk > 0 ? 'danger' : 'ok'}"><b>${s.risk}</b><span>в зоне риска</span></div>
            </div></section>` : '';

        const rowsHtml = d.students.map(st => `<tr class="${st.risk ? 'risk' : ''}">
            <td>${st.rank ?? '—'}</td>
            <td>${esc(st.full_name)}</td>
            <td>${esc(st.record_book)}</td>
            <td>${st.avg ?? '—'}</td>
            <td>${attBar(st.attendance)}</td>
            <td>${st.debts ?? '—'}</td>
            <td>${st.risk ? '<span class="badge bad">В зоне риска</span>' : '<span class="badge ok">Нет</span>'}</td>
        </tr>`).join('');

        $('#res').innerHTML = summaryHtml + `<section class="card"><h2>${esc(d.group.name)}</h2>
            ${d.students.length ? `<div class="table-wrap"><table><thead><tr>
                <th>Рейтинг</th><th>ФИО</th><th>Зачётка</th><th>Средний балл</th>
                <th>Посещаемость</th><th>Задолженности</th><th>Риск</th></tr></thead>
                <tbody>${rowsHtml}</tbody></table></div>` : '<div class="empty">В группе нет студентов</div>'}
            </section>`;
    };
    form.onsubmit = e => {
        e.preventDefault();
        run(load);
    };
    await run(load);
}

async function vReport() { return renderGroupView('report'); }
async function vRisk() { return renderGroupView('risk'); }

async function vCertsCurator() {
    $('#view').innerHTML = `
    <section class="card"><h2>Справки на уважительные пропуски</h2>
      <label style="max-width:300px">Статус<select id="st"><option value="">Все</option>
        <option value="PENDING">На рассмотрении</option><option value="APPROVED">Подтверждённые</option><option value="REJECTED">Отклонённые</option></select></label>
      <div id="list" style="margin-top:12px"></div></section>`;
    const load = async () => {
        const list = await api('GET', 'curator/certificates?status=' + $('#st').value);
        $('#list').innerHTML = table(['Студент', 'Группа', 'Период', 'Причина', 'Файл', 'Статус', 'Действия'], list.map(c => [
            `${esc(c.student)} (${esc(c.record_book)})`, esc(c.group_name), `${c.date_from} — ${c.date_to}`, esc(c.description),
            c.file_name ? `<a href="api/curator/certificates/${c.id}/file" target="_blank">${esc(c.file_name)}</a>` : '—',
            `${CERT_NAMES[c.status]}${c.curator_comment ? '<br><small>' + esc(c.curator_comment) + '</small>' : ''}`,
            c.status === 'PENDING' ? `<button class="small" data-d="APPROVED" data-id="${c.id}">Подтвердить</button>
              <button class="small danger" data-d="REJECTED" data-id="${c.id}">Отклонить</button>` : ''
        ]));
        $('#list').querySelectorAll('[data-d]').forEach(b => {
            b.onclick = () => {
                const approve = b.dataset.d === 'APPROVED';
                const comment = prompt(approve ? 'Комментарий (необязательно):' : 'Причина отклонения:', '');
                if (comment === null) return;
                if (!approve && !comment.trim()) {
                    toast('Укажите причину отклонения');
                    return;
                }
                run(() => api('POST', `curator/certificates/${b.dataset.id}/decision`, { decision: b.dataset.d, comment }),
                    load, 'Решение сохранено');
            };
        });
    };
    $('#st').onchange = () => run(load);
    await run(load);
}

/* ================= СТУДЕНТ ================= */
async function vStudentOverview() {
    const d = await api('GET', 'student/overview');
    const attClass = d.attendance == null ? '' : (d.attendance < ATTENDANCE_MIN ? 'danger' : 'ok');
    const avgClass = d.average == null ? '' : (d.average < RISK_AVERAGE ? 'danger' : 'ok');
    $('#view').innerHTML = `
    <section class="card"><h2>${esc(d.student.full_name)}</h2>
      <p>Группа ${esc(d.student.group_name)} · зачётка ${esc(d.student.record_book)}</p>
      <div class="stats">
        <div class="${avgClass}"><b>${d.average ?? '—'}</b><span>средний балл (из 5)</span></div>
        <div class="${attClass}"><b>${d.attendance == null ? '—' : d.attendance + '%'}</b><span>посещаемость</span></div>
        <div class="${d.debts > 0 ? 'danger' : 'ok'}"><b>${d.debts}</b><span>задолженностей</span></div>
      </div></section>
    <section class="card"><h2>Дисциплины</h2>${table(['Дисциплина', 'Преподаватель', 'Итог', 'Посещено / занятий', 'Посещаемость'],
        d.disciplines.map(x => [esc(x.discipline), esc(x.teacher), markBadge(x.final),
            x.lessons ? `${x.attended} / ${x.lessons}` : '—', attBar(x.attendance)]))}</section>
    ${d.disciplines.map(x => `<section class="card"><h3>${esc(x.discipline)}: оценки</h3>${table(['Работа', 'Вид', 'Оценка', 'Макс.'],
        x.grades.map(g => [esc(g.title), WORK_NAMES[g.work_type] || g.work_type, markBadge(g.score), g.max_score]))}</section>`).join('')}`;
}

async function vSchedule() {
    const list = await api('GET', 'student/schedule');
    $('#view').innerHTML = `<section class="card"><h2>Расписание занятий</h2>${table(['Дата', 'Дисциплина', 'Тема', 'Преподаватель', 'Моя отметка'],
        list.map(l => [l.lesson_date, esc(l.discipline), esc(l.topic || ''), esc(l.teacher),
            l.my_status ? STATUS_NAMES[l.my_status] : '—']))}</section>`;
}

async function vCertsStudent() {
    $('#view').innerHTML = `
    <section class="card"><h2>Подать справку об уважительной причине</h2>
      <form id="fc" class="grid">
        <label>Дата начала<input type="date" name="dateFrom" required></label>
        <label>Дата окончания<input type="date" name="dateTo" required></label>
        <label>Причина<input name="description" required placeholder="Например: болезнь"></label>
        <label>Файл справки (до 5 МБ)<input type="file" name="file" accept=".pdf,.jpg,.jpeg,.png"></label>
        <button>Отправить</button>
      </form></section>
    <section class="card"><h2>Мои справки</h2><div id="list"></div></section>`;
    const load = async () => {
        const list = await api('GET', 'student/certificates');
        $('#list').innerHTML = table(['Период', 'Причина', 'Файл', 'Статус', 'Комментарий куратора'], list.map(c => [
            `${c.date_from} — ${c.date_to}`, esc(c.description),
            c.file_name ? `<a href="api/student/certificates/${c.id}/file" target="_blank">${esc(c.file_name)}</a>` : '—',
            CERT_NAMES[c.status], esc(c.curator_comment || '')]));
    };
    bindForm('fc', 'POST', 'student/certificates', async () => {
        $('#fc').reset();
        await load();
    }, true);
    await run(load);
}

/* ================= КАРКАС ================= */

const MENUS = {
    ADMIN: [['users', 'Учётные записи', vUsers], ['dict', 'Справочники', vDict], ['assign', 'Назначения', vAssign],
        ['import', 'Импорт студентов', vImport], ['report', 'Отчёт по группе', vReport], ['risk', 'Зона риска', vRisk],
        ['certs', 'Справки', vCertsCurator], ['notif', 'Уведомления', vNotif]],
    TEACHER: [['lessons', 'Занятия и посещаемость', vLessons], ['journal', 'Журнал и оценки', vJournal],
        ['notif', 'Уведомления', vNotif]],
    CURATOR: [['report', 'Отчёт по группе', vReport], ['risk', 'Зона риска', vRisk], ['certs', 'Справки', vCertsCurator],
        ['notif', 'Уведомления', vNotif]],
    STUDENT: [['overview', 'Мои оценки и посещаемость', vStudentOverview], ['schedule', 'Расписание', vSchedule],
        ['certs', 'Справки', vCertsStudent], ['notif', 'Уведомления', vNotif]]
};

(async function init() {
    const showError = msg => {
        const v = $('#view');
        if (v) v.innerHTML = `<div class="empty">Ошибка: ${esc(msg)}</div>`;
    };

    try {
        ME = await api('GET', 'auth/me');
    } catch (e) {
        showError(e.message);
        return;
    }

    try {
        const who = $('#who');
        if (who) who.textContent = `${ME.fullName} · ${ROLE_NAMES[ME.role]}`;

        const menu = MENUS[ME.role] || [];
        $('#nav').innerHTML = menu.map((m, i) => `<button data-i="${i}">${m[1]}</button>`).join('');

        const select = i => {
            document.querySelectorAll('#nav button').forEach((b, j) => b.classList.toggle('active', j === i));
            run(menu[i][2]);
        };

        $('#nav').onclick = e => {
            const b = e.target.closest('button');
            if (b) select(+b.dataset.i);
        };

        const logout = $('#logout');
        if (logout) {
            logout.onclick = async () => {
                await api('POST', 'auth/logout').catch(() => {});
                location.href = 'index.html';
            };
        }

        select(0);
    } catch (e) {
        showError(e.message);
        console.error(e);
    }
})();