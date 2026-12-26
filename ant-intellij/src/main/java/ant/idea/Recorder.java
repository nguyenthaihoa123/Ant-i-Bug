package ant.idea;

import com.microsoft.playwright.*;
import com.microsoft.playwright.options.ServiceWorkerPolicy;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Collectors;

final class Recorder implements AutoCloseable {
    private final JSHandle listener;
    private boolean finished;

    static Page local(Browser browser, String html) {
        var context = browser.newContext(new Browser.NewContextOptions()
                .setOffline(true).setAcceptDownloads(false)
                .setServiceWorkers(ServiceWorkerPolicy.BLOCK));
        context.route("**/*", Route::abort);
        var page = context.newPage();
        page.onPopup(Page::close);
        page.setContent("<meta http-equiv='Content-Security-Policy' content=\"default-src 'none'; "
                + "style-src 'unsafe-inline'; form-action 'none'; base-uri 'none'\"><body></body>");
        page.evaluate("""
                html => {
                    const template = document.createElement('template');
                    template.innerHTML = html;
                    template.content.querySelectorAll('script,meta,base,link,iframe,frame,object,embed,svg,math,template')
                        .forEach(node => node.remove());
                    for (const node of template.content.querySelectorAll('*')) {
                        for (const attr of [...node.attributes]) {
                            if (attr.name.startsWith('on') || ['href','src','action','formaction','target','ping',
                                'srcset','autofocus','download','value'].includes(attr.name)) node.removeAttribute(attr.name);
                        }
                    }
                    document.body.replaceChildren(template.content);
                }
                """, html);
        return page;
    }

    Recorder(Page page) throws IOException {
        try (var script = Recorder.class.getResourceAsStream("/record.js")) {
            listener = page.evaluateHandle(new String(Objects.requireNonNull(script).readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    private static String literal(String xpath) {
        return "\"xpath=" + xpath.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    String stop(boolean cancel) {
        if (finished) return "";
        finished = true;
        try {
            var events = (List<?>) listener.evaluate("(finish, cancel) => finish(cancel)", cancel);
            if (events.isEmpty()) return "";
            var fields = new StringBuilder();
            var body = new StringBuilder("\n    public void replayRecorded() {\n");
            int index = 0;
            for (Object event : events) {
                var item = (Map<?, ?>) event;
                var selectors = (List<?>) item.get("selectors");
                if (selectors.isEmpty()) throw new IllegalStateException("Ambiguous recording");
                String values = selectors.stream().map(String.class::cast).map(Recorder::literal)
                        .collect(Collectors.joining(", "));
                String field = "recorded" + (++index);
                fields.append("\n    @ant.web.WebElement({").append(values).append("})\n")
                        .append("    private ant.web.AntWebElement ").append(field).append(";\n");
                body.append("        ").append(field);
                if (Boolean.TRUE.equals(item.get("input"))) {
                    body.append(".inputValue(ant.data.AntMapData.mapData(\"#input").append(index).append("\"));\n");
                } else body.append(".clickElement();\n");
            }
            return fields.append(body).append("    }\n").toString();
        } finally {
            listener.dispose();
        }
    }

    @Override public void close() { stop(true); }

    // Isolate the driver and browser from the IDE class loader. Only generated Java leaves this process.
    public static void main(String[] args) {
        try (var playwright = Playwright.create();
             var browser = playwright.chromium().launch(new BrowserType.LaunchOptions()
                     .setHeadless(Boolean.getBoolean("ant.recorder.headless")))) {
            var page = local(browser, Files.readString(Path.of(args[0])));
            try (var recorder = new Recorder(page)) {
                System.out.println("READY");
                if (System.in.read() == 'S') {
                    var java = recorder.stop(false);
                    System.out.println(Base64.getEncoder().encodeToString(java.getBytes(StandardCharsets.UTF_8)));
                }
            }
        } catch (Throwable error) {
            System.exit(1);
        }
    }
}
