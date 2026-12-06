// Search everywhere: a keyboard-first dialog that finds people, groups, posts,
// pages and admin tools. Opened with Ctrl/Cmd K, "/" or the search field in
// the header. The index (/search/index) is fetched once per page load and
// searched in the browser, so results update on every key press.
//
// Shortcuts: g h, g g, g p, g s, g a, g m go to a page; ? lists them all.
// No inline handlers or styles, so it works under the Content Security Policy.
(function () {
    'use strict';

    const IS_MAC = /Mac|iPhone|iPad/.test(navigator.platform);
    const MOD = IS_MAC ? '⌘' : 'Ctrl';

    const esc = s => String(s ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[c]);

    // ---------- matching ----------
    // Case and accent insensitive ("ake" finds "Åke"). Every word of the query
    // must match some key, at a word start, inside a word or (from three
    // letters) as a subsequence. Several words also find full names, so
    // "jim halpert" finds Jim Halpert (#959).
    const fold = s => String(s ?? '').normalize('NFD').replace(/[̀-ͯ]/g, '').toLowerCase();

    function matchToken(token, text) {
        const t = fold(text), q = fold(token);
        if (!q) return { score: 0, idx: [] };
        let at = t.indexOf(q);
        if (at !== -1) {
            let word = -1;
            for (let i = at; i !== -1; i = t.indexOf(q, i + 1)) {
                if (i === 0 || /[\s\-_.'’@(/]/.test(t[i - 1])) { word = i; break; }
            }
            if (word !== -1) at = word;
            return { score: (word === 0 ? 10 : word > 0 ? 8 : 5) + q.length / 4, idx: Array.from({ length: q.length }, (_, k) => at + k) };
        }
        if (q.length < 3) return null;
        const idx = [];
        let j = 0;
        for (let i = 0; i < t.length && j < q.length; i++) if (t[i] === q[j]) { idx.push(i); j++; }
        if (j < q.length) return null;
        const span = idx[idx.length - 1] - idx[0] + 1;
        if (span > q.length * 2) return null;
        return { score: 3 - (span - q.length) / q.length, idx };
    }

    function matchItem(query, keys) {
        const tokens = fold(query).split(/\s+/).filter(Boolean);
        if (!tokens.length) return 0;
        let total = 0;
        for (const tok of tokens) {
            let best = null;
            for (const k of keys) {
                const m = matchToken(tok, k);
                if (m && (!best || m.score > best.score)) best = m;
            }
            if (!best) return -1;
            total += best.score;
        }
        if (tokens.length > 1 && keys.some(k => fold(k).includes(tokens.join(' ')))) total += 6;
        return total;
    }

    function highlight(text, query) {
        const marked = new Set();
        for (const tok of fold(query).split(/\s+/).filter(Boolean)) {
            const m = matchToken(tok, text);
            if (m && m.idx.length && m.idx[m.idx.length - 1] - m.idx[0] + 1 <= Math.ceil(tok.length * 1.4)) m.idx.forEach(i => marked.add(i));
        }
        if (!marked.size) return esc(text);
        let out = '', open = false;
        [...String(text)].forEach((ch, i) => {
            const on = marked.has(i);
            if (on && !open) { out += '<mark>'; open = true; }
            if (!on && open) { out += '</mark>'; open = false; }
            out += esc(ch);
        });
        return out + (open ? '</mark>' : '');
    }

    // ---------- the index ----------
    const SCOPES = [
        { id: 'all', label: 'All' },
        { id: 'people', label: 'People', prefix: '@' },
        { id: 'groups', label: 'Groups', prefix: '#' },
        { id: 'posts', label: 'Posts', prefix: '+' },
        { id: 'pages', label: 'Pages', prefix: '/' },
        { id: 'admin', label: 'Admin', prefix: '>', admin: true },
    ];

    const PAGES = [
        ['Home', '/', ['start', 'me', 'my page', 'profile']],
        ['Groups', '/groups', ['committees', 'super groups', 'board', 'societies']],
        ['People', '/users', ['users', 'directory', 'members']],
        ['Your accepted clients', '/me/accepted-clients', ['apps', 'oauth', 'signed in']],
        ['Your clients', '/my-clients', ['apps', 'developer', 'oauth']],
        ['Make a client', '/my-clients/create', ['new client', 'oauth', 'developer']],
        ['Sign in and security', '/me/security', ['password', 'passkey', 'two factor', '2fa', 'authenticator', 'recovery key']],
        ['User agreement', '/user-agreement', ['terms', 'gdpr']],
        ['Delete your account', '/delete-your-account', ['remove', 'gdpr']],
    ];

    const ADMIN = [
        ['Posts', '/posts', ['roles', 'titles']],
        ['Types', '/types', ['super group types']],
        ['Official clients', '/clients', ['oauth', 'apps']],
        ['User clients', '/user-clients', ['oauth', 'apps']],
        ['Api keys', '/api-keys', ['token', 'api']],
        ['Activation codes', '/activation-codes', ['register', 'signup']],
        ['Admins', '/admins', ['administrators']],
        ['Gdpr trained', '/gdpr', ['gdpr']],
        ['Data deletion', '/data-deletion', ['gdpr', 'delete', 'requests']],
        ['Allow lists', '/allow-list', ['cid', 'register']],
        ['Throttling', '/throttling', ['rate limit', 'blocked']],
        ['Create user', '/users/create', ['new user', 'account']],
        ['New super group', '/super-groups/create', ['create super group', 'committee']],
        ['New group', '/groups/create', ['create group', 'new year']],
        ['New post', '/posts/create', ['create post']],
        ['New official client', '/clients/create', ['oauth', 'create client']],
        ['New api key', '/api-keys/create', ['token', 'create api key']],
    ];

    const yy = y => String(y % 100).padStart(2, '0');

    // A group is found by its name and by its years however they are typed:
    // "2023", "23", "23/24", "2023/2024".
    function groupKeys(g) {
        const keys = [g.name, g.baseName];
        for (const y of [g.yearStart, g.yearEnd]) if (y != null) keys.push(String(y), yy(y));
        if (g.yearEnd != null) keys.push(g.years, `${g.yearStart}/${g.yearEnd}`);
        return keys;
    }

    function buildIndex(data) {
        const person = Object.fromEntries(data.people.map(p => [p.id, p]));
        const post = Object.fromEntries(data.posts.map(p => [p.id, p]));
        const group = {};
        const now = {}; // user id -> [{ g, sg, m }] in groups that are current
        for (const sg of data.superGroups) {
            sg.groups.forEach((g, i) => {
                g.superGroup = sg;
                group[g.id] = g;
                // The newest group of a super group that isn't alumni is the current one.
                if (i === 0 && sg.type !== 'alumni') {
                    for (const m of g.members) (now[m.user] ||= []).push({ g, sg, m });
                }
            });
        }
        const lineup = g => [...new Set(g.members.map(m => person[m.user]?.nick).filter(Boolean))].join(', ');

        const items = [];
        for (const p of data.people) {
            const name = `${p.firstName} ${p.lastName}`;
            const current = (now[p.id] || []).map(({ sg, m }) => `${post[m.post]?.enName ?? ''}, ${sg.name}`);
            items.push({
                type: 'people', key: 'person:' + p.id, path: '/users/' + p.id,
                title: name, sub: [p.nick, p.cid, ...current].join(' · '),
                keys: [name, p.firstName, p.lastName, p.nick, p.cid],
                thumb: `<img class="palette__thumb palette__thumb--person" src="/images/user/avatar/${p.id}" alt="" loading="lazy">`,
                alt: { label: 'Copy cid', run: () => copy(p.cid) },
                preview: { kind: 'person', p },
            });
        }
        for (const sg of data.superGroups) {
            const latest = sg.groups[0];
            const single = sg.groups.length === 1;
            const old = sg.type === 'alumni' ? ' is-old' : '';
            items.push({
                type: 'groups', key: 'sg:' + sg.id, path: '/super-groups/' + sg.id,
                title: sg.name, sub: latest ? lineup(latest) : sg.typeLabel,
                // A super group with one group stands in for it, so that group's
                // name and members find it too.
                keys: [sg.name, sg.typeLabel, sg.description,
                    ...(single ? [...groupKeys(latest), ...latest.members.map(m => person[m.user] ? `${person[m.user].firstName} ${person[m.user].lastName}` : '')] : [])],
                thumb: latest
                    ? `<img class="palette__thumb palette__thumb--patch${old}" src="/images/group/avatar/${latest.id}?v=${latest.avatarVersion}" alt="" loading="lazy">`
                    : `<span class="palette__thumb palette__thumb--icon">#</span>`,
                preview: latest ? { kind: 'group', g: latest, sg } : null,
            });
            if (!single) {
                for (const g of sg.groups) {
                    items.push({
                        type: 'groups', key: 'g:' + g.id, path: `/super-groups/${sg.id}#g-${g.id}`, group: g,
                        title: g.name, sub: lineup(g),
                        keys: [...groupKeys(g), sg.name, ...g.members.map(m => person[m.user] ? `${person[m.user].firstName} ${person[m.user].lastName}` : '')],
                        thumb: `<img class="palette__thumb palette__thumb--banner${old}" src="/images/group/banner/${g.id}?v=${g.bannerVersion}" alt="" loading="lazy">`,
                        alt: { label: 'Copy group id', run: () => copy(g.id) },
                        preview: { kind: 'group', g, sg },
                    });
                }
            }
        }
        for (const p of data.posts) {
            items.push({
                type: 'posts', key: 'post:' + p.id, path: '/posts/' + p.id,
                title: p.enName, sub: p.svName,
                keys: [p.enName, p.svName, p.emailPrefix].filter(Boolean),
                thumb: `<span class="palette__thumb palette__thumb--icon">+</span>`,
                alt: p.emailPrefix ? { label: 'Copy email prefix', run: () => copy(p.emailPrefix) } : null,
            });
        }
        for (const [title, path, keys] of PAGES) {
            items.push({ type: 'pages', key: 'page:' + path, path, title, sub: '', keys: [title, ...keys], thumb: `<span class="palette__thumb palette__thumb--icon">/</span>` });
        }
        if (data.me) {
            items.push({ type: 'pages', key: 'page:me', path: '/users/' + data.me, title: 'Your public page', sub: '', keys: ['Your public page', 'profile', person[data.me]?.nick ?? ''], thumb: `<span class="palette__thumb palette__thumb--icon">/</span>` });
        }
        items.push({ type: 'pages', key: 'page:shortcuts', run: () => Palette.cheatsheet(), title: 'Keyboard shortcuts', sub: '', keys: ['Keyboard shortcuts', 'help', 'hotkeys'], thumb: `<span class="palette__thumb palette__thumb--icon">?</span>` });
        items.push({ type: 'pages', key: 'page:logout', run: () => document.querySelector('.app-header__logout')?.requestSubmit(), title: 'Logout', sub: '', keys: ['Logout', 'sign out', 'log out'], thumb: `<span class="palette__thumb palette__thumb--icon">/</span>` });
        if (data.admin) {
            for (const [title, path, keys] of ADMIN) {
                items.push({ type: 'admin', key: 'admin:' + path, path, title, sub: '', keys: [title, ...keys], thumb: `<span class="palette__thumb palette__thumb--admin">&gt;</span>` });
            }
            for (const sg of data.superGroups.filter(s => s.type !== 'alumni')) {
                const title = `New group in ${sg.name}`;
                items.push({ type: 'admin', key: 'admin:new-group:' + sg.id, path: '/groups/create?superGroup=' + sg.id, title, sub: '', keys: [title, 'new year', 'next year', 'start'], thumb: `<span class="palette__thumb palette__thumb--admin">&gt;</span>` });
            }
        }
        return { items, person, post, group, now };
    }

    // ---------- recents ----------
    const RECENT_KEY = 'gamma-search-recent';
    function getRecent() { try { return JSON.parse(localStorage.getItem(RECENT_KEY)) || []; } catch { return []; } }
    function pushRecent(key) { try { localStorage.setItem(RECENT_KEY, JSON.stringify([key, ...getRecent().filter(k => k !== key)].slice(0, 6))); } catch { /* no storage */ } }
    function trackPage() {
        const m = location.pathname.match(/^\/(users|super-groups|posts)\/([0-9a-f-]{36})$/);
        if (m) pushRecent({ users: 'person:', 'super-groups': 'sg:', posts: 'post:' }[m[1]] + m[2]);
    }

    function copy(text) {
        const done = () => Palette.toast(`Copied ${text}`);
        try { navigator.clipboard.writeText(text).then(done, done); } catch { done(); }
    }

    // Follows a link the way a click on a boosted link does, so htmx swaps
    // the page and keeps history.
    function go(path, newTab) {
        if (newTab) { window.open(path, '_blank', 'noopener'); return; }
        const a = document.createElement('a');
        a.href = path;
        a.hidden = true;
        document.body.appendChild(a);
        if (window.htmx) htmx.process(a);
        a.click();
        a.remove();
    }

    // ---------- the dialog ----------
    const Palette = {
        state: { q: '', scope: 'all', active: 0, rows: [] },
        index: null,
        loading: null,

        load() {
            // Pages change while you browse, so an index older than five
            // minutes is fetched again (the old one is used meanwhile).
            if (this.index && Date.now() - this.loadedAt > 5 * 60 * 1000 && !this.loading) {
                this.loading = this.fetchIndex().then(() => { this.loading = null; if (this.d?.open) this.render(); }, () => { this.loading = null; });
            }
            if (this.index) return Promise.resolve(this.index);
            this.loading ||= this.fetchIndex().then(index => { this.loading = null; return index; }, e => { this.loading = null; throw e; });
            return this.loading;
        },

        fetchIndex() {
            return fetch('/search/index', { headers: { Accept: 'application/json' }, credentials: 'same-origin' })
                .then(r => { if (!r.ok) throw new Error(r.status); return r.json(); })
                .then(data => { this.data = data; this.index = buildIndex(data); this.loadedAt = Date.now(); return this.index; });
        },

        // htmx replaces the body when it follows a link, which takes the
        // dialogs with it, so they are built again when they are gone.
        ensure() {
            if (!this.d || !document.body.contains(this.d)) this.build();
        },

        build() {
            const d = document.createElement('dialog');
            d.className = 'palette';
            d.setAttribute('aria-label', 'Search everywhere');
            d.innerHTML = `
                <div class="palette__box">
                    <div class="palette__top">
                        <span class="icon icon--search palette__glass" aria-hidden="true"></span>
                        <span class="palette__scope" hidden></span>
                        <input class="palette__input" role="combobox" aria-expanded="true" aria-controls="palette-list" aria-autocomplete="list" aria-label="Search everywhere" autocomplete="off" spellcheck="false">
                        <button type="button" class="palette__close" data-palette-close aria-label="Close"><kbd>esc</kbd></button>
                    </div>
                    <div class="palette__tabs" role="tablist" aria-label="Filter"></div>
                    <div class="palette__body">
                        <div class="palette__list" id="palette-list" role="listbox" aria-label="Results"></div>
                        <div class="palette__preview" aria-live="polite"></div>
                    </div>
                    <div class="palette__foot"></div>
                </div>`;
            document.body.appendChild(d);
            this.d = d;
            this.input = d.querySelector('.palette__input');
            this.list = d.querySelector('.palette__list');
            this.input.addEventListener('input', () => this.onInput());
            this.input.addEventListener('keydown', e => this.onKey(e));
            d.addEventListener('cancel', e => { e.preventDefault(); this.close(); });
            d.addEventListener('mousedown', e => { if (e.target === d) this.close(); });
            d.addEventListener('click', e => {
                if (e.target.closest('[data-palette-close]')) { this.close(); return; }
                const scope = e.target.closest('[data-scope]');
                if (scope) { this.setScope(scope.dataset.scope); this.input.focus(); return; }
                const row = e.target.closest('[data-i]');
                if (row) this.choose(+row.dataset.i, e.metaKey || e.ctrlKey ? 'tab' : e.shiftKey ? 'alt' : 'open');
            });
            this.list.addEventListener('mousemove', e => {
                const row = e.target.closest('[data-i]');
                if (row && +row.dataset.i !== this.state.active) { this.state.active = +row.dataset.i; this.paintActive(); }
            });

            const c = document.createElement('dialog');
            c.className = 'shortcuts';
            c.setAttribute('aria-labelledby', 'shortcuts-title');
            const keys = [[`${MOD} K`, 'Search everywhere'], ['/', 'Search everywhere'], ['g h', 'Home'], ['g g', 'Groups'], ['g p', 'People'],
                ['g a', 'Your accepted clients'], ['g s', 'Sign in and security'], ['g m', 'Your public page'], ['?', 'This list'],
                ['↑ ↓', 'Move in results'], ['↵', 'Open'], [`${MOD} ↵`, 'Open in a new tab'], ['⇧ ↵', 'Copy cid or id'],
                ['Tab', 'Next filter'], ['@ # + / >', 'People, groups, posts, pages, admin'], ['esc', 'Close']];
            c.innerHTML = `<div class="shortcuts__box"><h2 id="shortcuts-title">Keyboard shortcuts</h2><dl>
                ${keys.map(([k, v]) => `<div><dt>${k.split(' ').map(x => `<kbd>${esc(x)}</kbd>`).join(' ')}</dt><dd>${esc(v)}</dd></div>`).join('')}
                </dl><label class="shortcuts__toggle"><input class="checkbox" type="checkbox" data-single-keys> Shortcuts without ${esc(MOD)}: <kbd>/</kbd>, <kbd>?</kbd> and <kbd>g</kbd> then a letter</label>
                <form method="dialog"><button class="button button--secondary">Close</button></form></div>`;
            // Single key shortcuts can be turned off (WCAG 2.1.4), for example for speech input.
            const toggle = c.querySelector('[data-single-keys]');
            toggle.checked = singleKeys();
            toggle.addEventListener('change', () => setSingleKeys(toggle.checked));
            c.addEventListener('mousedown', e => { if (e.target === c) c.close(); });
            document.body.appendChild(c);
            this.c = c;

            const t = document.createElement('div');
            t.className = 'palette-toast';
            t.setAttribute('role', 'status');
            document.body.appendChild(t);
            this.t = t;
        },

        open(q = '', scope = 'all') {
            this.ensure();
            this.opener = document.activeElement;
            this.state = { q: '', scope: 'all', active: 0, rows: [] };
            this.input.value = q;
            if (!this.d.open) this.d.showModal();
            this.setScope(scope, true);
            this.input.focus();
            if (this.index) { this.onInput(); this.load(); return; }
            this.list.innerHTML = '<p class="palette__empty">Loading…</p>';
            this.load().then(() => { if (this.d.open) this.onInput(); },
                () => { this.list.innerHTML = '<p class="palette__empty">Search isn’t available right now. Try again in a moment.</p>'; });
        },

        close(navigated = false) {
            if (!this.d?.open) return;
            this.d.close();
            const back = navigated ? document.getElementById('main') : this.opener;
            if (back && document.contains(back)) back.focus({ preventScroll: true });
        },

        cheatsheet() {
            this.ensure();
            if (this.d.open) this.close();
            this.c.showModal();
        },

        toast(msg) {
            this.t.textContent = msg;
            this.t.classList.add('is-on');
            clearTimeout(this.toastTimer);
            this.toastTimer = setTimeout(() => this.t.classList.remove('is-on'), 1800);
        },

        scopes() { return SCOPES.filter(s => !s.admin || this.data?.admin); },

        setScope(id, silent) {
            this.state.scope = id;
            const scope = SCOPES.find(s => s.id === id);
            const chip = this.d.querySelector('.palette__scope');
            chip.hidden = id === 'all';
            chip.textContent = scope.label;
            this.input.placeholder = id === 'all' ? 'Search people, groups, posts and pages' : `Search ${scope.label.toLowerCase()}`;
            if (!silent) this.onInput();
        },

        onInput() {
            let q = this.input.value;
            const scope = this.scopes().find(s => s.prefix && q.startsWith(s.prefix));
            if (scope) { q = q.slice(1); this.input.value = q; this.setScope(scope.id, true); }
            this.state.q = q;
            this.state.active = 0;
            if (this.index) this.render();
        },

        results() {
            const { q, scope } = this.state;
            const { items, group } = this.index;
            if (!q.trim()) {
                if (scope !== 'all') return { sections: [items.filter(i => i.type === scope && !i.group).slice(0, 40)], counts: null };
                const byKey = Object.fromEntries(items.map(i => [i.key, i]));
                const mine = (this.index.now[this.data.me] || []).map(({ g, sg }) => byKey['g:' + g.id] || byKey['sg:' + sg.id]);
                const quick = ['page:/', 'page:/me/security', 'page:shortcuts'];
                return {
                    sections: [getRecent().map(k => byKey[k]).filter(Boolean).slice(0, 4), [...new Set(mine.filter(Boolean))], quick.map(k => byKey[k]).filter(Boolean)].filter(s => s.length),
                    counts: null,
                };
            }
            const recent = getRecent();
            // A bare year ("2025" or "25") prefers a group of exactly that one
            // year over a two-year group that only contains it.
            const singleYears = (q.match(/(?<![\d/])\d{2}(?:\d{2})?(?![\d/])/g) || []).map(t => t.length === 2 ? 2000 + +t : +t);
            const scored = [];
            for (const it of items) {
                if (scope !== 'all' && it.type !== scope) continue;
                let s = matchItem(q, it.keys);
                if (s < 0) continue;
                if (it.group && !/\d/.test(q)) s -= 2; // a bare name prefers the super group over each of its groups
                if (recent.includes(it.key)) s += 1;
                const g = it.group;
                if (g && g.yearEnd == null && g.yearStart != null && singleYears.includes(g.yearStart)) s += 1.5;
                scored.push({ it, s });
            }
            // Equal scores: newest group first.
            const created = it => it.group?.createdAt || '';
            scored.sort((a, b) => b.s - a.s || created(b.it).localeCompare(created(a.it)));
            const counts = {};
            for (const { it } of scored) counts[it.type] = (counts[it.type] || 0) + 1;
            const best = type => scored.find(x => x.it.type === type)?.s ?? -99;
            const order = this.scopes().filter(s => s.id !== 'all').map(s => s.id).sort((a, b) => best(b) - best(a));
            const sections = (scope === 'all' ? order : [scope])
                .map(type => scored.filter(x => x.it.type === type).map(x => x.it).slice(0, scope === 'all' ? 5 : 50))
                .filter(s => s.length);
            return { sections, counts };
        },

        render() {
            const { sections, counts } = this.results();
            const { q, scope } = this.state;
            const total = counts ? Object.values(counts).reduce((a, b) => a + b, 0) : null;
            this.d.querySelector('.palette__tabs').innerHTML = this.scopes().map(s => {
                const n = s.id === 'all' ? total : (counts ? counts[s.id] ?? 0 : null);
                return `<button type="button" role="tab" class="palette__tab" aria-selected="${s.id === scope}" data-scope="${s.id}"${n === 0 ? ' data-empty' : ''}>${esc(s.label)}${n != null ? `<span class="palette__count">${n}</span>` : ''}${s.prefix ? `<kbd>${esc(s.prefix)}</kbd>` : ''}</button>`;
            }).join('');
            const rows = [];
            let html = '';
            sections.forEach((section, si) => {
                if (si) html += '<div class="palette__sep" role="presentation"></div>';
                for (const it of section) {
                    const i = rows.length;
                    rows.push(it);
                    html += `<div class="palette__row${it.type === 'admin' ? ' palette__row--admin' : ''}" role="option" id="palette-o${i}" data-i="${i}" aria-selected="false">
                        ${it.thumb}<span class="palette__text"><span class="palette__title">${highlight(it.title, q)}</span>${it.sub ? `<span class="palette__sub">${highlight(it.sub, q)}</span>` : ''}</span>
                        <span class="palette__enter" aria-hidden="true">↵</span></div>`;
                }
            });
            if (!rows.length) {
                html = `<p class="palette__empty">Nothing matches “${esc(q)}”${scope !== 'all' ? ` in ${esc(SCOPES.find(s => s.id === scope).label.toLowerCase())}. <button type="button" class="palette__link" data-scope="all">Search everything</button>` : '.'}</p>`;
            }
            this.list.innerHTML = html;
            this.state.rows = rows;
            this.d.classList.toggle('palette--flat', !rows.some(r => r.preview));
            this.paintActive();
        },

        paintActive() {
            const { rows, active } = this.state;
            this.list.querySelectorAll('.palette__row').forEach(r => r.setAttribute('aria-selected', String(+r.dataset.i === active)));
            const el = this.list.querySelector(`#palette-o${active}`);
            if (el) { this.input.setAttribute('aria-activedescendant', el.id); el.scrollIntoView({ block: 'nearest' }); }
            else this.input.removeAttribute('aria-activedescendant');
            const it = rows[active];
            this.d.querySelector('.palette__foot').innerHTML = `
                <span><kbd>↑</kbd><kbd>↓</kbd> move</span><span><kbd>↵</kbd> open</span>
                ${it?.path ? `<span><kbd>${MOD}</kbd><kbd>↵</kbd> new tab</span>` : ''}
                ${it?.alt ? `<span><kbd>⇧</kbd><kbd>↵</kbd> ${esc(it.alt.label.toLowerCase())}</span>` : ''}
                <span><kbd>Tab</kbd> filter</span><span class="palette__foot-end"><kbd>?</kbd> shortcuts</span>`;
            this.d.querySelector('.palette__preview').innerHTML = it?.preview ? this.preview(it.preview) : '';
        },

        preview(p) {
            const { person, post, now } = this.index;
            if (p.kind === 'person') {
                const u = p.p;
                const memberships = [];
                for (const sg of this.data.superGroups) for (const g of sg.groups) for (const m of g.members) if (m.user === u.id) memberships.push({ g, m });
                return `<div class="preview">
                    <img class="preview__avatar" src="/images/user/avatar/${u.id}" alt="">
                    <p class="preview__title">${esc(u.nick)}</p>
                    <p class="preview__sub">${esc(u.firstName)} ${esc(u.lastName)} <span class="preview__mono">${esc(u.cid)}</span></p>
                    ${memberships.length ? `<ul class="preview__list">${memberships.slice(0, 8).map(({ g, m }) => `<li><span>${esc(g.name)}</span><span class="preview__muted">${esc(post[m.post]?.enName ?? '')}</span></li>`).join('')}</ul>` : ''}
                </div>`;
            }
            if (p.kind === 'group') {
                const g = p.g;
                const old = p.sg.type === 'alumni' ? ' is-old' : '';
                return `<div class="preview">
                    <img class="preview__banner${old}" src="/images/group/banner/${g.id}?v=${g.bannerVersion}" alt="">
                    <p class="preview__title">${esc(g.name)}</p>
                    ${g.members.length ? `<ul class="preview__list">${g.members.map(m => `<li><span>${esc(person[m.user]?.nick ?? '')}</span><span class="preview__muted">${esc(post[m.post]?.enName ?? '')}</span></li>`).join('')}</ul>` : ''}
                </div>`;
            }
            return '';
        },

        onKey(e) {
            const st = this.state, n = st.rows.length;
            if (e.key === 'ArrowDown' || (e.ctrlKey && e.key === 'n')) { e.preventDefault(); st.active = n ? (st.active + 1) % n : 0; this.paintActive(); }
            else if (e.key === 'ArrowUp' || (e.ctrlKey && e.key === 'p')) { e.preventDefault(); st.active = n ? (st.active - 1 + n) % n : 0; this.paintActive(); }
            else if (e.key === 'Enter') { e.preventDefault(); if (n) this.choose(st.active, e.metaKey || e.ctrlKey ? 'tab' : e.shiftKey ? 'alt' : 'open'); }
            else if (e.key === 'Tab') {
                e.preventDefault();
                const ids = this.scopes().map(s => s.id), i = ids.indexOf(st.scope);
                this.setScope(ids[(i + (e.shiftKey ? -1 : 1) + ids.length) % ids.length]);
            }
            else if (e.key === 'Backspace' && !this.input.value && st.scope !== 'all') { e.preventDefault(); this.setScope('all'); }
            else if (e.key === '?' && !this.input.value) { e.preventDefault(); this.cheatsheet(); }
        },

        choose(i, how) {
            const it = this.state.rows[i];
            if (!it) return;
            if (how === 'alt') { it.alt?.run(); return; }
            if (it.run) { this.close(); it.run(); return; }
            if (!it.path) return;
            if (how === 'tab') { go(it.path, true); return; }
            pushRecent(it.key);
            this.close(true);
            go(it.path);
        },
    };

    // ---------- global shortcuts ----------
    // Remembered per browser; on unless turned off in the shortcuts list.
    const SINGLE_KEYS = 'gamma.singleKeyShortcuts';
    function singleKeys() {
        try { return localStorage.getItem(SINGLE_KEYS) !== 'off'; } catch (e) { return true; }
    }
    function setSingleKeys(on) {
        try { if (on) localStorage.removeItem(SINGLE_KEYS); else localStorage.setItem(SINGLE_KEYS, 'off'); } catch (e) { /* not remembered */ }
    }

    let chordAt = 0;
    document.addEventListener('keydown', e => {
        if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === 'k') {
            if (!document.querySelector('[data-palette-open]')) return; // signed out
            e.preventDefault();
            Palette.d?.open && document.body.contains(Palette.d) ? Palette.close() : Palette.open();
            return;
        }
        const el = document.activeElement;
        const typing = el && (/INPUT|TEXTAREA|SELECT/.test(el.tagName) || el.isContentEditable);
        if (typing || document.querySelector('dialog[open]') || e.metaKey || e.ctrlKey || e.altKey) return;
        if (!document.querySelector('[data-palette-open]')) return;
        if (!singleKeys()) return;
        if (chordAt && Date.now() - chordAt < 1200) {
            chordAt = 0;
            const me = Palette.data?.me ?? document.querySelector('[data-me]')?.dataset.me;
            const to = { h: '/', g: '/groups', p: '/users', a: '/me/accepted-clients', s: '/me/security', m: me ? '/users/' + me : null }[e.key];
            if (to) { e.preventDefault(); go(to); }
            return;
        }
        if (e.key === 'g') { chordAt = Date.now(); return; }
        if (e.key === '/') { e.preventDefault(); Palette.open(); return; }
        if (e.key === '?') { e.preventDefault(); Palette.cheatsheet(); }
    });

    document.addEventListener('click', e => {
        const opener = e.target.closest?.('[data-palette-open]');
        if (opener) { e.preventDefault(); Palette.open(opener.dataset.q || '', opener.dataset.scope || 'all'); }
    });

    // Fetch the index as soon as someone points at the search field.
    document.addEventListener('pointerover', e => { if (e.target.closest?.('[data-palette-open]')) Palette.load().catch(() => {}); });

    function paintShortcut() {
        document.querySelectorAll('[data-palette-kbd]').forEach(k => { k.textContent = `${MOD} K`; });
        trackPage();
    }
    document.addEventListener('DOMContentLoaded', paintShortcut);
    document.addEventListener('htmx:after:swap', paintShortcut);
    window.addEventListener('popstate', trackPage);

    window.GammaSearch = Palette;
})();
