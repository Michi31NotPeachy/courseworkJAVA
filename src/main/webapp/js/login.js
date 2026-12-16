// Демо-аккаунты: нажатие подставляет логин и пароль в поля формы
document.querySelectorAll('.demo').forEach(btn => {
    btn.addEventListener('click', () => {
        document.getElementById('login').value = btn.dataset.login;
        document.getElementById('password').value = btn.dataset.password;
        document.getElementById('msg').textContent = '';
    });
});

// Отправка формы входа на сервлет /api/auth/login
document.getElementById('loginForm').addEventListener('submit', async (e) => {
    e.preventDefault();
    const msg = document.getElementById('msg');
    msg.textContent = '';
    try {
        const res = await fetch('api/auth/login', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({
                login: document.getElementById('login').value.trim(),
                password: document.getElementById('password').value
            })
        });
        const data = await res.json();
        if (!res.ok) {
            msg.textContent = data.error || 'Ошибка входа';
            return;
        }
        location.href = 'app.html';
    } catch (err) {
        msg.textContent = 'Нет связи с сервером: ' + err.message;
    }
});
