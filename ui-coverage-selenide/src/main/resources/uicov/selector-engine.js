// selector-engine.js — shared in-browser engine for UiAssistantForAQA.
//
// Installs window.__uicov once per document. Used by:
//   * DOM inventory scan (coverage denominator),
//   * element resolution on interaction,
//   * the inspector / PageObject generator.
//
// Java side: ru.negorkin.uicoverage.selenide.engine.SelectorEngine.
// "__UICOV_VERSION__" is replaced with a hash of this file so a changed engine
// re-installs itself in a page that still holds an old copy.
(function () {
    var VERSION = "__UICOV_VERSION__";
    if (window.__uicov && window.__uicov.version === VERSION) return;

    // ── configuration ────────────────────────────────────────────────────────

    var TESTID_ATTRS = ["data-testid", "data-test-id", "data-qa", "data-test", "data-cy"];

    var DEFAULT_ELEMENT_SELECTOR =
        "button,a[href],input,select,textarea,[role=button],[role=link],[role=tab]," +
        "[role=menuitem],[role=checkbox],[role=radio],[role=switch],[role=combobox]," +
        "[contenteditable=true],[data-testid]";

    var GENERATED_ID = [
        /^(:r[0-9a-z]*:|\u00abr[0-9a-z]*\u00bb|_r_[0-9a-z]+_)(-[\w-]*)?$/i, // React useId: 18 / 19.0 / 19.2+ (+ derived)
        /^ember\d+$/i,
        /^mat-[\w-]*\d+$/i,                                  // Angular Material
        /^(ng|react|rc|radix|headlessui|downshift|mui|el|vs?|cdk|ui|id)[-_][\w-]*\d+$/i,
        /^[0-9a-f]{8}-[0-9a-f]{4}-/i,                        // uuid
        /\d{4,}/,                                            // long digit runs
        /^\d/
    ];

    var JUNK_CLASS = [
        /^css-[a-z0-9]+$/i,                                  // emotion
        /^sc-[a-z0-9]+$/i,                                   // styled-components
        /^jss\d+$/i,
        /^makeStyles-/,
        /__[A-Za-z0-9_-]{5,}$/,                              // CSS modules: Button_root__a8f3k
        /^_/,
        /\d{3,}/,
        /^(active|selected|disabled|focus|focused|hover|open|opened|show|shown|visible|hidden|collapsed|expanded|checked)$/i,
        /^(is|has|ng|v)-/i
    ];

    var CONTAINER_SELECTOR =
        "dialog,[role=dialog],[role=alertdialog],[aria-modal=true],.modal,.popup,.drawer," +
        "form,fieldset,[role=tabpanel],[role=region],nav,header,footer,aside,section";

    var MODAL_SELECTOR = "dialog,[role=dialog],[role=alertdialog],[aria-modal=true],.modal,.popup,.drawer";

    var HEADING_SELECTOR =
        "h1,h2,h3,h4,h5,h6,[role=heading],legend,.modal-title,[class*=title],[class*=Title]";

    var MAX_TEXT = 60;

    // Values that are data, not UI copy: generated ids/usernames/slugs (letters+digits, 8+), uuids, plain numbers.
    var DATA_TOKEN = /(^|[^a-z0-9_-])(?=[a-z0-9_-]*\d)(?=[a-z0-9_-]*[a-z])[a-z0-9_-]{8,}($|[^a-z0-9_-])/i;
    var DATA_UUID = /[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/i;
    function looksLikeData(s) {
        s = (s || "").trim();
        return /^[\d\s.,:/()+%-]+$/.test(s) || DATA_TOKEN.test(s) || DATA_UUID.test(s);
    }

    // ── small helpers ────────────────────────────────────────────────────────

    function lower(s) { return (s || "").toLowerCase(); }

    function tagOf(el) { return lower(el.tagName); }

    function attr(el, name) {
        var v = el.getAttribute(name);
        return v == null ? "" : v;
    }

    function testIdAttr(el) {
        for (var i = 0; i < TESTID_ATTRS.length; i++) {
            if (attr(el, TESTID_ATTRS[i])) return TESTID_ATTRS[i];
        }
        return null;
    }

    function isGeneratedId(id) {
        for (var i = 0; i < GENERATED_ID.length; i++) if (GENERATED_ID[i].test(id)) return true;
        return false;
    }

    function stableClasses(el) {
        var out = [];
        var list = el.classList || [];
        for (var i = 0; i < list.length; i++) {
            var c = list[i], junk = false;
            for (var j = 0; j < JUNK_CLASS.length; j++) if (JUNK_CLASS[j].test(c)) { junk = true; break; }
            if (!junk) out.push(c);
        }
        return out;
    }

    /** Whitespace collapsing exactly as XPath normalize-space() does it (XML whitespace only). */
    function xpathSpace(s) { return (s || "").replace(/[ \t\r\n]+/g, " ").trim(); }

    /** Human-oriented text (collapses nbsp too). */
    function humanSpace(s) { return (s || "").replace(/[\s\u00a0]+/g, " ").trim(); }

    function truncateWords(s, max) {
        if (s.length <= max) return s;
        var cut = s.substring(0, max);
        var sp = cut.lastIndexOf(" ");
        return sp > max / 2 ? cut.substring(0, sp) : cut;
    }

    /** XPath string literal; falls back to concat() when both quote kinds are present. */
    function xlit(s) {
        if (s.indexOf("'") < 0) return "'" + s + "'";
        if (s.indexOf('"') < 0) return '"' + s + '"';
        return "concat('" + s.split("'").join("', \"'\", '") + "')";
    }

    /** CSS attribute value literal. */
    function cssStr(s) { return '"' + s.replace(/\\/g, "\\\\").replace(/"/g, '\\"') + '"'; }

    function cssIdent(s) {
        if (window.CSS && CSS.escape) return CSS.escape(s);
        return s.replace(/([^a-zA-Z0-9_-])/g, "\\$1");
    }

    function isXPath(sel) { return /^\(*\.?\//.test(sel); }

    function rootOf(el) {
        var r = el.getRootNode ? el.getRootNode() : document;
        return r;
    }

    function inShadow(el) {
        return typeof ShadowRoot !== "undefined" && rootOf(el) instanceof ShadowRoot;
    }

    // ── querying ─────────────────────────────────────────────────────────────

    function xpathAll(sel, root) {
        var snap = document.evaluate(sel, root, null, XPathResult.ORDERED_NODE_SNAPSHOT_TYPE, null);
        var out = [];
        for (var i = 0; i < snap.snapshotLength; i++) {
            var n = snap.snapshotItem(i);
            if (n.nodeType === 1) out.push(n);
        }
        return out;
    }

    function cssAll(sel, root) {
        return Array.prototype.slice.call(root.querySelectorAll(sel));
    }

    /** All nodes matched by a CSS or XPath selector. Throws on an invalid selector. */
    function findAll(sel, root) {
        root = root || document;
        return isXPath(sel) ? xpathAll(sel, root) : cssAll(sel, root);
    }

    /** Number of matches, or -1 for an invalid selector. */
    function count(sel, root) {
        try { return findAll(sel, root).length; } catch (e) { return -1; }
    }

    /** True if {@code sel} matches exactly one node and that node is {@code el}. */
    function pointsTo(sel, el, root) {
        try {
            var found = findAll(sel, root);
            return found.length === 1 && found[0] === el;
        } catch (e) {
            return false;
        }
    }

    // ── visibility & geometry ────────────────────────────────────────────────

    function isVisible(el) {
        if (!el || !el.isConnected) return false;
        var rect = el.getBoundingClientRect();
        if (rect.width === 0 || rect.height === 0) return false;
        if (el.checkVisibility) {
            return el.checkVisibility({ opacityProperty: true, visibilityProperty: true });
        }
        var style = window.getComputedStyle(el);
        return style.display !== "none" && style.visibility !== "hidden" && style.opacity !== "0";
    }

    function rectOf(el) {
        var r = el.getBoundingClientRect();
        return {
            x: Math.round(r.left + window.scrollX),
            y: Math.round(r.top + window.scrollY),
            width: Math.round(r.width),
            height: Math.round(r.height)
        };
    }

    // ── text ─────────────────────────────────────────────────────────────────

    function ownText(el) {
        var t = tagOf(el);
        if (t === "input" || t === "select" || t === "textarea") return "";
        return el.textContent || "";
    }

    /** Text strategy for XPath: exact normalize-space() or contains() for long/nbsp text. */
    function textPredicate(el) {
        var raw = ownText(el);
        var norm = xpathSpace(raw);
        if (!norm) return null;
        if (looksLikeData(norm)) return null;                 // a name, a count, an id: changes with the data
        var counter = norm.match(/^(.*?\S)\s*\(\d+\)$/);      // "Favorite Article (12)": the counter is data
        if (counter && counter[1].length >= 3 && !looksLikeData(counter[1])) {
            return "[contains(normalize-space(), " + xlit(counter[1]) + ")]";
        }
        if (norm.length <= MAX_TEXT && norm.indexOf("\u00a0") < 0) {
            return "[normalize-space()=" + xlit(norm) + "]";
        }
        // contains(): longest nbsp-free chunk, cut at a word boundary
        var chunks = norm.split("\u00a0").map(function (s) { return s.trim(); });
        chunks.sort(function (a, b) { return b.length - a.length; });
        var part = truncateWords(chunks[0] || "", 40);
        if (part.length < 3) return null;
        return "[contains(normalize-space(), " + xlit(part) + ")]";
    }

    function labelOf(el) {
        if (el.labels && el.labels.length) return el.labels[0];
        var by = attr(el, "aria-labelledby");
        if (by) {
            var ref = document.getElementById(by.split(/\s+/)[0]);
            if (ref) return ref;
        }
        return null;
    }

    // ── containers ───────────────────────────────────────────────────────────

    function containerType(c) {
        if (c.matches(MODAL_SELECTOR)) return "modal";
        var t = tagOf(c);
        if (t === "form" || t === "fieldset") return "form";
        if (c.getAttribute("role") === "tabpanel") return "tab";
        if (t === "nav" || t === "header" || t === "footer" || t === "aside") return t;
        return "section";
    }

    function containerTitle(c) {
        var aria = humanSpace(attr(c, "aria-label"));
        if (aria) return { text: aria, via: "aria-label" };
        var by = attr(c, "aria-labelledby");
        if (by) {
            var ref = document.getElementById(by.split(/\s+/)[0]);
            if (ref && xpathSpace(ref.textContent)) {
                return { text: xpathSpace(ref.textContent), via: "heading", heading: ref };
            }
        }
        var h = c.querySelector(HEADING_SELECTOR);
        if (h) {
            var ht = xpathSpace(h.textContent);
            if (ht && ht.length <= MAX_TEXT) return { text: ht, via: "heading", heading: h };
        }
        return null;
    }

    /** Readable XPath base for a container element, without predicates. */
    function containerXPathBase(c) {
        var t = tagOf(c);
        var role = attr(c, "role");
        if (role) return "//" + t + "[@role=" + xlit(role) + "]";
        if (t !== "div" && t !== "span") return "//" + t;
        var cls = stableClasses(c).filter(function (x) { return /modal|dialog|popup|drawer/i.test(x); })[0];
        if (cls) return "//" + t + "[contains(@class, " + xlit(cls) + ")]";
        return "//" + t;
    }

    /** Anchor (css + xpath) that identifies a container, or null. */
    function containerAnchor(c) {
        var t = tagOf(c);
        var ta = testIdAttr(c);
        if (ta) {
            var v = attr(c, ta);
            return { css: "[" + ta + "=" + cssStr(v) + "]", xpath: "//" + t + "[@" + ta + "=" + xlit(v) + "]" };
        }
        if (c.id && !isGeneratedId(c.id)) {
            return { css: "#" + cssIdent(c.id), xpath: "//" + t + "[@id=" + xlit(c.id) + "]" };
        }
        var name = attr(c, "name");
        if (name && t === "form") {
            return { css: "form[name=" + cssStr(name) + "]", xpath: "//form[@name=" + xlit(name) + "]" };
        }
        var aria = attr(c, "aria-label");
        if (aria) {
            return {
                css: t + "[aria-label=" + cssStr(aria) + "]",
                xpath: "//" + t + "[@aria-label=" + xlit(aria) + "]"
            };
        }
        var title = containerTitle(c);
        if (title && title.heading) {
            var htag = tagOf(title.heading);
            return {
                css: null,
                xpath: containerXPathBase(c) + "[.//" + htag + "[normalize-space()=" + xlit(title.text) + "]]"
            };
        }
        return null;
    }

    function describeContainer(c) {
        var title = containerTitle(c);
        var anchor = containerAnchor(c);
        return {
            type: containerType(c),
            title: title ? title.text : "",
            css: anchor ? anchor.css : null,
            xpath: anchor ? anchor.xpath : null,
            visible: isVisible(c)
        };
    }

    /** Containers of {@code el}, nearest first. */
    function containersOf(el) {
        var out = [];
        var cur = el.parentElement;
        while (cur && cur !== document.body && cur !== document.documentElement) {
            if (cur.matches(CONTAINER_SELECTOR)) out.push(cur);
            cur = cur.parentElement;
        }
        return out;
    }

    // ── fallbacks ────────────────────────────────────────────────────────────

    function cssPath(el) {
        var parts = [];
        var root = rootOf(el);
        while (el && el.nodeType === 1 && el !== document.documentElement && el !== root) {
            var part = tagOf(el);
            if (el.id && !isGeneratedId(el.id)) { parts.unshift("#" + cssIdent(el.id)); break; }
            var parent = el.parentElement;
            if (parent) {
                var same = Array.prototype.filter.call(parent.children, function (c) {
                    return c.tagName === el.tagName;
                });
                if (same.length > 1) part += ":nth-of-type(" + (same.indexOf(el) + 1) + ")";
            }
            parts.unshift(part);
            el = parent;
        }
        return parts.join(" > ");
    }

    function absoluteXPath(el) {
        var parts = [];
        while (el && el.nodeType === 1) {
            var t = tagOf(el), idx = 1, sib = el.previousElementSibling;
            while (sib) { if (sib.tagName === el.tagName) idx++; sib = sib.previousElementSibling; }
            parts.unshift(t + "[" + idx + "]");
            el = el.parentElement;
        }
        return "/" + parts.join("/");
    }

    function shadowHosts(el) {
        var hosts = [];
        var r = rootOf(el);
        while (typeof ShadowRoot !== "undefined" && r instanceof ShadowRoot) {
            hosts.unshift(cssPath(r.host));
            r = rootOf(r.host);
        }
        return hosts;
    }

    // ── candidates ───────────────────────────────────────────────────────────

    /**
     * Selector candidates for {@code el}, ordered from most to least preferred.
     * Each: {strategy, css|null, xpath|null}. XPath forms start with "//" so they
     * can be appended to a container anchor.
     */
    function candidates(el) {
        var t = tagOf(el), c = [];

        for (var i = 0; i < TESTID_ATTRS.length; i++) {
            var a = TESTID_ATTRS[i], v = attr(el, a);
            if (v) c.push({ strategy: "testid", css: "[" + a + "=" + cssStr(v) + "]",
                            xpath: "//" + t + "[@" + a + "=" + xlit(v) + "]" });
        }

        if (el.id && !isGeneratedId(el.id)) {
            c.push({ strategy: "id", css: "#" + cssIdent(el.id), xpath: "//" + t + "[@id=" + xlit(el.id) + "]" });
        }

        ["name", "aria-label", "placeholder", "title", "alt"].forEach(function (a) {
            var v = attr(el, a);
            if (v && v.length <= 100) {
                c.push({ strategy: a, css: t + "[" + a + "=" + cssStr(v) + "]",
                         xpath: "//" + t + "[@" + a + "=" + xlit(v) + "]" });
            }
        });

        var type = lower(attr(el, "type"));
        if (t === "input" && (type === "submit" || type === "button" || type === "reset") && attr(el, "value")) {
            var val = attr(el, "value");
            c.push({ strategy: "value", css: "input[value=" + cssStr(val) + "]",
                     xpath: "//input[@value=" + xlit(val) + "]" });
        }

        var tp = textPredicate(el);
        if (tp) c.push({ strategy: "text", css: null, xpath: "//" + t + tp });

        var label = labelOf(el);
        if (label) {
            var lt = xpathSpace(label.textContent);
            if (lt && lt.length <= MAX_TEXT) {
                var ltag = tagOf(label);
                var lx = "//" + ltag + "[normalize-space()=" + xlit(lt) + "]";
                c.push({ strategy: "label", css: null,
                         xpath: label.contains(el) ? lx + "//" + t : lx + "/following::" + t + "[1]" });
            }
        }

        if (t === "a") {
            var href = attr(el, "href");
            if (href && href !== "#" && href.indexOf("javascript:") !== 0 && href.length <= 100
                    && !href.split(/[/?#=&]/).some(looksLikeData)) {
                c.push({ strategy: "href", css: "a[href=" + cssStr(href) + "]", xpath: "//a[@href=" + xlit(href) + "]" });
            }
        }

        stableClasses(el).slice(0, 3).forEach(function (cls) {
            c.push({ strategy: "class", css: t + "." + cssIdent(cls),
                     xpath: "//" + t + "[contains(@class, " + xlit(cls) + ")]" });
        });

        if (t === "input" && type && type !== "text") {
            c.push({ strategy: "type", css: "input[type=" + cssStr(type) + "]",
                     xpath: "//input[@type=" + xlit(type) + "]" });
        }

        // bare tag: rarely unique globally, but often unique inside a container
        c.push({ strategy: "tag", css: t, xpath: "//" + t });

        return c;
    }

    // ── structure: records, blocks, data-testid candidates ───────────────────
    //
    // For the inspector's PageObject generation (rules agreed with the users):
    //   record — the element belongs to a DB record (row/card): an id attribute (data-row, data-id, a uuid…)
    //            or, failing that, a link whose path segment is unique among the sibling records.
    //            → list block + row template with the id as a parameter + locator inside the row.
    //   block  — the element's own locators are not unique on the page, but are inside an ancestor block that
    //            has a stable locator → block + locator inside it.
    //   testid — neither: the element needs a data-testid.
    // Elements with a unique meaningful locator get no structure (null).

    var RECORD_ATTRS = ["data-row", "data-row-id", "data-id", "data-uuid", "data-key", "data-record-id",
                        "data-item-id", "data-entity-id"];
    var UUID_RE = /[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/i;
    var LAYOUT_CLASS = /^(row|col|col-.*|container(-.*)?|wrapper|inner|content|clearfix|pull-.*|offset-.*|d-.*|flex.*|grid.*|g-\d+|p[xytblr]?-\d+|m[xytblr]?-\d+|text-.*|float-.*|w-\d+|h-\d+|page|main|body|item|items|list|block|box|card-body|card-block)$/i;
    var STRONG = { testid: 1, id: 1, name: 1, "aria-label": 1, placeholder: 1, title: 1, alt: 1, value: 1, text: 1, label: 1 };

    /** {xpath, css, name} identifying {@code n} uniquely in the document, or null. */
    function blockAnchor(n) {
        var t = tagOf(n), a, v;
        var ta = testIdAttr(n);
        if (ta) {
            v = attr(n, ta);
            a = { xpath: "//" + t + "[@" + ta + "=" + xlit(v) + "]", css: "[" + ta + "=" + cssStr(v) + "]", name: v };
        } else if (n.id && !isGeneratedId(n.id)) {
            a = { xpath: "//" + t + "[@id=" + xlit(n.id) + "]", css: "#" + cssIdent(n.id), name: n.id };
        } else if (attr(n, "aria-label")) {
            v = attr(n, "aria-label");
            a = { xpath: "//" + t + "[@aria-label=" + xlit(v) + "]", css: t + "[aria-label=" + cssStr(v) + "]", name: v };
        } else if (t.indexOf("-") > 0) {                      // custom element / framework component
            a = { xpath: "//" + t, css: t, name: t };
        }
        if (a && pointsTo(a.xpath, n, document)) return a;

        var classes = stableClasses(n).filter(function (c) { return !LAYOUT_CLASS.test(c); });
        if (classes.length > 1) {
            // all meaningful classes together: .article-preview.empty-feed-message, not just .article-preview
            var all = classes.slice(0, 3);
            var ax = "//" + t + "[" + all.map(function (c) { return "contains(@class, " + xlit(c) + ")"; }).join(" and ") + "]";
            if (pointsTo(ax, n, document)) {
                return { xpath: ax, css: t + all.map(function (c) { return "." + cssIdent(c); }).join(""),
                         name: all[all.length - 1] };
            }
        }
        for (var i = 0; i < classes.length; i++) {
            var cx = "//" + t + "[contains(concat(' ', normalize-space(@class), ' '), " + xlit(" " + classes[i] + " ") + ")]";
            if (pointsTo(cx, n, document)) {
                return { xpath: "//" + t + "[contains(@class, " + xlit(classes[i]) + ")]", css: t + "." + cssIdent(classes[i]),
                         name: classes[i], exact: cx };
            }
        }
        var title = containerTitle(n);
        if (title && title.heading && n !== document.body) {
            var hx = "//" + t + "[.//" + tagOf(title.heading) + "[normalize-space()=" + xlit(title.text) + "]]";
            // the nearest such ancestor: the heading's block, not every ancestor containing it
            var hits = [];
            try { hits = xpathAll(hx, document); } catch (e) { hits = []; }
            if (hits.length && hits[hits.length - 1] === n) {
                return { xpath: "(" + hx + ")[last()]", css: null, name: title.text };
            }
        }
        return null;
    }

    /** XPath {@code //...} candidate turned relative ({@code .//...}). */
    function rel(x) { return x.charAt(0) === "/" ? "." + x : x; }

    function relUnique(x, el, root) {
        try {
            var found = xpathAll(rel(x), root);
            return found.length === 1 && found[0] === el;
        } catch (e) { return false; }
    }

    /** Relative path of tags from {@code root} to {@code el}: ./td[3]/button[1] — same in every sibling record. */
    function relPath(el, root) {
        var parts = [];
        for (var cur = el; cur && cur !== root; cur = cur.parentElement) {
            var idx = 1, sib = cur.previousElementSibling;
            while (sib) { if (sib.tagName === cur.tagName) idx++; sib = sib.previousElementSibling; }
            parts.unshift(tagOf(cur) + "[" + idx + "]");
        }
        return cur === root ? "./" + parts.join("/") : null;
    }

    /** Siblings of {@code n} that look like the same kind of item (same tag, same stable classes). */
    function sameItems(n) {
        var p = n.parentElement;
        if (!p) return [];
        var sig = tagOf(n) + "|" + stableClasses(n).sort().join(" ");
        return Array.prototype.filter.call(p.children, function (c) {
            return tagOf(c) + "|" + stableClasses(c).sort().join(" ") === sig;
        });
    }

    /** Path of a same-origin link, or null. */
    function linkPath(a) {
        var href = attr(a, "href");
        if (!href || href.charAt(0) === "#" || href.indexOf("javascript:") === 0) return null;
        try {
            var u = new URL(href, location.href);
            return u.origin === location.origin ? u.pathname : null;
        } catch (e) { return null; }
    }

    /**
     * The record {@code el} belongs to (nearest first), or null:
     * {node, items, attr, template, id, row} where template is the attribute value / link path with "%s".
     */
    function recordOf(el) {
        for (var n = el; n && n !== document.body && n !== document.documentElement; n = n.parentElement) {
            var t = tagOf(n), i, v;
            for (i = 0; i < RECORD_ATTRS.length; i++) {
                v = attr(n, RECORD_ATTRS[i]);
                if (v) return record(n, RECORD_ATTRS[i], "%s", v, "[@" + RECORD_ATTRS[i] + "=" + xlit("%s") + "]");
            }
            for (i = 0; i < n.attributes.length; i++) {
                var at = n.attributes[i];
                var m = at.value.match(UUID_RE);
                if (m && at.name !== "href" && at.name !== "src" && at.name !== "style") {
                    var tpl = at.value.replace(m[0], "%s");
                    return record(n, at.name, tpl, m[0], "[@" + at.name + "=" + xlit(tpl) + "]");
                }
            }
            // no id attribute: a link segment unique among the sibling records (/article/{slug})
            var items = sameItems(n);
            if (items.length > 1) {
                var byRecord = items.map(function (item) {
                    var links = Array.prototype.slice.call(item.querySelectorAll("a[href]"));
                    if (item.matches("a[href]")) links.unshift(item);   // the record is the link itself
                    return links.map(linkPath)
                        .filter(function (p) { return p && /^\/[^/]+\/[^/]+\/?$/.test(p); });
                });
                var own = byRecord[items.indexOf(n)];
                for (i = 0; i < own.length; i++) {
                    var prefix = own[i].match(/^\/[^/]+\//)[0];
                    var ids = byRecord.map(function (paths) {
                        var hit = paths.filter(function (p) { return p.indexOf(prefix) === 0; });
                        var distinct = hit.filter(function (p, k) { return hit.indexOf(p) === k; });
                        return distinct.length === 1 ? distinct[0].substring(prefix.length).replace(/\/$/, "") : null;
                    });
                    var unique = ids.every(function (x, k) { return x && ids.indexOf(x) === k; });
                    if (unique) {
                        var id = ids[items.indexOf(n)];
                        var self = t === "a" && linkPath(n) && linkPath(n).indexOf(prefix) === 0;
                        return record(n, "href", prefix + "%s", id,
                                self ? "[@href=" + xlit(prefix + "%s") + "]" : "[.//a[@href=" + xlit(prefix + "%s") + "]]");
                    }
                }
                var numbered = numberedItem(n, items);
                if (numbered) return numbered;
            }
        }
        return null;
    }

    /**
     * Numbered items without ids or links (pagination: 1, 2, 3…): the number is the record's id —
     * every item's text a whole number, unique among the siblings.
     */
    function numberedItem(n, items) {
        var texts = items.map(function (item) { return xpathSpace(item.textContent); });
        var numbered = texts.every(function (t, k) { return /^\d{1,4}$/.test(t) && texts.indexOf(t) === k; });
        if (!numbered) return null;
        var own = texts[items.indexOf(n)];
        return record(n, "text", "%s", own, "[normalize-space()=" + xlit("%s") + "]");
    }

    function record(n, attrName, template, id, predicate) {
        return { node: n, attr: attrName, template: template, id: id, row: tagOf(n) + predicate, items: sameItems(n) };
    }

    /** Is {@code x} (relative) unique in {@code root} and in each other sibling record — i.e. structure, not data? */
    function constantIn(x, el, root, siblings) {
        if (!relUnique(x, el, root)) return false;
        for (var i = 0; i < siblings.length; i++) {
            if (siblings[i] === root) continue;
            try { if (xpathAll(rel(x), siblings[i]).length !== 1) return false; } catch (e) { return false; }
        }
        return true;
    }

    function innerOf(el, root, cands, siblings) {
        if (el === root) return { xpath: ".", strategy: "self" };
        for (var i = 0; i < cands.length; i++) {
            var c = cands[i];
            if (c.xpath && constantIn(c.xpath, el, root, siblings)) return { xpath: rel(c.xpath), strategy: c.strategy };
        }
        var p = relPath(el, root);
        return p ? { xpath: p, strategy: "path" } : null;
    }

    /** Nearest ancestor block (with an anchor) inside which one of {@code cands} is unique. */
    function blockFor(el, cands) {
        for (var n = el.parentElement; n && n !== document.body && n !== document.documentElement; n = n.parentElement) {
            var anchor = null;
            for (var i = 0; i < cands.length; i++) {
                var c = cands[i];
                if (!c.xpath || !relUnique(c.xpath, el, n)) continue;
                anchor = anchor || blockAnchor(n) || false;
                if (!anchor) break;
                return { block: anchor, inner: { xpath: rel(c.xpath), strategy: c.strategy } };
            }
        }
        return null;
    }

    var CONTENT = { text: 1, label: 1, href: 1, title: 1, alt: 1, value: 1 };

    /**
     * Structure for the inspector; null in shadow DOM (XPath can't reach it) or on failure.
     * {@code alt} — the same without relying on content (text, href, title…): what the generator uses when
     * the content turns out to be data (different in different visits of the page).
     */
    function structureOf(el) {
        if (inShadow(el)) return null;
        try {
            var cands = candidates(el);
            var st = scopeOf(el, cands);
            var plain = cands.filter(function (c) { return !CONTENT[c.strategy]; });
            var alt = scopeOf(el, plain, true);
            if (!st) st = { kind: "plain" };
            st.alt = alt;
            return st;
        } catch (e) { return null; }
    }

    function scopeOf(el, cands, structural) {
        var rec = recordOf(el);
        if (rec) {
            var listBlock = null;
            for (var n = rec.node.parentElement; n && n !== document.body; n = n.parentElement) {
                listBlock = blockAnchor(n);
                if (listBlock) break;
            }
            var inner = innerOf(el, rec.node, cands, rec.items.length > 1 ? rec.items : []);
            if (inner) {
                return { kind: "record", block: listBlock, row: rec.row, idAttr: rec.attr, idTemplate: rec.template,
                         id: rec.id, inner: inner };
            }
        }
        var strong = cands.filter(function (c) { return STRONG[c.strategy]; });
        var weak = cands.filter(function (c) { return !STRONG[c.strategy]; });
        for (var i = 0; i < strong.length; i++) {
            if (strong[i].xpath ? pointsTo(strong[i].xpath, el, document)
                                : strong[i].css && pointsTo(strong[i].css, el, document)) {
                return structural ? { kind: "plain", inner: { xpath: strong[i].xpath, strategy: strong[i].strategy } } : null;
            }
        }
        var b = blockFor(el, strong);
        if (b) return { kind: "block", block: b.block, inner: b.inner };
        for (i = 0; i < weak.length; i++) {
            if (weak[i].strategy === "tag") continue;
            if (weak[i].xpath && pointsTo(weak[i].xpath, el, document)) {
                return structural ? { kind: "plain", inner: { xpath: weak[i].xpath, strategy: weak[i].strategy } } : null;
            }
        }
        b = blockFor(el, weak);
        if (b) return { kind: "block", block: b.block, inner: b.inner };
        if (structural) {
            // no content to lean on: the position inside the nearest block is still the same in every visit
            for (var n = el.parentElement; n && n !== document.body; n = n.parentElement) {
                var anchor = blockAnchor(n);
                if (!anchor) continue;
                var path = relPath(el, n);
                if (path) return { kind: "block", block: anchor, inner: { xpath: path, strategy: "path" } };
                break;
            }
        }
        return { kind: "testid", repeated: inRepeatedItem(el) };
    }

    /** Inside one of several same-looking siblings (table rows, cards) — a list, not separate elements. */
    function inRepeatedItem(el) {
        var depth = 0;
        for (var n = el.parentElement; n && n !== document.body && depth < 8; n = n.parentElement, depth++) {
            if (sameItems(n).length > 1) return true;
        }
        return false;
    }

    /** Matches of a CSS selector in {@code root}; 0 if it is not valid there. */
    function countSafe(css, root) {
        try { return root.querySelectorAll(css).length; } catch (e) { return 0; }
    }

    function loc(value, strategy, fragile, scoped) {
        return { value: value, strategy: strategy, fragile: !!fragile, scoped: !!scoped };
    }

    /**
     * Best CSS and XPath for {@code el}, chosen independently:
     *   1) first candidate unique in the document (or shadow root);
     *   2) first candidate unique inside one of its containers (modal/form/section);
     *   3) fragile fallback: indexed XPath / nth-of-type CSS path.
     * Every returned selector is verified to match exactly {@code el}.
     */
    function suggest(el) {
        var shadow = inShadow(el);
        var root = shadow ? rootOf(el) : document;
        var cands = candidates(el);
        var css = null, xpath = null, i, c;

        for (i = 0; i < cands.length && (!css || !xpath); i++) {
            c = cands[i];
            if (!css && c.css && pointsTo(c.css, el, root)) css = loc(c.css, c.strategy);
            if (!shadow && !xpath && c.xpath && pointsTo(c.xpath, el, document)) xpath = loc(c.xpath, c.strategy);
        }

        if (!css || (!xpath && !shadow)) {
            var ctns = containersOf(el);
            for (var k = 0; k < ctns.length && (!css || (!xpath && !shadow)); k++) {
                var anchor = containerAnchor(ctns[k]);
                if (!anchor) continue;
                for (i = 0; i < cands.length && (!css || (!xpath && !shadow)); i++) {
                    c = cands[i];
                    if (!css && anchor.css && c.css) {
                        var s = anchor.css + " " + c.css;
                        if (pointsTo(s, el, root)) css = loc(s, c.strategy, false, true);
                    }
                    if (!shadow && !xpath && anchor.xpath && c.xpath) {
                        var x = anchor.xpath + c.xpath;
                        if (pointsTo(x, el, document)) xpath = loc(x, c.strategy, false, true);
                    }
                }
            }
        }

        if (!css) {
            css = loc(cssPath(el), "path", true);
            css.of = countSafe(css.value.replace(/:nth-of-type\(\d+\)/g, ""), root);
        }

        if (!xpath && !shadow) {
            for (i = 0; i < cands.length && !xpath; i++) {
                c = cands[i];
                if (!c.xpath) continue;
                try {
                    var all = findAll(c.xpath, document), idx = all.indexOf(el);
                    if (idx >= 0) {
                        var indexed = "(" + c.xpath + ")[" + (idx + 1) + "]";
                        if (pointsTo(indexed, el, document)) {
                            xpath = loc(indexed, c.strategy, true);
                            xpath.of = all.length;   // what the locator finds without its index
                        }
                    }
                } catch (e) { /* try next */ }
            }
            if (!xpath) xpath = loc(absoluteXPath(el), "path", true);
        }

        return { css: css, xpath: xpath, shadowHosts: shadow ? shadowHosts(el) : [] };
    }

    // ── description ──────────────────────────────────────────────────────────

    /**
     * Only what ElementKeyResolver needs — no layout, geometry or container lookups.
     * Used on the hot path of coverage (every interaction, every navigation scan).
     */
    function describeKey(el) {
        // a select's text is the concatenation of its options — useless (and unstable) as a key
        var t = tagOf(el);
        var text = t === "select" || t === "datalist" ? "" : humanSpace(el.innerText || el.textContent || "");
        if (text.length > MAX_TEXT) text = text.substring(0, MAX_TEXT);
        var ta = testIdAttr(el);
        return {
            tag: tagOf(el),
            testid: ta ? attr(el, ta) : "",
            id: el.id || "",
            name: attr(el, "name"),
            ariaLabel: attr(el, "aria-label"),
            placeholder: attr(el, "placeholder"),
            type: attr(el, "type"),
            text: text,
            cssPath: cssPath(el)
        };
    }

    /**
     * Flat descriptor. String keys tag/testid/id/name/ariaLabel/text/cssPath/type are
     * the contract with ElementKeyResolver — keep them stable.
     */
    function describe(el) {
        var text = humanSpace(el.innerText || el.textContent || "");
        if (text.length > MAX_TEXT) text = text.substring(0, MAX_TEXT);
        var ta = testIdAttr(el);
        var ctns = containersOf(el);
        var label = labelOf(el);
        return {
            labelText: label ? humanSpace(label.textContent) : "",
            tag: tagOf(el),
            testid: ta ? attr(el, ta) : "",
            testidAttr: ta || "",
            id: el.id || "",
            name: attr(el, "name"),
            ariaLabel: attr(el, "aria-label"),
            placeholder: attr(el, "placeholder"),
            title: attr(el, "title"),
            role: attr(el, "role"),
            type: attr(el, "type"),
            href: tagOf(el) === "a" ? attr(el, "href") : "",
            text: text,
            cssPath: cssPath(el),
            visible: isVisible(el),
            inShadow: inShadow(el),
            rect: rectOf(el),
            container: ctns.length ? describeContainer(ctns[0]) : null
        };
    }

    // ── scanning ─────────────────────────────────────────────────────────────

    function matchesAny(el, selectors) {
        for (var i = 0; i < selectors.length; i++) {
            try { if (el.matches(selectors[i])) return true; } catch (e) { /* bad selector */ }
        }
        return false;
    }

    function collect(root, selector, deep, seen, out) {
        var nodes = root.querySelectorAll(selector);
        for (var i = 0; i < nodes.length; i++) {
            if (!seen.has(nodes[i])) { seen.add(nodes[i]); out.push(nodes[i]); }
        }
        if (!deep) return;
        var all = root.querySelectorAll("*");
        for (var j = 0; j < all.length; j++) {
            if (all[j].shadowRoot) collect(all[j].shadowRoot, selector, deep, seen, out);
        }
    }

    // ── PageObject locators ──────────────────────────────────────────────────

    /** Selenide shadowCss: "host1 >>> host2 >>> target" — every matching host at each level. */
    function shadowAll(value, root) {
        var parts = value.split(" >>> "), roots = [root];
        for (var i = 0; i < parts.length - 1; i++) {
            var next = [];
            for (var r = 0; r < roots.length; r++) {
                var hosts = roots[r].querySelectorAll(parts[i]);
                for (var h = 0; h < hosts.length; h++) if (hosts[h].shadowRoot) next.push(hosts[h].shadowRoot);
            }
            roots = next;
        }
        var out = [];
        for (var k = 0; k < roots.length; k++) out = out.concat(cssAll(parts[parts.length - 1], roots[k]));
        return out;
    }

    /** Selenide shadowDeepCss: target anywhere, light DOM and all open shadow roots. */
    function deepAll(css, root) {
        var out = [];
        collect(root, css, true, new Set(), out);
        return out;
    }

    /**
     * Evaluate a PageObject locator chain (Java: PoLocator) with Selenide semantics.
     * steps: [{kind: "CSS"|"XPATH"|"INDEX", value, firstOnly}]
     */
    function locate(steps) {
        var cur = [document];
        for (var i = 0; i < steps.length && cur.length; i++) {
            var s = steps[i];
            if (s.kind === "INDEX") {
                var n = parseInt(s.value, 10);
                var pick = n < 0 ? cur[cur.length + n] : cur[n];
                cur = pick ? [pick] : [];
                continue;
            }
            var next = [], seen = new Set();
            for (var r = 0; r < cur.length; r++) {
                var found = s.kind === "XPATH" ? xpathAll(s.value, cur[r])
                        : s.kind === "SHADOW_CSS" ? shadowAll(s.value, cur[r])
                        : s.kind === "SHADOW_DEEP" ? deepAll(s.value, cur[r])
                        : cssAll(s.value, cur[r]);
                if (s.firstOnly) found = found.slice(0, 1);
                for (var f = 0; f < found.length; f++) {
                    if (!seen.has(found[f])) { seen.add(found[f]); next.push(found[f]); }
                }
            }
            cur = next;
        }
        return cur.filter(function (x) { return x.nodeType === 1; });
    }

    /**
     * Evaluate many locators at once.
     * locators: [{id, steps}] → {results: {id: {count, visible}}, byNode: Map<node, [id]>}
     * count = -1 for a locator that failed (invalid selector).
     */
    function matchLocators(locators, withRects) {
        var results = {}, byNode = new Map();
        for (var i = 0; i < locators.length; i++) {
            var l = locators[i], nodes;
            try { nodes = locate(l.steps); } catch (e) { results[l.id] = { count: -1, visible: 0 }; continue; }
            var visible = 0, rect = null;
            for (var k = 0; k < nodes.length; k++) {
                if (isVisible(nodes[k])) {
                    visible++;
                    if (withRects && !rect) rect = rectOf(nodes[k]);   // first rendered match
                }
                var ids = byNode.get(nodes[k]);
                if (!ids) { ids = []; byNode.set(nodes[k], ids); }
                ids.push(l.id);
            }
            results[l.id] = { count: nodes.length, visible: visible };
            if (rect) results[l.id].rect = rect;
        }
        return { results: results, byNode: byNode };
    }

    /**
     * Which locators point to {@code el}. An {@code <option>} with no own match is attributed
     * to its {@code <select>} / {@code <datalist>} (Selenide's selectOption clicks options).
     * Returns {element: describe(el), locators: [id]}.
     */
    /** State of an element as a test sees it (see @UiElement(states) for the vocabulary). */
    function statesOf(el) {
        var s = [], t = tagOf(el), type = lower(attr(el, "type")), role = attr(el, "role");
        var disabled = el.disabled === true || attr(el, "aria-disabled") === "true";
        s.push(disabled ? "disabled" : "enabled");
        if (el.readOnly === true || attr(el, "aria-readonly") === "true") s.push("readonly");
        if (type === "checkbox" || type === "radio" || role === "checkbox" || role === "radio" || role === "switch"
                || el.hasAttribute("aria-checked")) {
            s.push(el.checked === true || attr(el, "aria-checked") === "true" ? "checked" : "unchecked");
        }
        if (el.hasAttribute("aria-expanded")) s.push(attr(el, "aria-expanded") === "true" ? "expanded" : "collapsed");
        var value = typeof el.value === "string" ? el.value : "";
        if (attr(el, "aria-invalid") === "true"
                || (el.willValidate && el.validity && !el.validity.valid && value !== "")) s.push("invalid");
        var textual = (t === "input" && !/^(checkbox|radio|submit|button|reset|image|hidden|file|range|color)$/.test(type))
                || t === "textarea" || t === "select" || attr(el, "contenteditable") === "true";
        if (textual) {
            var v = attr(el, "contenteditable") === "true" ? (el.textContent || "").trim() : value;
            s.push(v === "" ? "empty" : "filled");
        }
        if (!isVisible(el)) s.push("hidden");
        return s;
    }

    function resolve(el, locators) {
        var target = el, ids = matchIds(el, locators);
        if (!ids.length && (tagOf(el) === "option" || tagOf(el) === "optgroup")) {
            var owner = el.closest("select,datalist");
            if (owner) {
                var ownerIds = matchIds(owner, locators);
                if (ownerIds.length) { ids = ownerIds; target = owner; }
            }
        }
        // element: only needed (as a key) when no PageObject locator matched
        // url: lets the caller notice SPA route changes without an extra getCurrentUrl() round-trip
        return { element: ids.length ? null : describeKey(target), locators: ids, url: docUrl(),
                 states: statesOf(target) };
    }

    function matchIds(el, locators) {
        var ids = [];
        for (var i = 0; i < (locators || []).length; i++) {
            try { if (locate(locators[i].steps).indexOf(el) >= 0) ids.push(locators[i].id); } catch (e) { /* skip */ }
        }
        return ids;
    }

    /**
     * Scan the document.
     * opts: {selector, ignore: [], includeHidden: false, deep: false, withSelectors: false,
     *        locators: [{id, steps}]}
     * Returns {elements: [describe(+selectors, +locators)], containers: [modal descriptors],
     *          locators: {id: {count, visible}}}.
     */
    function scan(opts) {
        opts = opts || {};
        if (opts.trackChanges) watchChanges();
        window.__uicovDirty = false;
        var selector = opts.selector || DEFAULT_ELEMENT_SELECTOR;
        var ignore = opts.ignore || [];
        var nodes = [];
        collect(document, selector, !!opts.deep, new Set(), nodes);

        var rects = !!opts.rects && !inFrame();
        var matched = matchLocators(opts.locators || [], rects);

        var elements = [];
        for (var i = 0; i < nodes.length; i++) {
            var el = nodes[i];
            if (tagOf(el) === "input" && lower(attr(el, "type")) === "hidden") continue;
            if (ignore.length && matchesAny(el, ignore)) continue;
            var visible = isVisible(el);
            if (!visible && !opts.includeHidden) continue;
            var ids = matched.byNode.get(el) || [];
            var d;
            if (opts.light) {
                // coverage: a declared element is represented by its PageObject entry — no description needed
                d = ids.length ? { tag: tagOf(el) } : describeKey(el);
                d.visible = visible;
                if (rects && !ids.length) d.rect = rectOf(el);   // for the visual report
            } else {
                d = describe(el);
            }
            d.locators = ids;
            if (opts.withSelectors) {
                d.selectors = suggest(el);
                d.structure = structureOf(el);
            }
            elements.push(d);
        }

        var containers = [];
        var modals = document.querySelectorAll(MODAL_SELECTOR);
        for (var k = 0; k < modals.length; k++) containers.push(describeContainer(modals[k]));

        // nodes pointed to by more than one locator — duplicate PageObject fields
        var shared = [];
        matched.byNode.forEach(function (ids) { if (ids.length > 1) shared.push(ids.slice()); });

        return { elements: elements, containers: containers, locators: matched.results, url: docUrl(),
                 shared: shared };
    }

    // ── documents and frames ─────────────────────────────────────────────────

    /**
     * URL that identifies the current document as a page. A frame with its own http(s)/file URL is a
     * page of its own; a frame without one (srcdoc, about:blank, data:) is "parentUrl::frameSelector".
     */
    function docUrl() {
        if (window === window.top || /^(https?|file):/.test(location.href)) return location.href;
        var parent = null, sel = null;
        try { parent = window.parent.location.href; } catch (e) { /* cross-origin parent */ }
        try { sel = window.frameElement ? cssPath(window.frameElement) : null; } catch (e) { /* cross-origin */ }
        return (parent || "about:blank") + "::" + (sel || "frame");
    }

    function inFrame() {
        return window !== window.top;
    }

    // ── change tracking (scan-on: EVERY_ACTION) ──────────────────────────────

    /** Flag DOM changes that can reveal or hide elements; idempotent per document. */
    function watchChanges() {
        if (window.__uicovDirtyObserver) return;
        window.__uicovDirtyObserver = new MutationObserver(function () { window.__uicovDirty = true; });
        window.__uicovDirtyObserver.observe(document.documentElement, {
            childList: true, subtree: true, attributes: true,
            attributeFilter: ["class", "style", "hidden", "aria-hidden", "open"]
        });
    }

    /** {@link scan} only if the DOM changed since the last scan; otherwise null. One cheap round-trip. */
    function scanIfChanged(opts) {
        if (window.__uicovDirtyObserver && !window.__uicovDirty) return null;
        return scan(opts);
    }

    // ── observation (inspector) ──────────────────────────────────────────────

    var OBSERVED_LIMIT = 5000;

    /**
     * Start recording interactive elements added to the document (idempotent per document).
     * Elements are described + get selectors <b>when they appear</b>, so a portal modal that a test
     * opens and closes again is still captured. opts: {selector, ignore: [], locators: [{id, steps}]}
     * — locators are matched at the same moment (d.locators), for the same reason.
     */
    function observe(opts) {
        if (window.__uicovObserver) return true;
        opts = opts || {};
        var selector = opts.selector || DEFAULT_ELEMENT_SELECTOR;
        var ignore = opts.ignore || [];
        var locators = opts.locators || [];
        var seen = new WeakSet();
        window.__uicovObserved = [];

        function record(el) {
            if (seen.has(el) || window.__uicovObserved.length >= OBSERVED_LIMIT) return;
            if (!el.isConnected) return;   // added and removed again before anyone could see it
            seen.add(el);
            if (tagOf(el) === "input" && lower(attr(el, "type")) === "hidden") return;
            if (ignore.length && matchesAny(el, ignore)) return;
            try {
                var d = describe(el);
                d.selectors = suggest(el);
                d.structure = structureOf(el);
                d.locators = matchIds(el, locators);
                // the observer lives as long as the document: in an SPA that spans many routes, so
                // remember which one the element appeared on (the router updates the URL before rendering)
                d.pageUrl = topUrl();
                window.__uicovObserved.push(d);
            } catch (e) { /* element vanished mid-way */ }
        }

        window.__uicovObserver = new MutationObserver(function (mutations) {
            for (var i = 0; i < mutations.length; i++) {
                var added = mutations[i].addedNodes;
                for (var j = 0; j < added.length; j++) {
                    var n = added[j];
                    if (n.nodeType !== 1) continue;
                    if (n.matches(selector)) record(n);
                    var inner = n.querySelectorAll(selector);
                    for (var k = 0; k < inner.length; k++) record(inner[k]);
                }
            }
        });
        window.__uicovObserver.observe(document.documentElement, { childList: true, subtree: true });
        return true;
    }

    /** URL of the top-level page (what WebDriver reports), also from inside a same-origin frame. */
    function topUrl() {
        try { return window.top.location.href; } catch (e) { return location.href; }
    }

    /** Elements recorded by {@link observe} since the last drain. */
    function drainObserved() {
        var out = window.__uicovObserved || [];
        window.__uicovObserved = [];
        return out;
    }

    window.__uicov = {
        version: VERSION,
        findAll: findAll,
        count: count,
        pointsTo: pointsTo,
        isVisible: isVisible,
        candidates: candidates,
        suggest: suggest,
        describe: describe,
        scan: scan,
        scanIfChanged: scanIfChanged,
        docUrl: docUrl,
        statesOf: statesOf,
        locate: locate,
        matchLocators: function (locators) { return matchLocators(locators, false).results; },
        pageSize: function () {
            var d = document.documentElement, b = document.body || d;
            return { width: Math.max(d.scrollWidth, b.scrollWidth, d.clientWidth),
                     height: Math.max(d.scrollHeight, b.scrollHeight, d.clientHeight),
                     viewportWidth: window.innerWidth, viewportHeight: window.innerHeight,
                     scrollX: window.scrollX, scrollY: window.scrollY, inFrame: inFrame() };
        },
        resolve: resolve,
        observe: observe,
        drainObserved: drainObserved,
        isGeneratedId: isGeneratedId
    };
})();
