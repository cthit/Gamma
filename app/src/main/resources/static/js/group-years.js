// The year control of the group forms (common/group-years.html): shows the
// second year of a two-year term and the name people will see, such as
// "digIT 25" or "RevisIT 25/26", as the admin types.
(function () {
    // The same as GroupYears.label(): "25" for one year, "25/26" for two.
    function label(kind, start) {
        if (kind === 'none' || !Number.isInteger(start)) {
            return '';
        }
        const short = function (year) { return String(year % 100).padStart(2, '0'); };
        return kind === 'two' ? short(start) + '/' + short(start + 1) : short(start);
    }

    function paint(fieldset) {
        const form = fieldset.form;
        const checked = fieldset.querySelector('input[type="radio"]:checked');
        const kind = checked ? checked.value : 'none';
        const start = parseInt(fieldset.querySelector('.years__start').value, 10);
        const base = form && form.elements.prettyName ? form.elements.prettyName.value.trim() : '';
        const years = label(kind, start);

        fieldset.dataset.kind = kind;
        // Without years the first year is hidden; disabled, a leftover value in
        // it can't stop the form from being sent.
        fieldset.querySelector('.years__start').disabled = kind === 'none';
        fieldset.querySelector('[data-group-years-end]').textContent =
            kind === 'two' && Number.isInteger(start) ? '– ' + (start + 1) : '';
        fieldset.querySelector('[data-group-years-name]').textContent =
            base ? (base + ' ' + years).trim() : '';
    }

    function paintAll(root) {
        root.querySelectorAll('[data-group-years]').forEach(paint);
    }

    document.addEventListener('input', function (event) {
        const form = event.target.form;
        if (form) {
            form.querySelectorAll('[data-group-years]').forEach(paint);
        }
    });
    document.addEventListener('change', function (event) {
        const fieldset = event.target.closest && event.target.closest('[data-group-years]');
        if (fieldset) {
            paint(fieldset);
        }
    });
    // Picking a super group on the create form asks the server for the next
    // group's name and year. Fields the admin has changed are left alone: only
    // those still holding the previous suggestion (or nothing) are replaced.
    // A form that comes back from the server with errors holds what the admin
    // typed, so nothing in it counts as a suggestion. A form opened for a super
    // group (?superGroup=) holds the server's suggestion and follows the select.
    function remember(form) {
        const typed = form.dataset.suggestionsSeeded === undefined
            && form.querySelector('[aria-invalid="true"], .field__error') !== null;
        form.dataset.suggestionsSeeded = 'true';
        ['name', 'prettyName', 'yearStart'].forEach(function (field) {
            const input = form.elements[field];
            if (input && input.dataset.suggested === undefined) {
                input.dataset.suggested = typed ? '' : input.value;
            }
        });
        const fieldset = form.querySelector('[data-group-years]');
        if (fieldset && fieldset.dataset.suggestedKind === undefined) {
            const checked = fieldset.querySelector('input[type="radio"]:checked');
            fieldset.dataset.suggestedKind = typed ? '' : (checked ? checked.value : 'none');
        }
    }

    function untouched(input) {
        return input.value === '' || input.value === input.dataset.suggested;
    }

    function suggest(select) {
        const form = select.form;
        remember(form);
        const requested = select.value;
        const url = select.dataset.groupSuggest + '?superGroup=' + encodeURIComponent(requested);
        fetch(url, { headers: { Accept: 'application/json' }, credentials: 'same-origin' })
            .then(function (response) { return response.ok ? response.json() : null; })
            .then(function (next) {
                // A slower answer for a super group no longer chosen is dropped.
                if (!next || select.form !== form || select.value !== requested) {
                    return;
                }
                const fieldset = form.querySelector('[data-group-years]');
                const checked = fieldset.querySelector('input[type="radio"]:checked');
                const kindUntouched = !checked || checked.value === fieldset.dataset.suggestedKind;
                const yearInput = form.elements.yearStart;
                const yearUntouched = untouched(yearInput);

                ['name', 'prettyName'].forEach(function (field) {
                    const input = form.elements[field];
                    if (untouched(input)) {
                        input.value = next[field] || '';
                        input.dataset.suggested = input.value;
                    }
                });
                if (kindUntouched && yearUntouched) {
                    const radio = fieldset.querySelector('input[type="radio"][value="' + next.yearKind + '"]');
                    if (radio) {
                        radio.checked = true;
                    }
                    fieldset.dataset.suggestedKind = next.yearKind;
                    yearInput.value = next.yearStart == null ? '' : String(next.yearStart);
                    yearInput.dataset.suggested = yearInput.value;
                }
                paint(fieldset);
            })
            .catch(function () { /* Keep what is there; the admin can type it. */ });
    }

    document.addEventListener('change', function (event) {
        if (event.target.matches && event.target.matches('select[data-group-suggest]')) {
            suggest(event.target);
        }
    });
    function rememberAll(root) {
        root.querySelectorAll('select[data-group-suggest]').forEach(function (select) {
            remember(select.form);
            // A new form suggests for the super group it starts with.
            const form = select.form;
            if (!select.dataset.suggestedOnLoad && select.value
                && !form.elements.name.value && !form.elements.prettyName.value) {
                select.dataset.suggestedOnLoad = 'true';
                suggest(select);
            }
        });
    }

    document.addEventListener('DOMContentLoaded', function () { paintAll(document); rememberAll(document); });
    document.addEventListener('htmx:after:swap', function () { paintAll(document); rememberAll(document); });
})();
