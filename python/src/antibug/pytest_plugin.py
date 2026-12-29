import logging
from collections.abc import Iterator
from pathlib import Path

import pytest
from playwright.sync_api import Error, sync_playwright

from .api import AntAPI
from .report import Case, Report
from .web import AntPage

_STATE = pytest.StashKey[Report]()
_CAPTURE = pytest.StashKey()
_LOG = logging.getLogger("antibug")


def pytest_addoption(parser):
    group = parser.getgroup("Ant")
    group.addoption("--ant-output", help="Directory for ant-report.zip")
    group.addoption("--ant-base-url", help="Shared base URL for the Ant API fixture")
    group.addoption("--ant-timeout", type=float, default=5.0, help="Action budget in seconds")
    group.addoption("--ant-capture-step", action="store_true", help="Capture successful element steps")
    group.addoption("--ant-capture-success", action="store_true", help="Capture passing browser cases")
    group.addoption("--ant-no-capture-failure", action="store_true", help="Disable failure screenshots")


def pytest_configure(config):
    output = config.getoption("ant_output")
    timeout = config.getoption("ant_timeout")
    if not 0 < timeout <= 3600:
        raise pytest.UsageError("--ant-timeout must be between 0 and 3600 seconds")
    if output:
        config.stash[_STATE] = Report(Path(output))


@pytest.hookimpl(hookwrapper=True)
def pytest_runtest_makereport(item, call):
    outcome = yield
    report = outcome.get_result()
    state = item.config.stash.get(_STATE, None)
    if state is None:
        return
    case = state.cases.setdefault(item.nodeid, Case(item.nodeid, item.name))
    case.duration += report.duration
    if report.failed:
        state.failed_phases += 1
        case.status = "FAIL"
        case.error_type = call.excinfo.typename if call.excinfo else "TestFailure"
    elif report.skipped and case.status != "FAIL":
        case.status = "SKIP"
    elif report.when == "call" and case.status is None:
        case.status = "PASS"
    capture = item.stash.get(_CAPTURE, None)
    if capture:
        if report.failed and not item.config.getoption("ant_no_capture_failure"):
            capture(f"Failure ({report.when})")
        elif report.when == "call" and report.passed and item.config.getoption("ant_capture_success"):
            capture("Passed")


def pytest_sessionfinish(session, exitstatus):
    state = session.config.stash.get(_STATE, None)
    if state is not None:
        state.collection_errors = max(0, session.testsfailed - state.failed_phases)
        state.write(int(exitstatus))


@pytest.fixture(scope="session")
def ant_browser():
    with sync_playwright() as playwright:
        browser = playwright.chromium.launch()
        try:
            yield browser
        finally:
            browser.close()


@pytest.fixture
def ant_screenshot_mask():
    """Override with selectors for project-specific sensitive content."""
    return ("input[type=password]", "[data-ant-mask]")


@pytest.fixture
def ant_browser_page(ant_browser, ant_screenshot_mask, request):
    context = ant_browser.new_context()
    try:
        page = context.new_page()
        state = request.config.stash.get(_STATE, None)
        if state is not None:
            item = request.node
            case = state.cases.setdefault(item.nodeid, Case(item.nodeid, item.name))
            case.platform = "CHROMIUM"

            def capture(label):
                if page.is_closed():
                    return
                try:
                    mask = [page.locator(selector) for selector in ant_screenshot_mask]
                    case.captures.append((label, page.screenshot(mask=mask, timeout=2000)))
                except Error:
                    _LOG.warning("Ant could not capture a browser screenshot")

            item.stash[_CAPTURE] = capture
        yield page
    finally:
        context.close()


@pytest.fixture
def ant_page(ant_browser_page, request):
    def create(kind: type[AntPage]):
        page = kind()
        capture = request.node.stash.get(_CAPTURE, None) if request.config.getoption("ant_capture_step") else None
        page._bind(ant_browser_page, request.config.getoption("ant_timeout"), capture)
        return page

    return create


@pytest.fixture
def ant_base_url(pytestconfig):
    value = pytestconfig.getoption("ant_base_url")
    if not value:
        raise pytest.UsageError("Pass --ant-base-url or override the ant_base_url fixture")
    return value


@pytest.fixture
def ant_api(ant_base_url) -> Iterator[AntAPI]:
    with AntAPI(ant_base_url) as client:
        yield client
