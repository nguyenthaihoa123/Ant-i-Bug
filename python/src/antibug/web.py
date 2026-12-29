import logging
from collections.abc import Callable
from dataclasses import dataclass
from threading import Event
from time import monotonic
from typing import TypeVar

from playwright.sync_api import ElementHandle, Error, Locator, Page, TimeoutError

_LOG = logging.getLogger("antibug")
T = TypeVar("T")


@dataclass(frozen=True)
class LocatorSpec:
    kind: str
    value: str

    def resolve(self, scope: Page | Locator) -> Locator:
        if self.kind == "test_id":
            return scope.get_by_test_id(self.value)
        if self.kind == "label":
            return scope.get_by_label(self.value, exact=True)
        if self.kind == "text":
            return scope.get_by_text(self.value, exact=True)
        if self.kind == "css":
            return scope.locator(f"css={self.value}")
        if self.kind == "xpath":
            value = self.value
            if isinstance(scope, Locator) and value.startswith("//"):
                value = "." + value
            return scope.locator(f"xpath={value}")
        raise ValueError(f"Unsupported locator kind: {self.kind}")


def _xpath_alternatives(value: str) -> list[str]:
    """Split top-level alternatives while preserving predicates, unions and quotes."""
    parts = []
    start = depth = 0
    quote = ""
    for index, char in enumerate(value):
        if quote:
            if char == quote:
                quote = ""
        elif char in {"'", '"'}:
            quote = char
        elif char in "([":
            depth += 1
        elif char in ")]":
            depth -= 1
            if depth < 0:
                raise ValueError("Unbalanced XPath")
        elif char == "|" and depth == 0:
            parts.append(value[start:index].strip())
            start = index + 1
    parts.append(value[start:].strip())
    if depth or quote or not all(parts):
        raise ValueError("Invalid XPath alternatives")
    return parts


class AntElement:
    def __init__(self, owner: "AntPage", choices: tuple[LocatorSpec, ...], name: str):
        self._owner = owner
        self._choices = choices
        self._name = name

    def _locators(self):
        for scope in self._owner._scopes():
            for spec in self._choices:
                yield spec.resolve(scope)

    def _matches(self):
        for alternative in self._locators():
            for index in range(alternative.count()):
                yield alternative.nth(index)

    def _probes(self, deadline: float):
        alternatives = list(self._locators())
        for index, alternative in enumerate(alternatives):
            now = monotonic()
            if now >= deadline:
                return
            # Preserve the declared order while reserving time for later alternatives.
            alternatives_left = len(alternatives) - index
            probe_deadline = now + (deadline - now) / alternatives_left
            for match in range(alternative.count()):
                budget = (probe_deadline - monotonic()) * 1000
                if budget <= 0:
                    break
                yield alternative.nth(match), min(150, budget)

    def _find(self, attempt: Callable, deadline: float):
        pause = Event()
        while monotonic() < deadline:
            for locator, budget in self._probes(deadline):
                try:
                    outcome = attempt(locator, budget)
                except TimeoutError:
                    continue
                except Error as error:
                    if "not attached" in error.message.lower():
                        continue
                    raise
                if outcome is not None:
                    return outcome
            pause.wait(min(0.02, max(0, deadline - monotonic())))
        return None

    def _deadline(self, timeout: float | None) -> float:
        seconds = self._owner._timeout if timeout is None else timeout
        if not 0 < seconds <= 3600:
            raise ValueError("Ant timeout must be between 0 and 3600 seconds")
        return monotonic() + seconds

    def _step(self, name: str, action: Callable[[float], T], timeout: float | None) -> T:
        deadline = self._deadline(timeout)
        _LOG.info("%s %s", name, self._name)
        result = action(deadline)
        if self._owner._capture:
            self._owner._capture(f"{name} {self._name}")
        return result

    def _perform(self, name, ready, dispatch, timeout):
        def action(deadline):
            def probe(locator, budget):
                if not locator.is_visible():
                    return None
                probe_deadline = min(deadline, monotonic() + budget / 1000)
                handle = locator.element_handle(timeout=budget)
                try:
                    remaining = (probe_deadline - monotonic()) * 1000
                    if remaining > 0 and ready(handle, remaining):
                        return handle
                except BaseException:
                    handle.dispose()
                    raise
                handle.dispose()
                return None

            handle = self._find(probe, deadline)
            if handle is None:
                raise TimeoutError(f"{name}: no actionable match for {self._name}")
            try:
                remaining = (deadline - monotonic()) * 1000
                if remaining <= 0:
                    raise TimeoutError(f"{name}: timeout for {self._name}")
                dispatch(handle, remaining)
            finally:
                handle.dispose()

        self._step(name, action, timeout)

    def click_element(self, *, timeout: float | None = None) -> None:
        def clickable(handle: ElementHandle, budget: float) -> bool:
            if not handle.is_enabled():
                return False
            handle.click(trial=True, timeout=budget)
            return True

        self._perform("Click", clickable, lambda handle, budget: handle.click(timeout=budget), timeout)

    def input_value(self, value: str, *, timeout: float | None = None) -> None:
        def editable(handle: ElementHandle, _budget: float) -> bool:
            supported = handle.evaluate("""node =>
                node.isContentEditable || node instanceof HTMLTextAreaElement ||
                (node instanceof HTMLInputElement && [
                    'text','email','password','number','search','tel','url','date',
                    'datetime-local','month','range','time','week','color'
                ].includes(node.type))""")
            return supported and handle.is_editable()

        self._perform("Fill", editable, lambda handle, budget: handle.fill(value, timeout=budget), timeout)

    def _read(self, name, read, timeout):
        def probe(locator, budget):
            return (read(locator, budget),) if locator.is_visible() else None

        def action(deadline):
            result = self._find(probe, deadline)
            if result is None:
                raise TimeoutError(f"{name}: no readable match for {self._name}")
            return result[0]

        return self._step(name, action, timeout)

    def get_value(self, *, timeout: float | None = None) -> str:
        def read(locator, budget):
            if not locator.evaluate("node => node.matches('input,textarea,select')", timeout=budget):
                return None
            return locator.input_value(timeout=budget)

        def probe(locator, budget):
            return read(locator, budget) if locator.is_visible() else None

        def action(deadline):
            value = self._find(probe, deadline)
            if value is None:
                raise TimeoutError(f"Read value: no readable match for {self._name}")
            return value

        return self._step("Read value", action, timeout)

    def get_text(self, *, timeout: float | None = None) -> str:
        return self._read("Read text", self._read_text, timeout)

    @staticmethod
    def _read_text(locator: Locator, budget: float) -> str:
        return locator.evaluate(
            "node => node instanceof HTMLElement ? node.innerText : (node.textContent ?? '')",
            timeout=budget,
        )

    def wait_until_visible(self, *, timeout: float | None = None) -> bool:
        return self._find(lambda loc, _: True if loc.is_visible() else None, self._deadline(timeout)) is True

    def wait_until_invisible(self, *, timeout: float | None = None) -> bool:
        # Check all alternatives together so a hidden first choice cannot mask a visible fallback.
        pause = Event()
        deadline = self._deadline(timeout)
        while monotonic() < deadline:
            if not any(locator.is_visible() for locator in self._matches()):
                return True
            pause.wait(min(0.02, max(0, deadline - monotonic())))
        return False

    def wait_for_text(self, text: str, *, timeout: float | None = None) -> bool:
        def matches(locator, budget):
            if locator.is_visible() and self._read_text(locator, budget).strip() == text:
                return True
            return None

        return self._find(matches, self._deadline(timeout)) is True


class _Element:
    def __init__(self, choices):
        self._choices = choices

    def __set_name__(self, owner, name):
        self._name = name

    def __get__(self, instance, owner=None):
        return self if instance is None else AntElement(instance, self._choices, self._name)


def element(*choices: LocatorSpec) -> _Element:
    expanded = tuple(
        spec for choice in choices
        for spec in (
            [LocatorSpec("xpath", part) for part in _xpath_alternatives(choice.value)]
            if choice.kind == "xpath" else [choice]
        )
    )
    if not expanded:
        raise ValueError("Declare at least one locator")
    return _Element(expanded)


class _Component:
    def __init__(self, kind, root):
        self._kind = kind
        self._root = root

    def __get__(self, instance, owner=None):
        if instance is None:
            return self
        child = self._kind()
        child._bind(instance.browser_page, instance._timeout, instance._capture)
        child._parent = instance
        child._root = self._root
        return child


def component(kind: type["AntComponent"], *root: LocatorSpec) -> _Component:
    return _Component(kind, element(*root)._choices if root else ())


class AntPage:
    """Subclass with declarative fields and create it with the ant_page fixture."""

    _parent = None
    _root: tuple[LocatorSpec, ...] = ()

    def _bind(self, page: Page, timeout: float, capture):
        self._page = page
        self._timeout = timeout
        self._capture = capture

    @property
    def browser_page(self) -> Page:
        if not hasattr(self, "_page"):
            raise RuntimeError("Create Ant page objects through the ant_page fixture")
        return self._page

    def _scopes(self):
        if self._parent is None:
            yield self.browser_page
            return
        for scope in self._parent._scopes():
            if not self._root:
                yield scope
            for choice in self._root:
                roots = choice.resolve(scope)
                for index in range(roots.count()):
                    yield roots.nth(index)


class AntComponent(AntPage):
    """An optional scoped object attached to a page through a component descriptor."""
