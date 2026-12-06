// Picking a person out of everyone in Gamma (#957).
//
// <select data-user-picker> becomes a search box: type a nick, a name or a
// cid and pick from the matches. The select stays in the form, hidden, and
// holds the value, so forms and the scripts that name their rows
// (reorder.js) work as before. Names and cids come from the search index
// (search.js), so "jim halpert" finds Big Tuna even when the options only
// show nicks.
//
// <input data-row-filter aria-controls="tbody-id"> hides the rows of a
// table that don't match, for long lists of people with a checkbox each.
(function () {
    'use strict';

    const MAX_SHOWN = 50;
    const fold = s => String(s || '').normalize('NFD').replace(/[̀-ͯ]/g, '').toLowerCase();
    const words = s => fold(s).split(/[\s\-_.'’@()]+/).filter(Boolean);

    // Every word typed must start a word of the name or nick, or be part of the cid.
    function matches(query, text, cid) {
        // The query is split like the names are, so "pam-pam" finds Pam-Pam.
        const tokens = words(query);
        const own = words(text);
        return tokens.every(token => fold(cid).includes(token) || own.some(word => word.startsWith(token)));
    }

    let people = null;
    function loadPeople() {
        if (people) return people;
        const search = window.GammaSearch;
        people = search && search.load
            ? search.load().then(() => Object.fromEntries((search.data?.people || []).map(p => [p.id, p])), () => ({}))
            : Promise.resolve({});
        return people;
    }

    let next = 0;

    function enhance(select) {
        if (select.dataset.userPickerReady) return;
        select.dataset.userPickerReady = 'true';

        const id = `user-picker-${++next}`;
        const label = select.getAttribute('aria-label') || 'Person';

        const box = document.createElement('div');
        box.className = 'picker';
        box.innerHTML = `
            <span class="icon icon--search picker__icon" aria-hidden="true"></span>
            <input class="input picker__input" type="text" role="combobox" autocomplete="off" spellcheck="false"
                   aria-autocomplete="list" aria-expanded="false" aria-controls="${id}"
                   placeholder="Search by name, nick or cid">
            <ul class="picker__list" role="listbox" id="${id}" hidden></ul>`;
        const input = box.querySelector('input');
        const list = box.querySelector('ul');
        input.setAttribute('aria-label', label);
        list.setAttribute('aria-label', label);
        if (select.required || select.dataset.userPickerRequired !== undefined) input.required = true;
        // The select is hidden, so the browser can't point at it when it is empty.
        select.required = false;

        select.hidden = true;
        select.setAttribute('aria-hidden', 'true');
        select.tabIndex = -1;
        select.after(box);
        const options = () => Array.from(select.options).filter(o => o.value);
        const chosenText = () => {
            const o = select.selectedOptions[0];
            return o && o.value ? o.textContent.trim() : '';
        };
        input.value = chosenText();

        let shown = [];
        let active = -1;
        let byId = {};

        function render() {
            const q = input.value;
            const all = options();
            const typed = q.trim() && q.trim() !== chosenText();
            const hits = typed
                ? all.filter(o => {
                    const p = byId[o.value];
                    const text = p ? `${o.textContent} ${p.nick} ${p.firstName} ${p.lastName}` : o.textContent;
                    return matches(q, text, p ? p.cid : '');
                })
                : all;
            shown = hits.slice(0, MAX_SHOWN);
            // The first match is highlighted only once something is typed, so
            // Enter in a box that already holds a person sends the form.
            active = typed && shown.length ? 0 : -1;
            list.innerHTML = '';
            shown.forEach((o, i) => {
                const p = byId[o.value];
                const li = document.createElement('li');
                li.className = 'picker__option';
                li.id = `${id}-${i}`;
                li.setAttribute('role', 'option');
                li.dataset.index = String(i);
                const nick = document.createElement('span');
                nick.className = 'picker__nick';
                nick.textContent = o.textContent.trim();
                li.appendChild(nick);
                if (p) {
                    const name = document.createElement('span');
                    name.className = 'picker__name';
                    name.textContent = `${p.firstName} ${p.lastName} · ${p.cid}`;
                    li.appendChild(name);
                }
                list.appendChild(li);
            });
            if (!shown.length) {
                const li = document.createElement('li');
                li.className = 'picker__empty';
                li.textContent = 'No one found';
                list.appendChild(li);
            } else if (hits.length > shown.length) {
                const li = document.createElement('li');
                li.className = 'picker__empty';
                li.textContent = `${hits.length - shown.length} more, keep typing`;
                list.appendChild(li);
            }
            paintActive();
        }

        function paintActive() {
            list.querySelectorAll('[role=option]').forEach((li, i) => li.setAttribute('aria-selected', String(i === active)));
            if (active >= 0) {
                input.setAttribute('aria-activedescendant', `${id}-${active}`);
                list.children[active]?.scrollIntoView({ block: 'nearest' });
            } else {
                input.removeAttribute('aria-activedescendant');
            }
        }

        function open() {
            if (!list.hidden) return;
            loadPeople().then(map => { byId = map; if (!list.hidden) render(); });
            list.hidden = false;
            input.setAttribute('aria-expanded', 'true');
            render();
        }

        function close() {
            list.hidden = true;
            input.setAttribute('aria-expanded', 'false');
            input.removeAttribute('aria-activedescendant');
        }

        function choose(i) {
            const o = shown[i];
            if (!o) return;
            select.value = o.value;
            select.dispatchEvent(new Event('change', { bubbles: true }));
            input.value = o.textContent.trim();
            input.setCustomValidity('');
            close();
        }

        input.addEventListener('focus', () => { input.select(); open(); });
        input.addEventListener('click', open);
        input.addEventListener('input', () => {
            if (!input.value.trim()) { select.value = ''; }
            list.hidden ? open() : render();
        });
        input.addEventListener('keydown', e => {
            if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
                e.preventDefault();
                if (list.hidden) { open(); return; }
                if (!shown.length) return;
                active = (active + (e.key === 'ArrowDown' ? 1 : -1) + shown.length) % shown.length;
                paintActive();
            } else if (e.key === 'Enter') {
                if (!list.hidden && active >= 0) { e.preventDefault(); choose(active); }
                else if (!list.hidden) { input.value = chosenText(); close(); }
            } else if (e.key === 'Escape') {
                if (!list.hidden) { e.preventDefault(); e.stopPropagation(); input.value = chosenText(); close(); }
            } else if (e.key === 'Tab' && !list.hidden && input.value.trim() && input.value !== chosenText() && active >= 0) {
                choose(active);
            }
        });
        // Choose on click, so dragging a finger over the list scrolls it instead
        // of picking whoever is under it. Holding the mouse down on the list
        // keeps the focus in the search box until then.
        list.addEventListener('mousedown', e => e.preventDefault());
        list.addEventListener('click', e => {
            const li = e.target.closest('[role=option]');
            if (!li) return;
            choose(Number(li.dataset.index));
        });
        input.addEventListener('blur', () => {
            // Text that isn't a pick goes back to the person picked.
            input.value = chosenText();
            close();
        });
    }

    function enhanceAll(root) {
        (root || document).querySelectorAll('select[data-user-picker]').forEach(enhance);
    }

    document.addEventListener('DOMContentLoaded', () => enhanceAll());
    document.addEventListener('htmx:after:swap', () => enhanceAll());
    if (document.readyState !== 'loading') enhanceAll();

    // ---------- filtering a table of people ----------
    document.addEventListener('input', e => {
        const input = e.target.closest && e.target.closest('[data-row-filter]');
        if (!input) return;
        const body = document.getElementById(input.getAttribute('aria-controls'));
        if (!body) return;
        let shown = 0;
        body.querySelectorAll('tr').forEach(row => {
            const match = matches(input.value, row.dataset.search || row.textContent, row.dataset.cid || '');
            row.hidden = !match;
            if (match) shown++;
        });
        const empty = input.form?.querySelector('[data-row-filter-empty]');
        if (empty) empty.hidden = shown > 0;
    });
    // Enter in the filter would save the form.
    document.addEventListener('keydown', e => {
        if (e.key === 'Enter' && e.target.closest && e.target.closest('[data-row-filter]')) e.preventDefault();
    });
})();
