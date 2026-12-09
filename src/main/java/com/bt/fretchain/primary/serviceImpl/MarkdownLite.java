package com.bt.fretchain.primary.serviceImpl;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The small Markdown subset used for the legal pages: # / ## / ### headings, "- " and "1. " lists, **bold**, *italic*,
 * [text](https://link), "---" rules and paragraphs. All text is HTML-escaped first, so a page can never carry a script.
 */
public final class MarkdownLite {

    private static final Pattern BOLD = Pattern.compile("\\*\\*(.+?)\\*\\*");
    private static final Pattern ITALIC = Pattern.compile("(?<![*\\w])\\*(?!\\s)(.+?)(?<!\\s)\\*(?![*\\w])");
    private static final Pattern LINK = Pattern.compile("\\[([^\\]]+)]\\(((?:https?://|mailto:|tel:)[^)\\s]+)\\)");

    private MarkdownLite() {
    }

    public static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    private static String inline(String raw) {
        String s = esc(raw);
        s = LINK.matcher(s).replaceAll(m -> "<a href=\"" + Matcher.quoteReplacement(m.group(2).replace("&amp;", "&amp;")) + "\" rel=\"noopener\">" + Matcher.quoteReplacement(m.group(1)) + "</a>");
        s = BOLD.matcher(s).replaceAll("<strong>$1</strong>");
        s = ITALIC.matcher(s).replaceAll("<em>$1</em>");
        // a bare email address becomes a link
        s = s.replaceAll("(?<![\\w@/\">])([A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,})(?![^<]*</a>)", "<a href=\"mailto:$1\">$1</a>");
        return s;
    }

    public static String toHtml(String markdown) {
        if (markdown == null) return "";
        StringBuilder out = new StringBuilder();
        String list = null;                                   // "ul" or "ol" while a list is open
        StringBuilder para = new StringBuilder();
        for (String line : markdown.replace("\r\n", "\n").split("\n")) {
            String t = line.strip();
            boolean bullet = t.startsWith("- ") || t.startsWith("* ");
            boolean numbered = t.matches("^\\d+[.)]\\s+.*");
            if (!bullet && !numbered && list != null) { out.append("</").append(list).append(">\n"); list = null; }
            if (t.isEmpty()) { flush(out, para); continue; }
            if (t.startsWith("#")) {
                flush(out, para);
                int n = 0; while (n < t.length() && t.charAt(n) == '#') n++;
                n = Math.min(n, 3);
                out.append("<h").append(n).append(">").append(inline(t.substring(t.indexOf(' ') < 0 ? t.length() : t.indexOf(' ') + 1))).append("</h").append(n).append(">\n");
            } else if (t.equals("---")) {
                flush(out, para); out.append("<hr>\n");
            } else if (bullet || numbered) {
                flush(out, para);
                String want = bullet ? "ul" : "ol";
                if (list != null && !list.equals(want)) { out.append("</").append(list).append(">\n"); list = null; }
                if (list == null) { out.append("<").append(want).append(">\n"); list = want; }
                out.append("<li>").append(inline(bullet ? t.substring(2) : t.replaceFirst("^\\d+[.)]\\s+", ""))).append("</li>\n");
            } else {
                if (para.length() > 0) para.append(' ');
                para.append(t);
            }
        }
        flush(out, para);
        if (list != null) out.append("</").append(list).append(">\n");
        return out.toString();
    }

    private static void flush(StringBuilder out, StringBuilder para) {
        if (para.length() > 0) { out.append("<p>").append(inline(para.toString())).append("</p>\n"); para.setLength(0); }
    }
}
