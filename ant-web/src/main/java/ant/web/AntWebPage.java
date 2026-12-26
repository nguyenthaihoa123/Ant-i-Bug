package ant.web;

public abstract class AntWebPage {
    private PageBinding binding;

    protected AntWebPage() {
    }

    protected String entryPath() {
        return "";
    }

    protected final AntPage page() {
        if (binding == null) {
            throw new IllegalStateException("Page " + getClass().getSimpleName()
                    + " must be a field of an @AntWebTest class or created with AntPage.model().");
        }
        return binding.page();
    }

    final void attach(PageBinding binding) {
        if (this.binding != null) {
            throw new IllegalStateException("Page " + getClass().getSimpleName() + " already has an Ant Web session.");
        }
        this.binding = binding;
    }

    final void detach() {
        binding = null;
    }
}
