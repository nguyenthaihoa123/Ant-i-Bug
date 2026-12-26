package ant.web;

import java.util.Objects;

final class PageBinding {
    private final AntPage tab;
    private final AntWebPage model;
    private boolean navigated;

    PageBinding(AntPage tab, AntWebPage model) {
        this.tab = tab;
        this.model = model;
    }

    AntPage page() {
        tab.requireOpen();
        if (!navigated) {
            String path = Objects.requireNonNull(model.entryPath(), "entryPath");
            if (!path.isBlank()) {
                tab.open(path);
            }
            navigated = true;
        }
        return tab;
    }
}
