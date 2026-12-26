package ant.web;

import ant.core.AntCore;
import ant.event.AntEvent.Kind;
import com.microsoft.playwright.Locator;
import java.util.List;
import java.util.function.Function;
import java.util.regex.Pattern;

/** A live locator collection. Positions are zero-based. */
public final class AntWebElements {
    private final AntWebElement source;

    public AntWebElements(AntWebElement source) {
        this.source = source;
    }

    public AntWebElement asElement() { return source; }

    public AntWebElements withParams(Object... values) {
        return new AntWebElements(source.withParams(values));
    }

    private AntWebElement select(String label, Function<Locator, Locator> select) {
        return AntWebElement.deferred(source.displayName() + label,
                () -> select.apply(source.playwrightLocator()), source.assertionTimeout());
    }

    public int size() {
        return AntCore.measure(Kind.ACTION, "size", source.displayName(), () -> source.playwrightLocator().count());
    }

    public boolean isEmpty() { return size() == 0; }
    public AntWebElement first() { return get(0); }
    public AntWebElement last() { return select(".last", Locator::last); }

    public AntWebElement get(int index) {
        if (index < 0) throw new IndexOutOfBoundsException(index);
        return select("[" + index + "]", l -> l.nth(index));
    }

    public void clickElementAt(int index) { get(index).clickElement(); }

    public List<String> getAllTexts() {
        return AntCore.measure(Kind.ACTION, "getAllTexts", source.displayName(),
                () -> source.playwrightLocator().allInnerTexts());
    }

    public List<String> getAllValues() {
        return AntCore.measure(Kind.ACTION, "getAllValues", source.displayName(), () ->
                ((List<?>) source.playwrightLocator().evaluateAll("els => els.map(e => e.value ?? '')"))
                        .stream().map(Object::toString).toList());
    }

    public AntWebElements filterVisible() {
        return new AntWebElements(select(".visible", l -> l.filter(new Locator.FilterOptions().setVisible(true))));
    }

    public AntWebElements filterByText(String fragment) {
        return new AntWebElements(select(".filtered", l -> l.filter(new Locator.FilterOptions().setHasText(fragment))));
    }

    public AntWebElement findByText(String text) {
        Pattern exact = Pattern.compile("^\\s*" + text.replaceAll("([\\\\.\\[\\]{}()*+?^$|])", "\\\\$1") + "\\s*$");
        return select(".match", l -> l.filter(new Locator.FilterOptions().setHasText(exact)).first());
    }
}
