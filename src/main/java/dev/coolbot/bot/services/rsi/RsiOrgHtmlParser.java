package dev.coolbot.bot.services.rsi;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses RSI organization member roster HTML.
 * Selectors aligned with dashboard: li.member-item, a.membercard[href*="/citizens/"].
 */
public class RsiOrgHtmlParser {

    private static final Pattern HANDLE_PATTERN = Pattern.compile("(?:/|^)citizens/([^/?#]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern ORG_VISIBILITY_PATTERN = Pattern.compile("org-visibility-([VHR])", Pattern.CASE_INSENSITIVE);
    private static final Pattern MEMBER_VISIBILITY_PATTERN = Pattern.compile("member-visibility-([VHR])", Pattern.CASE_INSENSITIVE);
    private static final String[] HANDLE_ATTRIBUTE_CANDIDATES = {
            "data-member-nickname",
            "data-member-displayname",
            "data-handle",
            "data-member-handle",
            "data-account-nickname",
            "data-nickname",
            "data-nick"
    };
    private static final String[] HANDLE_TEXT_SELECTORS = {
            "span.handle",
            "span.nickname",
            "span.nick",
            "span.name",
            ".member-handle"
    };

    public List<RsiMember> parse(String html) {
        List<RsiMember> members = new ArrayList<>();
        if (html == null || html.isBlank()) return members;

        Document doc = Jsoup.parse(html);
        Elements memberItems = doc.select("li.member-item");
        int hiddenCounter = 0;
        int redactedCounter = 0;

        for (Element item : memberItems) {
            String visibility = parseVisibility(item);
            String handle = extractHandle(item);
            boolean syntheticHandle = false;

            if (handle == null) {
                if ("hidden".equals(visibility)) {
                    hiddenCounter++;
                    handle = "__hidden_member_" + hiddenCounter + "__";
                    syntheticHandle = true;
                } else if ("redacted".equals(visibility)) {
                    redactedCounter++;
                    handle = "__redacted_member_" + redactedCounter + "__";
                    syntheticHandle = true;
                } else {
                    continue;
                }
            }

            String rank = parseRank(item);
            String orgStatus = parseOrgStatus(item);
            String memberId = extractMemberId(item);
            members.add(new RsiMember(handle, rank, orgStatus, visibility, syntheticHandle, memberId));
        }

        // Fallback: broader search if no member-item found
        if (members.isEmpty()) {
            Elements links = doc.select("a[href*=\"/citizens/\"]");
            Set<String> seen = new HashSet<>();
            for (Element link : links) {
                String handle = extractHandleFromHref(link.attr("href"));
                if (handle == null) continue;

                String key = handle.toLowerCase(Locale.ROOT);
                if (!seen.add(key)) continue;
                Element parent = link.closest("li.member-item");
                String rank = parent != null ? parseRank(parent) : "Member";
                String orgStatus = parent != null ? parseOrgStatus(parent) : "affiliate";
                String visibility = parent != null ? parseVisibility(parent) : "visible";
                String memberId = parent != null ? extractMemberId(parent) : null;

                members.add(new RsiMember(handle, rank, orgStatus, visibility, false, memberId));
            }
        }

        return members;
    }

    /** Known RSI rank names from highest to lowest; used when a member has multiple span.rank to pick the highest. */
    private static final String[] RANK_ORDER_HIGHEST_FIRST = {
            "Leader", "Owner", "Director", "Admiral", "Fleet Admiral",
            "Officer", "Senior Officer", "Executive Officer",
            "Senior Member", "Veteran", "Member", "Crew Member", "Recruit", "Affiliate"
    };

    /**
     * Parses the member's rank. If multiple span.rank exist (e.g. multiple roles), returns the highest by RANK_ORDER.
     * Aligns with frontend logic that uses "highest" role for comparison.
     */
    private static String parseRank(Element item) {
        Elements rankEls = item.select("span.rank");
        if (rankEls == null || rankEls.size() == 0) return "Member";

        List<String> ranks = new ArrayList<>();
        for (Element el : rankEls) {
            String t = el.text() != null ? el.text().trim() : "";
            if (!t.isBlank()) ranks.add(t);
        }
        if (ranks.isEmpty()) return "Member";
        if (ranks.size() == 1) return ranks.get(0);

        // Multiple ranks: pick the one that appears first in RANK_ORDER (highest)
        String best = ranks.get(0);
        int bestIndex = Integer.MAX_VALUE;
        for (String r : ranks) {
            for (int i = 0; i < RANK_ORDER_HIGHEST_FIRST.length; i++) {
                if (r.equalsIgnoreCase(RANK_ORDER_HIGHEST_FIRST[i]) && i < bestIndex) {
                    bestIndex = i;
                    best = r;
                    break;
                }
            }
        }
        // If none matched the known list, keep first in DOM (often primary)
        return best;
    }

    private static String parseOrgStatus(Element item) {
        String classList = item.attr("class");
        return classList != null && classList.contains("org-main") ? "main" : "affiliate";
    }

    /** Extracts data-member-id from li.member-item (RSI citizen id for setRank API). */
    private static String extractMemberId(Element item) {
        if (item == null) return null;
        String id = item.attr("data-member-id");
        if (id == null || id.isBlank()) return null;
        return id.trim();
    }

    private static String parseVisibility(Element item) {
        String classList = item.attr("class");
        Matcher classMatch = ORG_VISIBILITY_PATTERN.matcher(classList != null ? classList : "");
        if (classMatch.find()) {
            return mapVisibilityCode(classMatch.group(1));
        }

        Element visibilityEl = item.selectFirst("span.visibility, .member-visibility-restriction");
        if (visibilityEl != null) {
            String text = visibilityEl.text();
            if (text != null) {
                String normalized = text.toLowerCase(Locale.ROOT);
                if (normalized.contains("hidden")) return "hidden";
                if (normalized.contains("redacted")) return "redacted";
            }

            String visClass = visibilityEl.attr("class");
            Matcher memberMatch = MEMBER_VISIBILITY_PATTERN.matcher(visClass != null ? visClass : "");
            if (memberMatch.find()) {
                return mapVisibilityCode(memberMatch.group(1));
            }
        }

        return "visible";
    }

    private static String mapVisibilityCode(String code) {
        if (code == null) return "visible";
        String normalized = code.trim().toUpperCase(Locale.ROOT);
        if ("H".equals(normalized)) return "hidden";
        if ("R".equals(normalized)) return "redacted";
        return "visible";
    }

    private static String extractHandle(Element item) {
        Element memberCard = item.selectFirst("a.membercard");
        if (memberCard != null) {
            String hrefHandle = extractHandleFromHref(memberCard.attr("href"));
            if (hrefHandle != null) return hrefHandle;
        }

        for (Element link : item.select("a[href]")) {
            String hrefHandle = extractHandleFromHref(link.attr("href"));
            if (hrefHandle != null) return hrefHandle;
        }

        String memberCardAttrHandle = extractHandleFromAttributes(memberCard);
        if (memberCardAttrHandle != null) return memberCardAttrHandle;

        String itemAttrHandle = extractHandleFromAttributes(item);
        if (itemAttrHandle != null) return itemAttrHandle;

        for (Element el : item.getAllElements()) {
            String attrHandle = extractHandleFromAttributes(el);
            if (attrHandle != null) return attrHandle;
        }

        for (String selector : HANDLE_TEXT_SELECTORS) {
            Element handleEl = item.selectFirst(selector);
            if (handleEl == null) continue;
            String textHandle = normalizeHandleCandidate(handleEl.text());
            if (textHandle != null) return textHandle;
        }

        return null;
    }

    private static String extractHandleFromHref(String href) {
        if (href == null || href.isBlank()) return null;
        Matcher matcher = HANDLE_PATTERN.matcher(href);
        if (!matcher.find()) return null;
        return normalizeHandleCandidate(decodeHandle(matcher.group(1)));
    }

    private static String decodeHandle(String encoded) {
        if (encoded == null) return null;
        try {
            return URLDecoder.decode(encoded, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException ignored) {
            return encoded;
        }
    }

    private static String normalizeHandleCandidate(String raw) {
        if (raw == null) return null;
        String cleaned = raw
                .replace('\u00A0', ' ')
                .replace('\u2007', ' ')
                .replace('\u202F', ' ')
                .trim()
                .replaceAll("\\s+", " ");
        if (cleaned.isBlank()) return null;
        if (cleaned.length() > 64) return null;
        if (!containsAlphanumeric(cleaned)) return null;

        String lower = cleaned.toLowerCase(Locale.ROOT);
        if ("redacted".equals(lower) || "hidden".equals(lower)) return null;
        return cleaned;
    }

    private static String extractHandleFromAttributes(Element element) {
        if (element == null) return null;
        for (String attr : HANDLE_ATTRIBUTE_CANDIDATES) {
            String attrHandle = normalizeHandleCandidate(element.attr(attr));
            if (attrHandle != null) return attrHandle;
        }
        return null;
    }

    private static boolean containsAlphanumeric(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (Character.isLetterOrDigit(s.charAt(i))) return true;
        }
        return false;
    }
}
