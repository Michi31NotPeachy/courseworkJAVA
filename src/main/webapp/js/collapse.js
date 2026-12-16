// Формы добавления выносятся в отдельный режим «Добавление».
(function () {
  const view = document.getElementById('view');
  if (!view) return;

  const ADD_RE = /^(Добавить|Создать|Назначить|Импорт|Импортировать|Загрузить|Новая|Новый|Новое)/i;

  const isTable = el => el.matches('table') || !!el.querySelector('table');
  const hasField = el => el.matches('input, select, textarea') || !!el.querySelector('input, select, textarea');

  function findAddButton(card) {
    return Array.from(card.querySelectorAll('button')).find(b =>
      !b.closest('table') && ADD_RE.test(b.textContent.trim()));
  }

  // Возвращает элементы формы (до кнопки, но не таблицу) и саму кнопку
  function extractForm(card) {
    const kids = Array.from(card.children).filter(el => el.tagName !== 'H2');
    const btn = findAddButton(card);
    if (!btn) return null;

    const idx = kids.findIndex(el => el.contains(btn));
    if (idx < 0 || isTable(kids[idx])) return null;

    // идём назад от кнопки, пока не встретим таблицу
    let start = idx;
    while (start - 1 >= 0 && !isTable(kids[start - 1])) start--;

    const group = kids.slice(start, idx + 1);
    if (!group.some(hasField)) return null;
    return { group, btn };
  }

  function enhance() {
    // уже обработано (панель на месте) — выходим, чтобы не зациклиться
    if (view.querySelector(':scope > .viewbar')) return;
    delete view.dataset.mode;

    const cards = Array.from(view.querySelectorAll(':scope > .card'));
    const addCards = [];
    let btnText = '';

    cards.forEach(card => {
      const f = extractForm(card);
      if (!f) return;

      const h2 = card.querySelector(':scope > h2');
      const add = document.createElement('section');
      add.className = 'card is-add';
      if (h2) add.appendChild(h2.cloneNode(true));
      f.group.forEach(el => add.appendChild(el));
      addCards.push(add);

      if (!btnText) btnText = f.btn.textContent.trim();

      // если в карточке после переноса осталась только заголовок — убираем её
      if (!Array.from(card.children).some(el => el.tagName !== 'H2')) card.remove();
    });

    if (!addCards.length) return;

    addCards.forEach(c => view.appendChild(c));

    const bar = document.createElement('div');
    bar.className = 'viewbar';
    const label = document.createElement('span');
    label.className = 'viewbar-label';
    const toggle = document.createElement('button');
    toggle.type = 'button';
    bar.append(label, toggle);
    view.insertBefore(bar, view.firstChild);

    const addText = addCards.length === 1 ? btnText : 'Добавить';
    let mode = 'list';

    function render() {
      view.dataset.mode = mode;
      if (mode === 'add') {
        label.textContent = 'Добавление';
        toggle.textContent = '← К списку';
        toggle.className = 'secondary';
      } else {
        label.textContent = 'Список';
        toggle.textContent = '+ ' + addText;
        toggle.className = '';
      }
    }

    toggle.addEventListener('click', () => {
      mode = mode === 'add' ? 'list' : 'add';
      render();
    });

    render();
  }

  new MutationObserver(enhance).observe(view, { childList: true, subtree: true });
  enhance();
})();