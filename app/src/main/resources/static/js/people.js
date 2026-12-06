// Filters the people page as you type, the same way as the server does for
// ?q= (PeopleSearch.java): every word must start a word of the name or nick,
// or be part of the cid. Case and accents don't matter, so "jim halpert",
// "halpert" and "jhal" all find Jim Halpert.
(function () {
    const fold = s => String(s || '').normalize('NFD').replace(/[̀-ͯ]/g, '').toLowerCase();

    function matches(text, cid, query) {
        const words = fold(text).split(/[\s\-_.'’]+/).filter(Boolean);
        return fold(query).trim().split(/[\s\-_.'’]+/).filter(Boolean)
            .every(token => fold(cid).includes(token) || words.some(word => word.startsWith(token)));
    }

    document.addEventListener('input', function (event) {
        const input = event.target.closest && event.target.closest('[data-people-filter]');
        if (!input) return;
        const rows = document.querySelectorAll('[data-people-list] > li');
        let shown = 0;
        rows.forEach(function (row) {
            const text = row.dataset.search || '';
            const cid = text.slice(text.lastIndexOf(' ') + 1);
            const match = matches(text, cid, input.value);
            row.hidden = !match;
            if (match) shown++;
        });
        const empty = document.querySelector('[data-people-empty]');
        if (empty) empty.hidden = shown > 0;
        // Keep the search in the address, so it survives a reload and can be shared.
        const url = new URL(location.href);
        if (input.value.trim()) url.searchParams.set('q', input.value.trim()); else url.searchParams.delete('q');
        history.replaceState(history.state, '', url);
    });
})();
