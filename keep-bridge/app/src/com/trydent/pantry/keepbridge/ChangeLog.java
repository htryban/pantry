package com.trydent.pantry.keepbridge;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Rebuilds a Keep checklist from the edit commands Keep stores (a snapshot is a list of commands, a change is
 * one command). Only what a grocery list needs is tracked: which items exist, their text and whether they are
 * checked. An unknown command stops the replay, so a format change in Keep turns the
 * sync off instead of producing a wrong list.
 */
final class ChangeLog {
    static final class Item {
        final String id, section;
        final StringBuilder text = new StringBuilder();
        boolean checked;

        Item(String id, String section) {
            this.id = id;
            this.section = section;
        }
    }

    static final class FormatException extends Exception {
        FormatException(String m) { super(m); }
    }

    private final Map<String, Item> items = new LinkedHashMap<>();
    private final Set<String> checklists = new HashSet<>();

    Collection<Item> items() { return items.values(); }

    /** False for a plain text note: it has no checkboxes to sync with. */
    boolean isChecklist() { return !checklists.isEmpty(); }

    void apply(String json) throws FormatException {
        try {
            String s = json.trim();
            if (s.isEmpty()) return;
            command(s.charAt(0) == '{' ? new JSONObject(s) : new JSONArray(s));
        } catch (JSONException | IndexOutOfBoundsException e) {
            throw new FormatException("bad command: " + e.getClass().getSimpleName());
        }
    }

    private void command(Object o) throws FormatException, JSONException {
        // A bare object edits a text section, which a checklist doesn't have.
        if (!(o instanceof JSONArray)) return;
        JSONArray c = (JSONArray) o;
        if (c.length() == 0) return;
        if (!(c.get(0) instanceof String)) {
            for (int i = 0; i < c.length(); i++) command(c.get(i));
            return;
        }
        String op = c.getString(0);
        switch (op) {
            case "docs-mlti":
                command(c.getJSONArray(1));
                break;
            case "sct-add":
                if ("cbx".equals(c.getString(3))) checklists.add(c.getString(2));
                break;
            case "sct-rp": // text turned into a checklist, or back
                removeSection(c.getString(2));
                if ("cbx".equals(c.getString(3))) checklists.add(c.getString(4));
                break;
            case "sct-rm":
                for (int i = 1; i < c.length(); i++) if (c.get(i) instanceof String) removeSection(c.getString(i));
                break;
            case "sct-mv":
            case "sct-p":
            case "docs-null":
            case "docs-updatemodelfeaturebitset":
            case "docs-updatemodelversion":
                break;
            case "cbx-add":
                items.put(c.getString(2), new Item(c.getString(2), c.getString(1)));
                break;
            case "cbx-rm":
                items.remove(c.getString(2));
                break;
            case "cbx-mv": // order and indentation don't matter here
                break;
            case "cbx-p": {
                Item it = items.get(c.getString(2));
                JSONArray props = c.getJSONArray(4);
                for (int i = 0; it != null && i + 1 < props.length(); i += 2) {
                    if ("cb:ck".equals(props.get(i))) it.checked = props.getBoolean(i + 1);
                }
                break;
            }
            case "docs-nestedModel": {
                JSONArray path = c.getJSONArray(1);
                Item it = path.length() > 3 ? items.get(path.getString(3)) : null;
                if (it != null) text(it, c.get(2));
                break;
            }
            default:
                throw new FormatException("unknown command " + op);
        }
    }

    private void removeSection(String id) {
        checklists.remove(id);
        items.values().removeIf(it -> it.section.equals(id));
    }

    private static void text(Item it, Object o) throws FormatException, JSONException {
        if (o instanceof JSONArray) {
            JSONArray a = (JSONArray) o;
            for (int i = 0; i < a.length(); i++) text(it, a.get(i));
            return;
        }
        if (!(o instanceof JSONObject)) return;
        JSONObject c = (JSONObject) o;
        switch (c.optString("ty")) {
            case "is": // insert string before the 1-based index
                it.text.insert(c.getInt("ibi") - 1, c.getString("s"));
                break;
            case "ds": // delete the 1-based, inclusive range
                it.text.delete(c.getInt("si") - 1, c.getInt("ei"));
                break;
            case "mlti":
                text(it, c.getJSONArray("mts"));
                break;
            default: // styles
        }
    }
}
