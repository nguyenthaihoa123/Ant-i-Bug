package ant.web;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Keep branch order across Playwright retries, without caching DOM nodes. */
final class OrderedXPath {
    private static final String ENGINE = "antxpath";

    private OrderedXPath() {}

    static void register(Playwright playwright) {
        playwright.selectors().register(ENGINE, """
                (() => {
                  function queryAll(root, selector) {
                    const doc = root.ownerDocument || root;
                    const matches = new Set();
                    for (const part of selector.split('|')) {
                      const nodes = doc.evaluate(decodeURIComponent(part), root, null,
                          XPathResult.ORDERED_NODE_ITERATOR_TYPE, null);
                      for (let node = nodes.iterateNext(); node; node = nodes.iterateNext()) {
                        if (node.nodeType === Node.ELEMENT_NODE) matches.add(node);
                      }
                    }
                    return Array.from(matches);
                  }
                  return { queryAll, query: (root, selector) => queryAll(root, selector)[0] || null };
                })()
                """);
    }

    static Locator locate(Page page, Locator root, String xpath, boolean collection) {
        List<String> paths = collection ? List.of(xpath) : branches(xpath);
        if (paths.size() == 1) return locateFrom(page, root, "xpath=" + xpath);
        // Encode each part independently so a literal pipe or Playwright's >> is just data.
        String expression = String.join("|", paths.stream()
                .map(path -> URLEncoder.encode(path, StandardCharsets.UTF_8).replace("+", "%20"))
                .toList());
        return locateFrom(page, root, ENGINE + "=" + expression)
                .filter(new Locator.FilterOptions().setVisible(true)).first();
    }

    private static Locator locateFrom(Page page, Locator root, String selector) {
        return root == null ? page.locator(selector) : root.locator(selector);
    }

    static List<String> branches(String xpath) {
        List<String> paths = new ArrayList<>();
        int start = 0, depth = 0;
        char quote = 0;
        for (int i = 0; i < xpath.length(); i++) {
            char c = xpath.charAt(i);
            if (quote != 0) {
                if (c == quote) quote = 0;
            } else if (c == '\'' || c == '"') {
                quote = c;
            } else if (c == '(' || c == '[') {
                depth++;
            } else if (c == ')' || c == ']') {
                depth--;
            } else if (c == '|' && depth == 0) {
                paths.add(xpath.substring(start, i).strip());
                start = i + 1;
            }
        }
        paths.add(xpath.substring(start).strip());
        if (paths.stream().anyMatch(String::isEmpty)) throw new IllegalArgumentException("Empty XPath alternative");
        return paths;
    }
}
