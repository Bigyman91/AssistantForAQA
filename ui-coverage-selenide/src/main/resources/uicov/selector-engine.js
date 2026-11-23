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
        /^:r[0-9a-z]*:$/i,                                   // React useId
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
            if (href && href !== "#" && href.indexOf("javascript:") !== 0 && href.length <= 100) {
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

        if (!css) css = loc(cssPath(el), "path", true);

        if (!xpath && !shadow) {
            for (i = 0; i < cands.length && !xpath; i++) {
                c = cands[i];
                if (!c.xpath) continue;
                try {
                    var all = findAll(c.xpath, document), idx = all.indexOf(el);
                    if (idx >= 0) {
                        var indexed = "(" + c.xpath + ")[" + (idx + 1) + "]";
                        if (pointsTo(indexed, el, document)) xpath = loc(indexed, c.strategy, true);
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
            if (opts.withSelectors) d.selectors = suggest(el);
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
            seen.add(el);
            if (tagOf(el) === "input" && lower(attr(el, "type")) === "hidden") return;
            if (ignore.length && matchesAny(el, ignore)) return;
            try {
                var d = describe(el);
                d.selectors = suggest(el);
                d.locators = matchIds(el, locators);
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
