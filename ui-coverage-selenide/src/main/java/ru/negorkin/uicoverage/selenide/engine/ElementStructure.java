package ru.negorkin.uicoverage.selenide.engine;

import java.util.Map;

/**
 * Where an element sits, for PageObject generation (inspector only):
 * <ul>
 *   <li>{@code record} — in a DB record (row / card): {@code block} is the list's block (may be null),
 *       {@code row} the record template relative to it — {@code tr[@data-row='%s']},
 *       {@code li[.//a[@href='/article/%s']]} — {@code id} this record's id, {@code inner} the element inside
 *       the record ({@code .} for the record itself);</li>
 *   <li>{@code block} — not unique on the page, unique inside {@code block}: {@code inner} relative to it;</li>
 *   <li>{@code testid} — neither: the element needs a data-testid; {@code repeated} — it is one of a list
 *       (rows without ids), so one collection, not separate fields.</li>
 * </ul>
 * {@code plain} — unique as is (by {@code inner} when this is an {@code alt}).
 * {@code alt} — the same without relying on content (text, href…), for when the content is data.
 */
public record ElementStructure(String kind, Block block, String row, String idAttr, String idTemplate, String id,
                               Inner inner, boolean repeated, ElementStructure alt) {

    public ElementStructure(String kind, Block block, String row, String idAttr, String idTemplate, String id,
                            Inner inner, boolean repeated) {
        this(kind, block, row, idAttr, idTemplate, id, inner, repeated, null);
    }

    public ElementStructure(String kind, Block block, String row, String idAttr, String idTemplate, String id,
                            Inner inner) {
        this(kind, block, row, idAttr, idTemplate, id, inner, false, null);
    }

    public static final String RECORD = "record";
    public static final String BLOCK = "block";
    public static final String TESTID = "testid";
    public static final String PLAIN = "plain";

    /** A block: XPath (and CSS, if expressible) locating it uniquely; {@code name} — what it is called. */
    public record Block(String xpath, String css, String name) {}

    /** A locator relative to the block / record: {@code .//button[normalize-space()='Open']}, {@code ./td[3]}. */
    public record Inner(String xpath, String strategy) {}

    // deliberately not isRecord()/isBlock(): as bean properties they would clash with the "block" component
    // in JSON snapshots (a boolean "block" replacing the Block)
    public boolean inRecord()    { return RECORD.equals(kind); }
    public boolean inBlock()     { return BLOCK.equals(kind); }
    public boolean needsTestId() { return TESTID.equals(kind); }
    public boolean plain()       { return PLAIN.equals(kind); }

    static ElementStructure from(Object raw) {
        if (!(raw instanceof Map<?, ?> m) || m.get("kind") == null) return null;
        Block block = m.get("block") instanceof Map<?, ?> b && b.get("xpath") != null
                ? new Block(JsValues.str(b.get("xpath")), (String) b.get("css"), JsValues.str(b.get("name"))) : null;
        Inner inner = m.get("inner") instanceof Map<?, ?> i && i.get("xpath") != null
                ? new Inner(JsValues.str(i.get("xpath")), JsValues.str(i.get("strategy"))) : null;
        return new ElementStructure(JsValues.str(m.get("kind")), block, (String) m.get("row"),
                (String) m.get("idAttr"), (String) m.get("idTemplate"), (String) m.get("id"), inner,
                JsValues.bool(m.get("repeated")), from(m.get("alt")));
    }
}
