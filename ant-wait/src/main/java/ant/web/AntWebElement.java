package ant.web;

import ant.assertions.AntAssert;
import ant.core.AntCore;
import ant.event.AntEvent.Kind;
import ant.wait.AntWaitEngine;
import java.util.List;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.TimeoutError;
import com.microsoft.playwright.options.SelectOption;

import java.time.Duration;
import java.util.Objects;
import java.util.function.Supplier;
import java.util.function.Function;

import static ant.web.internal.ElementConditions.DEFAULT_TIMEOUT;

public final class AntWebElement {
    private final Supplier<Locator> locator;
    private final String displayName;
    private final Duration assertionTimeout;
    private final Function<Object[], AntWebElement> binder;
    private final Supplier<ActionTargets> alternatives;

    public AntWebElement(Locator locator) {
        Locator target = Objects.requireNonNull(locator, "locator");
        this.locator = () -> target;
        this.displayName = "";
        this.assertionTimeout = DEFAULT_TIMEOUT;
        this.binder = null;
        this.alternatives = null;
    }

    private AntWebElement(String displayName, Supplier<Locator> locator, Duration assertionTimeout,
                          Function<Object[], AntWebElement> binder, Supplier<ActionTargets> alternatives) {
        this.displayName = displayName;
        this.locator = locator;
        this.assertionTimeout = assertionTimeout;
        this.binder = binder;
        this.alternatives = alternatives;
    }

    static AntWebElement deferred(String displayName, Supplier<Locator> locator, Duration assertionTimeout) {
        return deferred(displayName, locator, assertionTimeout, null);
    }

    static AntWebElement deferred(String displayName, Supplier<Locator> locator, Duration assertionTimeout,
                                  Supplier<ActionTargets> alternatives) {
        return new AntWebElement(displayName, locator, assertionTimeout, null, alternatives);
    }

    static AntWebElement template(String name, Duration timeout, Function<Object[], AntWebElement> binder) {
        return new AntWebElement(name, () -> {
            throw new IllegalStateException("Bind XPath parameters for " + name + " using withParams(...) first");
        }, timeout, binder, null);
    }

    public AntWebElement withParams(Object... values) {
        if (binder == null) throw new IllegalArgumentException(displayName + " has no unbound XPath parameters");
        if (values == null) throw new IllegalArgumentException("XPath parameters cannot be null");
        return binder.apply(values);
    }

    ActionTargets alternativeTargets() {
        return alternatives == null ? null : alternatives.get();
    }

    ActionTargets.Target resolve(String name, Double millis, ActionTargets.Probe probe) {
        if (alternatives == null) return new ActionTargets.Target(playwrightLocator(), millis == null ? 0 : millis);
        var targets = alternatives.get();
        return AntActionEngine.resolve(targets, displayName, name, millis == null ? targets.timeout().toMillis() : millis, probe);
    }

    ActionTargets.Target resolveFocus(String name, ActionTargets.Probe probe) {
        if (alternatives != null) return resolve(name, null, probe);
        Locator target = playwrightLocator();
        long timeout = assertionTimeout.toMillis();
        var budget = new AntWaitEngine(timeout);
        while (budget.remaining() > 0) {
            long slice = budget.slice(2, 200);
            try {
                if (slice > 0 && target.isVisible() && probe.accepts(target, slice)) {
                    long remaining = budget.remaining();
                    if (remaining > 0) return new ActionTargets.Target(target, remaining);
                }
            } catch (TimeoutError ignored) {
                // The field can be replaced between visibility and focus eligibility checks.
            }
            long pause = Math.min(30, budget.remaining());
            if (pause > 0) target.page().waitForTimeout(pause);
        }
        throw new AntLocatorTimeoutException(name, "element", timeout, "No eligible focus target");
    }

    public void uploadFile(java.nio.file.Path file) { AntUpload.uploadFiles(this, file); }
    public void uploadFiles(java.nio.file.Path... files) { AntUpload.uploadFiles(this, files); }
    public void clearFiles() { AntUpload.uploadFiles(this); }
    public void pressKey(String key) { AntKeyboard.pressKey(this, key); }
    public void pressEnter() { pressKey("Enter"); }
    public void pressTab() { pressKey("Tab"); }
    public void typeText(String text) { AntKeyboard.typeText(this, text); }
    public void hoverElement() { AntMouse.hoverElement(this); }
    public void doubleClickElement() { AntMouse.doubleClickElement(this); }
    public void rightClickElement() { AntMouse.rightClickElement(this); }
    public void dragAndDropTo(AntWebElement destination) { AntMouse.dragAndDrop(this, destination); }
    public Object executeScript(String expression) { return executeScript(expression, null); }
    public Object executeScript(String expression, Object argument) {
        return AntJavaScript.executeOn(this, expression, argument);
    }

    public void inputValue(String value) {
        AntCore.run(Kind.ACTION, "inputValue", displayName, () -> {
            var target = resolveFocus("inputValue", ActionTargets::editable);
            dispatch("inputValue", target, () -> target.locator().fill(value, new Locator.FillOptions().setTimeout(target.millis())));
        });
    }

    public String getInputValue() {
        return read("getInputValue", () -> {
            var target = resolve("getInputValue", null, (locator, ms) -> ActionTargets.matches(locator,
                    "el => (el.control || el).matches('input, textarea, select')", null, ms));
            var options = new Locator.InputValueOptions();
            if (alternatives != null) options.setTimeout(target.millis());
            return target.locator().inputValue(options);
        });
    }

    public void clearValue() { inputValue(""); }

    public void checkElement() { setChecked(true); }
    public void uncheckElement() { setChecked(false); }
    public void setChecked(boolean checked) { setChoice("checkbox", checked); }
    public void selectRadio() { setChoice("radio", true); }

    private void setChoice(String type, boolean checked) {
        String name = type.equals("radio") ? "selectRadio" : checked ? "checkElement" : "uncheckElement";
        AntCore.run(Kind.ACTION, name, displayName, () -> {
            var target = resolve(name, null, ActionTargets.checkable(type));
            var options = new Locator.SetCheckedOptions();
            if (target.millis() > 0) options.setTimeout(target.millis());
            dispatch(name, target, () -> target.locator().setChecked(checked, options));
        });
    }

    public void selectOptionByText(String text) {
        selectOption("selectOptionByText", "label", Objects.requireNonNull(text), new SelectOption().setLabel(text));
    }

    public void selectOptionByIndex(int index) {
        if (index < 0) throw new IllegalArgumentException("Option index starts at 0");
        selectOption("selectOptionByIndex", "index", index, new SelectOption().setIndex(index));
    }

    private void selectOption(String name, String property, Object expected, SelectOption option) {
        AntCore.run(Kind.ACTION, name, displayName, () -> {
            var target = resolve(name, null, ActionTargets.selectable(property, expected));
            var options = new Locator.SelectOptionOptions();
            if (target.millis() > 0) options.setTimeout(target.millis());
            dispatch(name, target, () -> target.locator().selectOption(option, options));
        });
    }

    public String getSelectedText() {
        return read("getSelectedText", () -> (String) readDropdown("el => (el.control || el).selectedOptions[0]?.label ?? ''"));
    }

    public List<String> getAllOptions() {
        return read("getAllOptions", () -> ((List<?>) readDropdown(
                "el => Array.from((el.control || el).options, option => option.label)"))
                .stream().map(Object::toString).toList());
    }

    private Object readDropdown(String script) {
        var target = resolve("readDropdown", null, (l, ms) -> ActionTargets.matches(l,
                "el => (el.control || el).tagName === 'SELECT'", null, ms));
        var options = new Locator.EvaluateOptions();
        if (target.millis() > 0) options.setTimeout(target.millis());
        return target.locator().evaluate(script, null, options);
    }

    public void selectOptionByValue(String value) {
        selectOption("selectOptionByValue", "value", Objects.requireNonNull(value), new SelectOption().setValue(value));
    }

    public void clickElement() {
        AntCore.run(Kind.ACTION, "clickElement", displayName, this::clickTarget);
    }

    private void clickTarget() {
        var target = resolve("clickElement", null, ActionTargets::clickable);
        var options = new Locator.ClickOptions();
        if (alternatives != null) options.setTimeout(target.millis());
        dispatch("clickElement", target, () -> target.locator().click(options));
    }

    void dispatch(String action, ActionTargets.Target target, Runnable operation) {
        long start = System.nanoTime();
        try {
            operation.run();
        } catch (TimeoutError failure) {
            long elapsed = java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
            String budget = target.millis() > 0 ? Long.toString((long) target.millis()) : "driver-default";
            AntCore.locatorEvent(action, displayName,
                    "phase=dispatch elapsedMs=" + elapsed + " budgetMs=" + budget + " outcome=uncertain", false);
            throw failure;
        }
    }

    public void checkClickable(double millis) {
        if (alternatives == null) ant.web.internal.ElementConditions.clickable(playwrightLocator(), millis);
        else resolve("clickable", millis, ActionTargets::clickable);
    }

    public void scrollIntoView(double millis) {
        var target = resolve("scrollIntoView", millis, ActionTargets::stable);
        target.locator().scrollIntoViewIfNeeded(new Locator.ScrollIntoViewIfNeededOptions().setTimeout(target.millis()));
    }

    public void scrollBy(int dx, int dy, double millis) {
        var target = resolve("scrollBy", millis, ActionTargets.scrollable(dx, dy));
        target.locator().evaluate("(el, [x, y]) => el.scrollBy({left: x, top: y, behavior: 'instant'})",
                List.of(dx, dy), new Locator.EvaluateOptions().setTimeout(target.millis()));
    }

    private AntWebElement derive(String suffix, Function<Locator, Locator> transform) {
        return deferred(displayName + suffix, () -> transform.apply(playwrightLocator()), assertionTimeout,
                alternatives == null ? null : () -> alternatives.get().map(transform));
    }

    private <T> T read(String operation, Supplier<T> action) {
        return AntCore.measure(Kind.ACTION, operation, displayName, action);
    }

    public String getText() {
        return read("getText", () -> {
            var target = resolve("getText", null, (locator, ms) -> true);
            var options = new Locator.InnerTextOptions();
            if (target.millis() > 0) options.setTimeout(target.millis());
            return target.locator().innerText(options).strip();
        });
    }

    public AntWebElement findChild(String css) {
        return derive(".child", parent -> parent.locator("css=" + css));
    }

    // Standard HTML tables with a single header row and no merged cells.
    private static final String HEADERS =
            "xpath=./thead/tr[1]/*[self::th or self::td] | ./tbody[1]/tr[1][not(../../thead) and not(td)]/th";
    private static final String ROWS = "xpath=./tbody/tr[td]";
    private static final String CELL = "/*[self::td or self::th]";

    public int getRowCount() {
        return read("getRowCount", () -> playwrightLocator().locator(ROWS).count());
    }

    public int getColumnCount() {
        return read("getColumnCount", () -> playwrightLocator().locator(HEADERS).count());
    }

    private static int columnPosition(Locator table, String column) {
        return columnPosition(table, column, false);
    }

    private static int columnPosition(Locator table, String column, boolean skipMissing) {
        List<String> names = table.locator(HEADERS).allInnerTexts().stream().map(String::strip).toList();
        int index = names.indexOf(column);
        if (index < 0 && skipMissing) return 0;
        if (index < 0 || index != names.lastIndexOf(column)) {
            throw new IllegalArgumentException("Expected one table column named " + column);
        }
        return index + 1;
    }

    /** One-based position among data rows. */
    public AntWebElement getRow(int row) {
        if (row < 1) throw new IllegalArgumentException("Row numbers start at 1");
        return derive(".row[" + row + "]", table -> table.locator(ROWS).nth(row - 1));
    }

    public AntWebElement findRow(String column, String value) {
        String text = Objects.requireNonNull(value).strip().replaceAll("\\s+", " ");
        String literal = text.contains("'") ? "concat('" + text.replace("'", "', \"'\", '") + "')" : "'" + text + "'";
        return derive(".matchedRow", table -> {
            int position = columnPosition(table, column, alternatives != null);
            if (position == 0) return table.locator("xpath=./*[false()]");
            return table.locator(ROWS + "[normalize-space(." + CELL + "[" + position + "])=" + literal + "]");
        });
    }

    /** Called on a row. Re-evaluate the column after every render. */
    public AntWebElement getCell(String column) {
        return derive("." + column, row -> {
            int position = columnPosition(row.locator("xpath=ancestor::table[1]"), column, alternatives != null);
            return row.locator("xpath=." + CELL + "[" + position + "]");
        });
    }

    public AntWebElement getCell(int row, String column) {
        return getRow(row).getCell(column);
    }

    public String getCellText(int row, String column) {
        return getCell(row, column).getText();
    }

    public List<String> getColumnValues(String column) {
        return read("getColumnValues", () -> {
            Locator table = playwrightLocator();
            int position = columnPosition(table, column);
            return table.locator(ROWS + CELL + "[" + position + "]")
                    .allInnerTexts().stream().map(String::strip).toList();
        });
    }

    public void sortBy(String column) {
        AntCore.run(Kind.ACTION, "sortBy", displayName, () -> derive(".header", table -> {
            int position = columnPosition(table, column, alternatives != null);
            return position == 0 ? table.locator("xpath=./*[false()]") : table.locator(HEADERS).nth(position - 1);
        }).clickTarget());
    }

    /** Select a next button within this table. */
    public void nextPage(String buttonCss) {
        findChild(buttonCss).clickElement();
    }

    public void shouldBeVisible() {
        AntAssert.verifyVisible(this);
    }

    public void shouldHaveText(String expected) {
        AntAssert.verifyText(this, expected);
    }

    public Locator playwrightLocator() {
        return locator.get();
    }

    public String displayName() {
        return displayName;
    }

    public Duration assertionTimeout() {
        return assertionTimeout;
    }
}
