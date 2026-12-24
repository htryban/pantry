package com.trydent.pantry.keepbridge;

/** Run with ./test.sh. Made-up commands in the shapes Keep stores. */
public class ChangeLogTest {
    private static int failed;

    private static String show(String... commands) {
        ChangeLog log = new ChangeLog();
        try {
            for (String c : commands) log.apply(c);
        } catch (ChangeLog.FormatException e) {
            return "refused";
        }
        StringBuilder b = new StringBuilder(log.isChecklist() ? "" : "text");
        for (ChangeLog.Item i : log.items()) b.append('[').append(i.checked ? "x " : "").append(i.text).append(']');
        return b.toString();
    }

    private static void check(String name, String want, String got) {
        boolean ok = want.equals(got);
        if (!ok) failed++;
        System.out.println((ok ? "ok    " : "FAIL  ") + name + (ok ? "" : ": wanted " + want + ", got " + got));
    }

    private static String type(String id, String cmd) { return "[\"docs-nestedModel\",[\"text\",0,\"s1\",\"" + id + "\"]," + cmd + "]"; }

    public static void main(String[] args) {
        String list = "[\"sct-add\",0,\"s1\",\"cbx\"]", a = "[\"cbx-add\",\"s1\",\"a\",[0]]", b = "[\"cbx-add\",\"s1\",\"b\",[1]]";
        String milk = type("a", "{\"ty\":\"is\",\"ibi\":1,\"s\":\"milk\"}"), eggs = type("b", "{\"ty\":\"is\",\"ibi\":1,\"s\":\"eggs\"}");
        check("snapshot", "[milk][x eggs]", show("[" + list + "," + a + "," + milk + "," + b + ",[\"cbx-p\",\"s1\",\"b\",[],[\"cb:ck\",true]]," + eggs + "]"));
        check("single changes", "[milk][eggs]", show(list, a, milk, b, eggs));
        check("untick", "[milk]", show(list, a, milk, "[\"cbx-p\",\"s1\",\"a\",[],[\"cb:ck\",true]]", "[\"cbx-p\",\"s1\",\"a\",[],[\"cb:ck\",false]]"));
        check("typing and deleting", "[oat milk]", show(list, a, milk, type("a", "{\"ty\":\"is\",\"ibi\":1,\"s\":\"oatt \"}"), type("a", "{\"ty\":\"ds\",\"si\":4,\"ei\":4}")));
        check("several at once", "[milk][eggs]", show(list, "[\"docs-mlti\",[" + a + "," + milk + "," + b + "," + eggs + "]]"));
        check("remove and move", "[eggs]", show(list, a, milk, b, eggs, "[\"cbx-mv\",\"s1\",[1],[0]]", "[\"cbx-rm\",\"s1\",\"a\",[1],0]"));
        check("styles are ignored", "[milk]", show(list, a, milk, type("a", "{\"ty\":\"as\",\"si\":1,\"ei\":2,\"st\":\"text\",\"sm\":{}}")));
        check("text note", "text", show("[\"sct-add\",0,\"s1\",\"txt\"]", "{\"ty\":\"is\",\"ibi\":1,\"s\":\"hello\"}"));
        check("text turned into a list", "[milk]", show("[\"sct-add\",0,\"s0\",\"txt\"]", "[\"sct-rp\",0,\"s0\",\"cbx\",\"s1\"]", a, milk));
        check("list turned into text", "text", show(list, a, milk, "[\"sct-rp\",0,\"s1\",\"txt\",\"s2\"]"));
        check("unknown command", "refused", show(list, a, milk, "[\"cbx-new\",\"s1\",\"a\"]"));
        check("revert", "refused", show(list, a, milk, "[\"docs-revert\",[]]"));
        check("broken text", "refused", show(list, "[\"cbx-add\""));
        if (failed > 0) System.exit(1);
    }
}
