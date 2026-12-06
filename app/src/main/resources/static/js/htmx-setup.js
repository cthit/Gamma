// Replaces the htmx 1 loading-states extension, which has no htmx 4 version.
// While a request has been in flight longer than body[data-loading-delay] ms,
// [data-loading-disable] elements are disabled and [data-loading] elements get
// their data-loading-class added.
(function () {
    var pending = new WeakSet();
    var activeRequests = 0;
    var timer = null;
    var undo = [];

    function startLoading() {
        document.querySelectorAll("[data-loading-disable]").forEach(function (elt) {
            if (!elt.disabled) {
                elt.disabled = true;
                undo.push(function () { elt.disabled = false; });
            }
        });
        document.querySelectorAll("[data-loading]").forEach(function (elt) {
            var cls = elt.dataset.loadingClass;
            if (cls) {
                elt.classList.add(cls);
                undo.push(function () { elt.classList.remove(cls); });
            }
        });
    }

    function stopLoading() {
        clearTimeout(timer);
        timer = null;
        undo.forEach(function (fn) { fn(); });
        undo = [];
    }

    document.addEventListener("htmx:before:request", function (evt) {
        pending.add(evt.detail.ctx);
        if (activeRequests++ === 0) {
            var delay = parseInt(document.body.dataset.loadingDelay || "0", 10);
            timer = setTimeout(startLoading, delay);
        }
    });

    document.addEventListener("htmx:finally:request", function (evt) {
        if (!pending.delete(evt.detail.ctx)) return;
        if (--activeRequests === 0) stopLoading();
    });

    // Shows an error alert the same way as the server rendered common/alert :: error.
    function showErrorAlert(text) {
        var alerts = document.getElementById("alerts");
        if (!alerts) return;
        var alert = document.createElement("div");
        alert.setAttribute("role", "alert");
        alert.className = "toast toast--error";
        alert.style.opacity = "0";
        var icon = document.createElement("span");
        icon.className = "toast__icon icon icon--warning";
        icon.setAttribute("aria-hidden", "true");
        var message = document.createElement("span");
        message.className = "toast__text";
        message.textContent = text;
        alert.append(icon, message);
        alert.setAttribute("_", "on load transition *opacity to 1 then wait 7s then transition *opacity to 0 then remove me");
        alerts.prepend(alert);
        if (window._hyperscript) {
            _hyperscript.processNode(alert);
        } else {
            alert.style.opacity = "1";
        }
    }

    // File inputs with data-max-size (in bytes) reject files that are too
    // large before they are uploaded. Runs in the capture phase so that the
    // input's own change handler (which enables the upload button) never sees
    // the rejected file.
    document.addEventListener("change", function (evt) {
        var input = evt.target;
        if (!(input instanceof HTMLInputElement) || input.type !== "file") return;
        var maxSize = parseInt(input.dataset.maxSize || "", 10);
        if (isNaN(maxSize)) return;

        var tooLarge = Array.prototype.some.call(input.files || [], function (file) {
            return file.size > maxSize;
        });
        if (!tooLarge) return;

        evt.stopPropagation();
        input.value = "";
        if (input.form && input.form.id) {
            document.querySelectorAll('button[form="' + input.form.id + '"], #' + CSS.escape(input.form.id) + ' button').forEach(function (button) {
                button.disabled = true;
            });
        }
        showErrorAlert(input.dataset.maxSizeMessage || "The file is too large.");
    }, true);

    // Gamma answers a too large upload with an alert (HX-Retarget: #alerts).
    // A 413 without that header comes from something in front of Gamma, like a
    // reverse proxy, and its error page must not be swapped into the page.
    document.addEventListener("htmx:after:request", function (evt) {
        var ctx = evt.detail.ctx;
        if (ctx.response && ctx.response.status === 413 && !(ctx.hx && ctx.hx.retarget)) {
            evt.preventDefault();
            showErrorAlert("The file is too large.");
        }
    });

    // A server may close the connection instead of reading a large upload,
    // which makes the request fail without a response.
    document.addEventListener("htmx:error", function (evt) {
        var ctx = evt.detail.ctx;
        if (ctx && !ctx.response && ctx.request && ctx.request.body instanceof FormData) {
            showErrorAlert("The upload failed. Is the file too large?");
        }
    });

    // Marks the navigation link of the current page, so it is both styled and
    // announced as the current page (aria-current).
    function markCurrentNavLink() {
        document.querySelectorAll(".app-nav__link").forEach(function (link) {
            // data-nav-match lists path prefixes that also belong to the link,
            // so /super-groups/<id> marks Groups.
            var prefixes = (link.dataset.navMatch || "").split(" ").filter(Boolean);
            var path = window.location.pathname;
            var current = link.origin === window.location.origin && (link.pathname === path
                || prefixes.some(function (prefix) { return path === prefix || path.startsWith(prefix + "/"); }));
            if (current) {
                link.setAttribute("aria-current", "page");
            } else {
                link.removeAttribute("aria-current");
            }
        });
    }
    document.addEventListener("DOMContentLoaded", markCurrentNavLink);
    document.addEventListener("htmx:after:swap", markCurrentNavLink);
    document.addEventListener("htmx:after:history:update", markCurrentNavLink);
    window.addEventListener("popstate", markCurrentNavLink);

    // htmx 4 always runs <script> tags in swapped content; keep the htmx 1
    // allowScriptTags: false behaviour.
    document.addEventListener("htmx:before:swap", function (evt) {
        evt.detail.tasks.forEach(function (task) {
            task.fragment?.querySelectorAll?.("script").forEach(function (script) {
                script.remove();
            });
        });
    });
})();

// Hover preload (hx-preload) sends the fields of the form a boosted link sits in
// along with the prefetch, typed passwords and tokens included. Links inside
// forms are still boosted, just not preloaded. Registered after hx-preload, so
// this runs once its listeners are attached.
htmx.registerExtension("gamma-no-preload-in-forms", {
    htmx_after_init: function (elt) {
        var props = elt._htmx;
        if (!props || !props.preloadListener || !elt.closest || !elt.closest("form")) return;
        props.preloadEvents.forEach(function (name) {
            elt.removeEventListener(name, props.preloadListener);
        });
        delete props.preloadListener;
        delete props.preloadEvents;
    }
});

// Safari doesn't focus a button on click. Without this, the field loses focus on
// mousedown and the Save button, shown only while editing, is gone before the click.
document.addEventListener("mousedown", function (evt) {
    if (evt.target.closest && evt.target.closest(".funedit__save")) evt.preventDefault();
});

// What you searched for stays in this browser only until you sign out.
document.addEventListener("submit", function (evt) {
    var form = evt.target;
    if (form && form.getAttribute && /\/logout$/.test(form.getAttribute("action") || "")) {
        try { localStorage.removeItem("gamma-search-recent"); } catch (e) { /* no storage */ }
    }
}, true);
